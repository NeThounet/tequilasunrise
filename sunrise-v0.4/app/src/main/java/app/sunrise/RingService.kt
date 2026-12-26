package app.sunrise

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*

class RingService : Service() {
    private var lights: Thread? = null
    private var player: MediaPlayer? = null
    private var lock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "STOP") { log("Arrêt demandé"); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ring", "Réveil", NotificationManager.IMPORTANCE_HIGH)
            .apply { setSound(null, null) })
        val im = PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), im)
        val stop = PendingIntent.getService(this, 4, Intent(this, RingService::class.java).setAction("STOP"), im)
        val notif = Notification.Builder(this, "ring")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("SUNRISE").setContentText(i?.getStringExtra("name") ?: "Réveil en cours")
            .setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(open, true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build())
            .build()
        startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        lights?.interrupt()
        if (i?.getBooleanExtra("light", false) == true) {
            val ms = (i.getFloatExtra("min", 20f) * 60_000).toLong()
            val level = i.getFloatExtra("bright", 80f)
            lights = Thread { hueRamp(ms, level) }.also { it.start() }
        }
        try { play(i) } catch (e: Exception) { log("ERREUR audio : $e") }
        return START_NOT_STICKY
    }

    private fun play(i: Intent?) {
        handler.removeCallbacksAndMessages(null)
        player?.release()
        lock?.takeIf { it.isHeld }?.release()
        val from = (i?.getFloatExtra("from", 2f) ?: 2f)
        val to = (i?.getFloatExtra("to", 65f) ?: 65f)
        val duration = ((i?.getFloatExtra("min", 20f) ?: 20f) * 60_000).toLong().coerceAtLeast(1000)
        lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sunrise:ring")
            .apply { acquire(duration + 360_000) }

        // Volume d'alarme au maximum comme référence, puis restauré à l'arrêt.
        val am = getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (!prefs.contains("oldVolume"))
            prefs.edit().putInt("oldVolume", am.getStreamVolume(AudioManager.STREAM_ALARM)).apply()
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0) } catch (e: SecurityException) { log("Volume refusé : $e") }
        log("Volume alarme : ${am.getStreamVolume(AudioManager.STREAM_ALARM)}/$max")

        val file = soundFile(i?.getStringExtra("sound") ?: "vagues")
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setDataSource(file.path)
            setWakeMode(this@RingService, PowerManager.PARTIAL_WAKE_LOCK)
            isLooping = true
            prepare()
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { setPreferredDevice(it) }
            setVolume(gain(from), gain(from))
            start()
        }
        log("Lecture : $from % vers $to % en ${duration / 1000} s")

        val t0 = SystemClock.elapsedRealtime()
        var nextLog = 60_000L
        handler.post(object : Runnable {
            override fun run() {
                val t = SystemClock.elapsedRealtime() - t0
                val p = from + (to - from) * (t.toFloat() / duration).coerceAtMost(1f)
                player?.setVolume(gain(p), gain(p))
                if (t >= nextLog) { log("t=${t / 1000} s, ${p.toInt()} %, joue=${player?.isPlaying}"); nextLog += 60_000 }
                if (t < duration + 300_000) handler.postDelayed(this, 50) else { log("Fin automatique"); stopSelf() }
            }
        })
    }

    override fun onDestroy() {
        lights?.interrupt()
        handler.removeCallbacksAndMessages(null)
        player?.release(); player = null
        val old = prefs.getInt("oldVolume", -1)
        if (old >= 0) {
            getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, old, 0)
            prefs.edit().remove("oldVolume").apply()
        }
        lock?.takeIf { it.isHeld }?.release()
    }
}
