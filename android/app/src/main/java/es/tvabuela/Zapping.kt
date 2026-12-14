package es.tvabuela

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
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
 * Ojo: forzar el cierre de TV Abuela lo desactiva.
 */
class Zapping : AccessibilityService() {

    private var paqueteDelante: String? = null
    private var pantallaDelante: String? = null
    /** En el móvil (sin flechas) los botones de volumen hacen de ▲ / ▼ para poder probarlo. */
    private var esMovil = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        esMovil = packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        // Se pide también aquí recibir el mando (algunos sistemas no lo toman solo del XML)
        serviceInfo = serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS }
        Log.d(TAG, "Conectado, flags=${serviceInfo.flags}")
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
        Log.d(TAG, "Delante: $pkg / $cls")
    }

    private fun esPantalla(pkg: String, cls: String): Boolean = try {
        packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) Log.d(TAG, "Llega tecla ${event.keyCode}")
        val zap = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> 1
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> -1
            KeyEvent.KEYCODE_BACK -> 0
            KeyEvent.KEYCODE_VOLUME_UP -> if (esMovil) 1 else return false
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (esMovil) -1 else return false
            else -> return false
        }
        val appOficial = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE)
            .getString(MainActivity.PREF_APP_OFICIAL, null)
        val enDirecto = appOficial != null && paqueteDelante == appOficial &&
            pantallaDelante?.contains("player", ignoreCase = true) == true
        if (event.action == KeyEvent.ACTION_DOWN) {
            Log.d(TAG, "Tecla ${event.keyCode}: delante=$paqueteDelante/$pantallaDelante app=$appOficial -> ${if (enDirecto) "cambio" else "nada"}")
        }
        if (!enDirecto) return false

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

    private companion object {
        const val TAG = "Zapping"
    }
}
