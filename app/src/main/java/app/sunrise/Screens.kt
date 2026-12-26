package app.sunrise

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import org.json.JSONObject

private val good = Color(0xFF2E7D5B)

@Composable private fun Status(ok: Boolean, title: String, detail: String) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(if (ok) good else MaterialTheme.colorScheme.primary, CircleShape))
        Column(Modifier.padding(start = 14.dp)) { Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp); Muted(detail) }
    }

@Composable fun Lights() {
    val c = LocalContext.current
    val ui = rememberCoroutineScope()
    var paired by remember { mutableStateOf(c.prefs.contains("hueKey")) }
    var ip by remember { mutableStateOf(c.prefs.getString("hueIp", "")!!) }
    var lamps by remember { mutableStateOf(emptyList<Lamp>()) }
    var chosen by remember { mutableStateOf(c.hueChosen()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Lamp?>(null) }
    var forgetting by remember { mutableStateOf(false) }
    fun run(action: () -> Unit = {}) {
        ui.launch {
            busy = true
            val result = withContext(Dispatchers.IO) { runCatching { action(); if (c.prefs.contains("hueKey")) c.hueState() else emptyList() } }
            result.onSuccess { lamps = it; online = true }.onFailure { online = false; message = "Le pont ne répond pas : ${it.message}" }
            paired = c.prefs.contains("hueKey")
            busy = false
        }
    }
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) run() else message = "Autorisez l’accès au réseau local dans les réglages Android."
    }
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 37) allow.launch("android.permission.ACCESS_LOCAL_NETWORK") else run() }

    Title("Lumières")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (!paired) {
        Status(false, "Aucun pont connecté", "Le téléphone doit être sur le même Wi-Fi que le pont.")
        Text("1. Trouver le pont", fontWeight = FontWeight.Bold)
        Second("Chercher sur le Wi-Fi") { message = "Recherche…"; c.hueFind { ui.launch { ip = it; message = "Pont trouvé" } } }
        OutlinedTextField(ip, { ip = it }, Modifier.fillMaxWidth(), label = { Text("Adresse IP du pont") })
        Text("2. Appuyer sur le bouton rond du pont", fontWeight = FontWeight.Bold)
        Text("3. Se connecter", fontWeight = FontWeight.Bold)
        Main("Connecter") { run { message = c.huePair(ip) } }
        if (message.isNotEmpty()) Muted(message)
        return
    }
    Status(online, if (online) "Pont connecté" else "Pont injoignable",
        "Wi-Fi local, adresse $ip. ${lamps.count { it.id in chosen }} lampe(s) sur ${lamps.size} au réveil.")
    if (!online && message.isNotEmpty()) Muted(message)
    Second("Actualiser") { run() }
    HorizontalDivider()
    lamps.forEach { lamp ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { open = if (open == lamp.id) "" else lamp.id }.padding(vertical = 8.dp)) {
                Text(lamp.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Muted(if (!lamp.reachable) "Injoignable : vérifiez son alimentation" else if (lamp.on) "Allumée à ${lamp.level} %" else "Éteinte")
                Text(if (open == lamp.id) "Fermer" else "Gérer", color = MaterialTheme.colorScheme.primary)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Switch(lamp.id in chosen, { on ->
                    chosen = if (on) chosen + lamp.id else chosen - lamp.id
                    c.prefs.edit().putStringSet("hueLights", chosen).apply()
                })
                Muted("Au réveil")
            }
        }
        if (open == lamp.id) {
            var level by remember(lamp) { mutableFloatStateOf(lamp.level.coerceAtLeast(1).toFloat()) }
            Toggle("Allumée maintenant", lamp.on) { on -> run { c.hueSwitch(lamp.id, on, level.roundToInt()) } }
            Text("Luminosité : ${level.roundToInt()} %")
            Slider(level, { level = it }, valueRange = 1f..100f,
                onValueChangeFinished = { run { c.hueSwitch(lamp.id, true, level.roundToInt()) } })
            Second("Faire clignoter pour la repérer") { run { c.hueBlink(lamp.device) } }
            Second("Renommer") { renaming = lamp }
        }
        HorizontalDivider()
    }
    Text("Le pont", fontWeight = FontWeight.Bold)
    OutlinedTextField(ip, { ip = it }, Modifier.fillMaxWidth(), label = { Text("Adresse IP") })
    Second("Utiliser cette adresse") { c.prefs.edit().putString("hueIp", ip.trim()).apply(); run() }
    TextButton({ forgetting = true }) { Text("Oublier ce pont") }

    renaming?.let { lamp ->
        var name by remember(lamp) { mutableStateOf(lamp.name) }
        AlertDialog(onDismissRequest = { renaming = null }, title = { Text("Renommer la lampe") },
            text = { OutlinedTextField(name, { name = it }) },
            confirmButton = { TextButton({ renaming = null; run { c.hueRename(lamp.device, name) } }) { Text("Renommer") } },
            dismissButton = { TextButton({ renaming = null }) { Text("Annuler") } })
    }
    if (forgetting) AlertDialog(onDismissRequest = { forgetting = false }, title = { Text("Oublier ce pont ?") },
        text = { Text("Les réveils gardent le son, mais n’allumeront plus les lampes.") },
        confirmButton = { TextButton({ forgetting = false; c.hueForget(); paired = false; ip = ""; lamps = emptyList() }) { Text("Oublier") } },
        dismissButton = { TextButton({ forgetting = false }) { Text("Annuler") } })
}

@Composable fun Options() {
    val c = LocalContext.current
    var journal by remember { mutableStateOf(false) }
    val battery = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    val notify = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    val exact = c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    val network = Build.VERSION.SDK_INT < 37 ||
        c.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") == PackageManager.PERMISSION_GRANTED
    val app = Uri.parse("package:${c.packageName}")
    Title("Réglages")
    Extras()
    Text("Fiabilité du réveil", fontWeight = FontWeight.Bold)
    listOf("Alarmes à l’heure exacte" to exact, "Notifications" to notify,
        "Batterie sans restriction" to battery, "Accès au réseau local" to network).forEach { (label, ok) ->
        Status(ok, label, if (ok) "En ordre" else "À autoriser")
        HorizontalDivider()
    }
    if (!battery) Main("Autoriser la batterie") {
        c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app))
    }
    Second("Ouvrir les réglages Android de SUNRISE") { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) }
    Muted("À vérifier à la main chez Samsung : ajoutez SUNRISE aux applications jamais mises en veille.")
    TextButton({ journal = !journal }) { Text(if (journal) "Masquer le journal" else "Voir le journal") }
    if (journal) Muted(if (c.logFile().exists()) c.logFile().readLines().takeLast(30).reversed().joinToString("\n") else "Vide")
}

/** Bibliothèque : écouter, mettre en favori, importer, supprimer. Sert aussi à choisir le son d'un réveil. */
@Composable fun SoundList(selected: String?, choose: (String) -> Unit) {
    val c = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(c.prefs.getStringSet("fav", emptySet())!!.toSet()) }
    val list = remember(tick, favorites) { c.sounds().sortedByDescending { it.first in favorites } }
    fun stop() { c.stopService(Intent(c, RingService::class.java)); playing = "" }
    DisposableEffect(Unit) { onDispose { if (playing.isNotEmpty()) c.stopService(Intent(c, RingService::class.java)) } }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = c.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Son ${System.currentTimeMillis()}"
            val target = java.io.File(c.library(), name.replace('/', '-'))
            c.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            tick++
            choose("lib:${target.name}")
        }
    }
    list.forEach { (id, label) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null) RadioButton(selected == id, { choose(id) })
            Text(label, Modifier.weight(1f).clickable { choose(id) }.padding(vertical = 12.dp), fontWeight = FontWeight.Bold)
            TextButton({
                favorites = if (id in favorites) favorites - id else favorites + id
                c.prefs.edit().putStringSet("fav", favorites).apply()
            }) { Text(if (id in favorites) "★" else "☆", fontSize = 20.sp) }
            TextButton({
                if (playing == id) stop() else {
                    playing = id
                    c.startForegroundService(Intent(c, RingService::class.java).putExtra("name", "Écoute : $label")
                        .putExtra("sound", id).putExtra("from", 50f).putExtra("to", 50f).putExtra("min", 1f))
                }
            }) { Text(if (playing == id) "Arrêter" else "Écouter") }
        }
        if (selected == null && id.startsWith("lib:")) TextButton({
            stop(); java.io.File(c.library(), id.removePrefix("lib:")).delete(); tick++
        }) { Text("Supprimer $label") }
        HorizontalDivider()
    }
    Second("Importer un fichier audio") { file.launch(arrayOf("audio/*")) }
}

/** L'inverse du réveil : la lumière et le son s'éteignent peu à peu. */
@Composable fun Sleep() {
    val c = LocalContext.current
    var minutes by remember { mutableIntStateOf(c.prefs.getInt("sMin", 30)) }
    var sound by remember { mutableStateOf(c.prefs.getString("sSound", "grillons")!!) }
    var snd by remember { mutableStateOf(true) }
    var light by remember { mutableStateOf(c.prefs.contains("hueKey")) }
    var volume by remember { mutableFloatStateOf(35f) }
    var bright by remember { mutableFloatStateOf(40f) }
    var choosing by remember { mutableStateOf(false) }
    Title("S’endormir")
    Muted("Tout diminue doucement, puis s’éteint.")
    Stepper("Durée", minutes) { minutes = it }
    Block {
        Toggle("Son", snd) { snd = it }
        if (snd) {
            TextButton({ choosing = !choosing }) { Text(c.soundLabel(sound) + if (choosing) " (fermer)" else " (changer)") }
            if (choosing) SoundList(sound) { sound = it }
            Level("Volume au début", volume) { volume = it }
        }
    }
    Block {
        Toggle("Lumière", light) { light = it }
        if (light) Level("Luminosité au début", bright) { bright = it }
    }
    Button({
        c.prefs.edit().putInt("sMin", minutes).putString("sSound", sound).apply()
        c.startForegroundService(Intent(c, RingService::class.java).putExtra("sleep", true).putExtra("name", "Bonne nuit")
            .putExtra("snd", snd).putExtra("sound", sound).putExtra("from", volume).putExtra("to", 0f)
            .putExtra("min", minutes.toFloat()).putExtra("light", light).putExtra("lmin", minutes.toFloat())
            .putExtra("bright", bright).putExtra("lcurve", 0))
    }, Modifier.fillMaxWidth().height(52.dp), enabled = snd || light) { Text("Commencer") }
}

/** Vacances et sauvegarde. */
@Composable fun Extras() {
    val c = LocalContext.current
    var message by remember { mutableStateOf("") }
    fun all(action: (org.json.JSONObject) -> Unit) {
        val list = c.alarms()
        list.forEach(action); c.store(list); list.forEach { c.plan(it) }
    }
    Block {
        Text("Vacances", fontWeight = FontWeight.Bold)
        Second("Suspendre les réveils jusqu’au…") {
            val today = java.time.LocalDate.now()
            android.app.DatePickerDialog(c, { _, y, m, day ->
                val until = java.time.LocalDate.of(y, m + 1, day).toString()
                all { it.put("pause", until) }; message = "Suspendus jusqu’au $until inclus"
            }, today.year, today.monthValue - 1, today.dayOfMonth).show()
        }
        Second("Reprendre maintenant") { all { it.remove("pause") }; message = "Réveils repris" }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) c.contentResolver.openOutputStream(uri)?.use {
            it.write(org.json.JSONArray(c.alarms()).toString().toByteArray()); message = "Réveils exportés"
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val a = org.json.JSONArray(c.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
            val list = List(a.length()) { a.getJSONObject(it) }
            list.forEach { it.toAlarm() }
            c.alarms().forEach { c.cancelPlan(it) }
            c.store(list); list.forEach { c.plan(it) }
            message = "Réveils restaurés"
        }.onFailure { message = "Fichier non reconnu" }
    }
    Block {
        Text("Sauvegarde des réveils", fontWeight = FontWeight.Bold)
        Second("Exporter") { export.launch("sunrise-reveils.json") }
        Second("Restaurer (remplace les réveils)") { load.launch(arrayOf("*/*")) }
    }
    if (message.isNotEmpty()) Muted(message)
}
