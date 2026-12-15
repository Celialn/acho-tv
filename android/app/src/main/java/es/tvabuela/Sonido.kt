package es.tvabuela

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Solo debe sonar un canal a la vez. Mediaset sigue sonando por detrás aunque ya no se vea, así que hay que
 * quitarle el sonido al cambiar de canal o al salir al menú.
 *
 * Atresplayer se para sola. Al cambiar de canal no hay que pedírselo: se quedaría en pausa también al volver.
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
