package es.tvabuela

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast

/**
 * Hace que dentro de Atresplayer (o Mitele) el mando funcione como en una tele normal:
 * mientras se ve la emisión, ▲ / ▼ (y CH+ / CH-) vuelven a TV Abuela cambiando de canal,
 * y Atrás vuelve a TV Abuela en el mismo canal.
 *
 * Solo actúa en la app oficial que abrió TV Abuela y solo en su reproductor: en los menús de
 * esa app las flechas siguen funcionando con normalidad.
 *
 * También pone la "cortina": nuestra pantalla de sintonizando por encima de la otra app mientras
 * carga, hasta que empieza a sonar la emisión.
 *
 * Y hace que la tele esté siempre en TV Abuela: al despertar el aparato se abre sola, y el botón
 * Casa no saca de ella salvo que se pulse dos veces seguidas.
 *
 * Es un servicio de accesibilidad (la única forma de leer el mando cuando otra app está delante).
 * Se activa una vez en Ajustes > Accesibilidad, o por ADB:
 *   adb shell settings put secure enabled_accessibility_services es.tvabuela/es.tvabuela.Zapping
 *   adb shell settings put secure accessibility_enabled 1
 * Ojo: forzar el cierre de TV Abuela lo desactiva.
 */
class Zapping : AccessibilityService() {

    private var paqueteDelante: String? = null
    private var pantallaDelante: String? = null
    /** En el móvil (sin flechas) los botones de volumen hacen de ▲ / ▼ para poder probarlo. */
    private var esMovil = false

    private val handler = Handler(Looper.getMainLooper())
    private val quitarCortina = Runnable {
        // Solo cuenta como cargado si de verdad está sonando en el reproductor
        if (abriendo != null && enReproductor() && hayVideoSonando()) cargado = abriendo
        destapar()
    }
    private var cortina: View? = null
    /** Al cambiar de canal dentro de la misma app, el anterior sigue sonando un momento: no cuenta. */
    private var suenaElAnterior = false
    private var limiteCortina = 0L

    /** Enlace que se está abriendo, y el último que llegó a verse (la otra app sigue en él por detrás). */
    private var abriendo: String? = null
    private var cargado: String? = null
    /** Si se intenta volver sin recargar y no sale bien, se manda este enlace normal. */
    private var enlaceDeRespaldo: Intent? = null
    private val usarRespaldo = Runnable { mandarRespaldo() }
    private val mirarSiVolvio = Runnable { if (!enReproductor()) mandarRespaldo() }
    private var apagadaDesde = 0L
    private var vigilaSonido: AudioManager.AudioPlaybackCallback? = null

    /** Menús de inicio del aparato (el de Amazon o el de Android TV). */
    private var menusDeInicio = emptySet<String>()
    private var ultimaCasa = 0L
    /** true tras pulsar Casa dos veces: se deja usar el menú hasta volver a TV Abuela o apagar. */
    private var salidaPermitida = false

    private val alDespertar = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                apagadaDesde = SystemClock.elapsedRealtime()
                return
            }
            // Tras un buen rato dormida, la emisión puede haber caducado: se abre de nuevo
            if (SystemClock.elapsedRealtime() - apagadaDesde > MAX_DORMIDA_MS) cargado = null
            // El Fire TV no se apaga, se duerme: despertarlo es "encender la tele"
            salidaPermitida = false
            volverATvAbuela(MainActivity.ZAP_REABRIR)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activo = this
        esMovil = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        menusDeInicio = packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }
            .filter { it != "com.android.settings" && it != "com.amazon.tv.settings.v2" }.toSet()
        if (!esMovil) registerReceiver(
            alDespertar, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        )
        // Se pide también aquí recibir el mando (algunos sistemas no lo toman solo del XML)
        serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS }
        Log.i(TAG, "Conectado, flags=${serviceInfo.flags}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Este evento también llega por menús, capas y controles del reproductor: solo cuentan
        // las pantallas de verdad (actividades); si no, el reproductor quedaría "tapado".
        if (!esPantalla(pkg, cls)) return
        paqueteDelante = pkg
        pantallaDelante = cls
        Log.i(TAG, "Delante: $pkg / $cls")
        if (pkg == packageName) salidaPermitida = false
        if (pkg in menusDeInicio) haSalidoElMenu()
        // La otra app enseña su portada y no el reproductor: ya no sigue en el canal
        if (pkg == appOficial() && pkg !in APPS_DE_UNA_PANTALLA && !enReproductor()) {
            cargado = null
            mandarRespaldo()
        }
        if (cortina == null) return
        // Si hay algo que la persona tiene que ver (inicio de sesión, cookies, menú del aparato), fuera cortina
        val hayQueVerlo = listOf("notice", "login", "consent").any { cls.contains(it, ignoreCase = true) }
        if (hayQueVerlo || (pkg != packageName && pkg != appOficial())) destapar() else comprobarSonido()
    }

    private fun appOficial(): String? = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
        .getString(MainActivity.PREF_APP_OFICIAL, null)

    private fun enReproductor() = paqueteDelante != null && paqueteDelante == appOficial() &&
        (pantallaDelante?.contains("player", ignoreCase = true) == true ||
            (paqueteDelante in APPS_DE_UNA_PANTALLA && pantallaDelante != null && enDirectoNuestro))

    /** true si la app oficial la abrimos nosotros en un canal (y no la persona desde el menú). */
    private var enDirectoNuestro = false

    private fun volverATvAbuela(zap: Int) = startActivity(
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(MainActivity.EXTRA_ZAP, zap)
    )

    // ---------------------------------------------------------------- botón Casa

    /** Casa una vez: se vuelve a TV Abuela. Dos veces seguidas: se deja salir al menú. */
    private fun haSalidoElMenu() {
        enDirectoNuestro = false
        if (esMovil || salidaPermitida) return
        val ahora = SystemClock.elapsedRealtime()
        if (ahora - ultimaCasa < DOBLE_CASA_MS) {
            salidaPermitida = true
            cargado = null   // a partir de aquí la persona puede cambiar lo que hay en la otra app
            return
        }
        ultimaCasa = ahora
        volverATvAbuela(MainActivity.ZAP_REABRIR)
        Toast.makeText(this, "Para salir, pulsa Casa dos veces seguidas", Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------------- cortina

    /** Pone la pantalla de sintonizando encima de todo. No coge el foco: la otra app carga debajo. */
    fun tapar(numero: Int, nombre: String, logo: Bitmap?, enlace: String, respaldo: Intent?) {
        destapar()
        // Pasar por Mediaset no cambia el canal en el que se quedó Atresplayer
        abriendo = if (appOficial() in APPS_DE_UNA_PANTALLA) null else enlace
        if (abriendo != null) cargado = null
        enlaceDeRespaldo = respaldo
        if (respaldo != null) {
            handler.postDelayed(mirarSiVolvio, 3_000)
            handler.postDelayed(usarRespaldo, ESPERA_RESPALDO_MS)
        }
        pantallaDelante = null
        enDirectoNuestro = true
        val vista = LayoutInflater.from(ContextThemeWrapper(this, R.style.Tema)).inflate(R.layout.transicion, null)
        vista.findViewById<ImageView>(R.id.transLogo).setImageBitmap(logo)
        vista.findViewById<TextView>(R.id.transNum).apply {
            text = numero.toString()
            visibility = if (logo != null) View.GONE else View.VISIBLE
        }
        vista.findViewById<TextView>(R.id.transNombre).text = nombre
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        )
        try {
            getSystemService(WindowManager::class.java).addView(vista, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se pudo poner la cortina", e)   // se ve la carga de la otra app, nada más
            return
        }
        cortina = vista
        suenaElAnterior = hayVideoSonando()
        Log.i(TAG, "Cortina puesta: $nombre")
        // Pase lo que pase se quita sola: nunca debe dejar la tele tapada
        limiteCortina = SystemClock.uptimeMillis() + if (Build.VERSION.SDK_INT >= 26) 25_000L else 8_000L
        programarFin(0)
        if (Build.VERSION.SDK_INT >= 26) {
            vigilaSonido = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = comprobarSonido()
            }.also { getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(it, handler) }
        }
    }

    /** true si la otra app se quedó por detrás en ese canal, ya cargado. */
    fun sigueAbierto(enlace: String) = cargado == enlace

    private fun mandarRespaldo() {
        handler.removeCallbacks(mirarSiVolvio)
        handler.removeCallbacks(usarRespaldo)
        val enlace = enlaceDeRespaldo ?: return
        enlaceDeRespaldo = null
        if (cortina == null) return
        Log.i(TAG, "No se pudo volver sin recargar: enlace normal")
        runCatching { startActivity(enlace.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
    }

    /** La emisión ha empezado cuando el reproductor está delante y ya suena. */
    private fun comprobarSonido() {
        if (Build.VERSION.SDK_INT < 26 || cortina == null) return
        if (!hayVideoSonando()) {
            suenaElAnterior = false
            programarFin(0)   // se ha callado: era un resto del canal anterior, se sigue esperando
            return
        }
        if (suenaElAnterior || !enReproductor()) return
        programarFin(700)   // tiene que seguir sonando un momento: así ya hay imagen y es el canal nuevo
    }

    /** Quita la cortina dentro de [ms] (0 = solo al agotarse el tiempo máximo). */
    private fun programarFin(ms: Long) {
        handler.removeCallbacks(quitarCortina)
        val ahora = SystemClock.uptimeMillis()
        handler.postAtTime(quitarCortina, if (ms > 0) minOf(ahora + ms, limiteCortina) else limiteCortina)
    }

    private fun hayVideoSonando() = Build.VERSION.SDK_INT >= 26 &&
        getSystemService(AudioManager::class.java).activePlaybackConfigurations
            .any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }

    fun destapar() {
        handler.removeCallbacks(quitarCortina)
        handler.removeCallbacks(mirarSiVolvio)
        handler.removeCallbacks(usarRespaldo)
        enlaceDeRespaldo = null
        vigilaSonido?.let {
            if (Build.VERSION.SDK_INT >= 26) getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(it)
        }
        vigilaSonido = null
        cortina?.let { getSystemService(WindowManager::class.java).removeViewImmediate(it) }
        if (cortina != null) Log.i(TAG, "Cortina quitada")
        cortina = null
    }

    override fun onDestroy() {
        destapar()
        if (!esMovil) runCatching { unregisterReceiver(alDespertar) }
        if (activo === this) activo = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- mando

    private fun esPantalla(pkg: String, cls: String): Boolean = try {
        packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) Log.i(TAG, "Llega tecla ${event.keyCode}")
        val zap = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            KeyEvent.KEYCODE_BACK -> 0
            KeyEvent.KEYCODE_MENU -> MainActivity.ZAP_LISTA
            KeyEvent.KEYCODE_VOLUME_UP -> if (esMovil) 1 else return false
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (esMovil) -1 else return false
            // Con la cortina puesta no se ve la otra app: que OK y los lados no toquen nada a ciegas
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return cortina != null
            else -> return false
        }
        val enDirecto = cortina != null || enReproductor()
        if (event.action == KeyEvent.ACTION_DOWN) {
            Log.i(TAG, "Tecla ${event.keyCode}: delante=$paqueteDelante/$pantallaDelante -> ${if (enDirecto) "cambio" else "nada"}")
        }
        if (!enDirecto) return false

        // Se "come" la tecla (al pulsar y al soltar) y se vuelve a TV Abuela al soltarla
        if (event.action == KeyEvent.ACTION_UP) {
            pantallaDelante = null
            volverATvAbuela(zap)
        }
        return true
    }

    override fun onInterrupt() {}

    companion object {
        private const val TAG = "Zapping"
        private const val DOBLE_CASA_MS = 4_000L
        private const val ESPERA_RESPALDO_MS = 14_000L
        private const val MAX_DORMIDA_MS = 30 * 60_000L

        /** Apps hechas en una sola pantalla: no se puede saber por su nombre si están en el reproductor. */
        val APPS_DE_UNA_PANTALLA = setOf("tv.accedo.mitele_xdk")

        /** El servicio en marcha, o null si no está activado en Accesibilidad. */
        var activo: Zapping? = null
            private set
    }
}
