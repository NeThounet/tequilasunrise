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
    val birds = kind == "oiseaux"
    val f = File(safe.filesDir, if (birds) "oiseaux.wav" else "vagues.wav")
    if (!f.exists()) writeWav(f, if (birds) birds() else waves())
    return f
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
