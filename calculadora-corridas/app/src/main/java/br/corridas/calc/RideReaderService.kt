package br.corridas.calc

import android.accessibilityservice.AccessibilityService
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
import br.corridas.calc.core.InDriveParser
import br.corridas.calc.core.Offer
import br.corridas.calc.core.Parsers
import br.corridas.calc.core.RideApp
import br.corridas.calc.core.TextLine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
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
    }

    private lateinit var prefs: Prefs
    private lateinit var overlay: OverlayCard
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val busy = AtomicBoolean(false)
    @Volatile private var lastShotAt = 0L
    @Volatile private var lastSignature = ""
    @Volatile private var lastSignatureAt = 0L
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
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK_MS)
        lastStatus = "Leitor ligado. Abra o InDrive ou a Uber."
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (RideApp.fromPackage(pkg) != null) {
            try { maybeRead() } catch (_: Throwable) {}
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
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
        if (busy.get() || now - lastShotAt < MIN_INTERVAL_MS) return

        val active = rootInActiveWindow ?: return
        val app = RideApp.fromPackage(active.packageName?.toString()) ?: return
        if (!prefs.appEnabled(app)) return

        val nodeTexts = collectTexts(app)
        // No InDrive dá pra saber pela acessibilidade se é a tela de oferta: economiza bateria.
        if (app == RideApp.INDRIVE && nodeTexts.size > 5 && !InDriveParser.isOfferScreen(nodeTexts)) return

        if (!busy.compareAndSet(false, true)) return
        lastShotAt = now
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    process(app, screenshot, nodeTexts)
                }

                override fun onFailure(errorCode: Int) {
                    busy.set(false)
                }
            })
        } catch (e: Throwable) {
            busy.set(false)
        }
    }

    private fun collectTexts(app: RideApp): List<String> {
        val out = ArrayList<String>()
        val roots = try {
            windows.mapNotNull { it.root }
        } catch (e: Throwable) {
            listOfNotNull(rootInActiveWindow)
        }
        for (root in roots) {
            if (root.packageName?.toString() !in app.packages) continue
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
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnCompleteListener(worker) { task ->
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
        val lines = ArrayList<TextLine>()
        for (block in text.textBlocks) for (line in block.lines) {
            val b = line.boundingBox ?: continue
            if (card != null && Rect.intersects(card, b)) continue
            lines += TextLine(line.text, b.left, b.top, b.right, b.bottom, bubbleColor(bmp, b))
        }
        nodeTexts.forEach { lines += TextLine(it) }

        val offer = Parsers.parse(app, lines) ?: return
        val now = SystemClock.uptimeMillis()
        if (offer.signature == lastSignature && now - lastSignatureAt < SAME_OFFER_MS) return
        lastSignature = offer.signature
        lastSignatureAt = now
        handler.post { show(offer, test = false) }
    }

    private fun show(offer: Offer, test: Boolean) {
        val result = Calculator.evaluate(offer, prefs.goals())
        overlay.show(result, prefs)
        if (!test) {
            worker.execute { runCatching { History.add(this, result) } }
            lastStatus = "Última oferta: ${offer.app.label} R$ ${Fmt.money(offer.price)} → " +
                "R$ ${Fmt.money(result.perKm)}/km, R$ ${Fmt.money(result.perHour)}/h"
        }
        if (prefs.vibrate) vibrate()
        if (prefs.voice) speak("${Fmt.money(result.perKm)} reais por quilômetro. ${Fmt.money0(result.perHour)} reais por hora.")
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
