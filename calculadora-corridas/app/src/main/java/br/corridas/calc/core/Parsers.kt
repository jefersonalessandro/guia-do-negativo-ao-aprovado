package br.corridas.calc.core

import kotlin.math.abs

object Parsers {
    fun parse(app: RideApp, lines: List<TextLine>): Offer? = when (app) {
        RideApp.INDRIVE -> InDriveParser.parse(lines)
        RideApp.UBER -> UberParser.parse(lines)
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
    private val accept = Regex("""Aceitar\s+por\s+R\$\s*([\d.,]+)""", IC)
    private val priceLine = Regex("""^R\$\s*([\d.,]+)$""")
    private val approx = Regex("""~\s*([\d.,]+)\s*(km|m)\b""", IC)
    private val minLine = Regex("""^(\d{1,3})\s*m[i1íl]n$""", IC)
    private val distLine = Regex("""^([\d.,]+)\s*(km|m)$""", IC)
    private val combined = Regex("""^(\d{1,3})\s*m[i1íl]n\s+([\d.,]+)\s*(km|m)$""", IC)
    private val ratingLine = Regex("""^\W{0,3}([0-5][.,]\d{1,2})$""")

    data class Leg(val minutes: Double, val km: Double, val color: BubbleColor)

    fun isOfferScreen(texts: Collection<String>): Boolean =
        texts.any { accept.containsMatchIn(it) || it.contains("Pedido de viagem", true) }

    fun parse(lines: List<TextLine>): Offer? {
        val texts = lines.map { it.text.trim() }
        if (texts.none { accept.containsMatchIn(it) }) return null

        val price = texts.firstNotNullOfOrNull { accept.find(it)?.groupValues?.get(1)?.let(::parseBrNumber) }
            ?: lines.filter { priceLine.matches(it.text.trim()) }.maxByOrNull { it.height }
                ?.let { parseBrNumber(priceLine.find(it.text.trim())!!.groupValues[1]) }
            ?: return null

        val approxKm = texts.firstNotNullOfOrNull { t ->
            approx.find(t)?.let { distanceKm(it.groupValues[1], it.groupValues[2]) }
        }

        val legs = findLegs(lines)
        val (pickup, trip) = choose(legs, approxKm) ?: return null

        val rating = lines.asSequence()
            .mapNotNull { ratingLine.find(it.text.trim())?.groupValues?.get(1)?.let(::parseBrNumber) }
            .firstOrNull { it in 1.0..5.0 }

        if (price <= 0 || trip.km <= 0 || trip.minutes <= 0) return null
        return Offer(RideApp.INDRIVE, price, pickup.km, pickup.minutes, trip.km, trip.minutes, rating)
    }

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
        return legs.distinct()
    }

    private fun choose(legs: List<Leg>, approxKm: Double?): Pair<Leg, Leg>? {
        if (legs.isEmpty()) return null
        val blue = legs.filter { it.color == BubbleColor.BLUE }
        val green = legs.filter { it.color == BubbleColor.GREEN }
        if (blue.size == 1 && green.size == 1) return blue[0] to green[0]

        val pickup = when {
            blue.size == 1 -> blue[0]
            approxKm != null -> legs.minBy { abs(it.km - approxKm) }
                .takeIf { abs(it.km - approxKm) <= maxOf(0.15, approxKm * 0.2) }
            else -> null
        }
        val rest = legs.filter { it != pickup }
        val trip = green.firstOrNull { it != pickup }
            ?: rest.maxByOrNull { it.km }
            ?: return null
        if (pickup != null) return pickup to trip
        // Sem cor e sem "~ distância": o menor trecho é a busca.
        if (legs.size >= 2) {
            val sorted = legs.sortedBy { it.km }
            return sorted.first() to sorted.last()
        }
        return null
    }
}

/**
 * Uber (beta) - formato do card de oferta:
 *   "R$ 20,21"  "6 min (1.4 km)"  "17 min (10.3 km)"
 * O primeiro trecho é a busca, os outros são a viagem.
 */
object UberParser {
    private val leg = Regex("""(\d{1,3})\s*min\s*\(\s*([\d.,]+)\s*(km|m)\s*\)""", IC)
    private val price = Regex("""R\$\s*([\d.,]+)(?!\s*/)""")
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
