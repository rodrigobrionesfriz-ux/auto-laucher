package cl.rodrigo.autolauncher

import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Tempo (BPM) de la canción que suena, desde la API pública de Deezer (sin clave).
 * Se usa cuando la radio no deja leer el audio (Bluetooth por hardware): así las ondas
 * laten al ritmo real de la canción en vez de uno genérico.
 */
object Bpm {
    private val cache = HashMap<String, Double>()      // 0.0 = no encontrado
    private val pending = HashSet<String>()
    private val failedAt = HashMap<String, Long>()

    private fun key(artist: String?, title: String) = "${artist.orEmpty().lowercase()}|${title.lowercase()}"

    /** BPM si ya se conoce (null si no); si no, lo busca en segundo plano y llama a onReady. */
    fun get(artist: String?, title: String, onReady: () -> Unit): Double? {
        val k = key(artist, title)
        synchronized(this) {
            cache[k]?.let { return it.takeIf { b -> b > 0 } }
            if (k in pending) return null
            val failed = failedAt[k]
            if (failed != null && SystemClock.elapsedRealtime() - failed < 120_000L) return null
            pending.add(k)
        }
        Thread {
            val bpm = try { fetch(artist, title) } catch (e: Exception) { null }
            synchronized(this) {
                pending.remove(k)
                if (bpm != null) cache[k] = bpm else failedAt[k] = SystemClock.elapsedRealtime()
                if (cache.size > 80) cache.keys.firstOrNull()?.let { cache.remove(it) }
            }
            if (bpm != null && bpm > 0) onReady()
        }.start()
        return null
    }

    private fun fetch(artist: String?, title: String): Double? {
        val mainArtist = artist?.split(",", "&", " feat", " ft.")?.firstOrNull()?.trim()
        val cleanTitle = title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").replace(Regex("\\s+-\\s+.*$"), "").trim()
        val queries = listOfNotNull(
            if (!mainArtist.isNullOrBlank()) "artist:\"$mainArtist\" track:\"$cleanTitle\"" else null,
            listOfNotNull(mainArtist, cleanTitle).joinToString(" "),
        ).distinct()
        for (q in queries) {
            val s = JSONObject(read("https://api.deezer.com/search?limit=1&q=" + URLEncoder.encode(q, "UTF-8")))
            val data = s.optJSONArray("data") ?: continue
            if (data.length() == 0) continue
            val id = data.getJSONObject(0).optLong("id")
            if (id == 0L) continue
            val t = JSONObject(read("https://api.deezer.com/track/$id"))
            val bpm = t.optDouble("bpm", 0.0)
            // Deezer a veces entrega 0 o valores raros: se aceptan tempos razonables
            return if (bpm in 50.0..220.0) bpm else 0.0
        }
        return 0.0
    }

    private fun read(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        return try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
    }
}
