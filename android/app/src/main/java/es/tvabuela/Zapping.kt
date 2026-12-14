package es.tvabuela

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Hace que dentro de Atresplayer (o Mitele) el mando funcione como en una tele normal:
 * mientras se ve la emisión, ▲ / ▼ (y CH+ / CH-) vuelven a TV Abuela cambiando de canal,
 * y Atrás vuelve a TV Abuela en el mismo canal.
 *
 * Solo actúa en la app oficial que abrió TV Abuela y solo en su reproductor: en los menús de
 * esa app las flechas siguen funcionando con normalidad.
 *
 * Es un servicio de accesibilidad (la única forma de leer el mando cuando otra app está delante).
 * Se activa una vez en Ajustes > Accesibilidad, o por ADB:
 *   adb shell settings put secure enabled_accessibility_services es.tvabuela/es.tvabuela.Zapping
 *   adb shell settings put secure accessibility_enabled 1
 */
class Zapping : AccessibilityService() {

    private var paqueteDelante: String? = null
    private var pantallaDelante: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString()
        // Los avisos y menús flotantes también generan este evento: solo cuentan las pantallas enteras
        if (cls != null && (cls.startsWith("android.widget.") || cls.startsWith("android.app.Dialog"))) return
        paqueteDelante = pkg
        pantallaDelante = cls
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val appOficial = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
            .getString(MainActivity.PREF_APP_OFICIAL, null) ?: return false
        if (paqueteDelante != appOficial) return false
        // Solo en el reproductor (p. ej. com.a3.sgt.ui.player.PlayerV2Activity), no en los menús
        if (pantallaDelante?.contains("player", ignoreCase = true) != true) return false

        val zap = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            KeyEvent.KEYCODE_BACK -> 0
            else -> return false
        }
        // Se "come" la tecla (al pulsar y al soltar) y se vuelve a TV Abuela al soltarla
        if (event.action == KeyEvent.ACTION_UP) {
            pantallaDelante = null
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(MainActivity.EXTRA_ZAP, zap)
            )
        }
        return true
    }

    override fun onInterrupt() {}
}
