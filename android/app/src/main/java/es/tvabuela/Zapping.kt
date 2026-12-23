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
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import java.io.FileDescriptor
import java.io.PrintWriter

/**
 * Hace que dentro de Atresplayer (o Mitele) el mando funcione como en una tele normal:
 * mientras se ve la emisión, ▲ / ▼ (y CH+ / CH-) vuelven a Acho TV cambiando de canal,
 * y Atrás vuelve a Acho TV en el mismo canal.
 *
 * Solo actúa en la app oficial que abrió Acho TV y solo en su reproductor: en los menús de
 * esa app las flechas siguen funcionando con normalidad.
 *
 * También decide cuándo poner y quitar la [Cortina] que tapa la carga de la otra app.
 *
 * Y hace que la tele esté siempre en Acho TV: al despertar el aparato se abre sola, y el botón
 * Casa no saca de ella salvo que se pulse dos veces seguidas.
 *
 * Es un servicio de accesibilidad (la única forma de leer el mando cuando otra app está delante).
 * Se activa una vez en Ajustes > Accesibilidad, o por ADB:
 *   adb shell settings put secure enabled_accessibility_services es.tvabuela/es.tvabuela.Zapping
 *   adb shell settings put secure accessibility_enabled 1
 * Ojo: forzar el cierre de Acho TV lo desactiva.
 */
class Zapping : AccessibilityService() {

    private var paqueteDelante: String? = null
    private var pantallaDelante: String? = null
    /** En el móvil (sin flechas) los botones de volumen hacen de ▲ / ▼ para poder probarlo. */
    private var esMovil = false

    private val handler = Handler(Looper.getMainLooper())
    private val cortina = Cortina(this, handler, ::enReproductor, ::enMediaset) { seVe ->
        // Solo cuenta como cargado si de verdad está sonando en el reproductor
        if (seVe && abriendo != null) cargado = abriendo
        destapar()
    }

    /** Enlace que se está abriendo, y el último que llegó a verse (la otra app sigue en él por detrás). */
    private var abriendo: String? = null
    private var cargado: String? = null
    /** Si se intenta volver sin recargar y no sale bien, se manda este enlace normal. */
    private var enlaceDeRespaldo: Array<Intent>? = null
    private val usarRespaldo = Runnable { mandarRespaldo() }
    private val mirarSiVolvio = Runnable { if (!enReproductor()) mandarRespaldo() }
    private var apagadaDesde = 0L

    /** Menús de inicio del aparato (el de Amazon o el de Android TV). */
    private var menusDeInicio = emptySet<String>()
    private var ultimaCasa = 0L
    /** true tras pulsar Casa dos veces: se deja usar el menú hasta volver a Acho TV o apagar. */
    private var salidaPermitida = false

    /** Cuándo se quedó sin señal el cable HDMI (0 = la tele está encendida). */
    private var teleApagadaDesde = 0L
    private var ultimaVuelta = 0L
    private val mirarSiSigueSonando = Runnable { if (!cortina.puesta && !cortina.haySonido()) encender() }

    /**
     * El mando puede apagar solo la tele: el Fire TV sigue despierto y lo único que nota es que el
     * cable HDMI se queda sin señal, y que la recupera al encenderla.
     */
    private val alEnchufarHdmi = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val ahora = SystemClock.elapsedRealtime()
            if (intent.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1) == 0) {
                if (teleApagadaDesde == 0L) teleApagadaDesde = ahora
                return
            }
            val apagada = if (teleApagadaDesde == 0L) 0L else ahora - teleApagadaDesde
            teleApagadaDesde = 0L
            if (apagada < CORTE_HDMI_MS) return   // un parpadeo de la señal, no un apagado
            Registro.apuntar("Tele encendida tras ${apagada / 1000} s")
            if (apagada > MAX_DORMIDA_MS) cargado = null
            val viendoLaTele = paqueteDelante == packageName || paqueteDelante == appOficial()
            // Si se quedó en un canal y sigue sonando, no hace falta volver a cargarlo
            if (viendoLaTele) handler.postDelayed(mirarSiSigueSonando, 3_000) else encender()
        }
    }

    /** "Encender la tele": se vuelve al último canal, aunque antes se hubiera salido al menú. */
    private fun encender() {
        salidaPermitida = false
        val ahora = SystemClock.elapsedRealtime()
        if (ahora - ultimaVuelta < 5_000) return   // ya se está volviendo
        ultimaVuelta = ahora
        volverALaTele(MainActivity.ZAP_REABRIR)
    }

    private val alDespertar = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Registro.apuntar(if (intent.action == Intent.ACTION_SCREEN_OFF) "Se duerme" else "Se despierta")
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                apagadaDesde = SystemClock.elapsedRealtime()
                return
            }
            // Tras un buen rato dormida, la emisión puede haber caducado: se abre de nuevo
            if (SystemClock.elapsedRealtime() - apagadaDesde > MAX_DORMIDA_MS) cargado = null
            // El Fire TV no se apaga, se duerme: despertarlo es "encender la tele"
            encender()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activo = this
        Registro.empezar(this)
        esMovil = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        menusDeInicio = packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }
            .filter { it != "com.android.settings" && it != "com.amazon.tv.settings.v2" }.toSet()
        if (!esMovil) {
            registerReceiver(
                alDespertar, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            )
            registerReceiver(alEnchufarHdmi, IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG))
            // Antes de Android 8 no se puede saber si suena algo
            if (Build.VERSION.SDK_INT >= 26) {
                handler.postDelayed(vigilar, 4_000)
                vigilaIntruso = object : AudioManager.AudioPlaybackCallback() {
                    override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                        // Mediaset empieza a sonar y casi un segundo después reclama el sonido: antes no sirve
                        if (intentos > 0 || !cortina.suenaMediasetDetras()) return
                        handler.removeCallbacks(rescatar)
                        handler.postDelayed(rescatar, 2_000)
                    }
                }.also { getSystemService(AudioManager::class.java).registerAudioPlaybackCallback(it, handler) }
            }
        }
        // Se pide también aquí recibir el mando (algunos sistemas no lo toman solo del XML)
        serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS }
        Registro.apuntar("Conectado, flags=${serviceInfo.flags}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Este evento también llega por menús, capas y controles del reproductor: solo cuentan
        // las pantallas de verdad (actividades); si no, el reproductor quedaría "tapado".
        if (!esPantalla(pkg, cls)) return
        // Aviso atrasado de Mediaset cuando ya se está abriendo otro canal: no es lo que hay delante
        if (cortina.puesta && pkg in APPS_DE_UNA_PANTALLA && pkg != appOficial()) return
        paqueteDelante = pkg
        pantallaDelante = cls
        Registro.apuntar("Delante: $pkg / $cls")
        if (pkg == packageName) salidaPermitida = false
        if (pkg in menusDeInicio) haSalidoElMenu()
        // La otra app enseña su portada y no el reproductor: ya no sigue en el canal
        if (pkg == appOficial() && pkg !in APPS_DE_UNA_PANTALLA && !enReproductor()) {
            cargado = null
            mandarRespaldo()
        }
        if (!cortina.puesta) return
        // Si hay algo que la persona tiene que ver (inicio de sesión, cookies, menú del aparato), fuera cortina
        val hayQueVerlo = listOf("notice", "login", "consent").any { cls.contains(it, ignoreCase = true) }
        if (hayQueVerlo || (pkg != packageName && pkg != appOficial())) destapar() else cortina.comprobar()
    }

    private fun appOficial(): String? = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
        .getString(MainActivity.PREF_APP_OFICIAL, null)

    private fun enReproductor() = paqueteDelante != null && paqueteDelante == appOficial() &&
        // Solo el nombre de la pantalla: "player" también está en el paquete de Atresplayer
        (pantallaDelante?.substringAfterLast('.')?.contains("player", ignoreCase = true) == true ||
            (paqueteDelante in APPS_DE_UNA_PANTALLA && pantallaDelante != null && enDirectoNuestro))

    /** Se está viendo (o abriendo) un canal de Mediaset. Con Acho TV delante ya no, aunque fuera la última app. */
    private fun enMediaset(): Boolean =
        appOficial() in APPS_DE_UNA_PANTALLA && (cortina.puesta || paqueteDelante != packageName)

    /** true si la app oficial la abrimos nosotros en un canal (y no la persona desde el menú). */
    private var enDirectoNuestro = false

    private fun volverALaTele(zap: Int) = startActivity(
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(MainActivity.EXTRA_ZAP, zap)
    )

    // ---------------------------------------------------------------- canal pillado

    /** Desde cuándo está el canal delante sin sonar (0 = suena o no toca vigilarlo). */
    private var calladoDesde = 0L
    private var sonaba = false
    /** Cuándo se ha vuelto a cargar solo, para no pasarse la tarde intentándolo si no hay emisión. */
    private val recargas = ArrayDeque<Long>()
    /** La persona ha pulsado OK o pausa: puede que lo haya parado ella. */
    private var pausaPosible = false

    /** Si el canal se queda pillado (delante pero sin sonido un buen rato), se vuelve a cargar solo. */
    private val vigilar = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 4_000)
            val suena = cortina.haySonido()
            if (suena != sonaba) {
                sonaba = suena
                if (enReproductor()) Registro.apuntar(if (suena) "Vuelve a sonar" else "Se ha callado")
            }
            if (suena) pausaPosible = false
            if (suena || pausaPosible || cortina.puesta || teleApagadaDesde != 0L || !enReproductor() ||
                !getSystemService(PowerManager::class.java).isInteractive
            ) {
                calladoDesde = 0L
                return
            }
            val ahora = SystemClock.elapsedRealtime()
            if (calladoDesde == 0L) calladoDesde = ahora
            if (ahora - calladoDesde < PILLADO_MS) return
            recargar()
        }
    }

    private fun recargar() {
        val ahora = SystemClock.elapsedRealtime()
        while (recargas.isNotEmpty() && ahora - recargas.first() > 10 * 60_000L) recargas.removeFirst()
        if (recargas.size >= 3) return
        recargas.addLast(ahora)
        calladoDesde = 0L
        Registro.apuntar("Canal pillado: se vuelve a cargar")
        cargado = null   // desde cero, no traer delante lo mismo que se ha pillado
        volverALaTele(MainActivity.ZAP_REABRIR)
    }

    // ---------------------------------------------------------------- Mediaset por detrás

    private var vigilaIntruso: AudioManager.AudioPlaybackCallback? = null
    private val rescates = ArrayDeque<Long>()
    private val rescatar = Runnable { rescatarDeMediaset() }
    /** Cuántas veces se ha dado a "play" en el rescate en marcha (0 = no hay ninguno). */
    private var intentos = 0

    /**
     * Si se sale de Mediaset mientras carga, a los 15-20 s arranca igualmente aunque se haya cerrado su ventana:
     * se queda con el sonido y Atresplayer se para con la imagen congelada. Se le da a "play" a Atresplayer, que
     * recupera el sonido y sigue donde estaba, sin recargar; Mediaset, al perderlo, se calla.
     */
    private fun rescatarDeMediaset() {
        val nuestra = paqueteDelante == packageName
        val detras = cortina.suenaMediasetDetras()
        if (cortina.puesta || (!nuestra && !enReproductor()) || (!detras && (intentos == 0 || cortina.haySonido()))) {
            if (intentos > 0) Registro.apuntar(if (cortina.puesta) "Rescate a medias: otro canal" else "Rescatado")
            intentos = 0
            return
        }
        if (intentos == 0) {
            val ahora = SystemClock.elapsedRealtime()
            while (rescates.isNotEmpty() && ahora - rescates.first() > 60_000) rescates.removeFirst()
            if (rescates.size >= 4) return   // no está sirviendo: que no se quede dándole sin parar
            rescates.addLast(ahora)
            Registro.apuntar("Mediaset suena por detrás: se la calla")
        }
        if (nuestra) {   // nuestro reproductor no se para: basta con quitarle el sonido a ella
            Sonido.callarALosDemas(this)
            return
        }
        if (++intentos > 6) {
            intentos = 0
            Registro.apuntar("No se ha podido rescatar")
            Sonido.callarALosDemas(this)
            recargar()
            return
        }
        darAlPlay()
        handler.postDelayed(rescatar, 2_500)
    }

    private fun darAlPlay() {
        val audio = getSystemService(AudioManager::class.java)
        for (accion in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            audio.dispatchMediaKeyEvent(KeyEvent(accion, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
    }

    // ---------------------------------------------------------------- botón Casa

    /** Casa una vez: se vuelve a Acho TV. Dos veces seguidas: se deja salir al menú. */
    private fun haSalidoElMenu() {
        enDirectoNuestro = false
        if (esMovil || salidaPermitida) return
        val ahora = SystemClock.elapsedRealtime()
        if (ahora - ultimaCasa < DOBLE_CASA_MS) {
            salidaPermitida = true
            Sonido.callarALosDemas(this)
            cargado = null   // a partir de aquí la persona puede cambiar lo que hay en la otra app
            return
        }
        ultimaCasa = ahora
        volverALaTele(MainActivity.ZAP_REABRIR)
        Toast.makeText(this, "Para salir, pulsa Casa dos veces seguidas", Toast.LENGTH_LONG).show()
    }

    // ---------------------------------------------------------------- cortina

    /** Tapa la carga de la otra app. [respaldo]: enlace normal, por si volver sin recargar no sale bien. */
    fun tapar(numero: Int, nombre: String, logo: Bitmap?, enlace: String, respaldo: Array<Intent>?) {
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
        pausaPosible = false
        enDirectoNuestro = true
        cortina.poner(numero, nombre, logo)
    }

    /** true si la otra app se quedó por detrás en ese canal, ya cargado. */
    fun sigueAbierto(enlace: String) = cargado == enlace

    private fun mandarRespaldo() {
        handler.removeCallbacks(mirarSiVolvio)
        handler.removeCallbacks(usarRespaldo)
        val enlace = enlaceDeRespaldo ?: return
        enlaceDeRespaldo = null
        if (!cortina.puesta) return
        Registro.apuntar("No se pudo volver sin recargar: enlace normal")
        enlace.forEach { it.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION) }
        runCatching { startActivities(enlace) }
    }

    fun destapar() {
        handler.removeCallbacks(mirarSiVolvio)
        handler.removeCallbacks(usarRespaldo)
        enlaceDeRespaldo = null
        cortina.quitar()
    }

    override fun onDestroy() {
        destapar()
        handler.removeCallbacks(mirarSiSigueSonando)
        handler.removeCallbacks(vigilar)
        handler.removeCallbacks(rescatar)
        if (Build.VERSION.SDK_INT >= 26) {
            vigilaIntruso?.let { getSystemService(AudioManager::class.java).unregisterAudioPlaybackCallback(it) }
        }
        if (!esMovil) {
            runCatching { unregisterReceiver(alDespertar) }
            runCatching { unregisterReceiver(alEnchufarHdmi) }
        }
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
        if (event.keyCode in TECLAS_DE_PAUSA && !cortina.puesta) pausaPosible = true
        val zap = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            KeyEvent.KEYCODE_BACK -> 0
            KeyEvent.KEYCODE_MENU -> MainActivity.ZAP_LISTA
            KeyEvent.KEYCODE_VOLUME_UP -> if (esMovil) 1 else return false
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (esMovil) -1 else return false
            // Con la cortina puesta no se ve la otra app: que OK y los lados no toquen nada a ciegas
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return cortina.puesta
            else -> return false
        }
        val enDirecto = cortina.puesta || enReproductor()
        if (event.action == KeyEvent.ACTION_DOWN) {
            val tecla = "Tecla ${event.keyCode}: delante=$paqueteDelante/$pantallaDelante"
            // En los menús del aparato no pinta nada: no se guarda en el diario
            if (enDirecto) Registro.apuntar("$tecla -> cambio") else Log.i(TAG, "$tecla -> nada")
        }
        if (!enDirecto) return false

        // Se "come" la tecla (al pulsar y al soltar) y se vuelve a Acho TV al soltarla
        if (event.action == KeyEvent.ACTION_UP) {
            pantallaDelante = null
            volverALaTele(zap)
        }
        return true
    }

    override fun onInterrupt() {}

    /** Enseña el diario: adb shell dumpsys activity service es.tvabuela/.Zapping */
    override fun dump(fd: FileDescriptor, writer: PrintWriter, args: Array<String>?) = Registro.volcar(writer)

    companion object {
        private const val TAG = "Zapping"
        private const val DOBLE_CASA_MS = 4_000L
        /** Volver sin recargar suena a los 6-10 s: si pasa de aquí, es que se ha atascado. */
        private const val ESPERA_RESPALDO_MS = 12_000L
        /** Un canal en marcha nunca está tanto tiempo sin sonar, ni entre anuncios. */
        private const val PILLADO_MS = 20_000L
        private val TECLAS_DE_PAUSA = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP,
        )
        private const val CORTE_HDMI_MS = 3_000L
        private const val MAX_DORMIDA_MS = 30 * 60_000L

        /** Apps hechas en una sola pantalla: no se puede saber por su nombre si están en el reproductor. */
        val APPS_DE_UNA_PANTALLA = setOf("tv.accedo.mitele_xdk")

        /** El servicio en marcha, o null si no está activado en Accesibilidad. */
        var activo: Zapping? = null
            private set
    }
}
