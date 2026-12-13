package br.corridas.calc

import android.accessibilityservice.AccessibilityService
import android.content.ContentValues
import android.content.Intent
import android.widget.Toast
import android.os.Environment
import android.provider.MediaStore
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import br.corridas.calc.core.BubbleColor
import br.corridas.calc.core.Calculator
import br.corridas.calc.core.Fmt
import br.corridas.calc.core.GenericParser
import br.corridas.calc.core.Parser77
import br.corridas.calc.core.InDriveParser
import br.corridas.calc.core.Offer
import br.corridas.calc.core.Parsers
import br.corridas.calc.core.RideApp
import br.corridas.calc.core.ScreenFilter
import br.corridas.calc.core.TextLine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Serviço de acessibilidade: quando o InDrive/Uber está aberto, tira um print da tela,
 * lê o texto no próprio celular (ML Kit) e mostra o card com R$/km e R$/hora.
 * Ele só LÊ a tela: nunca toca em botões nem aceita/recusa corridas.
 */
class RideReaderService : AccessibilityService() {

    companion object {
        @Volatile var instance: RideReaderService? = null
            private set
        @Volatile var lastStatus: String = "Ainda não leu nenhuma oferta."
            private set

        private const val MIN_INTERVAL_MS = 1100L
        private const val TICK_MS = 1500L
        private const val SAME_OFFER_MS = 60_000L
        /** Se um print/leitura não terminar nesse tempo, destrava e tenta de novo. */
        private const val STUCK_MS = 8_000L
    }

    private lateinit var prefs: Prefs
    private lateinit var overlay: OverlayCard
    private lateinit var bubble: Bubble
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val busy = AtomicBoolean(false)
    @Volatile private var lastShotAt = 0L
    @Volatile private var lastSignature = ""
    @Volatile private var busySince = 0L
    /** Valor da oferta que está no card agora (para saber quando chegou outra). */
    @Volatile private var shownKey: String? = null
    @Volatile private var shownEstimated = false
    /** Oferta com algum tempo estimado que já ganhou uma segunda leitura. */
    @Volatile private var heldKey: String? = null
    @Volatile private var lastSignatureAt = 0L
    @Volatile private var lastRecordAt = 0L
    @Volatile private var lastRecordKey = ""
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val tick = object : Runnable {
        override fun run() {
            try { maybeRead() } catch (_: Throwable) {}
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        prefs = Prefs(this)
        overlay = OverlayCard(this)
        bubble = Bubble(this, prefs, onToggle = { toggleReading() }, onLongPress = { openApp() })
        bubble.sync()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK_MS)
        lastStatus = if (prefs.enabled) "Leitura ligada." else "Leitura desligada. Toque no balão para ligar."
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (::prefs.isInitialized && RideApp.fromPackage(pkg, prefs.customPackage) != null) {
            try { maybeRead() } catch (_: Throwable) {}
        }
    }

    override fun onInterrupt() {}

    /** Liga/desliga a leitura (toque no balão ou chave no app). */
    fun toggleReading() {
        setReading(!prefs.enabled)
        Toast.makeText(this, if (prefs.enabled) "Calcula Corrida: leitura LIGADA" else "Calcula Corrida: leitura DESLIGADA", Toast.LENGTH_SHORT).show()
        if (prefs.vibrate) vibrate()
    }

    fun setReading(on: Boolean) {
        prefs.enabled = on
        if (!on) overlay.hide()
        lastSignature = ""
        lastStatus = if (on) "Leitura ligada." else "Leitura desligada. Toque no balão para ligar."
        bubble.sync()
    }

    /** Chamado pelo app quando muda as configurações do balão. */
    fun syncBubble() {
        if (::bubble.isInitialized) bubble.sync()
    }

    private fun openApp() {
        runCatching {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        if (::bubble.isInitialized) bubble.remove()
        if (::overlay.isInitialized) overlay.hide()
        tts?.shutdown()
        worker.shutdown()
        super.onDestroy()
    }

    /** Mostra um card de exemplo (botão "Testar card"). */
    fun showTest() {
        val offer = Offer(RideApp.INDRIVE, 20.21, 1.4, 6.0, 10.3, 17.0, 4.92)
        show(offer, test = true)
    }

    private fun maybeRead() {
        if (!::prefs.isInitialized || !prefs.enabled) return
        val now = SystemClock.uptimeMillis()
        // Destrava se um print ou a leitura sumiu no meio do caminho (ex.: troca de app na hora do print).
        if (busy.get() && now - busySince > STUCK_MS) busy.set(false)
        if (busy.get() || now - lastShotAt < MIN_INTERVAL_MS) return

        val pkg = rideAppOnScreen()
        if (pkg == null) {
            // Saiu do app de corrida: ao voltar, a mesma oferta mostra o card de novo.
            lastSignature = ""
            return
        }
        val app = RideApp.fromPackage(pkg, prefs.customPackage) ?: return
        if (!prefs.appEnabled(app)) return

        // Sempre tira o print com o app de corrida na tela: o texto "escondido" (acessibilidade)
        // nem sempre mostra a oferta, então quem decide se é oferta é o print.
        val nodeTexts = collectTexts(pkg)

        if (!busy.compareAndSet(false, true)) return
        busySince = now
        lastShotAt = now
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        process(app, screenshot, nodeTexts)
                    } catch (_: Throwable) {
                        busy.set(false)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    lastStatus = "O Android não deixou tirar o print da tela (código $errorCode)."
                    busy.set(false)
                }
            })
        } catch (e: Throwable) {
            busy.set(false)
        }
    }

    /** Pacote do app de corrida que está aparecendo na tela (a janela ativa primeiro, depois as outras). */
    private fun rideAppOnScreen(): String? {
        val custom = prefs.customPackage
        rootInActiveWindow?.packageName?.toString()?.let { if (RideApp.fromPackage(it, custom) != null) return it }
        return try {
            windows.asSequence()
                .filter { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
                .mapNotNull { it.root?.packageName?.toString() }
                .firstOrNull { RideApp.fromPackage(it, custom) != null }
        } catch (_: Throwable) {
            null
        }
    }

    private fun strict77(app: RideApp): Boolean =
        app == RideApp.OUTRO && ScreenFilter.is77(prefs.customLabel, prefs.customPackage)

    private fun collectTexts(pkg: String): List<String> {
        val out = ArrayList<String>()
        val roots = try {
            windows.mapNotNull { it.root }
        } catch (e: Throwable) {
            listOfNotNull(rootInActiveWindow)
        }
        for (root in roots) {
            if (root.packageName?.toString() != pkg) continue
            walk(root, out, 0)
        }
        return out
    }

    private fun walk(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 40 || out.size > 800) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { out += it }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { out += it }
        for (i in 0 until node.childCount) walk(node.getChild(i), out, depth + 1)
    }

    private fun process(app: RideApp, shot: ScreenshotResult, nodeTexts: List<String>) {
        val bitmap: Bitmap? = try {
            val hw = Bitmap.wrapHardwareBuffer(shot.hardwareBuffer, shot.colorSpace)
            val copy = hw?.copy(Bitmap.Config.ARGB_8888, false)
            hw?.recycle()
            copy
        } catch (e: Throwable) {
            null
        } finally {
            runCatching { shot.hardwareBuffer.close() }
        }
        if (bitmap == null) {
            busy.set(false)
            return
        }
        val task0 = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
        } catch (_: Throwable) {
            bitmap.recycle()
            busy.set(false)
            return
        }
        task0.addOnCompleteListener(worker) { task ->
                try {
                    if (task.isSuccessful) handleText(app, task.result, bitmap, nodeTexts)
                } catch (_: Throwable) {
                } finally {
                    bitmap.recycle()
                    busy.set(false)
                }
            }
    }

    private fun handleText(app: RideApp, text: com.google.mlkit.vision.text.Text, bmp: Bitmap, nodeTexts: List<String>) {
        val card = overlay.bounds
        val ball = bubble.bounds
        val lines = ArrayList<TextLine>()
        for (block in text.textBlocks) for (line in block.lines) {
            val b = line.boundingBox ?: continue
            // Ignora só o texto do nosso card e do balão (o que está no meio deles).
            if (card != null && card.contains(b.centerX(), b.centerY())) continue
            if (ball != null && ball.contains(b.centerX(), b.centerY())) continue
            lines += TextLine(line.text, b.left, b.top, b.right, b.bottom, bubbleColor(bmp, b))
        }
        // Só calcula a oferta aberta (a que tocou / que você abriu): ignora tela de espera e lista de corridas.
        // Decide só pelo que aparece no print: a lista escondida atrás da oferta não conta.
        val kind = ScreenFilter.kind(app, lines.map { it.text }, strict77(app))
        if (kind != ScreenFilter.Kind.OFFER) lastSignature = ""

        // Chegou outra oferta com o card da anterior ainda na tela: o card pode estar tapando os
        // balões do mapa. Esconde o card e lê de novo em seguida, com a tela limpa.
        val screenKey = if (app == RideApp.INDRIVE) InDriveParser.acceptPrice(lines.map { it.text })?.let { p ->
            "$p|" + (lines.firstOrNull { it.text.contains("~") }?.text?.substringAfter("~")?.trim() ?: "")
        } else null
        if (kind == ScreenFilter.Kind.OFFER && card != null && screenKey != null) {
            if (screenKey != shownKey) {
                lastSignature = ""
                handler.post { overlay.hide() }
                lastShotAt = 0L
                handler.postDelayed({ runCatching { maybeRead() } }, 450)
                return
            }
        }
        nodeTexts.forEach { lines += TextLine(it) }
        val offer = if (kind == ScreenFilter.Kind.OFFER) Parsers.parse(app, lines) else null
        if (prefs.record) maybeRecord(app, bmp, lines, offer)
        val label = prefs.label(app)
        if (offer == null) {
            lastStatus = if (kind == ScreenFilter.Kind.OFFER)
                "Viu uma oferta do $label mas não entendeu os números. Ligue \"Salvar print das ofertas\" e mande o print + o .txt."
            else "Lendo o $label: tela sem oferta aberta (${if (kind == ScreenFilter.Kind.LIST) "lista de corridas" else "espera"})."
            return
        }
        val now = SystemClock.uptimeMillis()
        if (offer.estimated && screenKey != null) {
            // Já tem card bom desta oferta: não troca por uma leitura pior (card tapando o mapa).
            if (screenKey == shownKey && overlay.bounds != null) return
            // Primeira vez com algum balão do mapa ilegível (mapa ainda se mexendo):
            // lê de novo em meio segundo antes de mostrar.
            if (heldKey != screenKey) {
                heldKey = screenKey
                lastShotAt = 0L
                handler.postDelayed({ runCatching { maybeRead() } }, 500)
                return
            }
        }
        val better = shownEstimated && !offer.estimated && screenKey == shownKey
        if (!better && offer.signature == lastSignature && now - lastSignatureAt < SAME_OFFER_MS) return
        lastSignature = offer.signature
        lastSignatureAt = now
        shownKey = screenKey
        shownEstimated = offer.estimated
        handler.post { show(offer, test = false) }
    }

    private fun show(offer: Offer, test: Boolean) {
        val result = Calculator.evaluate(offer, prefs.goals())
        overlay.show(result, prefs)
        if (!test) {
            val label = prefs.label(offer.app)
            worker.execute { runCatching { History.add(this, result, label) } }
            lastStatus = "Última oferta: $label R$ ${Fmt.money(offer.price)} → " +
                "R$ ${Fmt.money(result.perKm)}/km, R$ ${Fmt.money(result.perHour)}/h"
        }
        if (prefs.vibrate) vibrate()
        if (prefs.voice) speak("${Fmt.money(result.perKm)} reais por quilômetro. ${Fmt.money0(result.perHour)} reais por hora.")
    }

    /** Salva o print e o texto lido de telas de oferta em Imagens/CalculaCorrida e Download/CalculaCorrida. */
    private fun maybeRecord(app: RideApp, bmp: Bitmap, lines: List<TextLine>, offer: Offer?) {
        val texts = lines.map { it.text }
        if (offer == null && !GenericParser.looksLikeOffer(texts) && !Parser77.isOfferScreen(texts)) return
        val key = offer?.signature ?: texts.joinToString("|").hashCode().toString()
        val now = SystemClock.uptimeMillis()
        if (key == lastRecordKey || now - lastRecordAt < 6000) return
        lastRecordKey = key
        lastRecordAt = now
        try {
            val name = "oferta_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val img = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$name.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CalculaCorrida")
            }
            contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, img)?.let { uri ->
                contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
            val report = buildString {
                appendLine("App: ${prefs.label(app)} (${prefs.customPackage ?: app.packages.firstOrNull()})")
                appendLine("Leitura: " + (offer?.let {
                    "R$ ${it.price} | busca ${it.pickupKm} km ${it.pickupMin} min | corrida ${it.tripKm} km ${it.tripMin} min | nota ${it.rating}"
                } ?: "NÃO ENTENDEU A OFERTA"))
                appendLine()
                appendLine("== Texto lido ==")
                for (l in lines) appendLine("${l.text}    [${l.left},${l.top},${l.right},${l.bottom}] ${l.bubble}")
            }
            val txt = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "$name.txt")
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CalculaCorrida")
            }
            contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, txt)?.let { uri ->
                contentResolver.openOutputStream(uri)?.use { it.write(report.toByteArray()) }
            }
        } catch (_: Throwable) {
        }
    }

    private fun vibrate() {
        runCatching {
            getSystemService(Vibrator::class.java)
                ?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun speak(msg: String) {
        val t = tts
        if (t == null) {
            tts = TextToSpeech(this) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = Locale("pt", "BR")
                    tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "oferta")
                }
            }
        } else if (ttsReady) {
            t.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "oferta")
        }
    }

    /** Descobre a cor do balão do mapa em volta do texto (azul = busca, verde = viagem). */
    private fun bubbleColor(bmp: Bitmap, box: Rect): BubbleColor {
        val pad = (box.height() * 0.35f).toInt().coerceAtLeast(4)
        val points = listOf(
            box.left - pad to box.centerY(),
            box.right + pad to box.centerY(),
            box.centerX() to box.top - pad / 2,
            box.centerX() to box.bottom + pad / 2,
            box.left - pad / 2 to box.top,
            box.right + pad / 2 to box.bottom,
        )
        var blue = 0
        var green = 0
        for ((x, y) in points) {
            if (x !in 0 until bmp.width || y !in 0 until bmp.height) continue
            val c = bmp.getPixel(x, y)
            val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
            if (b > 170 && b > r + 60 && b > g + 30) blue++
            else if (g > 170 && r > 120 && b < 120 && g > b + 80) green++
        }
        return when {
            blue >= 2 && blue > green -> BubbleColor.BLUE
            green >= 2 && green > blue -> BubbleColor.GREEN
            else -> BubbleColor.UNKNOWN
        }
    }
}
