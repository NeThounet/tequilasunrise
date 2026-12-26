package app.sunrise

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.sunrise.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.time.*
import java.util.Date
import java.util.Locale
import kotlin.math.pow

val Context.safe: Context get() = createDeviceProtectedStorageContext()
val Context.prefs get() = safe.getSharedPreferences("p", Context.MODE_PRIVATE)
fun Context.logFile() = File(safe.filesDir, "journal.txt")
fun Context.log(msg: String) =
    logFile().appendText(SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(Date()) + "  " + msg + "\n")
/** Courbes : 0 linéaire, 1 douce, 2 accélérée à la fin. */
fun shape(f: Float, kind: Int) = when (kind) { 1 -> f * f * (3 - 2 * f); 2 -> f * f * f; else -> f }

fun JSONObject.lightMinutes() = if (optBoolean("light", true)) optDouble("lmin", getDouble("min")) else 0.0
fun JSONObject.soundMinutes() = if (optBoolean("snd", true)) getDouble("min") else 0.0
fun JSONObject.lead() = maxOf(soundMinutes(), lightMinutes(), 1.0)

fun gain(percent: Float) = if (percent <= 0f) 0f else 10f.pow((percent - 100f) * 0.5f / 20f)

fun Context.alarms(): MutableList<JSONObject> {
    val a = JSONArray(prefs.getString("alarms", "[]"))
    return MutableList(a.length()) { a.getJSONObject(it) }
}
fun Context.store(list: List<JSONObject>) { prefs.edit().putString("alarms", JSONArray(list).toString()).commit() }

fun JSONObject.toAlarm(): Alarm {
    val c = optJSONArray("cancelled") ?: JSONArray()
    return Alarm(
        id = getLong("id"), name = getString("name"), time = LocalTime.parse(getString("time")),
        days = DayOfWeek.entries.filter { getInt("days") and (1 shl it.ordinal) != 0 }.toSet(),
        date = if (getInt("days") == 0) LocalDate.parse(getString("date")) else null,
        enabled = optBoolean("on", true), pausedUntil = optString("pause").ifEmpty { null }?.let { LocalDate.parse(it) }, skipHolidays = optBoolean("holidays"),
        cancelled = (0 until c.length()).map { LocalDate.parse(c.getString(it)) }.toSet(),
        leadMinutes = lead().toLong().coerceAtLeast(1),
    )
}

fun JSONObject.ring(c: Context) = Intent(c, RingService::class.java)
    .putExtra("name", getString("name")).putExtra("sound", getString("sound"))
    .putExtra("from", getDouble("from").toFloat()).putExtra("to", getDouble("to").toFloat())
    .putExtra("min", getDouble("min").toFloat())
    .putExtra("snd", optBoolean("snd", true)).putExtra("tail", optInt("tail", 5)).putExtra("off", optInt("off", -1))
    .putExtra("light", optBoolean("light", true)).putExtra("lmin", optDouble("lmin", getDouble("min")).toFloat())
    .putExtra("curve", optInt("curve", 0)).putExtra("lcurve", optInt("lcurve", 1)).putExtra("bright", optDouble("bright", 80.0).toFloat())

private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

private fun Context.broadcast(cls: Class<*>, code: Long, id: Long, date: String = "", yes: Boolean = false) =
    PendingIntent.getBroadcast(this, code.toInt(),
        Intent(this, cls).putExtra("id", id).putExtra("date", date).putExtra("yes", yes), FLAGS)

/** Annule puis repose l'alarme et la question du prochain réveil. */
fun Context.plan(o: JSONObject, after: ZonedDateTime = ZonedDateTime.now()) {
    val am = getSystemService(AlarmManager::class.java)
    val id = o.getLong("id")
    am.cancel(broadcast(AlarmReceiver::class.java, id * 10 + 1, id))
    am.cancel(broadcast(AskReceiver::class.java, id * 10 + 2, id))
    prefs.edit().remove("next$id").apply()
    val next = o.toAlarm().occurrences(after).firstOrNull() ?: return
    val at = next.begin.toInstant().toEpochMilli()
    val show = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), FLAGS)
    am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), broadcast(AlarmReceiver::class.java, id * 10 + 1, id))
    prefs.edit().putLong("next$id", at).apply()
    val ask = o.optString("ask")
    if (ask.isNotEmpty()) {
        val t = askTime(next, Ask.DayBefore(LocalTime.parse(ask)))?.toInstant()?.toEpochMilli()
        if (t != null && t > System.currentTimeMillis()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t,
            broadcast(AskReceiver::class.java, id * 10 + 2, id, next.wake.toLocalDate().toString()))
    }
}

fun Context.cancelPlan(o: JSONObject) = plan(JSONObject(o.toString()).put("on", false))

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val o = c.alarms().find { it.getLong("id") == i.getLongExtra("id", 0) } ?: return
        c.log("Alarme : ${o.getString("name")}")
        c.getSystemService(NotificationManager::class.java).cancel(100 + o.getInt("id"))
        c.startForegroundService(o.ring(c))
        c.plan(o, ZonedDateTime.now().plusSeconds(30))
    }
}

class AskReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("id", 0)
        val date = i.getStringExtra("date") ?: return
        val o = c.alarms().find { it.getLong("id") == id } ?: return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ask", "Confirmation", NotificationManager.IMPORTANCE_HIGH))
        fun action(label: String, yes: Boolean) = Notification.Action.Builder(null, label,
            c.broadcast(AnswerReceiver::class.java, id * 10 + if (yes) 3 else 4, id, date, yes)).build()
        nm.notify(100 + id.toInt(), Notification.Builder(c, "ask")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Réveil demain à ${o.getString("time")}")
            .setContentText("On le maintient ? Sans réponse, il sonnera.")
            .addAction(action("Maintenir", true)).addAction(action("Annuler", false)).build())
        c.log("Question envoyée : ${o.getString("name")}")
    }
}

class AnswerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("id", 0)
        val list = c.alarms()
        val o = list.find { it.getLong("id") == id } ?: return
        c.getSystemService(NotificationManager::class.java).cancel(100 + id.toInt())
        if (i.getBooleanExtra("yes", false)) { o.put("ok", i.getStringExtra("date")); c.store(list); c.log("Confirmé : ${o.getString("name")}"); return }
        val cancelled = o.optJSONArray("cancelled") ?: JSONArray()
        o.put("cancelled", cancelled.put(i.getStringExtra("date")))
        c.store(list); c.plan(o)
        c.log("Annulé pour le ${i.getStringExtra("date")} : ${o.getString("name")}")
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        c.log("Système : ${i.action?.substringAfterLast('.')}")
        c.alarms().forEach { o ->
            val old = c.prefs.getLong("next" + o.getLong("id"), 0)
            val booted = i.action?.endsWith("BOOT_COMPLETED") == true
            if (booted && old in 1..System.currentTimeMillis()) c.log("MANQUÉ : ${o.getString("name")}")
            c.plan(o)
        }
    }
}

/** Extinction des lampes après la séance ; une valeur négative annule. */
fun Context.lightsOff(minutes: Int) {
    val am = getSystemService(AlarmManager::class.java)
    val pi = PendingIntent.getBroadcast(this, 9000, Intent(this, LightsOffReceiver::class.java), FLAGS)
    if (minutes < 0) am.cancel(pi)
    else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + maxOf(minutes * 60_000L, 2000L), pi)
}

class LightsOffReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        Thread {
            runCatching { c.hueChosen().forEach { c.hueSwitch(it, false, 1) } }.onFailure { c.log("Hue : ${it.message}") }
            pending.finish()
        }.start()
    }
}
