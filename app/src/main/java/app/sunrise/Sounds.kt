package app.sunrise

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

private const val RATE = 22050

fun Context.soundFile(kind: String): File {
    if (kind == "fichier") File(safe.filesDir, "son").let { if (it.exists()) return it }
    if (kind.startsWith("lib:")) File(library(), kind.removePrefix("lib:")).let { if (it.exists()) return it }
    val name = if (builtIn.any { it.first == kind }) kind else "vagues"
    val f = File(safe.filesDir, "$name.wav")
    if (!f.exists()) writeWav(f, when (name) {
        "oiseaux" -> birds()
        "pluie" -> rain()
        "vent" -> wind()
        "foret" -> { val w = wind(); val b = birds(); FloatArray(b.size) { b[it] * 0.8f + w[it % w.size] * 0.35f } }
        "musique" -> music()
        "grillons" -> crickets()
        "brun" -> wind().also { a -> for (k in a.indices) a[k] *= 0.8f }
        else -> waves()
    })
    return f
}

val builtIn = listOf("vagues" to "Vagues", "oiseaux" to "Oiseaux", "pluie" to "Pluie",
    "foret" to "Forêt", "vent" to "Vent", "musique" to "Musique douce",
    "grillons" to "Nuit d’été", "brun" to "Bruit grave")
fun Context.library() = File(safe.filesDir, "sons").apply { mkdirs() }
/** Identifiant et nom de chaque son : intégrés puis importés. */
fun Context.sounds(): List<Pair<String, String>> = builtIn +
    (if (File(safe.filesDir, "son").exists()) listOf("fichier" to "Mon premier fichier") else emptyList()) +
    library().listFiles().orEmpty().map { "lib:${it.name}" to it.name.substringBeforeLast('.') }
fun Context.soundLabel(id: String) = sounds().find { it.first == id }?.second ?: "Vagues"

private fun rain(): FloatArray {
    var low = 0f
    var drop = 0f
    return FloatArray(RATE * 20) {
        val n = Random.nextFloat() * 2 - 1
        low += 0.45f * (n - low)
        if (Random.nextInt(900) == 0) drop = 0.5f
        drop *= 0.985f
        (n - low) * 0.22f + low * 0.18f + n * drop * 0.5f
    }
}

private fun wind(): FloatArray {
    var a = 0f
    var b = 0f
    return FloatArray(RATE * 20) { i ->
        a += 0.04f * (Random.nextFloat() * 2 - 1 - a)
        b += 0.04f * (a - b)
        b * (3.5f + 2f * sin(2 * PI * i / (RATE * 10.0)).toFloat())
    }
}

/** Quatre accords tenus, chacun monte et s'éteint en 5 secondes. */
private fun music(): FloatArray {
    val chords = listOf(listOf(261.6, 329.6, 392.0), listOf(220.0, 261.6, 329.6),
        listOf(174.6, 220.0, 261.6), listOf(196.0, 246.9, 293.7))
    val len = RATE * 5
    return FloatArray(len * 4) { i ->
        val x = (i % len).toDouble() / len
        (chords[i / len].sumOf { sin(2 * PI * it * i / RATE) + 0.25 * sin(4 * PI * it * i / RATE) } *
            0.18 * sin(PI * x)).toFloat()
    }
}

private fun waves(): FloatArray {
    var low = 0f
    return FloatArray(RATE * 20) { i ->
        low += 0.12f * (Random.nextFloat() * 2 - 1 - low)
        low * (0.15f + 0.85f * sin(PI * i / (RATE * 10.0)).pow(2.0).toFloat()) * 2.7f
    }
}

/** Gazouillis synthétiques : des phrases de notes glissées, à des hauteurs et distances variées. */
private fun birds(): FloatArray {
    val out = FloatArray(RATE * 30)
    val r = Random(7)
    repeat(55) {
        var pos = r.nextInt(out.size)
        val base = 2000 + r.nextInt(2800)
        val slide = r.nextInt(-900, 1400)
        val len = (RATE * (0.04 + r.nextDouble() * 0.11)).toInt()
        val volume = 0.08f + r.nextFloat() * 0.3f
        repeat(2 + r.nextInt(6)) {
            var phase = 0.0
            for (k in 0 until len) {
                val x = k.toDouble() / len
                phase += 2 * PI * (base + slide * x + 120 * sin(x * 30)) / RATE
                out[(pos + k) % out.size] += (sin(phase) * sin(PI * x).pow(2.0)).toFloat() * volume
            }
            pos += len + (RATE * (0.03 + r.nextDouble() * 0.08)).toInt()
        }
    }
    return out
}

private fun writeWav(f: File, s: FloatArray) {
    val b = ByteBuffer.allocate(44 + s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray()).putInt(16)
    b.putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(s.size * 2)
    for (v in s) b.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
    f.writeBytes(b.array())
}

private fun crickets() = FloatArray(RATE * 20) { i ->
    val t = i.toDouble() / RATE
    val chirp = if (t % 1.0 < 0.4 && (t * 25) % 1.0 < 0.5) 0.09 else 0.0
    (chirp * sin(2 * PI * 4300 * t) + (Random.nextDouble() - 0.5) * 0.015).toFloat()
}
