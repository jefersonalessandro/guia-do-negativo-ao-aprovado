package br.corridas.calc.core

import kotlin.math.abs

object Parsers {
    fun parse(app: RideApp, lines: List<TextLine>): Offer? = when (app) {
        RideApp.INDRIVE -> InDriveParser.parse(lines)
        RideApp.UBER -> UberParser.parse(lines) ?: GenericParser.parse(lines, app)
        RideApp.NOVENTA_NOVE -> GenericParser.parse(lines, app)
        RideApp.OUTRO -> GenericParser.parse(lines, app)
    }
}

private val IC = setOf(RegexOption.IGNORE_CASE)

/**
 * InDrive ("Pedido de viagem").
 *  - valor: botão "Aceitar por R$ 21" (ou o "R$ 21" grande)
 *  - busca: "~621 m" no painel + balão AZUL do mapa ("2 min / 621 m")
 *  - viagem: balão VERDE do mapa ("11 min / 5,5 km")
 */
object InDriveParser {
    private val accept = Regex("""Aceitar\s+por\s+R\s?[${'$'}S5]\s*([\d.,]+)""", IC)
    private val priceLine = Regex("""^R\s?[${'$'}S5]\s*([\d.,]+)$""")
    private val approx = Regex("""~\s*([\d.,]+)\s*(km|m)\b""", IC)
    private val minLine = Regex("""^(\d{1,3})\s*m[i1íl]n$""", IC)
    private val distLine = Regex("""^([\d.,]+)\s*(km|m)$""", IC)
    private val combined = Regex("""^(\d{1,3})\s*m[i1íl]n\s+([\d.,]+)\s*(km|m)$""", IC)
    private val ratingLine = Regex("""^\W{0,3}([0-5][.,]\d{1,2})$""")

    data class Leg(val minutes: Double, val km: Double, val color: BubbleColor)

    /** Valor do botão "Aceitar por R$ X" (identifica a oferta mesmo com parte da tela coberta). */
    fun acceptPrice(texts: Collection<String>): Double? =
        texts.firstNotNullOfOrNull { accept.find(it)?.groupValues?.get(1)?.let(::parseBrNumber) }

    fun isOfferScreen(texts: Collection<String>): Boolean =
        texts.any { accept.containsMatchIn(it) || it.contains("Pedido de viagem", true) }

    fun parse(lines: List<TextLine>): Offer? {
        val texts = lines.map { it.text.trim() }
        if (texts.none { accept.containsMatchIn(it) || it.contains("Aceitar por", true) || it.contains("Pedido de viagem", true) }) return null

        val price = texts.firstNotNullOfOrNull { accept.find(it)?.groupValues?.get(1)?.let(::parseBrNumber) }
            ?: lines.filter { priceLine.matches(it.text.trim()) }.maxByOrNull { it.height }
                ?.let { parseBrNumber(priceLine.find(it.text.trim())!!.groupValues[1]) }
            ?: return null

        val approxKm = texts.firstNotNullOfOrNull { t ->
            approx.find(t)?.let { distanceKm(it.groupValues[1], it.groupValues[2]) }
        }

        val legs = findLegs(lines)
        val r = resolve(legs, loneDistances(lines, legs), approxKm) ?: return null
        val pickup = r.pickup
        val trip = r.trip

        val rating = lines.asSequence()
            .mapNotNull { ratingLine.find(it.text.trim())?.groupValues?.get(1)?.let(::parseBrNumber) }
            .firstOrNull { it in 1.0..5.0 }

        if (price <= 0 || trip.km <= 0 || trip.minutes <= 0) return null
        return Offer(RideApp.INDRIVE, price, pickup.km, pickup.minutes, trip.km, trip.minutes, rating, r.estimated)
    }

    class Resolved(val pickup: Leg, val trip: Leg, val estimated: Boolean)

    private fun near(a: Double, b: Double) = abs(a - b) <= maxOf(0.15, b * 0.2)
    private fun same(a: Double, b: Double) = abs(a - b) <= maxOf(0.05, b * 0.03)
    private fun pace(l: Leg?) = l?.takeIf { it.km > 0 && it.minutes > 0 }?.let { (it.minutes / it.km).coerceIn(1.2, 4.0) } ?: 2.2
    private fun estimate(km: Double, ref: Leg?) = Math.round(km * pace(ref) * 10) / 10.0

    /**
     * Decide qual balão é a busca e qual é a viagem.
     *  - "~1,6 km" no painel é a distância da BUSCA (o InDrive sempre mostra): é a referência principal.
     *  - balão azul = busca, verde = viagem.
     *  - balão sem o "N min" (escondido atrás do título ou do card): o tempo é estimado e a
     *    leitura fica marcada como "estimada" (o serviço tenta ler de novo antes de mostrar).
     */
    fun resolve(legs: List<Leg>, lone: List<Leg>, approxKm: Double?): Resolved? {
        if (legs.isEmpty() && lone.isEmpty()) return null
        val blue = legs.filter { it.color == BubbleColor.BLUE }
        val green = legs.filter { it.color == BubbleColor.GREEN }

        // A rota até o passageiro nunca é menor que a linha reta ("~X km"). Balão bem abaixo do
        // "~" foi lido errado.
        fun plausible(km: Double) = approxKm == null || km >= approxKm * 0.8
        // Busca com tempo: o balão AZUL é a rota de verdade e manda. O "~X km" do painel é aproximado
        // (pode ser bem menor que a rota) e só serve para achar a busca quando não há cor.
        var pickup: Leg? = blue.filter { plausible(it.km) }
            .minByOrNull { if (approxKm != null) abs(it.km - approxKm) else 0.0 }
            ?: if (approxKm != null) legs.filter { it.color == BubbleColor.UNKNOWN && near(it.km, approxKm) }
                .minByOrNull { abs(it.km - approxKm) } else null
        // Viagem com tempo.
        var trip: Leg? = green.firstOrNull { it != pickup }
            ?: legs.filter { it != pickup && it.color != BubbleColor.BLUE }.maxByOrNull { it.km }
            ?: legs.filter { it != pickup }.takeIf { pickup != null }?.maxByOrNull { it.km }

        // Sem cor e sem "~": o menor trecho é a busca, o maior a viagem.
        if (pickup == null && approxKm == null && blue.isEmpty() && legs.size >= 2) {
            val sorted = legs.sortedBy { it.km }
            return Resolved(sorted.first(), sorted.last(), false)
        }

        var estimated = false
        if (trip == null || trip == pickup) {
            val t = lone.firstOrNull { it.color == BubbleColor.GREEN }
                ?: lone.firstOrNull { d ->
                    d.color != BubbleColor.BLUE &&
                        (pickup == null || !same(d.km, pickup.km)) &&
                        (approxKm == null || !same(d.km, approxKm))
                }
                ?: return null
            trip = t.copy(minutes = estimate(t.km, pickup))
            estimated = true
        }
        if (pickup == null) {
            val km = lone.firstOrNull { it.color == BubbleColor.BLUE && plausible(it.km) }?.km
                ?: approxKm
                ?: return null
            // Usa o tempo do balão azul se ele foi lido com a mesma distância; senão estima.
            pickup = Leg(estimate(km, trip), km, BubbleColor.BLUE)
            estimated = true
        }
        return Resolved(pickup, trip, estimated)
    }

    /** Distâncias de balão que não ficaram junto de nenhum "N min". */
    private fun loneDistances(lines: List<TextLine>, legs: List<Leg>): List<Leg> = lines
        .filter { it.hasBox && distLine.matches(it.text.trim()) }
        .mapNotNull { l ->
            val m = distLine.find(l.text.trim())!!
            val km = distanceKm(m.groupValues[1], m.groupValues[2]) ?: return@mapNotNull null
            Leg(0.0, km, l.bubble)
        }
        .filter { d -> legs.none { abs(it.km - d.km) < 0.01 } }
        .distinctBy { it.km }

    /** Junta cada "N min" com a distância logo abaixo dele (os dois ficam no mesmo balão). */
    fun findLegs(lines: List<TextLine>): List<Leg> {
        val boxed = lines.filter { it.hasBox }
        val legs = mutableListOf<Leg>()
        for (l in boxed) {
            val t = l.text.trim()
            combined.find(t)?.let { m ->
                val km = distanceKm(m.groupValues[2], m.groupValues[3]) ?: return@let
                legs += Leg(m.groupValues[1].toDouble(), km, l.bubble)
            }
            val mm = minLine.find(t) ?: continue
            val h = l.height.coerceAtLeast(1)
            val below = boxed
                .filter { d ->
                    distLine.matches(d.text.trim()) &&
                        d.top >= l.bottom - h / 2 &&
                        d.top - l.bottom <= h * 2 &&
                        abs(d.centerX - l.centerX) <= maxOf(l.right - l.left, d.right - d.left)
                }
                .minByOrNull { it.top - l.bottom }
                ?: continue
            val dm = distLine.find(below.text.trim())!!
            val km = distanceKm(dm.groupValues[1], dm.groupValues[2]) ?: continue
            val color = if (l.bubble != BubbleColor.UNKNOWN) l.bubble else below.bubble
            legs += Leg(mm.groupValues[1].toDouble(), km, color)
        }
        // O mesmo balão lido duas vezes conta uma vez só (fica a leitura que achou a cor).
        return legs.sortedBy { if (it.color == BubbleColor.UNKNOWN) 1 else 0 }.distinctBy { it.minutes to it.km }
    }

}

/**
 * Uber (beta) - formato do card de oferta:
 *   "R$ 20,21"  "6 min (1.4 km)"  "17 min (10.3 km)"
 * O primeiro trecho é a busca, os outros são a viagem.
 */
object UberParser {
    private val leg = Regex("""(\d{1,3})\s*min\s*\(\s*([\d.,]+)\s*(km|m)\s*\)""", IC)
    private val price = Regex("""R\s?[${'$'}S5]\s*([\d.,]+)(?!\s*/)""")
    private val rating = Regex("""(?<![\d.,])([0-5][.,]\d{2})(?![\d.,])""")

    fun parse(lines: List<TextLine>): Offer? {
        val all = lines.joinToString("\n") { it.text }
        val legs = leg.findAll(all).mapNotNull { m ->
            val km = distanceKm(m.groupValues[2], m.groupValues[3]) ?: return@mapNotNull null
            m.groupValues[1].toDouble() to km
        }.toList()
        if (legs.size < 2) return null
        val value = price.findAll(all).mapNotNull { parseBrNumber(it.groupValues[1]) }.firstOrNull { it > 0 }
            ?: return null
        val r = rating.find(all)?.groupValues?.get(1)?.let(::parseBrNumber)?.takeIf { it in 1.0..5.0 }
        val trip = legs.drop(1)
        return Offer(
            RideApp.UBER, value,
            pickupKm = legs[0].second, pickupMin = legs[0].first,
            tripKm = trip.sumOf { it.second }, tripMin = trip.sumOf { it.first },
            rating = r,
        )
    }
}

/**
 * Leitor genérico, para apps sem leitor próprio (ex.: 77).
 * Procura o valor "R$ X" (o maior da tela) e os trechos com "min" e "km".
 */
object GenericParser {
    private val price = Regex("""R\s?[${'$'}S5]\s*([\d.,]+)(?!\s*/)""")
    private val minKm = Regex("""(\d{1,3}(?:[.,]\d{1,2})?)\s*min[^\d\n]{0,6}?([\d.,]+)\s*(km|m)\b""", IC)
    private val kmMin = Regex("""([\d.,]+)\s*(km|m)\b[^\d\n]{0,6}?(\d{1,3}(?:[.,]\d{1,2})?)\s*min""", IC)
    private val kmOnly = Regex("""(?<![\d.,])([\d.,]+)\s*km\b""", IC)
    private val minOnly = Regex("""(?<![\d.,])(\d{1,3}(?:[.,]\d{1,2})?)\s*min(?![\w.])""", IC)
    private val rating = Regex("""(?<![\d.,])([0-5][.,]\d{1,2})(?![\d.,%])""")

    /** A tela parece uma oferta? (tem valor e distância ou tempo) */
    fun looksLikeOffer(texts: Collection<String>): Boolean {
        val all = texts.joinToString("\n")
        return price.containsMatchIn(all) && (kmOnly.containsMatchIn(all) || minOnly.containsMatchIn(all))
    }

    fun parse(lines: List<TextLine>, app: RideApp = RideApp.OUTRO): Offer? {
        Parser77.parse(lines, app)?.let { return it }
        val all = lines.joinToString("\n") { it.text.trim() }

        // Valor: a linha "R$ X" com a maior letra; senão o primeiro "R$ X".
        val value = lines.filter { it.hasBox && price.containsMatchIn(it.text) && !it.text.contains("/") }
            .maxByOrNull { it.height }
            ?.let { l -> price.find(l.text)?.groupValues?.get(1)?.let(::parseBrNumber) }
            ?: price.findAll(all).mapNotNull { parseBrNumber(it.groupValues[1]) }.firstOrNull { it > 0 }
            ?: return null

        val legs = mutableListOf<Pair<Double, Double>>() // (minutos, km)
        for (line in all.lines()) {
            minKm.findAll(line).forEach { m ->
                distanceKm(m.groupValues[2], m.groupValues[3])?.let { legs += (parseBrNumber(m.groupValues[1]) ?: 0.0) to it }
            }
            if (legs.isEmpty()) kmMin.findAll(line).forEach { m ->
                distanceKm(m.groupValues[1], m.groupValues[2])?.let { legs += (parseBrNumber(m.groupValues[3]) ?: 0.0) to it }
            }
        }
        if (legs.isEmpty()) {
            InDriveParser.findLegs(lines).forEach { legs += it.minutes to it.km }
        }

        val r = rating.findAll(all).mapNotNull { parseBrNumber(it.groupValues[1]) }
            .firstOrNull { it in 3.0..5.0 }

        if (legs.isNotEmpty()) {
            val pickup = if (legs.size >= 2) legs.first() else 0.0 to 0.0
            val trip = if (legs.size >= 2) legs.drop(1) else legs
            val tripKm = trip.sumOf { it.second }
            if (tripKm <= 0) return null
            return Offer(app, value, pickup.second, pickup.first, tripKm, trip.sumOf { it.first }, r)
        }

        // Sem pares "min + km": soma as distâncias e os tempos que aparecerem (no máximo 2 de cada).
        val kms = kmOnly.findAll(all).mapNotNull { parseBrNumber(it.groupValues[1]) }.filter { it > 0 }.distinct().take(2).toList()
        if (kms.isEmpty()) return null
        val mins = minOnly.findAll(all).mapNotNull { parseBrNumber(it.groupValues[1]) }.filter { it > 0 }.distinct().take(2).toList()
        return Offer(app, value, 0.0, 0.0, kms.sum(), mins.sum(), r)
    }
}

/**
 * 77 MoveCar. A tela de oferta mostra:
 *   "KM/R$ = 3.65"  "Hora R$ = 77.65"  "R$ 12,98"  "2.75 km, 7.03 min"
 * "2.75 km, 7.03 min" é só a corrida. O R$/km e o R$/hora da 77 já contam a busca,
 * então a busca = total que sai das taxas da 77 - corrida.
 */
object Parser77 {
    private val kmRate = Regex("""KM\s*/\s*R\s?[${'$'}S5]\s*[=:]?\s*([\d.,]+)""", IC)
    private val hourRate = Regex("""Hora\s*R\s?[${'$'}S5]\s*[=:]?\s*([\d.,]+)""", IC)
    private val price = Regex("""^R\s?[${'$'}S5]\s*([\d.,]+)$""")
    private val priceAny = Regex("""R\s?[${'$'}S5]\s*([\d.,]*\d)(?!\s*/)""")
    private val trip = Regex("""([\d.,]+)\s*km\s*[,;·-]?\s*([\d.,]+)\s*min""", IC)
    private val rating = Regex("""(?<![\d.,])([0-5][.,]\d{1,2})(?![\d.,])""")

    fun isOfferScreen(texts: Collection<String>): Boolean =
        texts.any { kmRate.containsMatchIn(it) || hourRate.containsMatchIn(it) }

    fun parse(lines: List<TextLine>, app: RideApp): Offer? {
        val texts = lines.map { it.text.trim() }
        val all = texts.joinToString("\n")
        val t = trip.find(all) ?: return null
        val tripKm = parseBrNumber(t.groupValues[1]) ?: return null
        val tripMin = parseBrNumber(t.groupValues[2]) ?: return null
        val rateKm = kmRate.find(all)?.groupValues?.get(1)?.let(::parseBrNumber)
        val rateHour = hourRate.find(all)?.groupValues?.get(1)?.let(::parseBrNumber)
        if (rateKm == null && rateHour == null) return null

        val value = texts.firstNotNullOfOrNull { price.find(it)?.groupValues?.get(1)?.let(::parseBrNumber) }
            ?: texts.filterNot { kmRate.containsMatchIn(it) || hourRate.containsMatchIn(it) }
                .firstNotNullOfOrNull { l -> priceAny.find(l)?.groupValues?.get(1)?.let(::parseBrNumber) }
            ?: return null
        if (value <= 0 || tripKm <= 0) return null

        val totalKm = rateKm?.takeIf { it > 0 }?.let { value / it }
        val totalMin = rateHour?.takeIf { it > 0 }?.let { value / it * 60 }
        val pickupKm = totalKm?.let { (it - tripKm).coerceIn(0.0, 30.0) } ?: 0.0
        val pickupMin = totalMin?.let { (it - tripMin).coerceIn(0.0, 90.0) } ?: 0.0

        val r = rating.findAll(all).mapNotNull { parseBrNumber(it.groupValues[1]) }
            .firstOrNull { it in 1.0..5.0 && it != rateKm }
        return Offer(app, value, pickupKm, pickupMin, tripKm, tripMin, r)
    }
}
