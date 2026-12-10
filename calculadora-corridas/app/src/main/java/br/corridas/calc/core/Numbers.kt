package br.corridas.calc.core

import java.util.Locale
import kotlin.math.roundToInt

private val thousandsMeters = Regex("""^\d{1,3}\.\d{3}$""")

/** Converte "5,5", "1.4", "1.050,00" e "20,21" em número. */
fun parseBrNumber(raw: String): Double? {
    var s = raw.trim().replace(" ", "").trimEnd('.', ',')
    if (s.isEmpty()) return null
    val hasComma = ',' in s
    val hasDot = '.' in s
    s = when {
        hasComma && hasDot ->
            if (s.lastIndexOf(',') > s.lastIndexOf('.')) s.replace(".", "").replace(',', '.')
            else s.replace(",", "")
        hasComma -> s.replace(',', '.')
        else -> s
    }
    return s.toDoubleOrNull()
}

/** Distância em km a partir de um valor e da unidade ("km" ou "m"). */
fun distanceKm(value: String, unit: String): Double? {
    val isMeters = unit.lowercase() == "m"
    val clean = if (isMeters && thousandsMeters.matches(value.trim())) value.replace(".", "") else value
    val v = parseBrNumber(clean) ?: return null
    return if (isMeters) v / 1000.0 else v
}

object Fmt {
    private val br = Locale("pt", "BR")
    fun money(v: Double): String = String.format(br, "%.2f", v)
    fun money0(v: Double): String = String.format(br, "%.0f", v)
    fun km(v: Double): String = String.format(br, "%.1f", v) + "km"
    fun duration(minutes: Double): String {
        val total = minutes.roundToInt()
        return "${total / 60}h" + String.format(br, "%02d", total % 60) + "m"
    }
    fun rating(v: Double): String = String.format(br, "%.2f", v)
}
