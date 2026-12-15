package es.tvabuela

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView

/** Rellena la pantalla de "sintonizando" (transicion.xml): el logo o, si no hay, el número en grande. */
fun rellenarTransicion(vista: View, numero: Int, nombre: String, logo: Bitmap?) {
    vista.findViewById<ImageView>(R.id.transLogo).apply {
        setImageBitmap(logo)
        visibility = if (logo != null) View.VISIBLE else View.GONE
    }
    vista.findViewById<TextView>(R.id.transNum).apply {
        text = numero.toString()
        visibility = if (logo != null) View.GONE else View.VISIBLE
    }
    vista.findViewById<TextView>(R.id.transNombre).text = nombre
}

/**
 * El truco de magia: mientras Atresplayer o Mediaset cargan con sus ruedecitas, esta pantalla las
 * tapa con el logo del canal. La abuela ve un cambio de canal; detrás, dos apps corriendo como locas.
 *
 * Se quita sola cuando la emisión empieza a sonar o, pase lo que pase, al agotarse el tiempo máximo.
 *
 * [alAcabar] avisa de que toca quitarla; recibe true si la emisión ya se ve de verdad.
 */
class Cortina(
    private val servicio: AccessibilityService,
    private val handler: Handler,
    private val enReproductor: () -> Boolean,
    private val alAcabar: (seVe: Boolean) -> Unit,
) {
    private val ventanas get() = servicio.getSystemService(WindowManager::class.java)
    private val audio get() = servicio.getSystemService(AudioManager::class.java)

    private var vista: View? = null
    private var vigilaSonido: AudioManager.AudioPlaybackCallback? = null
    private var limite = 0L
    /** Al cambiar de canal dentro de la misma app, el anterior sigue sonando un momento: no cuenta. */
    private var suenaElAnterior = false
    private val fin = Runnable { alAcabar(enReproductor() && haySonido()) }

    val puesta get() = vista != null

    /** La pone encima de todo. No coge el foco: la otra app carga debajo. */
    fun poner(numero: Int, nombre: String, logo: Bitmap?) {
        val nueva = LayoutInflater.from(ContextThemeWrapper(servicio, R.style.Tema)).inflate(R.layout.transicion, null)
        rellenarTransicion(nueva, numero, nombre, logo)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        )
        try {
            ventanas.addView(nueva, params)
        } catch (e: RuntimeException) {
            Log.w(TAG, "No se pudo poner la cortina", e)   // se ve la carga de la otra app, nada más
            return
        }
        vista = nueva
        suenaElAnterior = haySonido()
        Log.i(TAG, "Cortina puesta: $nombre")
        // Antes de Android 8 no se puede saber si suena algo: se quita a los 8 segundos
        limite = SystemClock.uptimeMillis() + if (Build.VERSION.SDK_INT >= 26) 25_000L else 8_000L
        programarFin(0)
        if (Build.VERSION.SDK_INT >= 26) {
            vigilaSonido = object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = comprobar()
            }.also { audio.registerAudioPlaybackCallback(it, handler) }
        }
    }

    /** La emisión ha empezado cuando el reproductor está delante y ya suena. */
    fun comprobar() {
        if (Build.VERSION.SDK_INT < 26 || !puesta) return
        if (!haySonido()) {
            suenaElAnterior = false
            programarFin(0)   // se ha callado: era un resto del canal anterior, se sigue esperando
        } else if (!suenaElAnterior && enReproductor()) {
            programarFin(700)   // tiene que seguir sonando un momento: así ya hay imagen y es el canal nuevo
        }
    }

    fun quitar() {
        handler.removeCallbacks(fin)
        if (Build.VERSION.SDK_INT >= 26) vigilaSonido?.let { audio.unregisterAudioPlaybackCallback(it) }
        vigilaSonido = null
        vista?.let {
            ventanas.removeViewImmediate(it)
            Log.i(TAG, "Cortina quitada")
        }
        vista = null
    }

    /** Acaba dentro de [ms] (0 = solo al agotarse el tiempo máximo). */
    private fun programarFin(ms: Long) {
        handler.removeCallbacks(fin)
        handler.postAtTime(fin, if (ms > 0) minOf(SystemClock.uptimeMillis() + ms, limite) else limite)
    }

    private fun haySonido() = Build.VERSION.SDK_INT >= 26 &&
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }

    private companion object {
        const val TAG = "Zapping"
    }
}
