@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
package app.sunrise

import android.Manifest
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import app.sunrise.domain.*
import org.json.JSONObject
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val manrope = FontFamily(listOf(200, 500, 700).map {
    Font(R.font.manrope, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
private val dayName = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE)

@Composable
private fun Look(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) darkColorScheme(
        primary = Color(0xFFF2B266), onPrimary = Color(0xFF10272E), background = Color(0xFF0E242B),
        onBackground = Color(0xFFEEF3F2), onSurface = Color(0xFFEEF3F2), onSurfaceVariant = Color(0xFFA9BEC2),
        outline = Color(0xFF2A464E))
    else lightColorScheme(
        primary = Color(0xFFA8432A), onPrimary = Color.White, background = Color(0xFFF2F4F3),
        onBackground = Color(0xFF10272E), onSurface = Color(0xFF10272E), onSurfaceVariant = Color(0xFF4A5E63),
        outline = Color(0xFFD3DCDA))
    val base = Typography()
    val type = base.copy(
        bodyLarge = base.bodyLarge.copy(fontFamily = manrope, fontWeight = FontWeight.Medium),
        bodySmall = base.bodySmall.copy(fontFamily = manrope),
        labelLarge = base.labelLarge.copy(fontFamily = manrope, fontWeight = FontWeight.Bold))
    MaterialTheme(colorScheme = colors, typography = type, content = content)
}

class MainActivity : ComponentActivity() {
    private var version by mutableIntStateOf(0)
    override fun onResume() { super.onResume(); version++ }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        setContent {
            var tab by remember { mutableStateOf("Accueil") }
            var editing by remember { mutableStateOf<JSONObject?>(null) }
            val dark = tab == "Accueil" || isSystemInDarkTheme()
            SideEffect {
                val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
            }
            fun go(t: String) { tab = t; editing = null }
            BackHandler(editing != null || tab != "Accueil") { if (editing != null) editing = null else tab = "Accueil" }
            Look(dark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                        val wide = maxWidth >= 600.dp
                        val tabs = @Composable {
                            listOf("Accueil", "Réveils", "Réglages").forEach {
                                TextButton({ go(it) }) {
                                    Text(it, color = if (it == tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        val page = @Composable {
                            key(version, tab) {
                                when (tab) {
                                    "Accueil" -> Page { Home { go("Réveils") } }
                                    "Réglages" -> Page { Options() }
                                    else -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        val e = editing
                                        if (wide || e == null) Box(if (wide) Modifier.width(300.dp) else Modifier) {
                                            Page { Alarms { editing = it } }
                                        }
                                        if (e != null) key(e) { Page { Editor(e) { editing = null; version++ } } }
                                    }
                                }
                            }
                        }
                        if (wide) Row {
                            Column(Modifier.padding(8.dp)) { tabs() }
                            page()
                        } else Column {
                            Box(Modifier.weight(1f)) { page() }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { tabs() }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp), content = content)

@Composable private fun Title(t: String) = Text(t, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)
@Composable private fun Big(t: String, size: Int) = Text(t, fontSize = size.sp, fontWeight = FontWeight(200), lineHeight = size.sp)
@Composable private fun Muted(t: String) = Text(t, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
@Composable private fun Main(t: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(52.dp)) { Text(t) }
@Composable private fun Second(t: String, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.fillMaxWidth().height(52.dp)) { Text(t) }
@Composable private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontWeight = FontWeight.Bold); Muted(value)
    }
    HorizontalDivider()
}
@Composable private fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(on, set) }

@Composable private fun Curve(from: Float, to: Float, minutes: Int) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        fun y(p: Float) = size.height * (1 - p / 100f)
        drawLine(color, Offset(0f, y(from)), Offset(size.width, y(to)), 4.dp.toPx(), StrokeCap.Round)
    }
    Muted("Son : ${from.toInt()} % → ${to.toInt()} % en $minutes min")
}

@Composable private fun Home(open: () -> Unit) {
    val c = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val found = remember(tick) {
        c.alarms().mapNotNull { o -> o.toAlarm().occurrences(ZonedDateTime.now()).firstOrNull()?.let { o to it } }
            .minByOrNull { it.second.begin.toInstant() }
    }
    if (found == null) { Title("Aucun réveil prévu"); Main("Créer un réveil", open); return }
    val (o, next) = found
    val date = next.wake.toLocalDate().toString()
    fun answer(yes: Boolean) {
        val list = c.alarms()
        val a = list.first { it.getLong("id") == o.getLong("id") }
        if (yes) a.put("ok", date)
        else a.put("cancelled", (a.optJSONArray("cancelled") ?: org.json.JSONArray()).put(date))
        c.store(list); c.plan(a)
        c.getSystemService(NotificationManager::class.java).cancel(100 + a.getInt("id"))
        c.log((if (yes) "Confirmé " else "Annulé ") + date); tick++
    }
    Muted("${next.wake.format(dayName)} · ${o.getString("name")}")
    Big(o.getString("time"), 96)
    Curve(o.getDouble("from").toFloat(), o.getDouble("to").toFloat(), o.getDouble("min").toInt())
    Line("Confirmation", when {
        o.optString("ok") == date -> "Confirmé"
        o.optString("ask").isEmpty() -> "Désactivée"
        else -> "En attente · sans réponse, il sonne"
    })
    Line("Ambiance", o.getString("sound"))
    Main("Maintenir ce réveil") { answer(true) }
    Second("Annuler pour ce jour") { answer(false) }
    Second("Tester en 1 minute") { c.startForegroundService(o.ring(c).putExtra("min", 1f)) }
    Second("Arrêter le son") { c.stopService(Intent(c, RingService::class.java)) }
}

private fun Context.save(o: JSONObject) {
    val all = alarms()
    if (!o.has("id")) o.put("id", (all.maxOfOrNull { it.getLong("id") } ?: 0L) + 1)
    all.removeAll { it.getLong("id") == o.getLong("id") }
    var date = LocalDate.now()
    while (!date.atTime(LocalTime.parse(o.getString("time"))).minusMinutes(o.getDouble("min").toLong()).isAfter(LocalDateTime.now()))
        date = date.plusDays(1)
    o.put("date", date.toString())
    all.add(o); store(all); plan(o)
}

@Composable private fun Alarms(edit: (JSONObject) -> Unit) {
    val c = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { c.alarms().sortedBy { it.getString("time") } }
    Title("Mes réveils")
    list.forEach { o ->
        Row(Modifier.fillMaxWidth().clickable { edit(JSONObject(o.toString())) }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Big(o.getString("time"), 52)
                Text(o.getString("name"), fontWeight = FontWeight.Bold)
                val days = "LMMJVSD".filterIndexed { i, _ -> o.getInt("days") and (1 shl i) != 0 }
                Muted("${days.ifEmpty { "Une fois" }} · ${o.getString("sound")}")
            }
            Switch(o.optBoolean("on", true), { c.save(o.put("on", it)); tick++ })
        }
        HorizontalDivider()
    }
    if (conflicts(list.map { it.toAlarm() }, ZonedDateTime.now()).isNotEmpty()) Muted("⚠ Des réveils se chevauchent.")
    Main("Nouveau réveil") {
        edit(JSONObject().put("name", "Réveil").put("time", "07:00").put("days", 31).put("on", true)
            .put("from", 2.0).put("to", 65.0).put("min", 20.0).put("sound", "vagues").put("ask", "20:00"))
    }
}

@Composable private fun Editor(o: JSONObject, done: () -> Unit) {
    val c = LocalContext.current
    var name by remember { mutableStateOf(o.getString("name")) }
    var time by remember { mutableStateOf(o.getString("time")) }
    var days by remember { mutableIntStateOf(o.getInt("days")) }
    var from by remember { mutableFloatStateOf(o.getDouble("from").toFloat()) }
    var to by remember { mutableFloatStateOf(o.getDouble("to").toFloat()) }
    var min by remember { mutableFloatStateOf(o.getDouble("min").toFloat()) }
    var sound by remember { mutableStateOf(o.getString("sound")) }
    var ask by remember { mutableStateOf(o.optString("ask")) }
    var light by remember { mutableStateOf(o.optBoolean("light", true)) }
    var bright by remember { mutableFloatStateOf(o.optDouble("bright", 80.0).toFloat()) }
    var holidays by remember { mutableStateOf(o.optBoolean("holidays")) }
    fun pick(initial: String, set: (String) -> Unit) {
        val t = LocalTime.parse(initial)
        TimePickerDialog(c, { _, h, m -> set(LocalTime.of(h, m).toString()) }, t.hour, t.minute, true).show()
    }
    fun current() = JSONObject(o.toString()).put("name", name).put("time", time).put("days", days)
        .put("from", from.roundToInt()).put("to", to.roundToInt()).put("min", min.roundToInt())
        .put("sound", sound).put("ask", ask).put("holidays", holidays)
        .put("light", light).put("bright", bright.roundToInt())
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            c.contentResolver.openInputStream(uri)?.use { input ->
                File(c.safe.filesDir, "son").outputStream().use { input.copyTo(it) }
            }
            sound = "fichier"
        }
    }
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Nom") })
    Box(Modifier.clickable { pick(time) { time = it } }) { Big(time, 80) }
    Muted("Heure du volume maximal. Touchez pour modifier.")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        "LMMJVSD".forEachIndexed { i, d ->
            val on = days and (1 shl i) != 0
            Box(Modifier.size(40.dp).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                .clickable { days = days xor (1 shl i) }, Alignment.Center) {
                Text(d.toString(), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground)
            }
        }
    }
    Toggle("Silencieux les jours fériés", holidays) { holidays = it }
    Curve(from, to, min.roundToInt())
    Text("Volume de départ"); Slider(from, { from = it }, valueRange = 0f..100f)
    Text("Volume d’arrivée"); Slider(to, { to = it }, valueRange = 0f..100f)
    Text("Durée de la montée"); Slider(min, { min = it }, valueRange = 1f..60f)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("vagues", "oiseaux", "fichier").forEach { s -> FilterChip(sound == s, { sound = s }, { Text(s) }) }
    }
    Second("Importer un fichier") { file.launch(arrayOf("audio/*")) }
    Toggle("Lever de soleil Hue", light) { light = it }
    if (light) { Text("Luminosité finale : ${bright.roundToInt()} %"); Slider(bright, { bright = it }, valueRange = 1f..100f) }
    Toggle("Confirmation la veille", ask.isNotEmpty()) { ask = if (it) "20:00" else "" }
    if (ask.isNotEmpty()) Second("Question à $ask") { pick(ask) { ask = it } }
    Main("Enregistrer") { c.save(current()); done() }
    Second("Tester ce son") { c.startForegroundService(current().ring(c)) }
    Second("Arrêter le test") { c.stopService(Intent(c, RingService::class.java)) }
    if (o.has("id")) Second("Supprimer") {
        c.cancelPlan(o); c.store(c.alarms().filter { it.getLong("id") != o.getLong("id") }); done()
    }
}

@Composable private fun Options() {
    val c = LocalContext.current
    Title("Réglages")
    Second("Autoriser la batterie sans restriction") {
        c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")))
    }
    Hue()
    Text("Journal", fontWeight = FontWeight.Bold)
    Muted(if (c.logFile().exists()) c.logFile().readLines().takeLast(30).reversed().joinToString("\n") else "Vide")
}

@Composable private fun Hue() {
    val c = LocalContext.current
    val ui = androidx.compose.runtime.rememberCoroutineScope()
    var ip by remember { mutableStateOf(c.prefs.getString("hueIp", "")!!) }
    var state by remember { mutableStateOf("") }
    var lamps by remember { mutableStateOf(emptyList<Pair<String, String>>()) }
    var chosen by remember { mutableStateOf(c.hueChosen()) }
    fun net(action: () -> Unit) {
        Thread { runCatching(action).onFailure { state = "Erreur : ${it.message}" } }.start()
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) state = "Accès au réseau local refusé"
    }
    LaunchedEffect(Unit) {
        allow.launch("android.permission.ACCESS_LOCAL_NETWORK")
        if (c.prefs.contains("hueKey")) net { lamps = c.hueLights() }
    }
    Text("Philips Hue", fontWeight = FontWeight.Bold)
    Second("Chercher le pont") {
        state = "Recherche…"; c.hueFind { found -> ui.launch { ip = found; state = "Pont trouvé" } }
    }
    OutlinedTextField(ip, { ip = it }, Modifier.fillMaxWidth(), label = { Text("Adresse IP du pont") })
    Muted("Appuyez sur le bouton rond du pont, puis sur Connecter.")
    Main("Connecter") { net { state = c.huePair(ip); if (c.prefs.contains("hueKey")) lamps = c.hueLights() } }
    if (state.isNotEmpty()) Muted(state)
    lamps.forEach { (id, name) ->
        Toggle(name, id in chosen) { on ->
            chosen = if (on) chosen + id else chosen - id
            c.prefs.edit().putStringSet("hueLights", chosen).apply()
        }
        Second("Tester $name") { net { c.hueSet(id, 1f, 40f, 500) } }
    }
}
