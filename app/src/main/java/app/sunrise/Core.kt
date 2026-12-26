package app.sunrise

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// Tout est en stockage "device protected" : lisible avant le premier déverrouillage.
val Context.safe: Context get() = createDeviceProtectedStorageContext()
val Context.prefs get() = safe.getSharedPreferences("p", Context.MODE_PRIVATE)
fun Context.logFile() = File(safe.filesDir, "journal.txt")
fun Context.log(msg: String) =
    logFile().appendText(SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(Date()) + "  " + msg + "\n")

/** Pourcentage perçu vers gain : 100 % = 0 dB, 1 % ≈ -50 dB, 0 % = silence. */
fun gain(percent: Float) = if (percent <= 0f) 0f else 10f.pow((percent - 100f) * 0.5f / 20f)

fun Context.schedule(at: Long) {
    val am = getSystemService(AlarmManager::class.java)
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val fire = PendingIntent.getBroadcast(this, 1, Intent(this, AlarmReceiver::class.java), flags)
    val show = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), flags)
    am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire)
    prefs.edit().putLong("at", at).apply()
}

fun Context.cancelAlarm() {
    val fire = PendingIntent.getBroadcast(this, 1, Intent(this, AlarmReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    getSystemService(AlarmManager::class.java).cancel(fire)
    prefs.edit().remove("at").apply()
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val late = (System.currentTimeMillis() - c.prefs.getLong("at", System.currentTimeMillis())) / 1000
        c.prefs.edit().remove("at").apply()
        c.log("Alarme reçue, écart $late s")
        c.startForegroundService(Intent(c, RingService::class.java))
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val at = c.prefs.getLong("at", 0)
        c.log("Système : ${i.action?.substringAfterLast('.')}")
        if (at > System.currentTimeMillis()) { c.schedule(at); c.log("Alarme reprogrammée") }
        else if (at > 0) { c.log("Alarme MANQUÉE"); c.prefs.edit().remove("at").apply() }
    }
}

/** Vagues synthétiques (bruit filtré), 20 s en boucle : aucun problème de licence. */
fun Context.waves(): File {
    val f = File(safe.filesDir, "vagues.wav")
    if (f.exists()) return f
    val rate = 22050
    val n = rate * 20
    val buf = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    buf.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16)
    buf.putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    buf.put("data".toByteArray()).putInt(n * 2)
    var low = 0f
    for (i in 0 until n) {
        low += 0.12f * (Random.nextFloat() * 2 - 1 - low)
        val swell = 0.15 + 0.85 * sin(PI * i / (rate * 10.0)).pow(2.0)
        buf.putShort((low * swell * 90000).toInt().coerceIn(-32767, 32767).toShort())
    }
    f.writeBytes(buf.array())
    return f
}
