package br.corridas.calc

import android.content.Context
import br.corridas.calc.core.Goals
import br.corridas.calc.core.Metric
import br.corridas.calc.core.RideApp

/** Configurações do usuário, salvas no próprio celular. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("config", Context.MODE_PRIVATE)

    private fun f(key: String, def: Float) = sp.getFloat(key, def)
    private fun setF(key: String, v: Float) = sp.edit().putFloat(key, v).apply()
    private fun b(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun setB(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    private fun i(key: String, def: Int) = sp.getInt(key, def)
    private fun setI(key: String, v: Int) = sp.edit().putInt(key, v).apply()

    /** Leitura ligada (pelo balão ou pelo app). Começa desligada. */
    var enabled: Boolean get() = b("reading", false); set(v) = setB("reading", v)

    /** Mostrar o balão flutuante para ligar/desligar a leitura. */
    var bubble: Boolean get() = b("bubble", true); set(v) = setB("bubble", v)
    var bubbleX: Int get() = i("bubble_x", -1); set(v) = setI("bubble_x", v)
    var bubbleY: Int get() = i("bubble_y", -1); set(v) = setI("bubble_y", v)

    fun appEnabled(app: RideApp): Boolean = b("app_${app.name}", true)

    /** App extra escolhido na lista (ex.: 77). */
    var customPackage: String?
        get() = sp.getString("custom_pkg", null)
        set(v) = sp.edit().putString("custom_pkg", v).apply()
    var customLabel: String
        get() = sp.getString("custom_label", null) ?: "Outro app"
        set(v) = sp.edit().putString("custom_label", v).apply()

    fun label(app: RideApp): String = if (app == RideApp.OUTRO) customLabel else app.label

    /** Salvar print + texto de cada oferta lida (para ajustar o leitor). */
    var record: Boolean get() = b("record", false); set(v) = setB("record", v)
    fun setAppEnabled(app: RideApp, v: Boolean) = setB("app_${app.name}", v)

    // Metas
    var goalKm: Float get() = f("goal_km", 2.0f); set(v) = setF("goal_km", v)
    var goalKmMin: Float get() = f("goal_km_min", 1.7f); set(v) = setF("goal_km_min", v)
    var goalHour: Float get() = f("goal_hour", 60f); set(v) = setF("goal_hour", v)
    var goalHourMin: Float get() = f("goal_hour_min", 50f); set(v) = setF("goal_hour_min", v)
    var minFare: Float get() = f("min_fare", 0f); set(v) = setF("min_fare", v)
    var minRating: Float get() = f("min_rating", 4.9f); set(v) = setF("min_rating", v)
    var includePickup: Boolean get() = b("include_pickup", true); set(v) = setB("include_pickup", v)

    // Custos do carro
    var fuelPrice: Float get() = f("fuel_price", 0f); set(v) = setF("fuel_price", v)
    var kmPerLiter: Float get() = f("km_per_liter", 0f); set(v) = setF("km_per_liter", v)
    var otherCostKm: Float get() = f("other_cost_km", 0f); set(v) = setF("other_cost_km", v)

    val costPerKm: Double
        get() {
            val fuel = if (fuelPrice > 0 && kmPerLiter > 0) fuelPrice / kmPerLiter else 0f
            return (fuel + otherCostKm).toDouble()
        }

    // Card
    var metrics: List<Metric>
        get() = (sp.getString("metrics", "km,hora") ?: "km,hora").split(',').mapNotNull { Metric.fromKey(it) }
        set(v) = sp.edit().putString("metrics", v.joinToString(",") { it.key }).apply()

    /** 0 = topo, 1 = meio, 2 = embaixo */
    var position: Int get() = i("position", 0); set(v) = setI("position", v)
    var fontSize: Int get() = i("font_size", 16); set(v) = setI("font_size", v)
    var showSeconds: Int get() = i("show_seconds", 8); set(v) = setI("show_seconds", v)
    var opacity: Int get() = i("opacity", 100); set(v) = setI("opacity", v)

    // Avisos
    var voice: Boolean get() = b("voice", false); set(v) = setB("voice", v)
    var vibrate: Boolean get() = b("vibrate", true); set(v) = setB("vibrate", v)

    fun goals() = Goals(
        perKm = goalKm.toDouble(),
        perKmMin = goalKmMin.toDouble(),
        perHour = goalHour.toDouble(),
        perHourMin = goalHourMin.toDouble(),
        minFare = minFare.toDouble(),
        minRating = minRating.toDouble(),
        costPerKm = costPerKm,
        includePickup = includePickup,
    )
}
