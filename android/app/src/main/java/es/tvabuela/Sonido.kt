package es.tvabuela

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Solo debe sonar un canal a la vez. Atresplayer y Mediaset siguen abiertas por detrás para volver antes
 * a ellas, así que hay que quitarles el sonido al cambiar de canal o al salir al menú: si no, se oirían debajo.
 */
object Sonido {
    private var peticion: AudioFocusRequest? = null

    /** Pide el sonido para nosotros: la app que estuviera sonando lo pierde y se para. */
    fun callarALosDemas(context: Context) {
        val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            val p = peticion ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
                )
                .setOnAudioFocusChangeListener { }
                .build().also { peticion = it }
            audio.requestAudioFocus(p)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }
}
