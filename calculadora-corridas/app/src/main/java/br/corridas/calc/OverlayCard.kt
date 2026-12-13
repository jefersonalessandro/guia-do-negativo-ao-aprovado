package br.corridas.calc

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import br.corridas.calc.core.Fmt
import br.corridas.calc.core.Light
import br.corridas.calc.core.Metric
import br.corridas.calc.core.Result

/** Card que aparece por cima do app de corrida. Toque nele para fechar. */
class OverlayCard(private val ctx: Context) {
    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private val hideRunnable = Runnable { hide() }

    /** Área do card na tela, para o leitor não ler o próprio card. */
    @Volatile var bounds: Rect? = null
        private set

    companion object {
        fun color(l: Light): Int = when (l) {
            Light.GREEN -> Color.parseColor("#22C55E")
            Light.YELLOW -> Color.parseColor("#FACC15")
            Light.RED -> Color.parseColor("#EF4444")
            Light.NONE -> Color.parseColor("#64748B")
        }

        fun format(m: Metric, r: Result): String {
            val v = r.value(m) ?: return "-"
            return when (m) {
                Metric.RATING -> Fmt.rating(v)
                Metric.PROFIT_PCT -> Fmt.money0(v) + "%"
                else -> Fmt.money(v)
            }
        }
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun show(r: Result, prefs: Prefs) {
        hide()
        val font = prefs.fontSize.toFloat()
        val accent = color(r.overall)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(10f), dp(16f), dp(12f))
            background = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                setColor(Color.parseColor("#F2101419"))
                setStroke(dp(4f), accent)
            }
            alpha = prefs.opacity.coerceIn(30, 100) / 100f
            setOnClickListener { hide() }
        }

        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in prefs.metrics.ifEmpty { listOf(Metric.PER_KM, Metric.PER_HOUR) }) {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, dp(18f), 0)
            }
            col.addView(TextView(ctx).apply {
                text = m.label
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, font * 0.8f)
            })
            val valueRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            valueRow.addView(View(ctx).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(2f).toFloat()
                    setColor(color(r.lights[m] ?: Light.NONE))
                }
            }, LinearLayout.LayoutParams(dp(5f), dp(font * 1.7f)).apply { marginEnd = dp(6f) })
            valueRow.addView(TextView(ctx).apply {
                text = format(m, r)
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, font * 1.9f)
            })
            col.addView(valueRow)
            row.addView(col)
        }
        root.addView(row)

        val o = r.offer
        val est = if (o.estimated) "~" else ""
        fun min(m: Double) = "${Math.round(m)}min"
        val withPickup = prefs.includePickup
        val details = buildString {
            append(prefs.label(o.app)).append(" · R$ ").append(Fmt.money(o.price))
            append(" · ").append(Fmt.km(r.km)).append(" · ").append(est).append(Fmt.duration(r.minutes))
            r.profit?.let { append(" · lucro R$ ").append(Fmt.money(it)) }
            // De onde saiu cada número: busca (balão azul) + corrida (balão verde).
            if (o.pickupKm > 0 || o.pickupMin > 0) {
                append("\n")
                if (withPickup) {
                    append("busca ").append(Fmt.km(o.pickupKm)).append(" ").append(min(o.pickupMin))
                    append(" + corrida ").append(Fmt.km(o.tripKm)).append(" ").append(min(o.tripMin))
                } else {
                    append("corrida ").append(Fmt.km(o.tripKm)).append(" ").append(min(o.tripMin))
                    append(" (busca ").append(Fmt.km(o.pickupKm)).append(" fora da conta)")
                }
            }
        }
        if (r.warnings.isNotEmpty()) root.addView(TextView(ctx).apply {
            text = "⚠ " + r.warnings.joinToString(" · ")
            setTextColor(Color.parseColor("#FCA5A5"))
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, font * 0.95f)
            setPadding(0, dp(6f), 0, 0)
        })
        root.addView(TextView(ctx).apply {
            text = details
            setTextColor(Color.parseColor("#E2E8F0"))
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, font * 0.95f)
            setPadding(0, dp(6f), 0, 0)
        })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL or when (prefs.position) {
                1 -> Gravity.CENTER_VERTICAL
                2 -> Gravity.BOTTOM
                else -> Gravity.TOP
            }
            y = when (prefs.position) {
                1 -> 0
                2 -> dp(24f)
                else -> dp(56f)
            }
        }

        root.viewTreeObserver.addOnGlobalLayoutListener {
            val loc = IntArray(2)
            root.getLocationOnScreen(loc)
            bounds = Rect(loc[0], loc[1], loc[0] + root.width, loc[1] + root.height)
        }

        try {
            wm.addView(root, params)
            view = root
            handler.postDelayed(hideRunnable, prefs.showSeconds.coerceIn(2, 60) * 1000L)
        } catch (e: Exception) {
            view = null
        }
    }

    fun hide() {
        handler.removeCallbacks(hideRunnable)
        view?.let { runCatching { wm.removeView(it) } }
        view = null
        bounds = null
    }
}
