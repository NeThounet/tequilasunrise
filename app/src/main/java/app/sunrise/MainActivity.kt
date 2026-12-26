package app.sunrise

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.view.WindowInsets
import android.widget.*
import java.io.File

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 48) }
        fun text(t: String) = TextView(this).apply { text = t; textSize = 16f; box.addView(this) }
        fun field(label: String, key: String, def: Float): EditText {
            text(label)
            return EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(prefs.getFloat(key, def).toString()); box.addView(this)
            }
        }
        fun button(label: String, action: () -> Unit) =
            box.addView(Button(this).apply { text = label; setOnClickListener { action() } })

        val from = field("Volume de départ (%)", "from", 2f)
        val to = field("Volume d’arrivée (%)", "to", 65f)
        val min = field("Durée de la montée (minutes)", "min", 20f)
        val delay = field("Démarrage dans (minutes)", "delay", 2f)
        fun num(e: EditText, def: Float) = e.text.toString().replace(',', '.').toFloatOrNull() ?: def
        fun save() {
            val a = num(from, 2f).coerceIn(0f, 100f)
            val b = num(to, 65f).coerceIn(0f, 100f)
            val d = num(min, 20f).coerceAtLeast(0.1f)
            prefs.edit().putFloat("from", a).putFloat("to", b).putFloat("min", d)
                .putFloat("delay", num(delay, 2f)).apply()
            log("Réglage : %.1f %% par minute".format((b - a) / d))
        }

        button("Tester maintenant") { save(); startForegroundService(Intent(this, RingService::class.java)); refresh() }
        button("Programmer") {
            save()
            schedule(System.currentTimeMillis() + (num(delay, 2f) * 60_000).toLong())
            log("Alarme programmée"); refresh()
        }
        button("Arrêter / annuler") { cancelAlarm(); stopService(Intent(this, RingService::class.java)); log("Arrêt"); refresh() }
        button("Choisir un son") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 1)
        }
        button("Revenir aux vagues") { File(safe.filesDir, "son").delete(); log("Son : vagues"); refresh() }
        button("Autoriser la batterie sans restriction") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        button("Actualiser le journal") { refresh() }
        status = text("")
        status.setTextIsSelectable(true)

        val scroll = ScrollView(this).apply { addView(box) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        setContentView(scroll)
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        val at = prefs.getLong("at", 0)
        val next = if (at > 0) "Prochaine alarme : " + DateFormat.format("HH:mm:ss", at) else "Aucune alarme"
        val journal = if (logFile().exists()) logFile().readLines().takeLast(40).reversed().joinToString("\n") else ""
        status.text = "$next\n\n$journal"
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data ?: return
        contentResolver.openInputStream(uri)?.use { input ->
            File(safe.filesDir, "son").outputStream().use { input.copyTo(it) }
        }
        log("Son importé"); refresh()
    }
}
