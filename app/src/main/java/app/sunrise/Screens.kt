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
