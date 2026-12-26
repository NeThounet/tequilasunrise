package app.sunrise

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Le certificat vu à l'appairage est mémorisé, puis exigé à chaque connexion. */
private fun Context.call(method: String, path: String, body: String? = null): String {
    val trust = object : X509TrustManager {
        override fun checkClientTrusted(c: Array<X509Certificate>, a: String) = Unit
        override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {
            val print = MessageDigest.getInstance("SHA-256").digest(c[0].encoded).joinToString("") { "%02x".format(it) }
            val known = prefs.getString("hueCert", null)
            if (known == null) prefs.edit().putString("hueCert", print).commit()
            else if (known != print) throw java.security.cert.CertificateException("Certificat du pont modifié")
        }
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
    val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    val con = URL("https://${prefs.getString("hueIp", "")}$path").openConnection() as HttpsURLConnection
    con.sslSocketFactory = ssl.socketFactory
    con.setHostnameVerifier { _, _ -> true } // l'identité est vérifiée par l'empreinte ci-dessus
    con.requestMethod = method
    con.connectTimeout = 5000
    con.readTimeout = 5000
    prefs.getString("hueKey", null)?.let { con.setRequestProperty("hue-application-key", it) }
    if (body != null) { con.doOutput = true; con.outputStream.use { it.write(body.toByteArray()) } }
    if (con.responseCode >= 300) throw java.io.IOException("Pont : HTTP ${con.responseCode}")
    return con.inputStream.bufferedReader().use { it.readText() }
}

fun Context.hueFind(found: (String) -> Unit) {
    val nsd = getSystemService(NsdManager::class.java)
    nsd.discoverServices("_hue._tcp", NsdManager.PROTOCOL_DNS_SD, object : NsdManager.DiscoveryListener {
        override fun onServiceFound(s: NsdServiceInfo) {
            val listener = this
            nsd.resolveService(s, object : NsdManager.ResolveListener {
                override fun onServiceResolved(r: NsdServiceInfo) {
                    r.host?.hostAddress?.let(found)
                    runCatching { nsd.stopServiceDiscovery(listener) }
                }
                override fun onResolveFailed(r: NsdServiceInfo, e: Int) = Unit
            })
        }
        override fun onServiceLost(s: NsdServiceInfo) = Unit
        override fun onDiscoveryStarted(t: String) = Unit
        override fun onDiscoveryStopped(t: String) = Unit
        override fun onStartDiscoveryFailed(t: String, e: Int) { log("Recherche du pont impossible : $e") }
        override fun onStopDiscoveryFailed(t: String, e: Int) = Unit
    })
}

/** À appeler hors du fil principal, juste après avoir appuyé sur le bouton du pont. */
fun Context.huePair(ip: String): String {
    prefs.edit().putString("hueIp", ip.trim()).remove("hueKey").remove("hueCert").commit()
    val r = JSONArray(call("POST", "/api", """{"devicetype":"sunrise#fold","generateclientkey":true}""")).getJSONObject(0)
    val key = r.optJSONObject("success")?.getString("username")
        ?: return "Appuyez sur le bouton du pont puis réessayez"
    prefs.edit().putString("hueKey", key).commit()
    return "Pont connecté"
}

/** Paires identifiant / nom de toutes les lampes. */
fun Context.hueLights(): List<Pair<String, String>> {
    val data = JSONObject(call("GET", "/clip/v2/resource/light")).getJSONArray("data")
    return (0 until data.length()).map { data.getJSONObject(it) }
        .map { it.getString("id") to it.getJSONObject("metadata").getString("name") }
}

fun Context.hueChosen(): Set<String> = prefs.getStringSet("hueLights", emptySet())!!

private fun Context.isOn(id: String) = JSONObject(call("GET", "/clip/v2/resource/light/$id"))
    .getJSONArray("data").getJSONObject(0).getJSONObject("on").getBoolean("on")

/** progress de 0 à 1 : du rouge orangé très faible au blanc chaud. */
fun Context.hueSet(id: String, progress: Float, final: Float, millis: Long, level: Float = progress) {
    val brightness = 1 + (final - 1).coerceAtLeast(0f) * level
    val x = 0.62 - 0.17 * progress
    val y = 0.35 + 0.06 * progress
    call("PUT", "/clip/v2/resource/light/$id",
        """{"on":{"on":true},"dimming":{"brightness":$brightness},"color":{"xy":{"x":$x,"y":$y}},"dynamics":{"duration":$millis}}""")
}

/** Rampe par segments exécutés par le pont. Une lampe éteinte à la main n'est plus pilotée. */
fun Context.hueRamp(duration: Long, final: Float, kind: Int, reverse: Boolean = false) {
    val lamps = hueChosen().toMutableSet()
    if (lamps.isEmpty()) { log("Hue : aucune lampe choisie"); return }
    val steps = (duration / 60_000).toInt().coerceIn(12, 60)
    val segment = duration / steps
    val started = mutableSetOf<String>()
    val t0 = System.currentTimeMillis()
    try {
        for (n in 0..steps) {
            for (id in lamps.toList()) runCatching {
                if (id in started && !isOn(id)) { lamps.remove(id); log("Hue : lampe éteinte à la main") }
                else {
                    val f = (n.toFloat() / steps).let { if (reverse) 1 - it else it }
                    hueSet(id, f, final, if (n == 0) 0 else segment, shape(f, kind)); started.add(id)
                }
            }.onFailure { log("Hue : ${it.message}") }
            if (lamps.isEmpty()) return
            // La commande n vise le point n, atteint à n × segment.
            Thread.sleep((t0 + n * segment - System.currentTimeMillis()).coerceAtLeast(300))
        }
        log("Hue : lever terminé")
    } catch (_: InterruptedException) { log("Hue : arrêté") }
}

data class Lamp(val id: String, val device: String, val name: String, val on: Boolean, val level: Int, val reachable: Boolean)

private fun Context.resources(type: String): List<JSONObject> {
    val data = JSONObject(call("GET", "/clip/v2/resource/$type")).getJSONArray("data")
    return (0 until data.length()).map { data.getJSONObject(it) }
}

/** État réel des lampes, tel que le pont le connaît. */
fun Context.hueState(): List<Lamp> {
    val links = resources("zigbee_connectivity")
        .associate { it.getJSONObject("owner").getString("rid") to it.getString("status") }
    return resources("light").map {
        val device = it.getJSONObject("owner").getString("rid")
        Lamp(it.getString("id"), device, it.getJSONObject("metadata").getString("name"),
            it.getJSONObject("on").getBoolean("on"), it.optJSONObject("dimming")?.optDouble("brightness")?.toInt() ?: 0,
            (links[device] ?: "connected") == "connected")
    }.sortedBy { it.name }
}

fun Context.hueSwitch(id: String, on: Boolean, level: Int) {
    call("PUT", "/clip/v2/resource/light/$id", """{"on":{"on":$on},"dimming":{"brightness":${level.coerceIn(1, 100)}}}""")
}
fun Context.hueBlink(device: String) { call("PUT", "/clip/v2/resource/device/$device", """{"identify":{"action":"identify"}}""") }
fun Context.hueRename(device: String, name: String) {
    call("PUT", "/clip/v2/resource/device/$device", JSONObject().put("metadata", JSONObject().put("name", name)).toString())
}
fun Context.hueForget() { prefs.edit().remove("hueKey").remove("hueCert").remove("hueIp").remove("hueLights").commit() }
