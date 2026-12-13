package br.corridas.calc.core

import org.junit.Assert.assertEquals
import org.junit.Test
import br.corridas.calc.core.ScreenFilter.Kind

class ScreenFilterTest {
    private val oferta77 = listOf(
        "R$*,**", "77", "MOVECAR", "Simara", "5.0 -", "Tipo de serviço", "77 FÁCIL",
        "KM/R$ = 3.65", "Hora R$ = 77.65", "R$ 12,98", "Rua A", "Rua B", "2.75 km, 7.03 min", "Aceitar",
    )

    @Test fun oferta_77_aberta() = assertEquals(Kind.OFFER, ScreenFilter.kind(RideApp.OUTRO, oferta77, strict77 = true))

    @Test fun lista_de_corridas_77() {
        val lista = listOf(
            "KM/R$ = 3.65", "Hora R$ = 77.65", "R$ 12,98", "2.75 km, 7.03 min", "Aceitar",
            "KM/R$ = 2.10", "Hora R$ = 50.00", "R$ 9,00", "4.10 km, 9.00 min", "Aceitar",
        )
        assertEquals(Kind.LIST, ScreenFilter.kind(RideApp.OUTRO, lista, strict77 = true))
    }

    @Test fun tela_de_espera_77_nao_le() {
        val espera = listOf("R$ 90,00", "Ganhos de hoje", "Você está online", "12 km rodados", "35 min")
        assertEquals(Kind.OTHER, ScreenFilter.kind(RideApp.OUTRO, espera, strict77 = true))
        assertEquals(Kind.OTHER, ScreenFilter.kind(RideApp.OUTRO, espera, strict77 = false))
    }

    @Test fun indrive_oferta_aberta() {
        val t = listOf("Pedido de viagem", "R$ 21", "R$ 23", "R$ 25", "~621 m", "Aceitar por R$ 21")
        assertEquals(Kind.OFFER, ScreenFilter.kind(RideApp.INDRIVE, t))
    }

    @Test fun indrive_lista_de_pedidos() {
        val t = listOf("R$ 18", "~1,2 km", "4,95", "R$ 25", "~3 km", "R$ 12", "~800 m")
        assertEquals(Kind.LIST, ScreenFilter.kind(RideApp.INDRIVE, t))
        val comBotoes = listOf("Aceitar por R$ 18", "Aceitar por R$ 25")
        assertEquals(Kind.LIST, ScreenFilter.kind(RideApp.INDRIVE, comBotoes))
    }

    /** Print real da lista "Pedidos de viagem" do InDrive: nada de card aqui. */
    @Test fun indrive_lista_real_pedidos_de_viagem() {
        val t = listOf(
            "Offline", "R$ 2,3/km ~1,3 km", "R$ 10", "Thaynara", "4.98", "(227)", "2 min.",
            "Avenida Brasília 257 (Universitário)", "PIX",
            "R$ 2,2/km ~2,8 km", "R$ 14", "Michelly", "4.81", "4 min.", "PIX",
            "R$ 1,1/km ~6,0 km", "R$ 50", "Luana", "4.95", "7 min.", "PIX",
            "R$ 1,4/km ~6,0 km", "R$ 12", "Pedidos de viagem", "Desempenho",
        )
        assertEquals(Kind.LIST, ScreenFilter.kind(RideApp.INDRIVE, t))
        assertEquals(null, InDriveParser.parse(t.map { TextLine(it) }))
    }

    /** Tela "Pedido de viagem" por cima da lista: o botão vem separado do valor. */
    @Test fun indrive_oferta_por_cima_da_lista() {
        val t = listOf("R$ 10", "R$ 14", "R$ 50", "Pedido de viagem", "4 min", "1,6 km", "R$ 11",
            "Aceitar por", "R$ 11", "Ofereça sua tarifa", "R$ 12,50", "R$ 13,50")
        assertEquals(Kind.OFFER, ScreenFilter.kind(RideApp.INDRIVE, t))
    }

    /** 77 com aceite automático: sem botão "Aceitar". */
    @Test fun oferta_77_aceite_automatico() {
        val t = listOf("KM/R$ = 3.65", "Hora R$ = 77.65", "R$ 12,98", "2.75 km, 7.03 min")
        assertEquals(Kind.OFFER, ScreenFilter.kind(RideApp.OUTRO, t, strict77 = true))
    }

    @Test fun generico_oferta_e_lista() {
        assertEquals(Kind.OFFER, ScreenFilter.kind(RideApp.UBER, listOf("R$ 20,21", "6 min (1.4 km)", "17 min (10.3 km)", "Aceitar")))
        assertEquals(Kind.LIST, ScreenFilter.kind(RideApp.NOVENTA_NOVE, listOf("R$ 10", "3 km", "R$ 12", "4 km", "R$ 15", "6 km")))
    }

    @Test fun reconhece_77() {
        assertEquals(true, ScreenFilter.is77("77movecar", null))
        assertEquals(false, ScreenFilter.is77("Outro app", "com.exemplo.driver"))
    }
}
