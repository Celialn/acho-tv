package es.tvabuela

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Abre la app al encender el aparato (Fire TV, Android TV), para que la tele
 * arranque directamente en los canales y no en el menú del sistema.
 *
 * En Android 10+ el sistema solo deja abrir una pantalla desde aquí si la app tiene
 * el permiso "Mostrar sobre otras apps". En el Fire TV se activa una vez por ADB:
 *   adb shell appops set es.tvabuela SYSTEM_ALERT_WINDOW allow
 */
class Arranque : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.QUICKBOOT_POWERON"
        ) return
        context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
