package es.tvabuela

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Pantalla única de la app. Funciona como una tele normal:
 *  - Arranca en el último canal visto.
 *  - ▲ / ▼ (o CH+ / CH-) cambian de canal.
 *  - OK abre la lista de canales. Antena 3, Nova... se abren solos en su app oficial al llegar a ellos,
 *    tapados por una pantalla de "sintonizando" para que parezca un cambio de canal.
 *  - Dentro de Atresplayer, ▲ ▼ y Atrás vuelven aquí (lo hace el servicio [Zapping]).
 *  - Atrás cierra la lista o recuerda qué canal es. No saca de la app por accidente.
 *  - Los números (si el mando los tiene) van directos a un canal.
 */
class MainActivity : Activity() {

    private lateinit var canales: List<Canal>
    private var player: ExoPlayer? = null
    private var actual = 0

    private var listaAbierta = false
    private var selLista = 0
    /** La lista se abrió con ☰ viendo Atresplayer/Mediaset: si se cierra sin elegir, se vuelve a ese canal. */
    private var listaDesdeApp = false
    private var numeroTecleado = ""
    /** true mientras se está en Atresplayer/Mitele: al volver con "atrás" no se reabre sola. */
    private var enAppOficial = false
    /** Cambio de canal pedido desde dentro de Atresplayer (+1, -1, o 0 = solo volver). */
    private var zapPendiente: Int? = null

    private val logos = ConcurrentHashMap<String, Bitmap>()
    private val paquetes = HashMap<String, String?>()   // "Atresplayer" -> com.antena3.atresplayer.tv (o null si falta)

    private val handler = Handler(Looper.getMainLooper())
    private val ocultarCartel = Runnable { v<View>(R.id.cartel).visibility = View.GONE }
    private val cerrarListaSola = Runnable { cerrarListaSinElegir() }
    private val abrirApp = Runnable { abrirAppOficial(canales[actual]) }
    /** Viendo un canal nuestro: se cierra Mediaset por detrás y esta pantalla sigue delante. */
    private val cerrarMediaset = Runnable {
        val nuestra = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val todo = arrayOf(*vaciarMediaset(), nuestra).onEach { it.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION) }
        prefs.edit().putBoolean(PREF_MEDIASET_ABIERTA, false).apply()
        runCatching { startActivities(todo) }
    }
    private val noCarga = Runnable { aviso("Este canal no funciona ahora.\nPulsa ▲ o ▼ para cambiar.") }
    private val irANumero = Runnable {
        val n = numeroTecleado.toIntOrNull() ?: 0
        numeroTecleado = ""
        if (n in 1..canales.size) sintonizar(n - 1) else mostrarCartel()
    }

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }

    @Suppress("UNCHECKED_CAST")
    private fun <T : View> v(id: Int): T = findViewById<View>(id) as T

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Registro.empezar(this)
        setContentView(R.layout.activity_main)
        canales = Canal.leer(assets.open("canales.json").bufferedReader().readText())
        cargarLogos()
        prepararMandoTactil()
        zapPendiente = leerZap(intent)
    }

    /** Los logos van dentro de la app: se cargan una vez, en segundo plano, para que salgan al instante. */
    private fun cargarLogos() {
        Thread {
            for (c in canales) {
                val ruta = c.icono ?: continue
                runCatching { assets.open(ruta).use { BitmapFactory.decodeStream(it) } }
                    .getOrNull()?.let { logos[ruta] = it }
            }
        }.start()
    }

    private fun logo(c: Canal): Bitmap? = c.icono?.let { logos[it] }

    /** En móviles y tablets (pantalla táctil y sin ser tele) se enseñan botones que hacen de mando. */
    private fun prepararMandoTactil() {
        val pm = packageManager
        val esTactil = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        if (!esTactil) return
        v<View>(R.id.mandoTactil).visibility = View.VISIBLE
        mapOf(
            R.id.botonArriba to KeyEvent.KEYCODE_DPAD_UP,
            R.id.botonOk to KeyEvent.KEYCODE_DPAD_CENTER,
            R.id.botonAbajo to KeyEvent.KEYCODE_DPAD_DOWN,
            R.id.botonLista to KeyEvent.KEYCODE_MENU,
        ).forEach { (id, tecla) ->
            v<View>(id).setOnClickListener { onKeyDown(tecla, KeyEvent(KeyEvent.ACTION_DOWN, tecla)) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val zap = leerZap(intent) ?: return
        // Si la pantalla ya está en marcha se aplica ya; si no, lo hace onStart
        if (player != null) aplicarZap(zap) else zapPendiente = zap
    }

    private fun leerZap(i: Intent?): Int? {
        // Ir a un canal concreto por ADB: am start -n es.tvabuela/.MainActivity --ei canal 7
        val canal = i?.getIntExtra(EXTRA_CANAL, 0) ?: 0
        if (canal in 1..canales.size) {
            prefs.edit().putInt(PREF_ULTIMO_CANAL, canal - 1).apply()
            return ZAP_REABRIR
        }
        return if (i?.hasExtra(EXTRA_ZAP) == true) i.getIntExtra(EXTRA_ZAP, 0) else null
    }

    override fun onStart() {
        super.onStart()
        // Búfer corto al empezar: el canal arranca antes al cambiar (con buena WiFi va sobrado)
        val carga = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 30_000, 1_000, 2_000)
            .build()
        player = ExoPlayer.Builder(this).setLoadControl(carga).build().also { p ->
            v<PlayerView>(R.id.video).player = p
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) { handler.removeCallbacks(noCarga); aviso(null) }
                }
                override fun onPlayerError(error: PlaybackException) {
                    Registro.apuntar("No funciona ${canales[actual].nombre}: ${error.errorCodeName}")
                    handler.removeCallbacks(noCarga)
                    noCarga.run()
                }
            })
        }
        ocultarTransicion()
        Tiempo.actualizar { runOnUiThread { ponerTiempo() } }

        val zap = zapPendiente
        zapPendiente = null
        if (zap != null) {
            aplicarZap(zap)
            return
        }
        // Si se vuelve de Atresplayer con "atrás", no se reabre: se queda en el canal para poder cambiar
        val reabrir = !enAppOficial
        enAppOficial = false
        sintonizar(ultimoCanal(), abrirSola = reabrir)
    }

    /** El menú del Fire TV puede quedar encima sin llegar a parar esta pantalla: que no siga sonando debajo. */
    override fun onPause() {
        player?.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (!canales[actual].esApp) player?.play()
        Zapping.activo?.destapar()
    }

    private fun ultimoCanal(): Int = prefs.getInt(PREF_ULTIMO_CANAL, 0).let { if (it in canales.indices) it else 0 }

    /** Viene de Atresplayer: ▲ / ▼ cambian de canal; Atrás (0) se queda en el mismo sin reabrirlo. */
    private fun aplicarZap(zap: Int) {
        enAppOficial = false
        cerrarLista()
        when (zap) {
            0 -> sintonizar(ultimoCanal(), abrirSola = false)
            ZAP_REABRIR -> sintonizar(ultimoCanal())
            ZAP_LISTA -> {
                sintonizar(ultimoCanal(), abrirSola = false)
                aviso(null)
                abrirLista()
                listaDesdeApp = true
            }
            else -> sintonizar(ultimoCanal() + zap, pasando = true)
        }
    }

    override fun onStop() {
        // Al salir (o al abrir Atresplayer) se para el vídeo para no gastar datos
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onStop()
    }

    // ---------------------------------------------------------------- canales

    /** [pasando]: se llega con las flechas, así que se espera un poco por si se sigue pasando de canal. */
    private fun sintonizar(i: Int, abrirSola: Boolean = true, pasando: Boolean = false) {
        actual = (i + canales.size) % canales.size
        prefs.edit().putInt(PREF_ULTIMO_CANAL, actual).apply()
        val c = canales[actual]
        Registro.apuntar("Canal ${actual + 1} ${c.nombre}" + if (abrirSola) "" else " (sin abrir)")
        mostrarCartel()
        handler.removeCallbacks(noCarga)
        handler.removeCallbacks(abrirApp)
        ocultarTransicion()
        if (prefs.getString(PREF_APP_OFICIAL, null) in Zapping.APPS_DE_UNA_PANTALLA) {
            Sonido.callarALosDemas(this)
        }
        handler.removeCallbacks(cerrarMediaset)
        // Se espera un poco por si solo se está pasando por aquí camino de otro canal de Mediaset
        if (!c.esApp && prefs.getBoolean(PREF_MEDIASET_ABIERTA, false)) handler.postDelayed(cerrarMediaset, 1_500)
        val p = player ?: return
        p.stop()
        p.clearMediaItems()

        if (c.esApp) {
            if (abrirSola) {
                // Como en una tele: pantalla de "sintonizando" con el logo y, si no se sigue
                // pasando de canal, se abre la emisión en su app
                aviso(null)
                mostrarTransicion(c)
                handler.postDelayed(abrirApp, if (pasando) 500L else 50L)
            } else {
                aviso("Pulsa OK para seguir viendo ${c.nombre}\no ▲ ▼ para cambiar de canal")
            }
            return
        }
        aviso(null)
        handler.postDelayed(noCarga, 15_000)

        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        c.userAgent?.let { http.setUserAgent(it) }
        val item = MediaItem.Builder().setUri(c.url).apply {
            if (c.url!!.contains(".m3u8")) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        p.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(item))
        p.prepare()
        p.playWhenReady = true
    }

    private fun mostrarTransicion(c: Canal) {
        val vista = v<View>(R.id.transicion)
        rellenarTransicion(vista, actual + 1, c.nombre, logo(c))
        vista.visibility = View.VISIBLE
    }

    private fun ocultarTransicion() {
        v<View>(R.id.transicion).visibility = View.GONE
    }

    private fun hora(): String = SimpleDateFormat("HH:mm", Locale.forLanguageTag("es-ES")).format(Date())

    /** Icono y grados de Murcia junto a la hora (vacío si aún no hay dato o no hay internet). */
    private fun ponerTiempo() {
        val t = Tiempo.actual?.toString() ?: ""
        v<TextView>(R.id.cartelTiempo).text = t
        v<TextView>(R.id.listaTiempo).text = t
    }

    private fun mostrarCartel() {
        val c = canales[actual]
        val bmp = logo(c)
        v<ImageView>(R.id.cartelLogo).setImageBitmap(bmp)
        v<View>(R.id.cartelLogoCaja).visibility = if (bmp != null) View.VISIBLE else View.GONE
        v<TextView>(R.id.cartelNum).apply {
            text = (actual + 1).toString()
            visibility = if (bmp != null) View.INVISIBLE else View.VISIBLE
        }
        // Número en azul delante del nombre, como en las teles actuales: "3  Antena 3"
        v<TextView>(R.id.cartelNom).text = SpannableStringBuilder().apply {
            append((actual + 1).toString())
            setSpan(ForegroundColorSpan(Color.parseColor("#6E9BFF")), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append("  ").append(c.nombre)
        }
        v<TextView>(R.id.cartelInfo).text = if (c.esApp) "en ${c.app}" else ""
        v<View>(R.id.cartelDirecto).visibility = View.VISIBLE
        v<TextView>(R.id.cartelHora).text = hora()
        ponerTiempo()
        v<View>(R.id.cartel).visibility = View.VISIBLE
        handler.removeCallbacks(ocultarCartel)
        // En los canales de app el cartel se queda fijo, para que se sepa dónde se está
        if (!c.esApp) handler.postDelayed(ocultarCartel, 4_000)
    }

    private fun aviso(texto: String?) {
        val t = v<TextView>(R.id.aviso)
        t.text = texto ?: ""
        t.visibility = if (texto == null) View.GONE else View.VISIBLE
    }

    /** Paquete de la app oficial ("Atresplayer" -> com.antena3.atresplayer.tv), buscado una vez y guardado. */
    private fun paqueteDe(nombreApp: String): String? = paquetes.getOrPut(nombreApp) {
        val pm = packageManager
        listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).asSequence()
            .flatMap { cat -> pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0).asSequence() }
            .firstOrNull {
                it.loadLabel(pm).toString().contains(nombreApp, ignoreCase = true) ||
                    it.activityInfo.packageName.contains(nombreApp, ignoreCase = true)
            }?.activityInfo?.packageName
    }

    /** Abre Atresplayer, Mitele... directamente en la emisión del canal si se puede. */
    private fun abrirAppOficial(c: Canal) {
        val nombreApp = c.app ?: return
        val pkg = paqueteDe(nombreApp)
        if (pkg == null) {
            paquetes.remove(nombreApp)   // por si la instalan luego
            ocultarTransicion()
            aviso("Falta instalar la app $nombreApp.\nPide ayuda para instalarla desde la tienda.")
            return
        }
        // El servicio Zapping usa esto para saber en qué app tiene que vigilar las flechas
        prefs.edit().putString(PREF_APP_OFICIAL, pkg).apply()
        // Primero, directo a la emisión del canal; si la app no entiende el enlace, se abre sin más
        if (c.directo != null) {
            val directo = Intent(Intent.ACTION_VIEW, Uri.parse(c.directo)).setPackage(pkg)
            // La app de Mediaset no se reinicia: si ya estaba abierta, cambia de canal en 2-3 s en vez de 12-18
            directo.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // Atresplayer recibe el enlace en una ventana aparte. Si se cambió de canal mientras cargaba, esa
            // ventana sigue viva por detrás y, al darle otro enlace, pone el canal viejo: se empieza de nuevo.
            if (pkg !in Zapping.APPS_DE_UNA_PANTALLA) directo.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)
            // Tapa la carga de la otra app con nuestra pantalla hasta que empiece la emisión
            val zapping = Zapping.activo
            // Si Atresplayer sigue abierta en este mismo canal, basta con traerla delante: tarda la
            // mitad y no repite los anuncios. Si algo no cuadra, Zapping manda el enlace normal.
            val portada = if (pkg in Zapping.APPS_DE_UNA_PANTALLA) null
                else packageManager.getLeanbackLaunchIntentForPackage(pkg)
            // Se abre como si se hubiera entrado por su icono y, encima, el canal. Así Android reconoce luego
            // el icono como "esa misma ventana" y la trae delante con el canal puesto, no con la portada.
            val desdeCero = if (portada == null) arrayOf(directo) else arrayOf(
                Intent(portada).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK), directo
            )
            val volver = if (portada != null && zapping?.sigueAbierto(c.directo) == true) arrayOf(portada) else null
            zapping?.tapar(actual + 1, c.nombre, logo(c), c.directo, if (volver != null) desdeCero else null)
            val esMediaset = pkg in Zapping.APPS_DE_UNA_PANTALLA
            val antes = if (esMediaset) emptyArray() else vaciarMediaset()
            if (saltarA(*antes, *(volver ?: desdeCero))) {
                prefs.edit().putBoolean(PREF_MEDIASET_ABIERTA, esMediaset).apply()
                return
            }
            zapping?.destapar()
        }
        val pm = packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        if (intent != null) saltarA(intent)
    }

    /**
     * Lo que hay que abrir justo antes de otra cosa para que Mediaset se cierre (vacío si no está abierta).
     *
     * Callarla no basta: si estaba cargando o en anuncios, al rato arranca por detrás, se queda con el sonido y
     * Atresplayer se para con la imagen congelada. Android no deja cerrar otra app, pero sí vaciar su ventana:
     * como se abre algo encima a la vez, la nueva no llega a cargarse ni a verse.
     */
    private fun vaciarMediaset(): Array<Intent> {
        if (!prefs.getBoolean(PREF_MEDIASET_ABIERTA, false)) return emptyArray()
        return Zapping.APPS_DE_UNA_PANTALLA.mapNotNull { packageManager.getLeanbackLaunchIntentForPackage(it) }
            .onEach { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) }.toTypedArray()
    }

    /** Abre la otra app sin animación, para que parezca un cambio de canal y no un salto. */
    private fun saltarA(vararg intents: Intent): Boolean = try {
        intents.forEach { it.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION) }
        startActivities(intents)
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        enAppOficial = true
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    // ---------------------------------------------------------------- lista

    private fun abrirLista() {
        handler.removeCallbacks(abrirApp)
        ocultarTransicion()
        listaAbierta = true
        selLista = actual
        pintarLista()
        v<View>(R.id.lista).visibility = View.VISIBLE
        reiniciarTemporizadorLista()
    }

    private fun cerrarLista() {
        listaAbierta = false
        listaDesdeApp = false
        handler.removeCallbacks(cerrarListaSola)
        v<View>(R.id.lista).visibility = View.GONE
    }

    private fun cerrarListaSinElegir() {
        val volver = listaDesdeApp
        cerrarLista()
        if (volver) sintonizar(actual)
    }

    private fun reiniciarTemporizadorLista() {
        handler.removeCallbacks(cerrarListaSola)
        handler.postDelayed(cerrarListaSola, 15_000)
    }

    private fun pintarLista() {
        v<TextView>(R.id.listaHora).text = hora()
        ponerTiempo()
        val cont = v<LinearLayout>(R.id.listaItems)
        pintarFilas(cont, canales, selLista, actual, ::logo)
    }

    // ---------------------------------------------------------------- mando

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return true   // se atiende al soltarlo, en onKeyUp
        if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            numeroTecleado += (keyCode - KeyEvent.KEYCODE_0).toString()
            handler.removeCallbacks(abrirApp)
            ocultarTransicion()
            v<View>(R.id.cartelLogoCaja).visibility = View.GONE
            v<TextView>(R.id.cartelNum).apply { text = "$numeroTecleado-"; visibility = View.VISIBLE }
            v<TextView>(R.id.cartelNom).text = ""
            v<View>(R.id.cartelDirecto).visibility = View.INVISIBLE
            v<TextView>(R.id.cartelHora).text = hora()
            v<View>(R.id.cartel).visibility = View.VISIBLE
            handler.removeCallbacks(ocultarCartel)
            handler.removeCallbacks(irANumero)
            handler.postDelayed(irANumero, 1_500)
            return true
        }

        val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        val arriba = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP
        val abajo = keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN

        if (listaAbierta) {
            reiniciarTemporizadorLista()
            when {
                arriba -> { selLista = (selLista - 1 + canales.size) % canales.size; pintarLista() }
                abajo -> { selLista = (selLista + 1) % canales.size; pintarLista() }
                ok -> {
                    val volver = listaDesdeApp
                    cerrarLista()
                    if (selLista != actual || volver) sintonizar(selLista)
                }
                keyCode == KeyEvent.KEYCODE_MENU -> cerrarListaSinElegir()
                else -> return super.onKeyDown(keyCode, event)
            }
            return true
        }

        when {
            arriba -> sintonizar(actual + 1, pasando = true)
            abajo -> sintonizar(actual - 1, pasando = true)
            ok -> if (canales[actual].esApp) {
                handler.removeCallbacks(abrirApp)
                mostrarTransicion(canales[actual])
                abrirAppOficial(canales[actual])
            } else abrirLista()
            keyCode == KeyEvent.KEYCODE_MENU -> abrirLista()
            else -> return super.onKeyDown(keyCode, event)  // volumen, Home... los gestiona la tele
        }
        return true
    }

    /** Fire OS se queda con la pulsación de "Atrás" y a la app solo le llega cuando se suelta. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyUp(keyCode, event)
        pulsarAtras()
        return true
    }

    /** "Atrás" nunca cierra la app: cierra la lista o recuerda qué canal es. */
    private fun pulsarAtras() {
        if (listaAbierta) cerrarListaSinElegir() else mostrarCartel()
    }

    /** En Android 13+ "Atrás" puede llegar por aquí en vez de como tecla. */
    @Deprecated("Se mantiene para que Atrás se comporte igual en todos los Android")
    @Suppress("MissingSuperCall")
    override fun onBackPressed() = pulsarAtras()

    companion object {
        const val PREFS = "tv"
        const val PREF_APP_OFICIAL = "appOficial"
        private const val PREF_MEDIASET_ABIERTA = "mediasetAbierta"
        private const val PREF_ULTIMO_CANAL = "ultimoCanal"
        const val EXTRA_ZAP = "zap"
        const val EXTRA_CANAL = "canal"
        /** Valor de [EXTRA_ZAP]: volver a poner el último canal (al encender la tele o al pulsar Casa). */
        const val ZAP_REABRIR = 1000
        /** Valor de [EXTRA_ZAP]: abrir la lista de canales (botón ☰ dentro de Atresplayer o Mediaset). */
        const val ZAP_LISTA = 1001
    }
}
