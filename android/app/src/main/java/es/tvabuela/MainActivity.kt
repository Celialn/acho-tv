package es.tvabuela

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/**
 * Pantalla única de la app. Funciona como una tele normal:
 *  - Arranca en el último canal visto.
 *  - ▲ / ▼ (o CH+ / CH-) cambian de canal.
 *  - OK abre la lista de canales (o, en Antena 3, Nova..., abre su app oficial).
 *  - Atrás cierra la lista o recuerda qué canal es. No saca de la app por accidente.
 *  - Los números (si el mando los tiene) van directos a un canal.
 */
class MainActivity : Activity() {

    private lateinit var canales: List<Canal>
    private var player: ExoPlayer? = null
    private var actual = 0

    private var listaAbierta = false
    private var selLista = 0
    private var numeroTecleado = ""

    private val handler = Handler(Looper.getMainLooper())
    private val ocultarCartel = Runnable { v<View>(R.id.cartel).visibility = View.GONE }
    private val cerrarListaSola = Runnable { cerrarLista() }
    private val noCarga = Runnable { aviso("Este canal no funciona ahora.\nPulsa ▲ o ▼ para cambiar.") }
    private val irANumero = Runnable {
        val n = numeroTecleado.toIntOrNull() ?: 0
        numeroTecleado = ""
        if (n in 1..canales.size) sintonizar(n - 1) else mostrarCartel()
    }

    private val prefs by lazy { getSharedPreferences("tv", MODE_PRIVATE) }

    @Suppress("UNCHECKED_CAST")
    private fun <T : View> v(id: Int): T = findViewById<View>(id) as T

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        canales = Canal.leer(assets.open("canales.json").bufferedReader().readText())
    }

    override fun onStart() {
        super.onStart()
        player = ExoPlayer.Builder(this).build().also { p ->
            v<PlayerView>(R.id.video).player = p
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) { handler.removeCallbacks(noCarga); aviso(null) }
                }
                override fun onPlayerError(error: PlaybackException) {
                    handler.removeCallbacks(noCarga)
                    noCarga.run()
                }
            })
        }
        val ultimo = prefs.getInt("ultimoCanal", 0)
        sintonizar(if (ultimo in canales.indices) ultimo else 0)
    }

    override fun onStop() {
        // Al salir (o al abrir Atresplayer) se para el vídeo para no gastar datos
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        super.onStop()
    }

    // ---------------------------------------------------------------- canales

    private fun sintonizar(i: Int) {
        actual = (i + canales.size) % canales.size
        prefs.edit().putInt("ultimoCanal", actual).apply()
        val c = canales[actual]
        mostrarCartel()
        handler.removeCallbacks(noCarga)
        val p = player ?: return
        p.stop()
        p.clearMediaItems()

        if (c.esApp) {
            aviso("Pulsa OK para ver ${c.nombre}\n(se abre ${c.app})")
            return
        }
        aviso("Cargando ${c.nombre}…")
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

    private fun mostrarCartel() {
        v<TextView>(R.id.cartelNum).text = (actual + 1).toString()
        v<TextView>(R.id.cartelNom).text = canales[actual].nombre
        v<View>(R.id.cartel).visibility = View.VISIBLE
        handler.removeCallbacks(ocultarCartel)
        // En los canales de app el cartel se queda fijo, para que se sepa dónde se está
        if (!canales[actual].esApp) handler.postDelayed(ocultarCartel, 4_000)
    }

    private fun aviso(texto: String?) {
        val t = v<TextView>(R.id.aviso)
        t.text = texto ?: ""
        t.visibility = if (texto == null) View.GONE else View.VISIBLE
    }

    /** Abre Atresplayer, Mitele... buscando la app instalada por su nombre. */
    private fun abrirAppOficial(c: Canal) {
        val nombreApp = c.app ?: return
        val pm = packageManager
        val candidatas = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { cat ->
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
        }
        val encontrada = candidatas.firstOrNull {
            it.loadLabel(pm).toString().contains(nombreApp, ignoreCase = true) ||
                it.activityInfo.packageName.contains(nombreApp, ignoreCase = true)
        }
        if (encontrada == null) {
            aviso("Falta instalar la app $nombreApp.\nPide ayuda para instalarla desde la tienda.")
            return
        }
        val pkg = encontrada.activityInfo.packageName
        // Primero, directo a la emisión del canal; si la app no entiende el enlace, se abre sin más
        if (c.directo != null) {
            val directo = Intent(Intent.ACTION_VIEW, Uri.parse(c.directo)).setPackage(pkg)
            try {
                startActivity(directo)
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        if (intent != null) startActivity(intent)
    }

    // ---------------------------------------------------------------- lista

    private fun abrirLista() {
        listaAbierta = true
        selLista = actual
        pintarLista()
        v<View>(R.id.lista).visibility = View.VISIBLE
        reiniciarTemporizadorLista()
    }

    private fun cerrarLista() {
        listaAbierta = false
        v<View>(R.id.lista).visibility = View.GONE
    }

    private fun reiniciarTemporizadorLista() {
        handler.removeCallbacks(cerrarListaSola)
        handler.postDelayed(cerrarListaSola, 15_000)
    }

    private fun pintarLista() {
        val cont = v<LinearLayout>(R.id.listaItems)
        cont.removeAllViews()
        val visibles = 9
        val desde = (selLista - visibles / 2).coerceAtMost(canales.size - visibles).coerceAtLeast(0)
        for (idx in desde until minOf(desde + visibles, canales.size)) {
            val sel = idx == selLista
            cont.addView(TextView(this).apply {
                text = "${idx + 1}   ${canales[idx].nombre}"
                textSize = 28f
                setPadding(20, 10, 20, 10)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (sel) Color.BLACK else Color.WHITE)
                setBackgroundColor(if (sel) Color.parseColor("#FFD23F") else Color.TRANSPARENT)
            })
        }
    }

    // ---------------------------------------------------------------- mando

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            numeroTecleado += (keyCode - KeyEvent.KEYCODE_0).toString()
            v<TextView>(R.id.cartelNum).text = "$numeroTecleado-"
            v<TextView>(R.id.cartelNom).text = ""
            v<View>(R.id.cartel).visibility = View.VISIBLE
            handler.removeCallbacks(irANumero)
            handler.postDelayed(irANumero, 1_500)
            return true
        }

        val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        val arriba = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP
        val abajo = keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN
        val atras = keyCode == KeyEvent.KEYCODE_BACK

        if (listaAbierta) {
            reiniciarTemporizadorLista()
            when {
                arriba -> { selLista = (selLista - 1 + canales.size) % canales.size; pintarLista() }
                abajo -> { selLista = (selLista + 1) % canales.size; pintarLista() }
                ok -> { cerrarLista(); if (selLista != actual) sintonizar(selLista) }
                atras || keyCode == KeyEvent.KEYCODE_MENU -> cerrarLista()
                else -> return super.onKeyDown(keyCode, event)
            }
            return true
        }

        when {
            arriba -> sintonizar(actual + 1)
            abajo -> sintonizar(actual - 1)
            ok -> if (canales[actual].esApp) abrirAppOficial(canales[actual]) else abrirLista()
            keyCode == KeyEvent.KEYCODE_MENU -> abrirLista()
            atras -> mostrarCartel()   // no sale de la app: solo recuerda el canal
            else -> return super.onKeyDown(keyCode, event)  // volumen, Home... los gestiona la tele
        }
        return true
    }
}
