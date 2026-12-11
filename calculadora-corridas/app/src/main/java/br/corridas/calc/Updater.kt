package br.corridas.calc

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pelo próprio app: busca a versão mais nova publicada no GitHub,
 * baixa o APK e manda instalar por cima (você só confirma na tela do Android).
 */
object Updater {
    private const val REPO = "jefersonalessandro/guia-do-negativo-ao-aprovado"
    private const val UA = "CalculaCorrida-Android"

    data class Release(val build: Long, val name: String, val url: String)

    fun currentBuild(ctx: Context): Long =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode

    /**
     * Descobre a versão mais nova. Chamar fora da thread principal.
     * Usa o redirecionamento de github.com/.../releases/latest (sem limite de consultas);
     * se não der, tenta a API do GitHub. Em caso de erro, lança uma exceção com o motivo.
     */
    fun latest(): Release {
        val viaSite = runCatching { latestFromSite() }
        viaSite.getOrNull()?.let { return it }
        val viaApi = runCatching { latestFromApi() }
        viaApi.getOrNull()?.let { return it }
        throw java.io.IOException(
            "site: ${viaSite.exceptionOrNull()?.message}; api: ${viaApi.exceptionOrNull()?.message}",
        )
    }

    private fun fromTag(tag: String, name: String = tag): Release {
        if (!tag.startsWith("calcula-corrida-")) throw java.io.IOException("versão inesperada: $tag")
        val build = Regex("""(\d+)$""").find(tag)?.value?.toLongOrNull()
            ?: throw java.io.IOException("versão inesperada: $tag")
        val url = "https://github.com/$REPO/releases/download/$tag/CalculaCorrida-1.0.$build.apk"
        return Release(build, name, url)
    }

    private fun latestFromSite(): Release {
        val c = URL("https://github.com/$REPO/releases/latest").openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", UA)
        c.connectTimeout = 15000
        c.readTimeout = 15000
        try {
            val code = c.responseCode
            val loc = c.getHeaderField("Location") ?: throw java.io.IOException("HTTP $code sem redirecionamento")
            return fromTag(loc.substringAfterLast("/tag/"))
        } finally {
            c.disconnect()
        }
    }

    private fun latestFromApi(): Release {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", UA)
        c.connectTimeout = 15000
        c.readTimeout = 15000
        try {
            val code = c.responseCode
            if (code != 200) throw java.io.IOException("HTTP $code")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            return fromTag(j.optString("tag_name"), j.optString("name"))
        } finally {
            c.disconnect()
        }
    }

    /** Baixa o APK. Chamar fora da thread principal. */
    fun download(ctx: Context, url: String, onProgress: (Int) -> Unit): File {
        val out = File(ctx.cacheDir, "atualizacao.apk")
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        try {
            if (c.responseCode != 200) throw java.io.IOException("download HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != last) { last = pct; onProgress(pct) }
                        }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        return out
    }

    /** Instala por cima da versão atual. Chamar fora da thread principal. */
    fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("calcula-corrida.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(ctx, InstallReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                ctx, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
    }
}

/** Recebe o resultado da instalação e abre a confirmação do Android quando precisa. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "erro desconhecido"
                Toast.makeText(context, "Não deu pra atualizar: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }
}
