package br.corridas.calc.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Linhas montadas a partir de prints reais de ofertas do InDrive (tela 857 px de largura). */
class ParsersTest {
    private fun l(t: String, x: Int, y: Int, w: Int = 100, h: Int = 36, c: BubbleColor = BubbleColor.UNKNOWN) =
        TextLine(t, x, y, x + w, y + h, c)

    private fun indriveIngrid(colors: Boolean) = listOf(
        l("Pedido de viagem", 180, 190, 500, 60),
        l("2 min", 607, 278, 88, c = if (colors) BubbleColor.BLUE else BubbleColor.UNKNOWN),
        l("621 m", 604, 333, 93, c = if (colors) BubbleColor.BLUE else BubbleColor.UNKNOWN),
        l("11 min", 155, 408, 97, c = if (colors) BubbleColor.GREEN else BubbleColor.UNKNOWN),
        l("5,5 km", 150, 463, 108, c = if (colors) BubbleColor.GREEN else BubbleColor.UNKNOWN),
        l("Itaúna", 470, 465, 90),
        l("Supermercados Rena", 307, 610, 320),
        l("R$ 3/km ~621 m", 140, 705, 300),
        l("R$ 21", 140, 775, 150, 55),
        l("Ingrid", 38, 795, 65, 26),
        l("4.97", 60, 840, 50, 26),
        l("(160)", 50, 872, 50, 26),
        l("3 min.", 35, 902, 75, 26),
        l("Auto Cecilia (Avenida São João -", 200, 860, 590),
        l("Aceitar por R$ 21", 240, 1310, 380, 50),
        l("Ofereça sua tarifa", 250, 1450, 360),
        l("R$ 23,50", 90, 1585, 180),
        l("R$ 25,50", 395, 1585, 180),
    )

    @Test fun indrive_com_cores() {
        val o = InDriveParser.parse(indriveIngrid(colors = true))!!
        assertEquals(21.0, o.price, 0.001)
        assertEquals(0.621, o.pickupKm, 0.001)
        assertEquals(2.0, o.pickupMin, 0.001)
        assertEquals(5.5, o.tripKm, 0.001)
        assertEquals(11.0, o.tripMin, 0.001)
        assertEquals(4.97, o.rating!!, 0.001)
    }

    @Test fun indrive_sem_cores_usa_distancia_da_busca() {
        val o = InDriveParser.parse(indriveIngrid(colors = false))!!
        assertEquals(0.621, o.pickupKm, 0.001)
        assertEquals(5.5, o.tripKm, 0.001)
    }

    /** Oferta em que a busca (1,5 km) é MAIOR que a viagem (827 m). */
    @Test fun indrive_busca_maior_que_viagem() {
        val lines = listOf(
            l("4 min", 283, 278, 90), l("1,5 km", 277, 333, 102),
            l("2 min", 513, 281, 90), l("827 m", 508, 336, 100),
            l("R$ 5,2/km ~1,5 km", 140, 755, 340),
            l("R$ 12", 140, 825, 150, 55),
            l("4.93", 60, 890, 50, 26),
            l("Aceitar por R$ 12", 240, 1310, 380, 50),
        )
        val o = InDriveParser.parse(lines)!!
        assertEquals(12.0, o.price, 0.001)
        assertEquals(1.5, o.pickupKm, 0.001)
        assertEquals(4.0, o.pickupMin, 0.001)
        assertEquals(0.827, o.tripKm, 0.001)
        assertEquals(2.0, o.tripMin, 0.001)
    }

    @Test fun indrive_valor_com_centavos_e_parada() {
        val lines = listOf(
            l("8 min", 230, 340, 90, c = BubbleColor.GREEN), l("4,0 km", 215, 395, 105, c = BubbleColor.GREEN),
            l("3 min", 517, 297, 90, c = BubbleColor.BLUE), l("1,4 km", 495, 352, 100, c = BubbleColor.BLUE),
            l("R$ 2,5/km ~1,4 km", 140, 630, 340),
            l("R$ 13,50", 140, 700, 240, 55),
            l("4.8", 60, 765, 40, 26),
            l("Aceitar por R$ 13,50", 200, 1370, 450, 50),
        )
        val o = InDriveParser.parse(lines)!!
        assertEquals(13.5, o.price, 0.001)
        assertEquals(1.4, o.pickupKm, 0.001)
        assertEquals(4.0, o.tripKm, 0.001)
        assertEquals(8.0, o.tripMin, 0.001)
        assertEquals(4.8, o.rating!!, 0.001)
    }

    /** Print real (Erika): o "min" do balão verde fica escondido atrás de "Pedido de viagem". */
    private fun indriveErika(c: Boolean) = listOf(
        l("Pedido de viagem", 185, 205, 520, 60),
        l("1,9 km", 280, 270, 110, c = if (c) BubbleColor.GREEN else BubbleColor.UNKNOWN),
        l("4 min", 360, 548, 90, c = if (c) BubbleColor.BLUE else BubbleColor.UNKNOWN),
        l("1,6 km", 352, 605, 105, c = if (c) BubbleColor.BLUE else BubbleColor.UNKNOWN),
        l("R$ 2,3/km ~1,6 km", 147, 850, 360),
        l("R$ 11", 147, 925, 140, 55),
        l("Erika", 42, 945, 60, 26),
        l("4.93", 62, 993, 50, 26),
        l("Aceitar por R$ 11", 255, 1375, 390, 50),
        l("Ofereça sua tarifa", 260, 1525, 380),
        l("R$ 12,50", 92, 1665, 180),
        l("R$ 13,50", 402, 1665, 180),
    )

    @Test fun indrive_tempo_da_viagem_escondido() {
        for (c in listOf(true, false)) {
            val o = InDriveParser.parse(indriveErika(c))!!
            assertEquals(11.0, o.price, 0.001)
            assertEquals(1.6, o.pickupKm, 0.001)
            assertEquals(4.0, o.pickupMin, 0.001)
            assertEquals(1.9, o.tripKm, 0.001)
            assertEquals(4.8, o.tripMin, 0.11)
            val r = Calculator.evaluate(o, Goals(includePickup = true))
            assertEquals("3,14", Fmt.money(r.perKm))
            val s = Calculator.evaluate(o, Goals(includePickup = false))
            assertEquals("5,79", Fmt.money(s.perKm))
        }
    }

    @Test fun indrive_mesmo_balao_lido_duas_vezes() {
        val lines = indriveErika(true) + l("4 min 1,6 km", 352, 548, 105)
        val o = InDriveParser.parse(lines)!!
        assertEquals(1.9, o.tripKm, 0.001)
    }

    /** Print real (Arthur), 1.0.9: balão verde só com "3,4 km". */
    @Test fun indrive_arthur() {
        val lines = listOf(
            l("Pedido de viagem", 188, 205, 525, 60),
            l("3,4 km", 230, 270, 115, c = BubbleColor.GREEN),
            l("MG-050", 95, 305, 75, 22), l("MG-050", 555, 310, 80, 22),
            l("Itaúna", 248, 520, 95),
            l("3 min", 410, 535, 95, c = BubbleColor.BLUE),
            l("1,2 km", 402, 595, 110, c = BubbleColor.BLUE),
            l("R$ 2,7/km ~1,2 km", 147, 840, 350),
            l("R$ 13", 147, 912, 155, 55),
            l("Arthur", 36, 935, 75, 26), l("4.99", 62, 982, 55, 26),
            l("PIX", 165, 1215, 55, 30),
            l("Aceitar por R$ 13", 250, 1380, 400, 50),
            l("Ofereça sua tarifa", 260, 1525, 380),
            l("R$ 14,50", 92, 1665, 185), l("R$ 16", 405, 1665, 110), l("R$ 17", 648, 1665, 110),
        )
        assertEquals(ScreenFilter.Kind.OFFER, ScreenFilter.kind(RideApp.INDRIVE, lines.map { it.text }))
        val o = InDriveParser.parse(lines + TextLine("Aceitar por R$ 13,00"))!!
        assertEquals(13.0, o.price, 0.001)
        assertEquals(1.2, o.pickupKm, 0.001)
        assertEquals(3.4, o.tripKm, 0.001)
        assertEquals(ScreenFilter.Kind.OFFER,
            ScreenFilter.kind(RideApp.INDRIVE, listOf("Aceitar por R$ 13", "Aceitar por R$ 13,00")))
    }

    /** Print real (Ingrid 4.46): os dois balões visíveis; OCR lendo "R$" como "RS". */
    @Test fun indrive_ingrid_ocr_rs() {
        val lines = listOf(
            l("Pedido de viagem", 188, 205, 525, 60),
            l("Luiz Ribeiro - Itaúna", 140, 250, 300),
            l("5 min", 635, 490, 95, c = BubbleColor.BLUE), l("2,4 km", 625, 550, 115, c = BubbleColor.BLUE),
            l("8 min", 165, 597, 95, c = BubbleColor.GREEN), l("3,4 km", 157, 655, 115, c = BubbleColor.GREEN),
            l("RS 2,1/km ~2,4 km", 147, 860, 350),
            l("RS 13", 147, 930, 155, 55),
            l("4.46", 62, 1000, 55, 26),
            l("Aceitar por RS 13", 250, 1380, 400, 50),
            l("RS 14,50", 92, 1665, 185), l("RS 16", 405, 1665, 110), l("RS 16,5", 648, 1665, 150),
            l("Pular", 390, 1840, 120),
        )
        assertEquals(ScreenFilter.Kind.OFFER, ScreenFilter.kind(RideApp.INDRIVE, lines.map { it.text }))
        val o = InDriveParser.parse(lines)!!
        assertEquals(13.0, o.price, 0.001)
        assertEquals(2.4, o.pickupKm, 0.001); assertEquals(5.0, o.pickupMin, 0.001)
        assertEquals(3.4, o.tripKm, 0.001); assertEquals(8.0, o.tripMin, 0.001)
        assertEquals(4.46, o.rating!!, 0.001)
    }

    @Test fun indrive_escolhido_como_app_da_cidade_continua_indrive() {
        assertEquals(RideApp.INDRIVE, RideApp.fromPackage("sinet.startup.inDriver", "sinet.startup.inDriver"))
        assertEquals(RideApp.OUTRO, RideApp.fromPackage("br.com.movecar", "br.com.movecar"))
    }

    /** Print real (Keila): confere com o card do celular (1,49/km e 56,67/h). */
    @Test fun indrive_keila_bate_com_o_card() {
        val lines = listOf(
            l("Pedido de viagem", 188, 205, 525, 60),
            l("10 min", 628, 275, 110, c = BubbleColor.GREEN), l("7,3 km", 628, 335, 110, c = BubbleColor.GREEN),
            l("8 min", 58, 485, 95, c = BubbleColor.BLUE), l("4,1 km", 52, 545, 105, c = BubbleColor.BLUE),
            l("R$ 1,5/km ~4,1 km", 147, 850, 345),
            l("R$ 17", 147, 925, 150, 55),
            l("4.94", 62, 990, 55, 26),
            l("Aceitar por R$ 17", 250, 1380, 400, 50),
            l("R$ 19", 92, 1665, 110), l("R$ 20,50", 335, 1665, 190), l("R$ 22,5", 660, 1665, 150),
        )
        val o = InDriveParser.parse(lines)!!
        val r = Calculator.evaluate(o, Goals(includePickup = true))
        assertEquals("1,49", Fmt.money(r.perKm))
        assertEquals("56,67", Fmt.money(r.perHour))
        assertEquals(17.0, InDriveParser.acceptPrice(lines.map { it.text })!!, 0.001)
    }

    /** Print real (Brunelle): 1ª leitura com o mapa se mexendo, "1,6 km" do balão azul lido como "1,6 m". */
    private fun brunelle(blue: List<TextLine>) = listOf(
        l("Pedido de viagem", 188, 205, 455, 60),
        l("4 min", 637, 437, 95, c = BubbleColor.GREEN), l("2,0 km", 627, 495, 112, c = BubbleColor.GREEN),
        l("R$ 2,8/km ~1,6 km", 147, 752, 360),
        l("R$ 11", 147, 825, 140, 55),
        l("4.99", 62, 893, 55, 26),
        l("Aceitar por R$ 11", 255, 1380, 390, 50),
        l("R$ 12,50", 92, 1665, 185), l("R$ 13,50", 402, 1665, 185),
    ) + blue

    @Test fun indrive_brunelle_busca_pelo_til() {
        // Balão azul mal lido: a busca vem do "~1,6 km" e a leitura fica marcada como estimada.
        val ruim = InDriveParser.parse(brunelle(listOf(l("1,6 m", 52, 310, 105, c = BubbleColor.BLUE))))!!
        assertEquals(1.6, ruim.pickupKm, 0.001)
        assertEquals(2.0, ruim.tripKm, 0.001)
        assertEquals(true, ruim.estimated)

        // Balão azul bem lido: tudo certo, sem estimativa.
        val bom = InDriveParser.parse(brunelle(listOf(
            l("4 min", 58, 255, 95, c = BubbleColor.BLUE), l("1,6 km", 52, 310, 105, c = BubbleColor.BLUE),
        )))!!
        assertEquals(false, bom.estimated)
        val r = Calculator.evaluate(bom, Goals(includePickup = true))
        assertEquals("3,06", Fmt.money(r.perKm))
        assertEquals("82,50", Fmt.money(r.perHour))
    }

    /** "~2 km" no painel, mas a rota da busca (balão azul) é 5 km: vale o balão. */
    @Test fun indrive_rota_da_busca_maior_que_o_til() {
        val lines = listOf(
            l("Pedido de viagem", 188, 205, 525, 60),
            l("10 min", 575, 190, 110, c = BubbleColor.BLUE), l("5,0 km", 575, 250, 115, c = BubbleColor.BLUE),
            l("13 min", 100, 437, 110, c = BubbleColor.GREEN), l("5,5 km", 100, 495, 115, c = BubbleColor.GREEN),
            l("R$ 1,6/km ~2,0 km", 147, 752, 360),
            l("R$ 16,50", 147, 825, 250, 55),
            l("Aceitar por R$ 16,50", 210, 1380, 480, 50),
        )
        val o = InDriveParser.parse(lines)!!
        assertEquals(5.0, o.pickupKm, 0.001)
        assertEquals(10.0, o.pickupMin, 0.001)
        assertEquals(5.5, o.tripKm, 0.001)
        assertEquals(false, o.estimated)
    }

    @Test fun indrive_fora_da_tela_de_oferta() {
        assertNull(InDriveParser.parse(listOf(l("Online", 400, 120), l("350 m", 200, 120))))
    }

    @Test fun uber_exemplo() {
        val lines = listOf(
            TextLine("R$ 20,21"), TextLine("4.92 (3)"),
            TextLine("6 min (1.4 km)"), TextLine("Rua Eliezer Silva, São Bernardo, São Luís"),
            TextLine("1 parada"), TextLine("17 min (10.3 km)"), TextLine("Tv. do Fio, Vila Sarney, São Luís"),
        )
        val o = UberParser.parse(lines)!!
        assertEquals(20.21, o.price, 0.001)
        assertEquals(1.4, o.pickupKm, 0.001)
        assertEquals(10.3, o.tripKm, 0.001)
        assertEquals(4.92, o.rating!!, 0.001)

        // Mesmo resultado do card de exemplo: R$ 1,73/km e R$ 52,72/hora.
        val r = Calculator.evaluate(o, Goals(perKm = 2.0, perHour = 60.0, minRating = 4.9))
        assertEquals("1,73", Fmt.money(r.perKm))
        assertEquals("52,72", Fmt.money(r.perHour))
        assertEquals("0h23m", Fmt.duration(r.minutes))
        assertEquals("11,7km", Fmt.km(r.km))
        assertEquals(Light.YELLOW, r.lights[Metric.PER_KM])
        assertEquals(Light.YELLOW, r.overall)
    }

    @Test fun semaforo_ideal_e_minimo() {
        val o = Offer(RideApp.OUTRO, 10.0, 0.0, 0.0, 5.0, 10.0)   // R$ 2,00/km e R$ 60/h
        val g = Goals(perKm = 2.5, perKmMin = 1.8, perHour = 50.0, perHourMin = 40.0, minRating = 0.0)
        val r = Calculator.evaluate(o, g)
        assertEquals(Light.YELLOW, r.lights[Metric.PER_KM])   // entre mínimo e ideal
        assertEquals(Light.GREEN, r.lights[Metric.PER_HOUR])  // acima do ideal
        assertEquals(Light.YELLOW, r.overall)
        val ruim = Calculator.evaluate(o, g.copy(perKmMin = 2.2))
        assertEquals(Light.RED, ruim.lights[Metric.PER_KM])   // abaixo do mínimo
        assertEquals(Light.RED, ruim.overall)
        val bom = Calculator.evaluate(o, g.copy(perKm = 2.0))
        assertEquals(Light.GREEN, bom.overall)               // igual ao ideal = verde
    }

    /** Barrinhas verdes = borda verde. Nota baixa vira aviso escrito, não pinta a borda. */
    @Test fun nota_baixa_nao_pinta_a_borda() {
        val o = Offer(RideApp.INDRIVE, 17.0, 2.5, 5.0, 4.8, 11.0, 4.83)   // 2,33/km e 63,75/h
        val r = Calculator.evaluate(o, Goals(perKm = 2.0, perHour = 60.0, minRating = 4.9, minFare = 20.0))
        assertEquals(Light.GREEN, r.lights[Metric.PER_KM])
        assertEquals(Light.GREEN, r.lights[Metric.PER_HOUR])
        assertEquals(Light.GREEN, r.overall)
        assertEquals(2, r.warnings.size)
        assertEquals("7,3km", Fmt.km(r.km))   // 2,5 de busca + 4,8 de corrida
    }

    @Test fun lucro() {
        val o = Offer(RideApp.INDRIVE, 21.0, 0.621, 2.0, 5.5, 11.0, 4.97)
        val r = Calculator.evaluate(o, Goals(costPerKm = 0.80))
        assertNotNull(r.profit)
        assertEquals(21.0 - 6.121 * 0.80, r.profit!!, 0.001)
        assertEquals(Light.GREEN, r.overall)
    }

    @Test fun numeros() {
        assertEquals(5.5, parseBrNumber("5,5")!!, 0.0)
        assertEquals(1.4, parseBrNumber("1.4")!!, 0.0)
        assertEquals(1050.0, parseBrNumber("1.050,00")!!, 0.0)
        assertEquals(0.827, distanceKm("827", "m")!!, 0.0001)
        assertEquals(1.2, distanceKm("1.200", "m")!!, 0.0001)
    }
}
