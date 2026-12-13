package br.corridas.calc.core

/**
 * Decide se a tela é UMA oferta aberta (a corrida que tocou / que você abriu)
 * ou outra coisa: tela de espera, lista de corridas para escolher, histórico, ganhos...
 * Só a oferta aberta gera card.
 */
object ScreenFilter {
    private val IC = setOf(RegexOption.IGNORE_CASE)
    private val accept = Regex("""\baceit""", IC)
    private val acceptFor = Regex("""Aceitar\s+por\s+R\s?[${'$'}S5]\s*([\d.,]+)""", IC)
    private val kmRate = Regex("""KM\s*/\s*R\$""", IC)
    private val hourRate = Regex("""Hora\s*R\$""", IC)
    private val price = Regex("""R\s?[${'$'}S5]\s*(\d[\d.,]*)""")

    enum class Kind { OFFER, LIST, OTHER }

    /** É o 77 MoveCar? (pelo nome que você deu ao app ou pelo pacote) */
    fun is77(label: String?, pkg: String?): Boolean {
        val s = "${label.orEmpty()} ${pkg.orEmpty()}".lowercase()
        return "77" in s || "movecar" in s || "movicar" in s
    }

    fun kind(app: RideApp, texts: List<String>, strict77: Boolean = false): Kind {
        val t = texts.map { it.trim() }.filter { it.isNotEmpty() }
        return when (app) {
            RideApp.INDRIVE -> indrive(t)
            else -> {
                val k77 = t.count { kmRate.containsMatchIn(it) }
                val h77 = t.count { hourRate.containsMatchIn(it) }
                when {
                    k77 >= 2 || h77 >= 2 -> Kind.LIST
                    // Uma oferta da 77 (com botão Aceitar ou já aceita automaticamente).
                    k77 == 1 || h77 == 1 -> Kind.OFFER
                    strict77 -> Kind.OTHER
                    else -> generic(t)
                }
            }
        }
    }

    private fun indrive(t: List<String>): Kind {
        val accepts = t.mapNotNull { acceptFor.find(it)?.groupValues?.get(1)?.let(::parseBrNumber) }.distinct()
        return when {
            accepts.size >= 2 -> Kind.LIST
            accepts.size == 1 -> Kind.OFFER
            t.any { it.contains("Pedido de viagem", true) || it.contains("Aceitar por", true) } -> Kind.OFFER
            else -> if (prices(t).size >= 2) Kind.LIST else Kind.OTHER
        }
    }

    private fun generic(t: List<String>): Kind {
        val p = prices(t)
        val acceptCount = t.count { accept.containsMatchIn(it) }
        return when {
            acceptCount >= 2 -> Kind.LIST
            p.size >= 3 -> Kind.LIST
            acceptCount == 1 && p.isNotEmpty() -> Kind.OFFER
            else -> Kind.OTHER
        }
    }

    /** Valores "R$ X" diferentes na tela (sem contar taxas por km/hora). */
    private fun prices(t: List<String>): Set<Double> = t
        .filterNot { kmRate.containsMatchIn(it) || hourRate.containsMatchIn(it) || it.contains("/") }
        .flatMap { line -> price.findAll(line).mapNotNull { parseBrNumber(it.groupValues[1]) }.toList() }
        .filter { it > 0 }
        .toSet()
}
