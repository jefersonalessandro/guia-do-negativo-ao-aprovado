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

data class Goals(
    val perKm: Double = 2.0,
    val perHour: Double = 60.0,
    val minFare: Double = 0.0,
    val minRating: Double = 4.9,
    /** Custo do carro por km (combustível + manutenção). 0 = não calcula lucro. */
    val costPerKm: Double = 0.0,
    /** Somar a busca (ir até o passageiro) na conta. */
    val includePickup: Boolean = true,
    /** Acima desta fração da meta fica amarelo. */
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
    val overall: Light,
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

        fun goal(v: Double, target: Double) = when {
            target <= 0 -> Light.NONE
            v >= target -> Light.GREEN
            v >= target * g.yellowFrom -> Light.YELLOW
            else -> Light.RED
        }

        val hasTime = minutes > 0
        val lights = mapOf(
            Metric.PER_KM to goal(perKm, g.perKm),
            Metric.PER_HOUR to if (hasTime) goal(perHour, g.perHour) else Light.NONE,
            Metric.PER_MIN to if (hasTime) goal(perMin, g.perHour / 60) else Light.NONE,
            Metric.RATING to when {
                o.rating == null || g.minRating <= 0 -> Light.NONE
                o.rating >= g.minRating -> Light.GREEN
                else -> Light.RED
            },
            Metric.PROFIT to signLight(profit),
            Metric.PROFIT_HOUR to (profitPerHour?.let { goal(it, g.perHour) } ?: Light.NONE),
            Metric.PROFIT_PCT to signLight(profit),
        )

        val decisive = mutableListOf(lights.getValue(Metric.PER_KM), lights.getValue(Metric.PER_HOUR))
        decisive += lights.getValue(Metric.RATING)
        if (g.minFare > 0) decisive += if (o.price >= g.minFare) Light.GREEN else Light.RED
        val overall = worst(decisive)

        return Result(o, km, minutes, perKm, perHour, perMin, profit, profitPerHour, profitPct, lights, overall)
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
