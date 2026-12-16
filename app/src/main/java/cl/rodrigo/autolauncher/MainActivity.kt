package cl.rodrigo.autolauncher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var gauge: Gauge
    private var frame: CockpitFrame? = null
    private var speedBar: LedBar? = null
    private var tach: TachView? = null
    private var mapPanel: MapUi? = null
    private var callPanel: CallPanel? = null
    private var showMap = false
    private var vuBar: LedBar? = null
    private val audio = AudioLevel()
    private var musicPlaying = false
    private var speaker: SpeakerView? = null
    private var spectrum: SpectrumView? = null
    private val vuTicker = object : Runnable {
        override fun run() {
            val lvl = audio.read(musicPlaying)
            vuBar?.level = lvl
            speaker?.let { if (it.visibility == View.VISIBLE) it.setLevel(lvl) }
            spectrum?.setSpectrum(audio.spectrum)
            handler.postDelayed(this, 33)
        }
    }
    private var cockpit = false
    private var modern = false
    private var neon = false
    private var mirage = false
    private lateinit var weatherTemp: TextView
    private lateinit var weatherDesc: TextView
    private lateinit var weatherPlace: TextView
    private lateinit var weatherIcon: ImageView
    private lateinit var weatherRange: TextView
    private lateinit var musicSource: TextView
    private lateinit var musicTitle: TextView
    private lateinit var musicArtist: TextView
    private lateinit var btnPlay: ImageButton
    private lateinit var musicArt: ImageView
    private lateinit var musicProgress: android.widget.ProgressBar
    private lateinit var musicElapsed: TextView
    private lateinit var musicTotal: TextView
    private var artShown: android.graphics.Bitmap? = null
    private var artReady = false

    private var lm: LocationManager? = null
    private var gpsRunning = false
    private var lastFixAt = 0L
    private var lastLocation: Location? = null
    private var satsUsed = 0
    private var satsSeen = 0
    private var gnssCallback: Any? = null

    private var weatherAt = 0L
    private var weatherTryAt = 0L
    private var weatherLoading = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) = onLocation(loc)
        @Deprecated("API antigua")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mirage = Prefs.mirage(this)
        neon = Prefs.neon(this) && !mirage
        modern = Prefs.modern(this) || neon || mirage
        cockpit = Prefs.cockpit(this) || modern
        Apps.cockpit = cockpit
        Greeter.speakOnStart(this)
        Icons.round = false
        setContentView(when {
            mirage -> R.layout.activity_mirage
            neon -> R.layout.activity_neon
            modern -> R.layout.activity_modern
            cockpit -> R.layout.activity_cockpit
            else -> R.layout.activity_main
        })

        val gaugeView = findViewById<View>(R.id.gauge)
        gauge = gaugeView as Gauge
        gauge.limit = Prefs.speedLimit(this)
        gaugeView.setOnLongClickListener { if (cockpit) carMenu() else lightsMenu(); true }
        if (cockpit) loadCarPhoto()
        logoRefreshers["car"] = { setCarMode("custom") }
        frame = findViewById(R.id.frame)
        if (modern) frame?.panels = false
        frame?.neon = neon
        frame?.mirage = mirage
        findViewById<View>(R.id.btnMenu)?.setOnClickListener { settingsMenu() }
        if (neon || mirage) setupNeonMap() else setupMap(gaugeView as? CockpitGauge)
        if (cockpit) setupCallPanel()
        speedBar = findViewById(R.id.speedBar)
        vuBar = findViewById<LedBar>(R.id.vuBar)?.apply { vu = true }
        spectrum = findViewById(R.id.spectrum)
        audio.mode = Prefs.vuMode(this)
        speedBar?.limit = Prefs.speedLimit(this)
        tach = findViewById(R.id.tach)
        (gaugeView as? CockpitGauge)?.let { g ->
            g.onShown = {
                speedBar?.level = it
                tach?.let { t ->
                    t.setSpeed(it * 220f)
                    g.setTach(t.rpm, t.gear)
                }
            }
        }
        findViewById<View>(R.id.btnPhone)?.setOnClickListener {
            Apps.slotFor("phone")?.let { Apps.open(this, it) {} }
        }
        if (cockpit) findViewById<TextView>(R.id.clock).typeface = Fonts.bold(this)
        // Aleatorio y repetir (diseño Moderno)
        PlayModes.init(this)
        findViewById<View>(R.id.btnShuffle)?.setOnClickListener {
            val ok = PlayModes.toggleShuffle(this)
            updateModeButtons()
            Toast.makeText(this, (if (PlayModes.shuffle) "Aleatorio activado" else "Aleatorio desactivado") +
                (if (ok) "" else " (el reproductor no respondió)"), Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnRepeat)?.setOnClickListener {
            val ok = PlayModes.cycleRepeat(this)
            updateModeButtons()
            Toast.makeText(this, when (PlayModes.repeat) {
                PlayModes.REPEAT_ALL -> "Repetir todas"; PlayModes.REPEAT_ONE -> "Repetir una"; else -> "Repetir desactivado"
            } + (if (ok) "" else " (el reproductor no respondió)"), Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnMusic)?.setOnClickListener { Apps.open(this, Apps.musicSlot) {} }
        findViewById<View>(R.id.btnMusic)?.setOnLongClickListener { Apps.pick(this, Apps.musicSlot) {}; true }
        setupOdometer()
        OdoService.start(this)
        weatherTemp = findViewById(R.id.weatherTemp)
        weatherDesc = findViewById(R.id.weatherDesc)
        weatherPlace = findViewById(R.id.weatherPlace)
        weatherIcon = findViewById(R.id.weatherIcon)
        weatherRange = findViewById(R.id.weatherRange)
        musicSource = findViewById(R.id.musicSource)
        musicTitle = findViewById(R.id.musicTitle)
        musicArtist = findViewById(R.id.musicArtist)
        btnPlay = findViewById(R.id.btnPlay)
        musicArt = findViewById(R.id.musicArt)
        speaker = findViewById(R.id.speaker)
        musicProgress = findViewById(R.id.musicProgress)
        musicElapsed = findViewById(R.id.musicElapsed)
        musicTotal = findViewById(R.id.musicTotal)
        Music.register(this)
        Syu.connect(this)
        if (Discovery.needsScan(this)) {
            Thread {
                Discovery.scan(applicationContext)
                runOnUiThread { Music.reRegister(this) }
            }.start()
        }
        findViewById<TextView>(R.id.clock).setOnLongClickListener { settingsMenu(); true }

        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        buildDock()

        findViewById<ImageButton>(R.id.btnPrev).setOnClickListener {
            Music.key(this, KeyEvent.KEYCODE_MEDIA_PREVIOUS); refreshMusicSoon()
        }
        btnPlay.setOnClickListener {
            Music.key(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); refreshMusicSoon()
        }
        findViewById<ImageButton>(R.id.btnNext).setOnClickListener {
            Music.key(this, KeyEvent.KEYCODE_MEDIA_NEXT); refreshMusicSoon()
        }

        val musicInfo = findViewById<View>(R.id.musicInfo)
        musicInfo.setOnClickListener {
            when {
                !Music.hasAccess(this) -> {
                    if (!Music.openAccessSettings(this)) {
                        Toast.makeText(this, "Esta radio no permite ver la canción actual", Toast.LENGTH_LONG).show()
                    }
                }
                // Con música Bluetooth sonando no abrimos nada: se controla con los botones
                !Music.syuTitle.isNullOrBlank() ->
                    Toast.makeText(this, "Mantén presionado para abrir la app de música", Toast.LENGTH_SHORT).show()
                else -> Apps.open(this, Apps.musicSlot) {}
            }
        }
        findViewById<View>(R.id.musicText).setOnClickListener { musicInfo.performClick() }
        findViewById<View>(R.id.musicText).setOnLongClickListener { musicInfo.performLongClick() }
        musicTitle.isSelected = true
        musicInfo.setOnLongClickListener {
            android.app.AlertDialog.Builder(this)
                .setItems(arrayOf("Abrir app de música", "Cambiar app de música")) { _, which ->
                    if (which == 0) Apps.open(this, Apps.musicSlot) {} else Apps.pick(this, Apps.musicSlot) {}
                }
                .show()
            true
        }

        findViewById<LinearLayout>(R.id.weatherBox).setOnClickListener {
            val i = Intent(this, WeatherActivity::class.java)
            lastLocation?.let { i.putExtra("lat", it.latitude); i.putExtra("lon", it.longitude) }
            startActivity(i)
        }
        findViewById<LinearLayout>(R.id.weatherBox).setOnLongClickListener {
            weatherAt = 0; weatherTryAt = 0
            weatherDesc.text = "Actualizando…"
            true
        }

        askLocationPermission()
    }

    override fun onResume() {
        super.onResume()
        applySystemUi(false)
        startGps()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        Updater.checkInBackground(this)
        Counter.ping(this)
        if (showMap) mapPanel?.resume()
        if (vuBar != null) {
            if (hasAudioPermission()) audio.start()
            handler.removeCallbacks(vuTicker)
            handler.post(vuTicker)
        }
    }

    // ---- Pantalla completa: se oculta la barra superior y reaparece al tocar ----

    private val hideUiRunnable = Runnable { applySystemUi(false) }

    /** showTop=true muestra la barra de estado unos segundos; false, inmersivo total. */
    private fun applySystemUi(showTop: Boolean) {
        var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        if (!showTop) f = f or View.SYSTEM_UI_FLAG_FULLSCREEN
        window.decorView.systemUiVisibility = f
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemUi(false)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) {
            applySystemUi(true)
            handler.removeCallbacks(hideUiRunnable)
            handler.postDelayed(hideUiRunnable, 4000)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDestroy() {
        mapPanel?.destroy()
        Music.unregister(this)
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(vuTicker)
        handler.removeCallbacks(hideUiRunnable)
        audio.stop()
        mapPanel?.pause()
        stopGps()
    }

    // Botón atrás no hace nada en la pantalla de inicio.
    @Deprecated("Comportamiento de launcher")
    override fun onBackPressed() {}

    // ---------- Barra de accesos ----------

    private fun buildDock() {
        val dock = findViewById<android.view.ViewGroup>(R.id.dock)
        dock.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val keys = Apps.dockKeys(this)

        fun addRow(label: String, setIcon: (ImageView) -> Unit): View {
            val row = inflater.inflate(if (cockpit) R.layout.item_round else R.layout.item_row, dock, false)
            setIcon(row.findViewById(R.id.tileIcon))
            row.findViewById<TextView>(R.id.tileLabel).text = label
            if (neon) {
                // Neón: solo ícono, en la barra inferior
                val d = resources.displayMetrics.density
                row.findViewById<View>(R.id.tileIcon).layoutParams.apply {
                    width = (44 * d).toInt(); height = (44 * d).toInt()
                }
                row.findViewById<View>(R.id.tileLabel).visibility = View.GONE
                row.layoutParams = android.widget.LinearLayout.LayoutParams((58 * d).toInt(), -2)
            } else if (mirage) {
                // Mirage: fila horizontal de íconos con etiqueta, repartidos parejo
                val d = resources.displayMetrics.density
                row.findViewById<View>(R.id.tileIcon).layoutParams.apply {
                    width = (40 * d).toInt(); height = (40 * d).toInt()
                }
                row.findViewById<TextView>(R.id.tileLabel).apply {
                    textSize = 12f
                    (layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.topMargin = (2 * d).toInt()
                }
                row.layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f)
            } else if (modern) {
                // Moderno: 3 filas completas dentro de la tarjeta (con etiqueta incluida)
                val d = resources.displayMetrics.density
                row.findViewById<View>(R.id.tileIcon).layoutParams.apply {
                    width = (52 * d).toInt(); height = (52 * d).toInt()
                }
                (row.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin = (4 * d).toInt()
                row.findViewById<TextView>(R.id.tileLabel).apply {
                    textSize = 12f
                    (layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.topMargin = (2 * d).toInt()
                }
            }
            dock.addView(row)
            return row.findViewById(R.id.rowBody)
        }

        dock.post { applyNight(force = true) }   // re-aplica el tema a las etiquetas nuevas
        val iconPx = ((if (mirage) 40 else if (modern) 52 else if (cockpit) 66 else 58) * resources.displayMetrics.density).toInt()
        fun appIcon(pkg: String?, iv: ImageView): Boolean {
            if (pkg == null || pkg == Apps.SETTINGS) return false
            return try {
                iv.setImageDrawable(Icons.app(this, packageManager.getApplicationIcon(pkg), iconPx))
                true
            } catch (e: Exception) { false }
        }

        for (key in keys) {
            val slot = Apps.slotFor(key)
            val body: View
            if (slot != null) {
                body = addRow(slot.label) { iv ->
                    if (!appIcon(Apps.assigned(this, slot), iv)) iv.setImageDrawable(Icons.glyph(this, slot.key, slot.icon, iconPx))
                }
                body.setOnClickListener { Apps.open(this, slot) { buildDock() } }
            } else if (key.startsWith("pkg:")) {
                val pkg = key.removePrefix("pkg:")
                val label = try {
                    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) { pkg }
                body = addRow(label) { appIcon(pkg, it) }
                body.setOnClickListener {
                    if (!Apps.launch(this, pkg)) Toast.makeText(this, "No se pudo abrir $label", Toast.LENGTH_SHORT).show()
                }
            } else continue
            body.setOnLongClickListener { tileMenu(key, slot); true }
        }

        val apps = findViewById<View>(R.id.btnApps)
        apps.setOnClickListener { startActivity(Intent(this, AppsActivity::class.java)) }
        apps.setOnLongClickListener {
            AlertDialog.Builder(this)
                .setItems(arrayOf("Agregar acceso", "Restaurar accesos originales")) { _, which ->
                    if (which == 0) addToDock()
                    else { Apps.resetDock(this); buildDock() }
                }.show()
            true
        }
    }

    private fun tileMenu(key: String, slot: Slot?) {
        val keys = Apps.dockKeys(this)
        val idx = keys.indexOf(key)
        val options = ArrayList<Pair<String, () -> Unit>>()
        if (slot != null) options.add("Cambiar app" to {
            Apps.pick(this, slot) {
                Toast.makeText(this, "${slot.label} actualizado", Toast.LENGTH_SHORT).show(); buildDock()
            }
        })
        if (idx > 0) options.add("Subir" to {
            keys.add(idx - 1, keys.removeAt(idx)); Apps.saveDock(this, keys); buildDock()
        })
        if (idx in 0 until keys.size - 1) options.add("Bajar" to {
            keys.add(idx + 1, keys.removeAt(idx)); Apps.saveDock(this, keys); buildDock()
        })
        options.add("Quitar" to {
            keys.removeAt(idx); Apps.saveDock(this, keys); buildDock()
        })
        AlertDialog.Builder(this)
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun addToDock() {
        val keys = Apps.dockKeys(this)
        if (keys.size >= Apps.MAX_DOCK) {
            Toast.makeText(this, "La lista ya está llena; quita un acceso primero", Toast.LENGTH_LONG).show()
            return
        }
        val list = Apps.load(this)
        AlertDialog.Builder(this)
            .setTitle("Agregar acceso")
            .setAdapter(AppAdapter(this, list, R.layout.item_pick)) { _, which ->
                val k = "pkg:" + list[which].pkg
                if (k !in keys) { keys.add(k); Apps.saveDock(this, keys); buildDock() }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Menú de ajustes (mantener presionado el reloj) ----------

    private fun settingsMenu() {
        val modeName = when (Prefs.nightMode(this)) {
            Prefs.NIGHT_DAY -> "Siempre día"
            Prefs.NIGHT_ON -> "Siempre noche"
            else -> "Automático"
        }
        val items = arrayOf(
            "Modo noche: $modeName",
            "Aviso de velocidad: ${Prefs.speedLimit(this)} km/h",
            "Diseño: ${if (mirage) "Mirage" else if (neon) "Neón" else if (modern) "Moderno" else if (cockpit) "Cockpit" else "Clásico"}",
            "Luces del vehículo",
            "Buscar actualización (tienes ${Updater.currentName(this)})",
            "Diagnóstico",
            "Vúmetro: " + when (Prefs.vuMode(this)) { "sim" -> "Ritmo simulado"; "off" -> "Apagado"; else -> "Automático" },
            "Llamadas: aprender con una llamada de prueba",
            "Fondo: " + when (Prefs.theme(this)) { "light" -> "Gris claro"; "aurora" -> "Aurora"; "graphite" -> "Grafito"; "auto" -> "Automático (claro de día)"; else -> "Oscuro" },
            "Saludo: " + Greeter.text(this) + (if (Greeter.voice(this)) " · con voz" else " · sin voz"),
            "Mapa: " + when (mapMode()) { "light" -> "Claro"; "dark" -> "Oscuro"; "mirage" -> "Mirage"; else -> "Automático (según el fondo)" } +
                (if (mapEngine() == "vector") " · nuevo" else " · clásico"),
            "Limpiar caché (la app usa ${Cleaner.mb(Cleaner.usedBytes(this))})",
        )
        AlertDialog.Builder(this).setItems(items) { _, which ->
            when (which) {
                0 -> AlertDialog.Builder(this)
                    .setItems(arrayOf("Automático (según el sol)", "Siempre día", "Siempre noche")) { _, w ->
                        Prefs.setNightMode(this, listOf(Prefs.NIGHT_AUTO, Prefs.NIGHT_DAY, Prefs.NIGHT_ON)[w])
                        nightCheckedAt = 0
                        applyNight(force = true)
                    }.show()
                1 -> {
                    val limits = listOf(50, 60, 80, 100, 110, 120)
                    AlertDialog.Builder(this)
                        .setItems(limits.map { "$it km/h" }.toTypedArray()) { _, w ->
                            Prefs.setSpeedLimit(this, limits[w])
                            gauge.limit = limits[w]
                            speedBar?.limit = limits[w]
                        }.show()
                }
                2 -> AlertDialog.Builder(this)
                    .setItems(arrayOf("Clásico", "Cockpit", "Moderno (tarjetas flotantes y mapa)",
                        "Neón (paneles inclinados con borde azul)",
                        "Mirage (tarjetas de vidrio sobre un atardecer)")) { _, w ->
                        val cur = if (mirage) 4 else if (neon) 3 else if (modern) 2 else if (cockpit) 1 else 0
                        if (w != cur) {
                            Prefs.setCockpit(this, w >= 1)
                            Prefs.setModern(this, w == 2)
                            Prefs.setNeon(this, w == 3)
                            Prefs.setMirage(this, w == 4)
                            recreate()
                        }
                    }.show()
                3 -> lightsMenu()
                4 -> Updater.checkNow(this)
                5 -> startActivity(Intent(this, DiagActivity::class.java))
                6 -> AlertDialog.Builder(this)
                    .setItems(arrayOf("Automático (audio real si la radio lo permite)", "Ritmo simulado", "Apagado")) { _, w ->
                        val m = listOf("auto", "sim", "off")[w]
                        Prefs.setVuMode(this, m); audio.mode = m
                    }.show()
                7 -> learnCalls()
                8 -> AlertDialog.Builder(this)
                    .setItems(arrayOf("Oscuro", "Gris claro", "Aurora (violeta y azul)", "Grafito (negro con trama gris)", "Automático (claro de día, oscuro de noche)")) { _, w ->
                        Prefs.setTheme(this, listOf("dark", "light", "aurora", "graphite", "auto")[w])
                        nightCheckedAt = 0
                        applyNight(force = true)
                    }.show()
                9 -> greetingMenu()
                10 -> AlertDialog.Builder(this)
                    .setItems(arrayOf("Automático (claro u oscuro según el fondo)", "Siempre claro", "Siempre oscuro",
                        "Estilo Mirage (calles grises y avenidas doradas)",
                        "Mapa nuevo (nombres de calles siempre derechos)", "Mapa clásico",
                        "Descarga automática de 20 km: " + (if (OfflineMaps.enabled(this)) "activada" else "desactivada"),
                        "Descargar ahora la zona actual (20 km)",
                        "Borrar mapas descargados")) { _, w ->
                        when (w) {
                            0, 1, 2, 3 -> setMapMode(listOf("auto", "light", "dark", "mirage")[w])
                            4 -> setMapEngine("vector")
                            5 -> setMapEngine("classic")
                            6 -> OfflineMaps.setEnabled(this, !OfflineMaps.enabled(this))
                            7 -> (mapPanel as? VectorMapPanel)?.downloadNow()
                                ?: Toast.makeText(this, "Abre el mapa nuevo para descargar", Toast.LENGTH_SHORT).show()
                            8 -> OfflineMaps.deleteAll(this)
                        }
                    }.show()
                11 -> cleanCache()
            }
        }.show()
    }

    // ---------- Imágenes / textos de las esquinas (diseño cockpit) ----------

    private fun logoFile(side: String) = java.io.File(filesDir, "logo_$side.png")

    private fun setupLogo(side: String, boxId: Int, imgId: Int, textId: Int) {
        val box = findViewById<View>(boxId) ?: return
        val img = findViewById<ImageView>(imgId)
        val txt = findViewById<TextView>(textId)
        fun refresh() {
            val f = logoFile(side)
            val bmp = if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path) else null
            img.setImageBitmap(bmp)
            val t = Prefs.logoText(this, side)
            txt.text = if (bmp == null && t.isBlank()) "＋ imagen o texto" else if (bmp == null) t else ""
            txt.alpha = if (bmp == null && t.isBlank()) 0.35f else 1f
            txt.textSize = if (bmp == null && t.isBlank()) 13f else 20f
        }
        refresh()
        logoRefreshers[side] = { refresh() }
        val menu = View.OnClickListener {
            AlertDialog.Builder(this)
                .setItems(arrayOf("Elegir imagen", "Escribir texto", "Quitar")) { _, w ->
                    when (w) {
                        0 -> try {
                            pendingLogo = side
                            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                                .addCategory(Intent.CATEGORY_OPENABLE), REQ_LOGO)
                        } catch (e: Exception) {
                            Toast.makeText(this, "No hay una app para elegir imágenes en esta radio", Toast.LENGTH_LONG).show()
                        }
                        1 -> {
                            val input = android.widget.EditText(this).apply { setText(Prefs.logoText(this@MainActivity, side)) }
                            AlertDialog.Builder(this).setTitle("Texto").setView(input)
                                .setPositiveButton("Guardar") { _, _ ->
                                    Prefs.setLogoText(this, side, input.text.toString().trim())
                                    logoFile(side).delete(); refresh()
                                }.setNegativeButton("Cancelar", null).show()
                        }
                        2 -> { logoFile(side).delete(); Prefs.setLogoText(this, side, ""); refresh() }
                    }
                }.show()
        }
        box.setOnClickListener(menu)
    }

    private var pendingLogo: String? = null
    private val logoRefreshers = HashMap<String, () -> Unit>()

    @Deprecated("API clásica, suficiente para Android 8")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_LOGO || resultCode != RESULT_OK) return
        val side = pendingLogo ?: return
        val uri = data?.data ?: return
        Thread {
            try {
                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                var sample = 1
                while (opts.outWidth / sample > 1200 || opts.outHeight / sample > 900) sample *= 2
                val bmp = contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null,
                        android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: return@Thread
                logoFile(side).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                if (side != "car") Prefs.setLogoText(this, side, "")
                runOnUiThread { logoRefreshers[side]?.invoke() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "No se pudo leer la imagen", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    // ---------- Luces del vehículo ----------

    // ---------- Llamadas ----------

    /** Pone el panel de llamada encima de todo, con la forma del panel izquierdo del marco. */
    private fun setupCallPanel() {
        Calls.load(this)
        val root = findViewById<View>(R.id.frame)?.parent as? android.widget.FrameLayout ?: return
        val panel = CallPanel(this)
        root.addView(panel, android.widget.FrameLayout.LayoutParams(-1, -1))
        callPanel = panel
        // Diseño Moderno: la llamada ocupa exactamente la columna izquierda, como una tarjeta más
        if (modern) {
            val column = if (mirage) findViewById<View>(R.id.mapBox)
                else findViewById<View>(R.id.weatherBox)?.parent as? View
            column?.viewTreeObserver?.addOnGlobalLayoutListener {
                val a = IntArray(2); val b = IntArray(2)
                column.getLocationInWindow(a); root.getLocationInWindow(b)
                val l = (a[0] - b[0]).toFloat(); val t = (a[1] - b[1]).toFloat()
                val r = android.graphics.RectF(l, t, l + column.width, t + column.height)
                if (panel.cardBounds != r) panel.cardBounds = r
            }
        }
        Calls.listener = { panel.refresh() }
        panel.refresh()
    }

    private fun learnCalls() {
        AlertDialog.Builder(this)
            .setTitle("Aprender llamadas")
            .setMessage("1. Toca Empezar.\n2. Pide que te llamen al celular conectado a la radio (o llama tú a alguien).\n" +
                "3. Contesta, habla unos segundos y corta.\n4. Vuelve aquí y toca Terminar.\n\nTienes hasta 2 minutos.")
            .setPositiveButton("Empezar") { _, _ ->
                Calls.startLearning()
                val dlg = AlertDialog.Builder(this)
                    .setTitle("Aprendiendo…")
                    .setMessage("Haz la llamada de prueba ahora. Cuando cortes, toca Terminar.")
                    .setCancelable(false)
                    .setPositiveButton("Terminar") { _, _ -> showLearnResult() }
                    .show()
                handler.postDelayed({ if (Calls.learning) { dlg.dismiss(); showLearnResult() } }, 120_000)
            }
            .setNeutralButton("Olvidar lo aprendido") { _, _ -> Calls.resetLearning(this) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showLearnResult() {
        if (!Calls.learning) return
        val res = Calls.finishLearning(this)
        AlertDialog.Builder(this)
            .setTitle("Resultado")
            .setMessage(res + "\nSi algo no calza, mándame una foto de Diagnóstico (sección LLAMADAS).")
            .setPositiveButton("OK", null)
            .show()
    }

    // ---------- Mapa en lugar del velocímetro ----------

    private fun setupMap(g: CockpitGauge?) {
        val box = findViewById<RoundRectFrame>(R.id.mapBox) ?: return
        val btn = findViewById<ImageButton>(R.id.btnMapToggle) ?: return
        g ?: return
        // El mapa es rectangular y ocupa todo el espacio central
        val mapKey = if (modern) "show_map_modern" else "show_map"
        showMap = getSharedPreferences("launcher", MODE_PRIVATE).getBoolean(mapKey, modern)
        val styleBtn = findViewById<ImageButton>(R.id.btnMapStyle)
        styleBtn?.setOnClickListener {
            // Recorre: automático → claro → oscuro
            val next = when (mapMode()) { "auto" -> "light"; "light" -> "dark"; "dark" -> "mirage"; else -> "auto" }
            setMapMode(next)
            Toast.makeText(this, when (next) { "light" -> "Mapa claro"; "dark" -> "Mapa oscuro"; "mirage" -> "Mapa estilo Mirage"; else -> "Mapa automático (según el fondo)" },
                Toast.LENGTH_SHORT).show()
        }
        fun apply() {
            // Mapa o velocímetro: solo lo decide el botón (sin cambio automático por conexión)
            val eff = showMap
            if (eff && mapPanel == null) {
                mapPanel = createMap()
                mapPanel?.let { box.addView(it as View, android.widget.FrameLayout.LayoutParams(-1, -1)); it.setDark(mapDarkNow()) }
                lastLocation?.let { mapPanel?.onLocation(it, 0) }
            }
            box.visibility = if (eff) View.VISIBLE else View.GONE
            g.visibility = if (eff) View.INVISIBLE else View.VISIBLE
            btn.setImageResource(if (eff) R.drawable.ic_speedo else R.drawable.ic_map)
            styleBtn?.visibility = if (eff) View.VISIBLE else View.GONE
            if (eff) mapPanel?.resume() else mapPanel?.pause()
        }
        btn.setOnClickListener {
            showMap = !showMap
            getSharedPreferences("launcher", MODE_PRIVATE).edit().putBoolean(mapKey, showMap).apply()
            apply()
        }
        mapApply = { apply() }
        apply()
    }

    private var mapApply: (() -> Unit)? = null

    /** Diseño Neón: el mapa queda siempre a la izquierda (el velocímetro va en su propia tarjeta). */
    private fun setupNeonMap() {
        val box = findViewById<RoundRectFrame>(R.id.mapBox) ?: return
        findViewById<ImageButton>(R.id.btnMapStyle)?.setOnClickListener {
            val next = when (mapMode()) { "auto" -> "light"; "light" -> "dark"; "dark" -> "mirage"; else -> "auto" }
            setMapMode(next)
            Toast.makeText(this, when (next) { "light" -> "Mapa claro"; "dark" -> "Mapa oscuro"; "mirage" -> "Mapa estilo Mirage"; else -> "Mapa automático" },
                Toast.LENGTH_SHORT).show()
        }
        fun apply() {
            if (mapPanel == null) {
                mapPanel = createMap()
                mapPanel?.let { box.addView(it as View, 0, android.widget.FrameLayout.LayoutParams(-1, -1)); it.setDark(mapDarkNow()) }
                lastLocation?.let { mapPanel?.onLocation(it, 0) }
            }
            mapPanel?.resume()
        }
        mapApply = { apply() }
        apply()
    }

    // ---------- Odómetro ----------

    private var odoTotal: TextView? = null
    private var odoTrip: TextView? = null

    private fun setupOdometer() {
        Odo.load(this)
        odoTotal = findViewById(R.id.odoTotal)
        odoTrip = findViewById(R.id.odoTrip)
        val tf = Fonts.bold(this)
        odoTotal?.typeface = tf
        odoTrip?.typeface = tf
        findViewById<View>(R.id.btnTripReset)?.setOnClickListener { confirmTripReset() }
        findViewById<View>(R.id.odoBox)?.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Odómetro")
                .setItems(arrayOf("Ajustar kilometraje del auto", "Reiniciar viaje",
                    "Calibrar con este viaje", "Corrección actual: %.2f%%".format(Locale.US, (Odo.factor - 1) * 100),
                    "Cortes del GPS: ${Odo.gapsBridged} rellenados · ${Odo.rejected} descartados")) { _, w ->
                    when (w) {
                        0 -> askOdometer()
                        1 -> confirmTripReset()
                        2 -> askCalibration()
                        3 -> AlertDialog.Builder(this)
                            .setTitle("Corrección del odómetro")
                            .setMessage("Lo que mide el GPS se multiplica por %.4f.\n\nPor defecto: 223 km del auto = 231 km del GPS.".format(Locale.US, Odo.factor))
                            .setPositiveButton("OK", null)
                            .setNeutralButton("Volver al valor por defecto") { _, _ -> Odo.resetFactor(this) }
                            .show()
                        4 -> AlertDialog.Builder(this)
                            .setTitle("Cortes del GPS (desde que se encendió la radio)")
                            .setMessage("Tramos rellenados: ${Odo.gapsBridged}\nLecturas descartadas: ${Odo.rejected}\n\n" +
                                "Último: ${Odo.lastIssue.ifEmpty { "sin problemas" }}\n\n" +
                                "Cuando el GPS se corta, al volver se suma la distancia en línea recta " +
                                "entre donde se perdió y donde volvió (si es creíble). Saltos imposibles se descartan.")
                            .setPositiveButton("OK", null).show()
                    }
                }.show()
        }
        refreshOdometer()
    }

    private fun refreshOdometer() {
        val tot = odoTotal ?: return
        tot.text = if (Odo.isSet || Odo.totalKm(this) > 0) Odo.fmtTotal(Odo.totalKm(this)) else "Tocar para ajustar"
        tot.textSize = if (tot.text.startsWith("Tocar")) 13f else 17f
        odoTrip?.text = Odo.fmtTrip(Odo.tripKm(this))
    }

    private fun confirmTripReset() {
        AlertDialog.Builder(this)
            .setTitle("Reiniciar viaje")
            .setMessage("El contador de viaje (${Odo.fmtTrip(Odo.tripKm(this))}) vuelve a cero. El odómetro total no cambia.")
            .setPositiveButton("Reiniciar") { _, _ -> Odo.resetTrip(this); refreshOdometer() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askCalibration() {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Ej: 223"
        }
        AlertDialog.Builder(this)
            .setTitle("Calibrar odómetro")
            .setMessage("El viaje del launcher marca ${Odo.fmtTrip(Odo.tripKm(this))}. " +
                "¿Cuántos km recorriste según el auto en este mismo viaje?\n\n" +
                "Tip: reinicia el viaje y el parcial del auto al mismo tiempo, maneja al menos 50 km y luego calibra.")
            .setView(input)
            .setPositiveButton("Calibrar") { _, _ ->
                val km = input.text.toString().replace(',', '.').toDoubleOrNull()
                if (km != null && Odo.calibrate(this, km)) {
                    Toast.makeText(this, "Listo, corrección ajustada", Toast.LENGTH_SHORT).show()
                    refreshOdometer()
                } else {
                    Toast.makeText(this, "Se necesita un viaje de al menos 5 km", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun askOdometer() {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            hint = "Ej: 185432"
            if (Odo.isSet) setText(Math.floor(Odo.totalKm(this@MainActivity)).toLong().toString())
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Kilometraje del auto")
            .setMessage("Escribe lo que marca el tablero de tu auto. Desde ahí se va sumando lo que recorras.")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                input.text.toString().toLongOrNull()?.let { Odo.setTotalKm(this, it.toDouble()); refreshOdometer() }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Foto propia del auto (diseño cockpit) ----------

    /** "photo" = imagen incluida (predeterminada), "custom" = foto propia, "drawing" = dibujo vectorial. */
    private fun carMode(): String = getSharedPreferences("launcher", MODE_PRIVATE).getString("car_mode", null)
        ?: if (logoFile("car").exists()) "custom" else "photo"

    private fun setCarMode(m: String) {
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putString("car_mode", m).apply()
        loadCarPhoto()
    }

    private fun loadCarPhoto() {
        (gauge as? NeonGauge)?.let { n ->
            val f = logoFile("car")
            val raw = android.graphics.BitmapFactory.Options().apply { inScaled = false }
            when (carMode()) {
                "custom" -> n.setCarPhoto(if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path) else null)
                "drawing" -> n.setCarPhoto(null)
                else -> n.setCarPhotos(
                    android.graphics.BitmapFactory.decodeResource(resources, R.drawable.suv_photo, raw),
                    android.graphics.BitmapFactory.decodeResource(resources, R.drawable.suv_photo_off, raw))
            }
            return
        }
        val g = gauge as? CockpitGauge ?: return
        val f = logoFile("car")
        val raw = android.graphics.BitmapFactory.Options().apply { inScaled = false }
        when (carMode()) {
            "custom" -> g.carPhoto = if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path) else null
            "drawing" -> g.carPhoto = null
            else -> g.setCarPhotos(
                android.graphics.BitmapFactory.decodeResource(resources, R.drawable.suv_photo, raw),
                android.graphics.BitmapFactory.decodeResource(resources, R.drawable.suv_photo_off, raw))
        }
    }

    private fun carMenu() {
        val mode = carMode()
        val options = ArrayList<Pair<String, () -> Unit>>()
        options.add("Luces del vehículo" to { lightsMenu() })
        if (mode != "photo") options.add("Usar la imagen incluida" to { setCarMode("photo") })
        options.add("Usar una foto de mi auto" to {
            AlertDialog.Builder(this)
                .setTitle("Foto de tu auto")
                .setMessage("Elige una foto de tu auto tomada desde atrás. Si tiene el fondo " +
                    "recortado (PNG transparente), se ve perfecta.")
                .setPositiveButton("Elegir foto") { _, _ ->
                    try {
                        pendingLogo = "car"
                        startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                            .addCategory(Intent.CATEGORY_OPENABLE), REQ_LOGO)
                    } catch (e: Exception) {
                        Toast.makeText(this, "No hay una app para elegir imágenes en esta radio", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Cancelar", null).show()
        })
        if (mode == "custom") options.add("Quitar mi foto" to { logoFile("car").delete(); setCarMode("photo") })
        if (mode != "drawing") options.add("Usar el dibujo" to { setCarMode("drawing") })
        AlertDialog.Builder(this)
            .setItems(options.map { it.first }.toTypedArray()) { _, w -> options[w].second() }
            .show()
    }

    private fun lightsMenu() {
        val key = Syu.lightsKey()
        val msg = if (key == null) "Todavía no sé qué señal indica las luces del auto. Para enseñarle " +
            "a la radio, toca Detectar y luego enciende y apaga las luces del vehículo dos veces."
        else "Luces vinculadas a la señal $key.\nEstado actual: ${if (Syu.lightsOn) "encendidas" else "apagadas"}."
        val b = AlertDialog.Builder(this)
            .setTitle("Luces del vehículo")
            .setMessage(msg)
            .setPositiveButton("Detectar") { _, _ -> detectLights() }
            .setNegativeButton("Cerrar", null)
        if (key != null) b.setNeutralButton("Olvidar") { _, _ -> Syu.clearLights() }
        b.show()
    }

    private fun detectLights() {
        Syu.startDetect()
        val dlg = AlertDialog.Builder(this)
            .setTitle("Detectando luces…")
            .setMessage("Ahora enciende y apaga las luces del auto dos veces.\nTienes 20 segundos.")
            .setCancelable(false)
            .show()
        handler.postDelayed({
            dlg.dismiss()
            val found = Syu.finishDetect()
            AlertDialog.Builder(this)
                .setTitle("Luces del vehículo")
                .setMessage(if (found != null) "Listo, encontré la señal ($found). El auto en pantalla " +
                    "encenderá sus luces junto con las tuyas."
                    else "No detecté ningún cambio. Puede que el cable de iluminación (ILL) de la radio " +
                    "no esté conectado. Intenta de nuevo o revisa la instalación.")
                .setPositiveButton("OK", null)
                .show()
        }, 20_000)
    }

    // ---------- Modo noche ----------

    private var nightOverlay: View? = null
    private var isNightNow: Boolean? = null
    private var nightCheckedAt = 0L

    private fun applyNight(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - nightCheckedAt < 60_000L) return
        nightCheckedAt = now
        if (modern) findViewById<TextView>(R.id.greeting)?.text = greetingText()
        val night = when (Prefs.nightMode(this)) {
            Prefs.NIGHT_DAY -> false
            Prefs.NIGHT_ON -> true
            else -> Sun.isNight(lastLocation?.latitude, lastLocation?.longitude)
        }
        if (!force && night == isNightNow) return
        isNightNow = night
        if (nightOverlay == null) {
            val content = findViewById<android.widget.FrameLayout>(android.R.id.content)
            nightOverlay = View(this).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                isClickable = false
                isFocusable = false
            }
            content.addView(nightOverlay, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        }
        nightOverlay?.alpha = if (night) 0.45f else 0f
        val lp = window.attributes
        lp.screenBrightness = if (night) 0.12f
            else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
        applyTheme(night)
    }

    /** Fondo claro u oscuro según la preferencia de tema (el modo "auto" sigue al sol). */
    private fun applyTheme(night: Boolean) {
        val theme = Prefs.theme(this)
        val dayTheme = if (neon || mirage) false else when (theme) {
            "light", "aurora" -> true
            "auto" -> !night
            else -> false
        }
        val auroraF = !neon && !mirage && theme == "aurora"
        frame?.aurora = auroraF
        frame?.graphite = theme == "graphite"
        frame?.day = dayTheme
        themeIsLight = dayTheme
        mapPanel?.setDark(mapDarkNow())
        // Sobre la aurora, lo que flota en el fondo va en claro (como en modo oscuro)
        tach?.day = dayTheme && !auroraF
        speedBar?.day = dayTheme && !auroraF
        vuBar?.day = dayTheme && !auroraF
        (gauge as? CockpitGauge)?.day = dayTheme
        (gauge as? CockpitGauge)?.glass = mirage
        if (!cockpit) return

        val cText = if (dayTheme) Color.parseColor("#22262B") else getColor(R.color.text)
        val cDim = if (mirage) Color.parseColor("#E2D6E6")
            else if (dayTheme) Color.parseColor("#566069") else getColor(R.color.text_dim)
        val cAccent = if (mirage) Color.parseColor("#FFB15C")
            else if (dayTheme) Color.parseColor("#0C8F70") else getColor(R.color.accent)
        val onBg = if (auroraF) Color.parseColor("#F4F6FA") else cText
        // En el diseño Moderno los controles van dentro de tarjetas: siguen el color de la tarjeta
        val tint = android.content.res.ColorStateList.valueOf(if (modern) cText else onBg)

        findViewById<android.widget.TextClock>(R.id.clock)?.setTextColor(if (modern) cText else onBg)
        for (id in intArrayOf(R.id.weatherTemp, R.id.weatherDesc, R.id.musicTitle, R.id.odoTotal)) {
            findViewById<TextView>(id)?.setTextColor(cText)
        }
        for (id in intArrayOf(R.id.weatherRange, R.id.musicArtist, R.id.musicElapsed,
                R.id.musicTotal, R.id.lblOdo, R.id.lblTrip)) {
            findViewById<TextView>(id)?.setTextColor(cDim)
        }
        findViewById<TextView>(R.id.odoTrip)?.setTextColor(cAccent)
        val srcColor = if (neon) Color.parseColor("#FF7A50") else cAccent
        musicSource.setTextColor(srcColor)
        tintSourceIcon(musicSource, srcColor)
        modeOffColor = cText
        modeOnColor = cAccent
        val btnIds = if (modern) intArrayOf(R.id.btnPrev, R.id.btnPlay, R.id.btnNext, R.id.btnTripReset)
            else intArrayOf(R.id.btnApps, R.id.btnMapToggle, R.id.btnMapStyle, R.id.btnPhone,
                R.id.btnPrev, R.id.btnPlay, R.id.btnNext, R.id.btnMusic, R.id.btnTripReset)
        for (id in btnIds) {
            findViewById<android.widget.ImageButton>(id)?.imageTintList = tint
        }
        val lightCards = dayTheme && (modern || !auroraF)
        if (!neon) findViewById<View>(R.id.btnPlay)
            ?.setBackgroundResource(if (lightCards) R.drawable.bg_circle_day else R.drawable.bg_circle)
        if (modern) {
            styleModern(dayTheme, auroraF, onBg, cDim)
        } else {
            findViewById<View>(R.id.odoBox)
                ?.setBackgroundResource(if (dayTheme) R.drawable.bg_odo_day else R.drawable.bg_odo)
        }
        if (!mirage) findViewById<android.widget.ProgressBar>(R.id.musicProgress)?.progressBackgroundTintList =
            android.content.res.ColorStateList.valueOf(
                if (dayTheme) Color.parseColor("#AEB3BA") else getColor(R.color.card_stroke))
        // Etiquetas de los accesos directos
        findViewById<android.view.ViewGroup>(R.id.dock)?.let { dock ->
            val lblColor = if (dayTheme) Color.parseColor("#2E333A") else Color.parseColor("#CFD8E3")
            for (i in 0 until dock.childCount) {
                dock.getChildAt(i).findViewById<TextView>(R.id.tileLabel)?.setTextColor(lblColor)
            }
        }
    }

    // ---- Botones de aleatorio / repetir ----
    private var modeOffColor = Color.WHITE
    private var modeOnColor = Color.parseColor("#3EE0B4")
    private var modesCheckedAt = 0L

    private fun updateModeButtons() {
        val sh = findViewById<ImageButton>(R.id.btnShuffle) ?: return
        val rp = findViewById<ImageButton>(R.id.btnRepeat) ?: return
        val off = Color.argb(130, Color.red(modeOffColor), Color.green(modeOffColor), Color.blue(modeOffColor))
        sh.imageTintList = android.content.res.ColorStateList.valueOf(if (PlayModes.shuffle) modeOnColor else off)
        rp.imageTintList = android.content.res.ColorStateList.valueOf(
            if (PlayModes.repeat != PlayModes.REPEAT_OFF) modeOnColor else off)
        rp.setImageResource(if (PlayModes.repeat == PlayModes.REPEAT_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
    }

    /** Lee cada 3 s si el teléfono informa cambios hechos desde él mismo. */
    private fun pollModes() {
        if (!modern) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - modesCheckedAt < 3000) return
        modesCheckedAt = now
        val s0 = PlayModes.shuffle; val r0 = PlayModes.repeat
        PlayModes.refresh(this)
        if (s0 != PlayModes.shuffle || r0 != PlayModes.repeat) updateModeButtons()
    }

    /** Diseño Moderno: tarjetas flotantes con esquinas redondeadas, borde fino y sombra. */
    private fun styleModern(dayTheme: Boolean, auroraF: Boolean, onBg: Int, cDim: Int) {
        val d = resources.displayMetrics.density
        val cardColor = when {
            auroraF -> Color.argb(228, 250, 251, 253)
            dayTheme -> Color.parseColor("#FAFBFC")
            else -> Color.argb(236, 24, 26, 31)
        }
        val stroke = if (mirage) Color.argb(72, 255, 255, 255)
            else if (dayTheme) Color.argb(36, 0, 0, 0) else Color.argb(34, 255, 255, 255)
        fun walk(v: View) {
            if (v.tag == "card") {
                val shape = if (mirage) {
                    // Vidrio: violeta translúcido, un poco más claro arriba, borde fino blanco
                    android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(Color.argb(170, 88, 62, 104), Color.argb(158, 46, 30, 62))).apply {
                        cornerRadius = 22f * d
                        setStroke((1f * d).toInt().coerceAtLeast(1), stroke)
                    }
                } else android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 20f * d
                    setColor(cardColor)
                    setStroke((1f * d).toInt().coerceAtLeast(1), stroke)
                }
                v.background = if (v.isClickable || v.id == R.id.weatherBox || v.id == R.id.odoBox)
                    android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(Color.argb(50, 62, 224, 180)), shape, null)
                else shape
                v.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(window.decorView)
        // Lo que va directo sobre el fondo
        // Apps: ícono de colores sobre su propia tarjeta (sin teñir)
        findViewById<android.widget.ImageButton>(R.id.btnApps)?.imageTintList = null
        findViewById<TextView>(R.id.greeting)?.let {
            it.setTextColor(onBg)
            it.text = greetingText()
        }
        if (!neon) findViewById<android.widget.TextClock>(R.id.dateClock)?.setTextColor(
            if (auroraF) Color.parseColor("#DDE3F0") else cDim)
        // Tarjeta del reloj (sigue el color de la tarjeta, no del fondo)
        findViewById<AnalogClockView>(R.id.analog)?.day = dayTheme
        spectrum?.day = dayTheme || auroraF
        if (mirage) {
            findViewById<android.widget.ProgressBar>(R.id.musicProgress)?.apply {
                progressTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FFB15C"))
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(70, 255, 255, 255))
            }
        }
        updateModeButtons()
    }

    private fun greetingText(): String = Greeter.text(this)

    private fun greetingMenu() {
        val opts = arrayOf(
            "Cambiar nombre (ahora: ${Greeter.name(this).ifEmpty { "sin nombre" }})",
            "Voz al iniciar: ${if (Greeter.voice(this)) "activada" else "desactivada"}",
            "Probar la voz")
        AlertDialog.Builder(this).setItems(opts) { _, w ->
            when (w) {
                0 -> {
                    val input = android.widget.EditText(this).apply {
                        setText(Greeter.name(this@MainActivity)); setSelection(text.length)
                        hint = "Tu nombre"
                        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
                    }
                    AlertDialog.Builder(this).setTitle("Nombre para el saludo").setView(input)
                        .setPositiveButton("Guardar") { _, _ ->
                            Greeter.setName(this, input.text.toString())
                            findViewById<TextView>(R.id.greeting)?.text = greetingText()
                        }
                        .setNegativeButton("Cancelar", null).show()
                }
                1 -> Greeter.setVoice(this, !Greeter.voice(this))
                2 -> Greeter.speak(this, greetingText())
            }
        }.show()
    }

    // ---- Tema del mapa: auto (sigue al fondo), claro u oscuro ----
    private var themeIsLight = false
    private fun mapMode(): String =
        getSharedPreferences("launcher", MODE_PRIVATE).getString("map_mode", "auto") ?: "auto"
    /** Colores Mirage en el mapa: elegidos a mano, o automáticos en el diseño Mirage. */
    private fun mapMirageNow(): Boolean = when (mapMode()) {
        "mirage" -> true
        "auto" -> mirage
        else -> false
    }
    private fun mapDarkNow(): Boolean = when (mapMode()) {
        "light" -> false
        "dark", "mirage" -> true
        else -> !themeIsLight
    }
    /** Limpia caché y basura; cierra el mapa mientras tanto y lo vuelve a abrir. */
    private fun cleanCache() {
        mapPanel?.let { p -> (p as View).let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; p.destroy() }
        mapPanel = null
        Toast.makeText(this, "Limpiando…", Toast.LENGTH_SHORT).show()
        Cleaner.clean(this) { freed, now ->
            mapApply?.invoke()
            AlertDialog.Builder(this).setTitle("Caché limpia")
                .setMessage("Se liberaron ${Cleaner.mb(freed)}.\nAhora la app usa ${Cleaner.mb(now)}.\n\n" +
                    "Se conservan las zonas de mapa descargadas, tus ajustes, el odómetro y tus fotos.")
                .setPositiveButton("OK", null).show()
        }
    }

    private fun mapEngine(): String =
        getSharedPreferences("launcher", MODE_PRIVATE).getString("map_engine", "vector") ?: "vector"

    /** Mapa vectorial si la radio lo soporta; si falla, el clásico. */
    private fun createMap(): MapUi? {
        if (mapEngine() == "vector" && VectorMapPanel.supported(this)) {
            try { return VectorMapPanel(this).apply { mirage = mapMirageNow() } } catch (e: Throwable) { Diag.add("MAPA vectorial falló: $e") }
        }
        return try { MapPanel(this) } catch (e: Throwable) { null }
    }

    private fun setMapEngine(e: String) {
        if (e == mapEngine()) return
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putString("map_engine", e).apply()
        mapPanel?.let { p -> (p as View).let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; p.destroy() }
        mapPanel = null
        mapApply?.invoke()
        if (e == "vector" && !VectorMapPanel.supported(this))
            Toast.makeText(this, "Esta radio no soporta el mapa nuevo (OpenGL ES 3.0): se usa el clásico", Toast.LENGTH_LONG).show()
    }

    private fun setMapMode(m: String) {
        getSharedPreferences("launcher", MODE_PRIVATE).edit().putString("map_mode", m).apply()
        (mapPanel as? VectorMapPanel)?.mirage = mapMirageNow()
        mapPanel?.setDark(mapDarkNow())
    }

    // ---- Origen del audio: ícono de la app (Tidal, YouTube, Spotify...) o Bluetooth ----
    private var sourceKey: String? = null
    private var sourceIsApp = false

    private fun showSource(label: String, pkg: String?) {
        musicSource.text = label
        val key = (pkg ?: "") + "|" + label.substringBefore(" ·")
        if (key == sourceKey) return
        sourceKey = key
        val sz = (20 * resources.displayMetrics.density).toInt()
        var d: android.graphics.drawable.Drawable? = null
        if (pkg != null) d = try { packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }
        sourceIsApp = d != null
        if (d == null) d = getDrawable(if (label.startsWith("Bluetooth")) R.drawable.ic_bt else R.drawable.ic_music)
        d = d!!.mutate()
        d.setBounds(0, 0, sz, sz)
        musicSource.compoundDrawableTintList = if (sourceIsApp) null
            else android.content.res.ColorStateList.valueOf(musicSource.currentTextColor)
        musicSource.setCompoundDrawablesRelative(d, null, null, null)
    }

    /** Tiñe el ícono (drawableStart) del origen de la música. */
    private fun tintSourceIcon(tv: TextView, color: Int) {
        if (tv === musicSource && sourceIsApp) return   // el ícono de la app va con sus colores
        tv.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(color)
        for (d in tv.compoundDrawables) d?.setTint(color)
    }

    // ---------- GPS ----------

    private fun hasLocationPermission(): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasAudioPermission(): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askLocationPermission() {
        if (Build.VERSION.SDK_INT < 23) return
        val need = ArrayList<String>()
        if (!hasLocationPermission()) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION); need.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (cockpit && !hasAudioPermission()) need.add(Manifest.permission.RECORD_AUDIO)
        if (cockpit && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.READ_CONTACTS)
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (hasLocationPermission()) { startGps(); OdoService.start(this) }
        if (vuBar != null && hasAudioPermission()) audio.start()
    }

    private fun startGps() {
        if (gpsRunning || !hasLocationPermission()) return
        val manager = lm ?: return
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener)
            gpsRunning = true
            if (lastLocation == null) {
                lastLocation = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            }
            if (Build.VERSION.SDK_INT >= 24) {
                val cb = object : GnssStatus.Callback() {
                    override fun onSatelliteStatusChanged(status: GnssStatus) {
                        var used = 0
                        for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
                        satsUsed = used
                        satsSeen = status.satelliteCount
                    }
                }
                manager.registerGnssStatusCallback(cb)
                gnssCallback = cb
            }
        } catch (e: SecurityException) {
            gpsRunning = false
        } catch (e: Exception) {
            gpsRunning = false
        }
    }

    private fun stopGps() {
        val manager = lm ?: return
        try {
            manager.removeUpdates(locationListener)
            if (Build.VERSION.SDK_INT >= 24) {
                (gnssCallback as? GnssStatus.Callback)?.let { manager.unregisterGnssStatusCallback(it) }
            }
        } catch (e: Exception) {
        }
        gnssCallback = null
        gpsRunning = false
    }

    private fun onLocation(loc: Location) {
        lastFixAt = System.currentTimeMillis()
        lastLocation = loc
        getSharedPreferences("launcher", MODE_PRIVATE).edit()
            .putFloat("last_lat", loc.latitude.toFloat()).putFloat("last_lon", loc.longitude.toFloat()).apply()
        val kmh = if (loc.hasSpeed()) (loc.speed * 3.6f).roundToInt() else 0
        gauge.setSpeed(if (kmh < 2) 0 else kmh)
        mapPanel?.onLocation(loc, if (kmh < 2) 0 else kmh)
        // Descarga de 20 km: corre aunque esté el velocímetro en pantalla
        if (mapEngine() == "vector" && VectorMapPanel.supported(this))
            OfflineMaps.onLocation(this, loc, if (mapDarkNow()) VectorMapPanel.STYLE_DARK else VectorMapPanel.STYLE_LIGHT)
        if (loc.hasBearing() && kmh >= 3) {
            gauge.heading = cardinal(loc.bearing)
            gauge.setBearing(loc.bearing)
        }
    }

    private fun cardinal(deg: Float): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        return names[(((deg % 360) + 360 + 22.5f) / 45f).toInt() % 8]
    }

    // ---------- Ciclo de cada segundo ----------

    private fun tick() {
        pollModes()
        val now = System.currentTimeMillis()
        val fixAge = now - lastFixAt

        gauge.status = when {
            !hasLocationPermission() -> "Sin permiso de ubicación"
            lastFixAt == 0L || fixAge > 5000 -> {
                gauge.setSpeed(0)
                if (satsSeen > 0) "Buscando GPS · $satsSeen sat" else "Buscando GPS"
            }
            else -> "GPS · $satsUsed sat"
        }

        updateWeatherIfNeeded(now)
        applyNight()
        gauge.setLights(Syu.lightsOn)
        callPanel?.takeIf { Calls.active }?.refresh()
        refreshOdometer()
        refreshMusic()
    }

    // ---------- Clima ----------

    private fun updateWeatherIfNeeded(now: Long) {
        val loc = lastLocation ?: return
        if (weatherLoading) return
        if (now - weatherAt < 30 * 60_000L) return
        if (now - weatherTryAt < 2 * 60_000L) return
        weatherLoading = true
        weatherTryAt = now
        val lat = loc.latitude
        val lon = loc.longitude
        Thread {
            val info = Weather.fetch(applicationContext, lat, lon)
            runOnUiThread {
                weatherLoading = false
                if (info != null) {
                    weatherAt = System.currentTimeMillis()
                    weatherTemp.text = "${info.temp}°"
                    weatherDesc.text = if (info.place != null) "${info.desc} · ${info.place}" else info.desc
                    weatherPlace.text = info.place ?: ""
                    weatherIcon.setImageResource(info.icon)
                    weatherIcon.visibility = View.VISIBLE
                    if (info.max != null && info.min != null) {
                        weatherRange.text = "↑ ${info.max}°   ↓ ${info.min}°"
                        weatherRange.visibility = View.VISIBLE
                    }
                } else if (weatherAt == 0L) {
                    weatherDesc.text = "Sin conexión"
                }
            }
        }.start()
    }

    // ---------- Música ----------

    private fun refreshMusicSoon() {
        handler.postDelayed({ refreshMusic() }, 400)
    }

    private fun refreshMusic() {
        val np = Music.nowPlaying(this)
        if (np == null || np.title.isNullOrBlank()) {
            musicPlaying = false
            showSource(np?.source ?: "Música", np?.pkg)
            if (Music.hasAccess(this)) {
                musicTitle.text = "Sin reproducción"
                musicArtist.text = "Toca para abrir tu app de música"
            } else {
                musicTitle.text = "Controles de música"
                musicArtist.text = "Toca aquí para mostrar la canción"
            }
            btnPlay.setImageResource(R.drawable.ic_play)
            showArt(null)
            showTimes(-1, -1)
            return
        }
        showSource(np.source, np.pkg)
        musicTitle.text = np.title
        musicArtist.text = listOfNotNull(np.artist, np.album).filter { it.isNotBlank() }.joinToString(" · ")
        btnPlay.setImageResource(if (np.playing) R.drawable.ic_pause else R.drawable.ic_play)
        musicPlaying = np.playing
        showTimes(np.positionMs, np.durationMs)
        showArt(np.art ?: AlbumArt.get(np.artist, np.title!!) {
            runOnUiThread { refreshMusic() }
        })
        // Tempo real de la canción para cuando la radio no deja leer el audio
        audio.bpm = Bpm.get(np.artist, np.title!!) { runOnUiThread { refreshMusic() } } ?: 118.0
    }

    private fun showArt(bmp: android.graphics.Bitmap?) {
        // La primera vez siempre se aplica: sin esto, al no haber carátula quedaba la nota
        // del layout en vez del parlante animado
        if (artReady && bmp === artShown) return
        artReady = true
        artShown = bmp
        if (bmp == null && speaker != null) {
            // Sin carátula: parlante de estudio que late con la música
            musicArt.visibility = View.GONE
            speaker?.visibility = View.VISIBLE
            return
        }
        speaker?.visibility = View.GONE
        musicArt.visibility = View.VISIBLE
        val pad = if (bmp == null) (40 * resources.displayMetrics.density).toInt() else 0
        musicArt.setPadding(pad, pad, pad, pad)
        if (bmp == null) {
            musicArt.imageTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.text_dim))
            musicArt.setImageResource(R.drawable.ic_music)
        } else {
            musicArt.imageTintList = null
            musicArt.setImageBitmap(bmp)
        }
    }

    private fun showTimes(pos: Long, dur: Long) {
        val known = dur > 0
        musicProgress.visibility = if (known) android.view.View.VISIBLE else android.view.View.INVISIBLE
        musicElapsed.text = if (pos >= 0) fmt(pos) else ""
        musicTotal.text = if (known) fmt(dur) else ""
        if (known) musicProgress.progress = ((pos.coerceIn(0, dur) * 1000) / dur).toInt()
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    companion object { private const val REQ_LOGO = 41 }
}
