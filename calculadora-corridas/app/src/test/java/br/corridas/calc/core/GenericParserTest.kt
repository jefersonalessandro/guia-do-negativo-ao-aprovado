package br.corridas.calc.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericParserTest {
    private fun t(vararg s: String) = s.map { TextLine(it) }

    @Test fun formato_uber_com_parenteses() {
        val o = GenericParser.parse(t("R$ 20,21", "4.92 (3)", "6 min (1.4 km)", "Rua X", "17 min (10.3 km)", "Rua Y"))!!
        assertEquals(20.21, o.price, 0.001)
        assertEquals(1.4, o.pickupKm, 0.001)
        assertEquals(6.0, o.pickupMin, 0.001)
        assertEquals(10.3, o.tripKm, 0.001)
        assertEquals(17.0, o.tripMin, 0.001)
        assertEquals(4.92, o.rating!!, 0.001)
    }

    @Test fun formato_com_ponto_separador() {
        val o = GenericParser.parse(t("Nova corrida", "R$ 15,90", "Embarque: 3 min · 1,2 km", "Destino: 12 min · 6,8 km"))!!
        assertEquals(15.9, o.price, 0.001)
        assertEquals(1.2, o.pickupKm, 0.001)
        assertEquals(6.8, o.tripKm, 0.001)
        assertEquals(15.0, o.pickupMin + o.tripMin, 0.001)
    }

    @Test fun formato_km_antes_do_tempo() {
        val o = GenericParser.parse(t("R$ 12,00", "5,4 km - 14 min"))!!
        assertEquals(5.4, o.tripKm, 0.001)
        assertEquals(14.0, o.tripMin, 0.001)
    }

    @Test fun so_distancia_sem_tempo() {
        val o = GenericParser.parse(t("Valor R$ 18,00", "Distância 7,5 km"))!!
        assertEquals(7.5, o.tripKm, 0.001)
        val r = Calculator.evaluate(o, Goals())
        assertEquals(2.4, r.perKm, 0.001)
        assertNull(r.value(Metric.PER_HOUR))
        assertEquals(Light.NONE, r.lights[Metric.PER_HOUR])
        assertEquals(Light.GREEN, r.overall)
    }

    @Test fun valor_maior_da_tela_ganha() {
        val lines = listOf(
            TextLine("R$ 2,10/km", 10, 100, 200, 130),
            TextLine("Taxa R$ 1,00", 10, 150, 200, 180),
            TextLine("R$ 22,50", 10, 200, 300, 260),
            TextLine("9 min (4,2 km)", 10, 300, 300, 330),
            TextLine("20 min (9,0 km)", 10, 350, 300, 380),
        )
        assertEquals(22.5, GenericParser.parse(lines)!!.price, 0.001)
    }

    @Test fun detecta_tela_de_oferta() {
        assertTrue(GenericParser.looksLikeOffer(listOf("R$ 10,00", "3 km")))
        assertTrue(!GenericParser.looksLikeOffer(listOf("Você está online", "Aguardando corridas")))
        assertNull(GenericParser.parse(t("Você está online", "Aguardando corridas")))
    }
}
