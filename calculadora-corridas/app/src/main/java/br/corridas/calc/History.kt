package br.corridas.calc

import android.content.Context
import br.corridas.calc.core.Light
import br.corridas.calc.core.Result
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryItem(
    val time: Long,
    val app: String,
    val price: Double,
    val km: Double,
    val minutes: Double,
    val perKm: Double,
    val perHour: Double,
    val profit: Double?,
    val light: Light,
)

/** Histórico das ofertas lidas (fica só no celular, guarda as últimas 300). */
object History {
    private const val MAX = 300
    private val lock = Any()

    private fun file(ctx: Context) = File(ctx.filesDir, "historico.json")

    fun add(ctx: Context, r: Result, label: String = r.offer.app.label) = synchronized(lock) {
        val arr = readArray(ctx)
        val o = JSONObject()
            .put("t", System.currentTimeMillis())
            .put("app", label)
            .put("price", r.offer.price)
            .put("km", r.km)
            .put("min", r.minutes)
            .put("pkm", r.perKm)
            .put("ph", r.perHour)
            .put("light", r.overall.name)
        r.profit?.let { o.put("profit", it) }
        val out = JSONArray().put(o)
        for (i in 0 until minOf(arr.length(), MAX - 1)) out.put(arr.get(i))
        file(ctx).writeText(out.toString())
    }

    fun list(ctx: Context): List<HistoryItem> = synchronized(lock) {
        val arr = readArray(ctx)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            HistoryItem(
                time = o.optLong("t"),
                app = o.optString("app"),
                price = o.optDouble("price"),
                km = o.optDouble("km"),
                minutes = o.optDouble("min"),
                perKm = o.optDouble("pkm"),
                perHour = o.optDouble("ph"),
                profit = if (o.has("profit")) o.optDouble("profit") else null,
                light = runCatching { Light.valueOf(o.optString("light")) }.getOrDefault(Light.NONE),
            )
        }
    }

    fun clear(ctx: Context) = synchronized(lock) { file(ctx).delete(); Unit }

    private fun readArray(ctx: Context): JSONArray = try {
        val f = file(ctx)
        if (f.exists()) JSONArray(f.readText()) else JSONArray()
    } catch (e: Exception) {
        JSONArray()
    }
}
