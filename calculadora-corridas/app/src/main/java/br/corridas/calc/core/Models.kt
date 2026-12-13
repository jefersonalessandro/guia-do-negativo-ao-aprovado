package br.corridas.calc.core

import java.util.Locale

/** Uma linha de texto lida da tela (pelo OCR ou pela acessibilidade). */
data class TextLine(
    val text: String,
    val left: Int = -1,
    val top: Int = -1,
    val right: Int = -1,
    val bottom: Int = -1,
    /** Cor do balão em volta do texto (só para o OCR do mapa). */
    val bubble: BubbleColor = BubbleColor.UNKNOWN,
) {
    val hasBox: Boolean get() = top >= 0 && bottom > top
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
}

enum class BubbleColor { BLUE, GREEN, UNKNOWN }

enum class RideApp(val label: String, val packages: List<String>) {
    INDRIVE("InDrive", listOf("sinet.startup.inDriver")),
    UBER("Uber", listOf("com.ubercab.driver")),
    NOVENTA_NOVE("99", listOf("com.app99.driver")),
    /** App escolhido pelo usuário na lista (ex.: 77). Lido com o leitor genérico. */
    OUTRO("Outro app", emptyList()),
    ;

    companion object {
        fun fromPackage(pkg: String?, customPackage: String? = null): RideApp? = when {
            pkg == null -> null
            // InDrive/Uber/99 usam sempre o leitor próprio, mesmo se escolhidos como "app da cidade".
            entries.any { pkg in it.packages } -> entries.first { pkg in it.packages }
            customPackage != null && pkg == customPackage -> OUTRO
            else -> null
        }
    }
}

/** Oferta de corrida lida da tela. Distâncias em km, tempos em minutos. */
data class Offer(
    val app: RideApp,
    val price: Double,
    val pickupKm: Double,
    val pickupMin: Double,
    val tripKm: Double,
    val tripMin: Double,
    val rating: Double? = null,
    /** Algum tempo foi estimado (balão do mapa coberto). */
    val estimated: Boolean = false,
) {
    val signature: String
        get() = String.format(Locale.US, "%s|%.2f|%.2f|%.2f", app.name, price, pickupKm, tripKm)
}
