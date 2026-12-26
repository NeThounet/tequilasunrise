package app.sunrise

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*

class RingService : Service() {
    companion object { @Volatile var running = false; @Volatile var sleeping = false }
    private var offAfter = -1

    private var player: MediaPlayer? = null
    private var lights: Thread? = null
    private var lock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var muted = false
    private var pausedUntil = 0L
    private var extra = 0L

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "STOP" -> { log("Arrêt demandé"); stopSelf() }
            "MUTE" -> { muted = true; player?.pause(); log("Son coupé, lumière maintenue") }
            "SNOOZE" -> {
                val ms = i.getIntExtra("minutes", 10) * 60_000L
                pausedUntil = SystemClock.elapsedRealtime() + ms
                extra += ms
                player?.pause()
                lock?.acquire(ms + 3_600_000)
                log("Reporté de ${ms / 60_000} min")
            }
            else -> start(i)
        }
        if (!running) stopSelf()
        return START_NOT_STICKY
    }

    private fun command(action: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, RingService::class.java).setAction(action).putExtra("minutes", 10), PendingIntent.FLAG_IMMUTABLE)

    private fun start(i: Intent?) {
        release()
        running = true
        sleeping = i?.getBooleanExtra("sleep", false) == true
        lightsOff(-1)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ring", "Réveil", NotificationManager.IMPORTANCE_HIGH)
            .apply { setSound(null, null) })
        val open = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "ring")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("SUNRISE").setContentText(i?.getStringExtra("name") ?: "Réveil en cours").setSubText(if (sleeping) "Endormissement" else "Réveil")
            .setCategory(Notification.CATEGORY_ALARM).setFullScreenIntent(open, true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Arrêter", command("STOP", 4)).build())
            .addAction(Notification.Action.Builder(null, "Reporter 10 min", command("SNOOZE", 5)).build())
            .build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)

        val from = i?.getFloatExtra("from", 2f) ?: 2f
        val to = i?.getFloatExtra("to", 65f) ?: 65f
        val curve = i?.getIntExtra("curve", 0) ?: 0
        val withLight = i?.getBooleanExtra("light", false) == true
        val hasSound = i?.getBooleanExtra("snd", true) != false
        val sound = if (hasSound) ((i?.getFloatExtra("min", 20f) ?: 20f) * 60_000).toLong().coerceAtLeast(1000) else 0L
        val tail = if (sleeping) 0L else (i?.getIntExtra("tail", 5) ?: 5) * 60_000L
        offAfter = if (!withLight) -1 else if (sleeping) 0 else i!!.getIntExtra("off", -1)
        val reverse = sleeping
        val light = if (withLight) ((i!!.getFloatExtra("lmin", 30f)) * 60_000).toLong().coerceAtLeast(1000) else 0L
        val total = maxOf(sound, light, 1000L)
        val offset = if (reverse) 0L else total - sound
        lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sunrise:ring")
            .apply { setReferenceCounted(false); acquire(total + 3_600_000) }

        if (withLight) {
            val bright = i!!.getFloatExtra("bright", 80f)
            val kind = i.getIntExtra("lcurve", 1)
            lights = Thread {
                try { Thread.sleep(if (reverse) 0L else total - light); hueRamp(light, bright, kind, reverse) } catch (_: InterruptedException) { }
            }.also { it.start() }
        }
        if (hasSound) try { player = prepare(i?.getStringExtra("sound") ?: "vagues") } catch (e: Exception) { log("ERREUR audio : $e") }
        log("Réveil : son ${sound / 1000} s, lumière ${light / 1000} s")

        val t0 = SystemClock.elapsedRealtime()
        var nextLog = 0L
        handler.post(object : Runnable {
            override fun run() {
                val now = SystemClock.elapsedRealtime()
                val t = now - t0
                val f = ((t - offset).toFloat() / sound.coerceAtLeast(1)).coerceIn(0f, 1f)
                val p = from + (to - from) * shape(f, curve)
                player?.let {
                    it.setVolume(gain(p), gain(p))
                    if (!muted && now >= pausedUntil && t >= offset && !it.isPlaying) it.start()
                }
                if (t >= nextLog) { log("t=${t / 1000} s, ${p.toInt()} %, joue=${player?.isPlaying}"); nextLog += 60_000 }
                if (t < total + tail + extra) handler.postDelayed(this, 50) else { log("Fin automatique"); stopSelf() }
            }
        })
    }

    private fun prepare(kind: String): MediaPlayer {
        val am = getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        if (!prefs.contains("oldVolume"))
            prefs.edit().putInt("oldVolume", am.getStreamVolume(AudioManager.STREAM_ALARM)).apply()
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0) } catch (e: SecurityException) { log("Volume refusé : $e") }
        log("Volume alarme : ${am.getStreamVolume(AudioManager.STREAM_ALARM)}/$max")
        return MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setDataSource(soundFile(kind).path)
            setWakeMode(this@RingService, PowerManager.PARTIAL_WAKE_LOCK)
            isLooping = true
            prepare()
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { setPreferredDevice(it) }
        }
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        lights?.interrupt()
        player?.release(); player = null
        lock?.takeIf { it.isHeld }?.release()
        muted = false; pausedUntil = 0; extra = 0
    }

    override fun onDestroy() {
        running = false
        if (offAfter >= 0) lightsOff(offAfter)
        release()
        val old = prefs.getInt("oldVolume", -1)
        if (old >= 0) {
            getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, old, 0)
            prefs.edit().remove("oldVolume").apply()
        }
    }
}
