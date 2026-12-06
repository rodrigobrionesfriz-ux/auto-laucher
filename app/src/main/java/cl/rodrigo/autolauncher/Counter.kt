package cl.rodrigo.autolauncher

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * Contador anónimo de instalaciones.
 * Cada radio genera un número al azar (32 caracteres hex) la primera vez y, como máximo
 * una vez al día, lo envía junto con la versión de la app. No se envía nada más:
 * ni nombre, ni ubicación, ni datos del auto.
 */
object Counter {
    private const val PREFS = "counter"
    private const val ENDPOINT = "https://cramcbjpiwzadmoregdh.supabase.co/rest/v1/rpc/launcher_ping"
    // Llave pública (publishable): solo permite llamar a launcher_ping, no leer datos
    private const val KEY = "sb_publishable_sObdSFfSKO1sK1hFTsTKzQ_UbR_XpNl"
    private const val DAY_MS = 24L * 60 * 60 * 1000

    @Volatile private var running = false

    fun ping(ctx: Context) {
        val app = ctx.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (running || now - p.getLong("last_ok", 0L) < DAY_MS) return
        running = true

        var id = p.getString("id", null)
        if (id == null || !id.matches(Regex("^[0-9a-f]{32}$"))) {
            val b = ByteArray(16).also { SecureRandom().nextBytes(it) }
            id = b.joinToString("") { "%02x".format(it) }
            p.edit().putString("id", id).apply()
        }
        val version = try {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
        } catch (e: Exception) { "?" }

        val devId = id
        Thread {
            try {
                val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                conn.doOutput = true
                conn.setRequestProperty("apikey", KEY)
                conn.setRequestProperty("Content-Type", "application/json")
                val body = "{\"p_id\":\"$devId\",\"p_version\":\"${version.take(20).replace("\"", "")}\"}"
                conn.outputStream.use { it.write(body.toByteArray()) }
                val code = conn.responseCode
                conn.disconnect()
                if (code in 200..299) p.edit().putLong("last_ok", now).apply()
            } catch (_: Exception) {
                // Sin internet: se reintenta la próxima vez que se abra la pantalla
            } finally {
                running = false
            }
        }.start()
    }
}
