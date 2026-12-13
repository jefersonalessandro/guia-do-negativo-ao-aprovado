package br.corridas.calc.core

enum class Light { GREEN, YELLOW, RED, NONE }

enum class Metric(val key: String, val label: String) {
    PER_KM("km", "R$/km"),
    PER_HOUR("hora", "R$/hora"),
    PER_MIN("min", "R$/min"),
    RATING("nota", "Nota"),
    PROFIT("lucro", "Lucro"),
    PROFIT_HOUR("lucro_hora", "Lucro/h"),
    PROFIT_PCT("lucro_pct", "Lucro %"),
    ;

    companion object {
        fun fromKey(k: String): Metric? = entries.firstOrNull { it.key == k }
    }
}

/**
 * Semáforo (igual ao GigU):
 *  verde    = igual ou acima do IDEAL
 *  amarelo  = abaixo do ideal, mas igual ou acima do MÍNIMO
 *  vermelho = abaixo do MÍNIMO
 */
data class Goals(
    /** R$/km ideal (verde). */
    val perKm: Double = 2.0,
    /** R$/km mínimo: abaixo disso fica vermelho. */
    val perKmMin: Double = 1.7,
    /** R$/hora ideal (verde). */
    val perHour: Double = 60.0,
    /** R$/hora mínimo: abaixo disso fica vermelho. */
    val perHourMin: Double = 50.0,
    val minFare: Double = 0.0,
    val minRating: Double = 4.9,
    /** Custo do carro por km (combustível + manutenção). 0 = não calcula lucro. */
    val costPerKm: Double = 0.0,
    /** Somar a busca (ir até o passageiro) na conta. */
    val includePickup: Boolean = true,
    /** Se o mínimo não for informado (0), o amarelo começa nesta fração do ideal. */
    val yellowFrom: Double = 0.85,
)

data class Result(
    val offer: Offer,
    val km: Double,
    val minutes: Double,
    val perKm: Double,
    val perHour: Double,
    val perMin: Double,
    val profit: Double?,
    val profitPerHour: Double?,
    val profitPct: Double?,
    val lights: Map<Metric, Light>,
    /** Cor da borda: a pior entre R$/km e R$/hora (as barrinhas do card). */
    val overall: Light,
    /** Avisos que não mudam a cor (nota do passageiro, tarifa mínima). */
    val warnings: List<String> = emptyList(),
) {
    fun value(m: Metric): Double? = when (m) {
        Metric.PER_KM -> perKm
        Metric.PER_HOUR -> perHour.takeIf { minutes > 0 }
        Metric.PER_MIN -> perMin.takeIf { minutes > 0 }
        Metric.RATING -> offer.rating
        Metric.PROFIT -> profit
        Metric.PROFIT_HOUR -> profitPerHour
        Metric.PROFIT_PCT -> profitPct
    }
}

object Calculator {
    fun evaluate(o: Offer, g: Goals): Result {
        val km = (if (g.includePickup) o.pickupKm else 0.0) + o.tripKm
        val minutes = (if (g.includePickup) o.pickupMin else 0.0) + o.tripMin
        val perKm = if (km > 0) o.price / km else 0.0
        val perMin = if (minutes > 0) o.price / minutes else 0.0
        val perHour = perMin * 60

        val totalKm = o.pickupKm + o.tripKm // o carro roda a busca de qualquer jeito
        val totalMin = o.pickupMin + o.tripMin
        val profit = if (g.costPerKm > 0) o.price - totalKm * g.costPerKm else null
        val profitPerHour = profit?.let { if (totalMin > 0) it / totalMin * 60 else null }
        val profitPct = profit?.let { if (o.price > 0) it / o.price * 100 else null }

        fun goal(v: Double, ideal: Double, minimum: Double): Light {
            if (ideal <= 0) return Light.NONE
            val min = if (minimum > 0) minOf(minimum, ideal) else ideal * g.yellowFrom
            return when {
                v >= ideal -> Light.GREEN
                v >= min -> Light.YELLOW
                else -> Light.RED
            }
        }

        val hasTime = minutes > 0
        val lights = mapOf(
            Metric.PER_KM to goal(perKm, g.perKm, g.perKmMin),
            Metric.PER_HOUR to if (hasTime) goal(perHour, g.perHour, g.perHourMin) else Light.NONE,
            Metric.PER_MIN to if (hasTime) goal(perMin, g.perHour / 60, g.perHourMin / 60) else Light.NONE,
            Metric.RATING to when {
                o.rating == null || g.minRating <= 0 -> Light.NONE
                o.rating >= g.minRating -> Light.GREEN
                else -> Light.RED
            },
            Metric.PROFIT to signLight(profit),
            Metric.PROFIT_HOUR to (profitPerHour?.let { goal(it, g.perHour, g.perHourMin) } ?: Light.NONE),
            Metric.PROFIT_PCT to signLight(profit),
        )

        // A borda segue as barrinhas (R$/km e R$/hora). Nota e tarifa mínima viram aviso escrito,
        // para não pintar de vermelho uma corrida com as barrinhas verdes.
        val overall = worst(listOf(lights.getValue(Metric.PER_KM), lights.getValue(Metric.PER_HOUR)))
        val warnings = buildList {
            if (lights.getValue(Metric.RATING) == Light.RED && o.rating != null) {
                add("nota ${Fmt.rating(o.rating)} (mínimo ${Fmt.rating(g.minRating)})")
            }
            if (g.minFare > 0 && o.price < g.minFare) add("abaixo da tarifa mínima R$ ${Fmt.money(g.minFare)}")
        }

        return Result(o, km, minutes, perKm, perHour, perMin, profit, profitPerHour, profitPct, lights, overall, warnings)
    }

    private fun signLight(v: Double?) = when {
        v == null -> Light.NONE
        v > 0 -> Light.GREEN
        else -> Light.RED
    }

    private fun worst(ls: List<Light>): Light {
        val real = ls.filter { it != Light.NONE }
        return when {
            real.isEmpty() -> Light.NONE
            Light.RED in real -> Light.RED
            Light.YELLOW in real -> Light.YELLOW
            else -> Light.GREEN
        }
    }
}
