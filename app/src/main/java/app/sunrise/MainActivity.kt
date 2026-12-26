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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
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
        primary = Color(0xFFF2B266), onPrimary = Color(0xFF10272E), background = Color(0xFF0E242B), surfaceContainerHighest = Color(0xFF16333C), surfaceContainer = Color(0xFF16333C), surfaceVariant = Color(0xFF2A464E), secondaryContainer = Color(0xFF2A464E), onSecondaryContainer = Color(0xFFEEF3F2),
        onBackground = Color(0xFFEEF3F2), onSurface = Color(0xFFEEF3F2), onSurfaceVariant = Color(0xFFA9BEC2),
        outline = Color(0xFF2A464E))
    else lightColorScheme(
        primary = Color(0xFFA8432A), onPrimary = Color.White, background = Color(0xFFF2F4F3), surfaceContainerHighest = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFDCE7E6), secondaryContainer = Color(0xFFDCE7E6), onSecondaryContainer = Color(0xFF10272E),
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
            BackHandler(editing != null || tab != "Accueil") { if (editing != null) editing = null else tab = if (tab == "Sons" || tab == "Lumières") "Réglages" else "Accueil" }
            Look(dark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                        val wide = maxWidth >= 600.dp
                        val tabs = @Composable {
                            listOf("Accueil", "Réveils", "Dormir", "Réglages").forEach {
                                TextButton({ go(it) }, contentPadding = PaddingValues(2.dp)) {
                                    Text(it, fontSize = 13.sp, maxLines = 1, color = if (it == tab || (it == "Réglages" && (tab == "Sons" || tab == "Lumières"))) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        val page = @Composable {
                            key(version, tab) {
                                when (tab) {
                                    "Accueil" -> Page { Ringing(); Home { o -> tab = "Réveils"; editing = o } }
                                    "Dormir" -> Page { Ringing(); Sleep() }
                                    "Sons" -> Page { TextButton({ go("Réglages") }) { Text("‹ Réglages") }; Title("Sons"); SoundList(null) {} }
                                    "Lumières" -> Page { TextButton({ go("Réglages") }) { Text("‹ Réglages") }; Lights() }
                                    "Réglages" -> Page { Second("Sons") { go("Sons") }; Second("Lumières Hue") { go("Lumières") }; Options() }
                                    else -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                        val e = editing
                                        if (wide || e == null) Box(if (wide) Modifier.width(300.dp) else Modifier) {
                                            Page { Alarms { editing = it } }
                                        }
                                        if (e != null) key(e) { Editor(e) { editing = null; version++ } }
                                    }
                                }
                            }
                        }
                        if (wide) Row {
                            Column(Modifier.padding(8.dp)) { tabs() }
                            page()
                        } else Column {
                            Box(Modifier.weight(1f)) { page() }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth().height(56.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) { tabs() }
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

@Composable fun Title(t: String) = Text(t, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp)
@Composable private fun Big(t: String, size: Int) = Text(t, fontSize = size.sp, fontWeight = FontWeight(200), lineHeight = size.sp)
@Composable fun Muted(t: String) = Text(t, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
@Composable fun Main(t: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(52.dp)) { Text(t) }
@Composable fun Second(t: String, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.fillMaxWidth().height(52.dp)) { Text(t) }
@Composable private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontWeight = FontWeight.Bold); Muted(value)
    }
    HorizontalDivider()
}
@Composable fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(on, set) }

private fun JSONObject.clock(before: Double) = LocalTime.parse(getString("time")).minusMinutes(before.toLong()).toString()

private fun JSONObject.dated(): JSONObject {
    var date = LocalDate.now()
    while (!date.atTime(LocalTime.parse(getString("time"))).minusMinutes(lead().toLong()).isAfter(LocalDateTime.now()))
        date = date.plusDays(1)
    return JSONObject(toString()).put("date", date.toString()).put("id", optLong("id", 0))
}

private fun Context.preview(o: JSONObject) {
    val total = o.lead().toFloat()
    startForegroundService(o.ring(this).putExtra("min", o.getDouble("min").toFloat() / total)
        .putExtra("lmin", o.optDouble("lmin", o.getDouble("min")).toFloat() / total))
}

/** La signature de SUNRISE : le matin dessiné, le ciel qui s'éclaire puis le son qui monte. */
@Composable fun Timeline(o: JSONObject) {
    val total = o.lead().toFloat()
    @Composable fun lane(label: String, minutes: Double, from: Double, to: Double, kind: Int, brush: Brush) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(label, fontWeight = FontWeight.Bold); Muted("dès ${o.clock(minutes)}, pendant ${minutes.toInt()} min")
        }
        Canvas(Modifier.fillMaxWidth().height(56.dp)) {
            val start = size.width * (1 - minutes.toFloat() / total)
            val path = Path().apply {
                moveTo(start, size.height)
                for (n in 0..40) {
                    val v = (from + (to - from) * shape(n / 40f, kind)).toFloat() / 100f
                    lineTo(start + (size.width - start) * n / 40f, size.height * (1 - v.coerceAtLeast(0.04f)))
                }
                lineTo(size.width, size.height); close()
            }
            drawPath(path, brush)
            drawLine(Color.Gray, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (o.lightMinutes() > 0) lane("Lumière", o.lightMinutes(), 4.0, o.optDouble("bright", 80.0), o.optInt("lcurve", 1),
            Brush.horizontalGradient(listOf(Color(0xFF6E2C3E), Color(0xFFD9603B), Color(0xFFF6C667))))
        if (o.soundMinutes() > 0) lane("Son", o.getDouble("min"), o.getDouble("from"), o.getDouble("to"), o.optInt("curve", 0),
            Brush.horizontalGradient(listOf(Color(0xFF2C5F6B), Color(0xFF5FA8B0))))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Muted(o.clock(total.toDouble())); Muted("Debout ${o.getString("time")}") }
    }
}

@Composable private fun Ringing() {
    val c = LocalContext.current
    var on by remember { mutableStateOf(RingService.running) }
    LaunchedEffect(Unit) { while (true) { on = RingService.running; kotlinx.coroutines.delay(500) } }
    if (!on) return
    fun send(action: String, minutes: Int = 0) {
        c.startService(Intent(c, RingService::class.java).setAction(action).putExtra("minutes", minutes))
    }
    Block {
        Title(if (RingService.sleeping) "Bonne nuit" else "Séance en cours")
        Main("Arrêter") { send("STOP") }
        if (!RingService.sleeping) {
            Choices(listOf("+5 min", "+10 min", "+15 min"), -1) { send("SNOOZE", (it + 1) * 5) }
            Second("Couper le son, garder la lumière") { send("MUTE") }
        }
    }
}

private fun relative(wake: ZonedDateTime): String {
    val now = ZonedDateTime.now()
    val days = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), wake.toLocalDate())
    val left = Duration.between(now, wake)
    return when {
        left.toHours() < 16 -> "Dans ${left.toHours()} h ${left.toMinutesPart()} min"
        days == 1L -> "Demain"
        else -> "Dans $days jours"
    }
}

@Composable private fun Home(edit: (JSONObject?) -> Unit) {
    val c = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val all = remember(tick) { c.alarms() }
    val found = all.mapNotNull { o -> o.toAlarm().occurrences(ZonedDateTime.now()).firstOrNull()?.let { o to it } }
        .minByOrNull { it.second.begin.toInstant() }
    fun change(id: Long, action: (JSONObject) -> Unit) {
        val list = c.alarms()
        val a = list.first { it.getLong("id") == id }
        action(a); c.store(list); c.plan(a); tick++
    }
    if (found == null) Title("Aucun réveil prévu")
    else {
        val (o, next) = found
        val date = next.wake.toLocalDate().toString()
        Muted("${next.wake.format(dayName)}, ${o.getString("name")}")
        Big(o.getString("time"), 96)
        Text(relative(next.wake), color = MaterialTheme.colorScheme.primary)
        Timeline(o)
        if (o.optString("ask").isNotEmpty() && o.optString("ok") != date)
            Main("Oui, réveillez-moi") { change(o.getLong("id")) { it.put("ok", date) } }
        Second("Modifier ce réveil") { edit(JSONObject(o.toString())) }
        Second("Ne pas sonner ce jour-là") {
            change(o.getLong("id")) { it.put("cancelled", (it.optJSONArray("cancelled") ?: org.json.JSONArray()).put(date)) }
        }
    }
    all.forEach { o ->
        val off = o.optJSONArray("cancelled") ?: org.json.JSONArray()
        (0 until off.length()).map { LocalDate.parse(off.getString(it)) }.filter { it >= LocalDate.now() }.forEach { day ->
            Block {
                Muted("${o.getString("name")} ne sonnera pas ${day.format(dayName)}")
                TextButton({ change(o.getLong("id")) { a ->
                    val kept = org.json.JSONArray()
                    for (k in 0 until off.length()) if (off.getString(k) != day.toString()) kept.put(off.getString(k))
                    a.put("cancelled", kept)
                } }) { Text("Rétablir ce réveil") }
            }
        }
    }
    if (found == null) Main("Créer ou gérer un réveil") { edit(null) }
    if (c.prefs.contains("hueKey")) Second("Éteindre les lampes") { c.lightsOff(0) }
}

fun Context.save(o: JSONObject) {
    val all = alarms()
    if (!o.has("id")) o.put("id", (all.maxOfOrNull { it.getLong("id") } ?: 0L) + 1)
    all.removeAll { it.getLong("id") == o.getLong("id") }
    o.put("date", o.dated().getString("date"))
    all.add(o); store(all); plan(o)
}

private fun daysText(mask: Int) = when (mask) {
    0 -> "Une seule fois"; 31 -> "En semaine"; 96 -> "Le week-end"; 127 -> "Tous les jours"
    else -> listOf("lun", "mar", "mer", "jeu", "ven", "sam", "dim").filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(" ")
}

@Composable private fun Alarms(edit: (JSONObject) -> Unit) {
    val c = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { c.alarms().sortedBy { it.getString("time") } }
    Title("Mes réveils")
    list.forEach { o ->
        Column(Modifier.fillMaxWidth().clickable { edit(JSONObject(o.toString())) }) {
            Row(Modifier.padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Big(o.getString("time"), 48)
                    Text("${o.getString("name")}, ${daysText(o.getInt("days")).lowercase()}", fontWeight = FontWeight.Bold)
                    Muted((if (o.lightMinutes() > 0) "Lumière dès ${o.clock(o.lightMinutes())}\n" else "") + (if (o.soundMinutes() > 0) "Son dès ${o.clock(o.soundMinutes())}" else "Sans son"))
                }
                Switch(o.optBoolean("on", true), { c.save(o.put("on", it)); tick++ })
            }
            HorizontalDivider()
        }
    }
    if (conflicts(list.map { it.toAlarm() }, ZonedDateTime.now()).isNotEmpty()) Muted("Deux réveils se chevauchent. Décalez l’un des deux.")
    Main("Nouveau réveil") {
        edit(JSONObject().put("name", "Réveil").put("time", "07:00").put("days", 31).put("on", true).put("from", 2.0)
            .put("to", 65.0).put("min", 20.0).put("lmin", 30.0).put("sound", "vagues").put("ask", "20:00"))
    }
}

/** Un bloc aux limites visibles : tout ce qu'il contient va ensemble. */
@Composable fun Block(content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }

@Composable fun Stepper(label: String, value: Int, set: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton({ set((value - if (value > 10) 5 else 1).coerceAtLeast(1)) }) { Text("−") }
        Text("$value min", Modifier.padding(horizontal = 12.dp), fontWeight = FontWeight.Bold)
        OutlinedButton({ set((value + if (value >= 10) 5 else 1).coerceAtMost(60)) }) { Text("+") }
    }

@Composable fun Level(label: String, value: Float, set: (Float) -> Unit) {
    val word = when { value < 10 -> "à peine audible ou visible"; value < 40 -> "doux"; value < 70 -> "moyen"; else -> "fort" }
    Text("$label : ${value.roundToInt()} %, $word")
    Slider(value, set, valueRange = 1f..100f)
}

@Composable fun Choices(labels: List<String>, selected: Int, set: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, t ->
            if (i == selected) Button({ set(i) }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text(t) }
            else OutlinedButton({ set(i) }, Modifier.weight(1f), contentPadding = PaddingValues(4.dp)) { Text(t) }
        }
    }

@Composable private fun Editor(o: JSONObject, done: () -> Unit) {
    val c = LocalContext.current
    var d by remember { mutableStateOf(JSONObject(o.toString())) }
    var advanced by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    fun set(k: String, v: Any) { d = JSONObject(d.toString()).put(k, v) }
    fun pick(initial: String, result: (String) -> Unit) {
        val t = LocalTime.parse(initial)
        TimePickerDialog(c, { _, h, m -> result(LocalTime.of(h, m).toString()) }, t.hour, t.minute, true).show()
    }
    val days = d.getInt("days")
    val snd = d.optBoolean("snd", true)
    val light = d.optBoolean("light", true)
    val sound = d.getDouble("min").toInt()
    val lmin = d.optDouble("lmin", sound.toDouble()).toInt()
    val ask = d.optString("ask")
    val curves = listOf("Régulière", "En douceur", "Sur la fin")
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TextButton(done) { Text("Annuler") }
            Muted("Debout à (touchez pour changer)")
            Box(Modifier.clickable { pick(d.getString("time")) { set("time", it) } }) { Big(d.getString("time"), 80) }
            Block {
                Choices(listOf("Semaine", "Week-end", "Tous"), listOf(31, 96, 127).indexOf(days)) { set("days", listOf(31, 96, 127)[it]) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    "LMMJVSD".forEachIndexed { i, letter ->
                        val on = days and (1 shl i) != 0
                        Box(Modifier.size(36.dp).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                            .clickable { set("days", days xor (1 shl i)) }, Alignment.Center) {
                            Text(letter.toString(), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            Block {
                Toggle("Son", snd) { set("snd", it) }
                if (snd) {
                    TextButton({ choosing = !choosing }) { Text(c.soundLabel(d.getString("sound")) + if (choosing) " (fermer)" else " (changer)") }
                    if (choosing) SoundList(d.getString("sound")) { set("sound", it) }
                }
            }
            Block {
                Toggle("Lumière", light) { set("light", it) }
                Muted("Lever de soleil sur vos lampes")
            }
            Text("Commencer combien de temps avant ?")
            Choices(listOf("10", "20", "30", "45"), if (sound == lmin) listOf(10, 20, 30, 45).indexOf(sound) else -1) {
                val v = listOf(10, 20, 30, 45)[it]
                d = JSONObject(d.toString()).put("min", v).put("lmin", v)
            }
            Timeline(d)
            Second(if (advanced) "Masquer les réglages avancés" else "Réglages avancés") { advanced = !advanced }
            if (advanced) {
                if (snd) Block {
                    Title("Son")
                    Stepper("Montée", sound) { set("min", it) }
                    Level("Volume au début", d.getDouble("from").toFloat()) { set("from", it.roundToInt()) }
                    Level("Volume à la fin", d.getDouble("to").toFloat()) { set("to", it.roundToInt()) }
                    Choices(curves, d.optInt("curve", 0)) { set("curve", it) }
                    Stepper("Continue après l’heure", d.optInt("tail", 5)) { set("tail", it) }
                }
                if (light) Block {
                    Title("Lumière")
                    Stepper("Montée", lmin) { set("lmin", it) }
                    Level("Luminosité à la fin", d.optDouble("bright", 80.0).toFloat()) { set("bright", it.roundToInt()) }
                    Choices(curves, d.optInt("lcurve", 1)) { set("lcurve", it) }
                    Text("Après la séance")
                    val offs = listOf(-1, 0, 15, 30)
                    Choices(listOf("Allumée", "Éteinte", "15 min", "30 min"), offs.indexOf(d.optInt("off", -1))) { set("off", offs[it]) }
                }
                Block {
                    OutlinedTextField(d.getString("name"), { set("name", it) }, Modifier.fillMaxWidth(), label = { Text("Nom") })
                    Toggle("Ne pas sonner les jours fériés", d.optBoolean("holidays")) { set("holidays", it) }
                    Toggle("Me demander la veille", ask.isNotEmpty()) { set("ask", if (it) "20:00" else "") }
                    if (ask.isNotEmpty()) Second("Question à $ask") { pick(ask) { set("ask", it) } }
                }
            }
            if (o.has("id")) TextButton({
                c.cancelPlan(o); c.store(c.alarms().filter { it.getLong("id") != o.getLong("id") }); done()
            }) { Text("Supprimer ce réveil") }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (!snd && !light) Muted("Activez au moins le son ou la lumière.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ c.preview(d.dated()) }, Modifier.weight(1f).height(52.dp), enabled = snd || light) { Text("Aperçu 1 min") }
                Button({ c.save(d.put("on", true)); done() }, Modifier.weight(1f).height(52.dp), enabled = snd || light) { Text("Enregistrer") }
            }
        }
    }
}
