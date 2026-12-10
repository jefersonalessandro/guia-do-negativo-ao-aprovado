package br.corridas.calc.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Textos de um print real de oferta da 77 MoveCar. */
class Parser77Test {
    private val tela = listOf(
        "R$*,**", "IMPORTANTE!", "Devido a medidas de segurança,", "esta viagem está sendo",
        "monitorada em tempo real!", "REC", "77", "MOVECAR",
        "Simara Fernandes Martins", "5.0 -",
        "Tipo de serviço", "77 FÁCIL", "Pagamento", "Dinheiro",
        "KM/R$ = 3.65", "Hora R$ = 77.65", "R$ 12,98",
        "Av. Anita Pellegrini Barros, 130 - Cláudio, MG,", "35530-000, Brasil",
        "Rua Rio Paracatu Bairro Serra Verde, Cláudio -", "MG, 35530-000, Brasil",
        "2.75 km, 7.03 min", "Aceitar",
    ).map { TextLine(it) }

    @Test fun le_oferta_77() {
        val o = Parser77.parse(tela, RideApp.OUTRO)!!
        assertEquals(12.98, o.price, 0.001)
        assertEquals(2.75, o.tripKm, 0.001)
        assertEquals(7.03, o.tripMin, 0.001)
        assertEquals(5.0, o.rating!!, 0.001)
        assertEquals(0.806, o.pickupKm, 0.01)
        assertEquals(3.0, o.pickupMin, 0.05)
    }

    @Test fun bate_com_a_conta_da_77() {
        val o = GenericParser.parse(tela)!!
        val r = Calculator.evaluate(o, Goals(includePickup = true))
        assertEquals("3,65", Fmt.money(r.perKm))
        assertEquals("77,65", Fmt.money(r.perHour))
        // Só a corrida, sem a busca: 12,98 / 2,75 km
        val semBusca = Calculator.evaluate(o, Goals(includePickup = false))
        assertEquals("4,72", Fmt.money(semBusca.perKm))
    }

    @Test fun tela_sem_oferta() {
        assertNull(Parser77.parse(listOf("R$*,**", "Você está online").map { TextLine(it) }, RideApp.OUTRO))
    }
}
