package br.corridas.calc

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.corridas.calc.core.Fmt
import br.corridas.calc.core.Light
import br.corridas.calc.core.Metric
import br.corridas.calc.core.RideApp
import br.corridas.calc.core.parseBrNumber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val refresh = mutableIntStateOf(0)

    // ---------- Atualização ----------
    val updateText = mutableStateOf("")
    val updateRelease = mutableStateOf<Updater.Release?>(null)
    val updating = mutableStateOf(false)

    fun checkUpdate(manual: Boolean) {
        if (updating.value) return
        if (manual) updateText.value = "Procurando versão nova..."
        Thread {
            val current = Updater.currentBuild(this)
            val result = runCatching { Updater.latest() }
            val latest = result.getOrNull()
            runOnUiThread {
                when {
                    latest == null -> if (manual) updateText.value =
                        "Não consegui verificar (${result.exceptionOrNull()?.message}). Tente de novo."
                    latest.build > current -> {
                        updateRelease.value = latest
                        updateText.value = "Versão nova: 1.0.${latest.build} (você tem 1.0.$current)"
                    }
                    else -> {
                        updateRelease.value = null
                        updateText.value = if (manual) "Você já está na versão mais nova (1.0.$current)." else ""
                    }
                }
            }
        }.start()
    }

    fun runUpdate() {
        val rel = updateRelease.value ?: return
        if (!packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "Permita \"Instalar apps desconhecidos\" para o Calcula Corrida e volte aqui.", Toast.LENGTH_LONG).show()
            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        updating.value = true
        updateText.value = "Baixando... 0%"
        Thread {
            try {
                val apk = Updater.download(this, rel.url) { pct -> runOnUiThread { updateText.value = "Baixando... $pct%" } }
                runOnUiThread { updateText.value = "Instalando... confirme na tela do Android." }
                Updater.install(this, apk)
            } catch (e: Exception) {
                runOnUiThread { updateText.value = "Falhou: ${e.message}. Tente de novo." }
            } finally {
                runOnUiThread { updating.value = false }
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF22C55E),
                    secondary = Color(0xFFFACC15),
                    background = Color(0xFF0B0F14),
                    surface = Color(0xFF151B23),
                ),
            ) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0B0F14)).systemBarsPadding()) {
                    Screen(prefs, refresh.intValue)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh.intValue++
    }

    // ---------- Estado das permissões ----------

    fun accessibilityOn(): Boolean {
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return list.contains("$packageName/", ignoreCase = true)
    }

    fun batteryFree(): Boolean =
        getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true

    fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "Não deu pra abrir essa tela neste celular.", Toast.LENGTH_LONG).show()
        }
    }

    fun openAccessibility() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openAppInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    @SuppressLint("BatteryLife")
    fun askBattery() = open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))

    fun openXiaomiAutostart() {
        val i = Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        )
        try {
            startActivity(i)
        } catch (e: Exception) {
            openAppInfo()
        }
    }

    fun testCard() {
        val s = RideReaderService.instance
        if (s == null) {
            Toast.makeText(this, "Ative primeiro o leitor na Acessibilidade.", Toast.LENGTH_LONG).show()
        } else {
            s.showTest()
        }
    }
}

// ================= Telas =================

private val Bg = Color(0xFF151B23)
private val Muted = Color(0xFF94A3B8)

private fun lightColor(l: Light) = when (l) {
    Light.GREEN -> Color(0xFF22C55E)
    Light.YELLOW -> Color(0xFFFACC15)
    Light.RED -> Color(0xFFEF4444)
    Light.NONE -> Color(0xFF64748B)
}

@Composable
private fun Screen(prefs: Prefs, refresh: Int) {
    val act = androidx.compose.ui.platform.LocalContext.current as MainActivity
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Calcula Corrida", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color(0xFF22C55E))
        UpdateSection(act)

        // refresh força recalcular quando volta das Configurações
        val accOn = remember(refresh) { act.accessibilityOn() }
        val batOk = remember(refresh) { act.batteryFree() }
        StatusSection(prefs, accOn, batOk, act, refresh)
        AppsSection(prefs, act)
        GoalsSection(prefs)
        CostSection(prefs)
        CardSection(prefs, act)
        AlertsSection(prefs)
        HistorySection(act, refresh)
        Text(
            "O app só lê a tela e mostra o cálculo. Ele nunca aceita nem recusa corridas sozinho, " +
                "e nada sai do seu celular.",
            color = Muted, fontSize = 12.sp,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun UpdateSection(act: MainActivity) {
    androidx.compose.runtime.LaunchedEffect(Unit) { act.checkUpdate(manual = false) }
    val text = act.updateText.value
    val rel = act.updateRelease.value
    val busy = act.updating.value
    if (rel != null) {
        Section("Atualização disponível") {
            Text(text)
            Button(
                onClick = { act.runUpdate() },
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Atualizar agora", color = Color.Black, fontWeight = FontWeight.Bold) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), color = Muted, fontSize = 13.sp)
            TextButton(onClick = { act.checkUpdate(manual = true) }, enabled = !busy) { Text("Verificar atualização") }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Bg),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            content()
        }
    }
}

@Composable
private fun StatusLine(ok: Boolean, text: String, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.size(12.dp).background(if (ok) Color(0xFF22C55E) else Color(0xFFEF4444), CircleShape))
        Text(text, Modifier.weight(1f).padding(horizontal = 10.dp))
        if (!ok) TextButton(onClick = onClick) { Text(action) }
    }
}

@Composable
private fun StatusSection(prefs: Prefs, accOn: Boolean, batOk: Boolean, act: MainActivity, refresh: Int) {
    var enabled by remember(refresh) { mutableStateOf(prefs.enabled) }
    var bubble by remember { mutableStateOf(prefs.bubble) }
    Section("Leitor de ofertas") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (enabled) "Leitura ligada" else "Leitura desligada", Modifier.weight(1f), fontSize = 16.sp)
            Switch(checked = enabled, onCheckedChange = {
                enabled = it
                val s = RideReaderService.instance
                if (s != null) s.setReading(it) else prefs.enabled = it
            })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mostrar balão na tela", Modifier.weight(1f))
            Switch(checked = bubble, onCheckedChange = {
                bubble = it
                prefs.bubble = it
                RideReaderService.instance?.syncBubble()
            })
        }
        Text(
            "Balão: toque para ligar (verde) ou desligar (cinza) a leitura. Arraste para mudar de lugar. " +
                "Segure para abrir este app. Desligado, o app não lê nada da tela.",
            color = Muted, fontSize = 13.sp,
        )
        StatusLine(accOn, "Acessibilidade", "Ativar") { act.openAccessibility() }
        StatusLine(batOk, "Bateria sem restrição", "Liberar") { act.askBattery() }
        if (!accOn) {
            Text(
                "Se o Android disser \"Configuração restrita\": abra as informações do app, toque nos 3 pontinhos " +
                    "(⋮) e escolha \"Permitir configurações restritas\". Depois volte e ative.",
                color = Muted, fontSize = 13.sp,
            )
            OutlinedButton(onClick = { act.openAppInfo() }) { Text("Abrir informações do app") }
        }
        Text("Xiaomi: ative a inicialização automática e deixe a bateria em \"Sem restrições\".", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { act.openXiaomiAutostart() }) { Text("Inicialização automática") }
            OutlinedButton(onClick = { act.openAppInfo() }) { Text("Info do app") }
        }
        val status = remember(refresh) { RideReaderService.lastStatus }
        Text(status, color = Muted, fontSize = 13.sp)
    }
}

data class InstalledApp(val label: String, val pkg: String)

private fun launchableApps(act: MainActivity): List<InstalledApp> {
    val pm = act.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { InstalledApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != act.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}

@Composable
private fun AppsSection(prefs: Prefs, act: MainActivity) {
    Section("Aplicativos") {
        var customLabel by remember { mutableStateOf(if (prefs.customPackage != null) prefs.customLabel else null) }
        var customOn by remember { mutableStateOf(prefs.appEnabled(RideApp.OUTRO)) }
        var picking by remember { mutableStateOf(false) }

        Text("App da sua cidade (ex.: 77). InDrive, Uber e 99 já são lidos sozinhos: não precisa escolher " +
            "eles aqui, dá para usar o 77 e o InDrive ao mesmo tempo.", color = Muted, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(customLabel ?: "Nenhum escolhido", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            if (customLabel != null) {
                Switch(checked = customOn, onCheckedChange = { customOn = it; prefs.setAppEnabled(RideApp.OUTRO, it) })
            }
        }
        OutlinedButton(onClick = { picking = true }) { Text(if (customLabel == null) "Escolher app" else "Trocar app") }
        if (picking) {
            val apps = remember { launchableApps(act).filter { RideApp.entries.none { r -> it.pkg in r.packages } } }
            AlertDialog(
                onDismissRequest = { picking = false },
                confirmButton = { TextButton(onClick = { picking = false }) { Text("Cancelar") } },
                title = { Text("Qual app de corrida?") },
                text = {
                    Column(Modifier.height(420.dp).verticalScroll(rememberScrollState())) {
                        for (a in apps) {
                            Text(
                                a.label,
                                fontSize = 17.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        prefs.customPackage = a.pkg
                                        prefs.customLabel = a.label
                                        prefs.setAppEnabled(RideApp.OUTRO, true)
                                        customLabel = a.label
                                        customOn = true
                                        picking = false
                                    }
                                    .padding(vertical = 12.dp),
                            )
                        }
                    }
                },
            )
        }

        var record by remember { mutableStateOf(prefs.record) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Salvar print das ofertas (para ajustar o leitor)", Modifier.weight(1f))
            Switch(checked = record, onCheckedChange = { record = it; prefs.record = it })
        }
        if (record) {
            Text(
                "Cada oferta vira um print em Galeria → CalculaCorrida e um texto em Download/CalculaCorrida. " +
                    "Desligue quando não precisar mais.",
                color = Muted, fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(4.dp))
        Text("Outros", color = Muted, fontSize = 13.sp)
        for (app in RideApp.entries.filter { it != RideApp.OUTRO }) {
            var on by remember { mutableStateOf(prefs.appEnabled(app)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(app.label + if (app == RideApp.INDRIVE) "" else " (beta)", Modifier.weight(1f))
                Switch(checked = on, onCheckedChange = { on = it; prefs.setAppEnabled(app, it) })
            }
        }
    }
}

@Composable
private fun NumberField(label: String, initial: Float, suffix: String, onChange: (Float) -> Unit) {
    var text by remember {
        mutableStateOf(if (initial == 0f) "" else Fmt.money(initial.toDouble()).removeSuffix(",00"))
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            if (it.isBlank()) onChange(0f) else parseBrNumber(it)?.let { v -> onChange(v.toFloat()) }
        },
        label = { Text(label) },
        suffix = { Text(suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun GoalsSection(prefs: Prefs) {
    Section("Metas (semáforo)") {
        Text(
            "Verde: igual ou acima do ideal (corrida boa).\n" +
                "Amarelo: abaixo do ideal, mas acima do mínimo.\n" +
                "Vermelho: abaixo do mínimo.",
            color = Muted, fontSize = 13.sp,
        )
        NumberField("R$/km ideal (verde)", prefs.goalKm, "R$/km") { prefs.goalKm = it }
        NumberField("R$/km mínimo (abaixo = vermelho)", prefs.goalKmMin, "R$/km") { prefs.goalKmMin = it }
        NumberField("R$/hora ideal (verde)", prefs.goalHour, "R$/h") { prefs.goalHour = it }
        NumberField("R$/hora mínimo (abaixo = vermelho)", prefs.goalHourMin, "R$/h") { prefs.goalHourMin = it }
        NumberField("Valor mínimo da corrida (0 = sem mínimo)", prefs.minFare, "R$") { prefs.minFare = it }
        NumberField("Nota mínima do passageiro (0 = ignorar)", prefs.minRating, "★") { prefs.minRating = it }
        var pickup by remember { mutableStateOf(prefs.includePickup) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Contar a busca (ir até o passageiro) no R$/km e R$/hora", Modifier.weight(1f))
            Switch(checked = pickup, onCheckedChange = { pickup = it; prefs.includePickup = it })
        }
    }
}

@Composable
private fun CostSection(prefs: Prefs) {
    Section("Lucro líquido") {
        Text("Preencha para ver o lucro de cada corrida (descontando combustível e outros custos).", color = Muted, fontSize = 13.sp)
        NumberField("Preço do combustível", prefs.fuelPrice, "R$/litro") { prefs.fuelPrice = it }
        NumberField("Consumo do carro", prefs.kmPerLiter, "km/litro") { prefs.kmPerLiter = it }
        NumberField("Outros custos por km (manutenção, pneu, aluguel...)", prefs.otherCostKm, "R$/km") { prefs.otherCostKm = it }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardSection(prefs: Prefs, act: MainActivity) {
    Section("Card na tela") {
        Text("Métricas (na ordem em que você tocar, até 4):", color = Muted, fontSize = 13.sp)
        var selected by remember { mutableStateOf(prefs.metrics) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in Metric.entries) {
                val idx = selected.indexOf(m)
                FilterChip(
                    selected = idx >= 0,
                    onClick = {
                        selected = if (idx >= 0) selected - m else if (selected.size < 4) selected + m else selected
                        prefs.metrics = selected
                    },
                    label = { Text(if (idx >= 0) "${idx + 1}. ${m.label}" else m.label) },
                )
            }
        }

        var pos by remember { mutableIntStateOf(prefs.position) }
        Text("Posição", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Em cima", "No meio", "Embaixo").forEachIndexed { i, label ->
                FilterChip(selected = pos == i, onClick = { pos = i; prefs.position = i }, label = { Text(label) })
            }
        }

        IntSlider("Tamanho da letra", prefs.fontSize, 12, 24, "") { prefs.fontSize = it }
        IntSlider("Tempo na tela", prefs.showSeconds, 3, 30, " s") { prefs.showSeconds = it }
        IntSlider("Opacidade", prefs.opacity, 40, 100, "%") { prefs.opacity = it }

        Button(
            onClick = { act.testCard() },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Testar card", color = Color.Black, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun IntSlider(label: String, initial: Int, min: Int, max: Int, unit: String, onChange: (Int) -> Unit) {
    var v by remember { mutableFloatStateOf(initial.toFloat()) }
    Column {
        Text("$label: ${v.toInt()}$unit", color = Muted, fontSize = 13.sp)
        Slider(
            value = v,
            onValueChange = { v = it },
            onValueChangeFinished = { onChange(v.toInt()) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = (max - min - 1).coerceAtLeast(0),
        )
    }
}

@Composable
private fun AlertsSection(prefs: Prefs) {
    Section("Avisos") {
        var voice by remember { mutableStateOf(prefs.voice) }
        var vib by remember { mutableStateOf(prefs.vibrate) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Falar o resumo em voz alta", Modifier.weight(1f))
            Switch(checked = voice, onCheckedChange = { voice = it; prefs.voice = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Vibrar quando ler uma oferta", Modifier.weight(1f))
            Switch(checked = vib, onCheckedChange = { vib = it; prefs.vibrate = it })
        }
    }
}

@Composable
private fun HistorySection(act: MainActivity, refresh: Int) {
    var version by remember { mutableIntStateOf(0) }
    val items = remember(refresh, version) { History.list(act).take(50) }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
    Section("Histórico (últimas ofertas)") {
        if (items.isEmpty()) {
            Text("Nenhuma oferta lida ainda.", color = Muted)
        }
        for (h in items) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.size(10.dp).background(lightColor(h.light), CircleShape))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        "R$ ${Fmt.money(h.price)} · R$ ${Fmt.money(h.perKm)}/km · R$ ${Fmt.money(h.perHour)}/h",
                        fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    )
                    val profit = h.profit?.let { " · lucro R$ ${Fmt.money(it)}" } ?: ""
                    Text(
                        "${fmt.format(Date(h.time))} · ${h.app} · ${Fmt.km(h.km)} · ${Fmt.duration(h.minutes)}$profit",
                        color = Muted, fontSize = 12.sp,
                    )
                }
            }
        }
        if (items.isNotEmpty()) {
            TextButton(onClick = { History.clear(act); version++ }) { Text("Limpar histórico") }
        }
    }
}
