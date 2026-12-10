package br.corridas.calc

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/**
 * Balão flutuante: toque = liga/desliga a leitura, arrastar = muda de lugar,
 * segurar = abre o Calcula Corrida.
 */
class Bubble(
    private val ctx: Context,
    private val prefs: Prefs,
    private val onToggle: () -> Unit,
    private val onLongPress: () -> Unit,
) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    /** Área do balão na tela, para o leitor não ler o balão. */
    @Volatile var bounds: Rect? = null
        private set

    private fun dp(v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    /** Mostra, esconde ou atualiza a cor conforme as configurações. */
    fun sync() {
        if (!prefs.bubble) {
            remove()
            return
        }
        val v = view ?: create() ?: return
        paint(v)
    }

    private fun paint(v: TextView) {
        val on = prefs.enabled
        v.text = if (on) "ON" else "OFF"
        (v.background as? GradientDrawable)?.apply {
            setColor(if (on) Color.parseColor("#22C55E") else Color.parseColor("#475569"))
        }
        v.alpha = if (on) 1f else 0.75f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun create(): TextView? {
        val size = dp(54f)
        val metrics = ctx.resources.displayMetrics
        val v = TextView(ctx).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2f), Color.WHITE)
            }
            elevation = dp(6f).toFloat()
        }
        val p = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (prefs.bubbleX >= 0) prefs.bubbleX else metrics.widthPixels - size - dp(4f)
            y = if (prefs.bubbleY >= 0) prefs.bubbleY else (metrics.heightPixels * 0.35f).toInt()
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var downAt = 0L
        var dragging = false
        var longDone = false
        val longPress = Runnable {
            if (!dragging) {
                longDone = true
                onLongPress()
            }
        }

        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = p.x; startY = p.y
                    downAt = SystemClock.uptimeMillis()
                    dragging = false
                    longDone = false
                    v.postDelayed(longPress, 700)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > dp(8f) || abs(dy) > dp(8f))) {
                        dragging = true
                        v.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        p.x = (startX + dx).toInt().coerceIn(0, metrics.widthPixels - size)
                        p.y = (startY + dy).toInt().coerceIn(0, metrics.heightPixels - size)
                        runCatching { wm.updateViewLayout(v, p) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPress)
                    if (dragging) {
                        // Encosta na borda mais perto.
                        p.x = if (p.x + size / 2 < metrics.widthPixels / 2) 0 else metrics.widthPixels - size
                        runCatching { wm.updateViewLayout(v, p) }
                        prefs.bubbleX = p.x
                        prefs.bubbleY = p.y
                        updateBounds(v)
                    } else if (!longDone && e.actionMasked == MotionEvent.ACTION_UP &&
                        SystemClock.uptimeMillis() - downAt < 700
                    ) {
                        onToggle()
                    }
                    true
                }
                else -> false
            }
        }

        return try {
            wm.addView(v, p)
            view = v
            params = p
            v.post { updateBounds(v) }
            v
        } catch (e: Exception) {
            null
        }
    }

    private fun updateBounds(v: TextView) {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        bounds = Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
    }

    fun remove() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        params = null
        bounds = null
    }
}
