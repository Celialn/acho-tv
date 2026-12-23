package es.tvabuela

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Diario de lo que va pasando, para poder mirar un fallo días después aunque se haya apagado el aparato
 * (los registros de Android se borran en poco rato). No sale del aparato; se lee por ADB:
 *   adb shell dumpsys activity service es.tvabuela/.Zapping
 *
 * Al llenarse pasa a registro-anterior.txt y se empieza otro: nunca ocupa más de 2 MB.
 */
object Registro {
    private const val TAG = "Zapping"
    private const val MAX_BYTES = 1_000_000L

    private val hilo = Executors.newSingleThreadExecutor()
    private var carpeta: File? = null

    @Synchronized
    fun empezar(context: Context) {
        if (carpeta != null) return
        val app = context.applicationContext
        carpeta = app.filesDir
        // Si la app se cierra por un error, que quede escrito por qué
        val deAntes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            apuntar("ERROR, se cierra la app: ${Log.getStackTraceString(e)}")
            runCatching { hilo.submit {}.get(1, TimeUnit.SECONDS) }
            deAntes?.uncaughtException(t, e)
        }
        // Atresplayer y Mediaset se actualizan solas: saber con qué versión iba cada fallo
        val versiones = listOf(app.packageName, "com.antena3.atresplayer.tv", "tv.accedo.mitele_xdk").joinToString {
            "$it " + runCatching { app.packageManager.getPackageInfo(it, 0).versionName }.getOrDefault("no está")
        }
        apuntar("---- Arranca Acho TV: $versiones")
    }

    /** Escribe el diario entero, lo más antiguo primero. */
    fun volcar(salida: PrintWriter) {
        val dir = carpeta ?: return
        for (nombre in listOf("registro-anterior.txt", "registro.txt")) {
            runCatching { File(dir, nombre).forEachLine(action = salida::println) }
        }
    }

    fun apuntar(texto: String) {
        Log.i(TAG, texto)
        val dir = carpeta ?: return
        val cuando = Date()
        hilo.execute {
            runCatching {
                val f = File(dir, "registro.txt")
                if (f.length() > MAX_BYTES) f.renameTo(File(dir, "registro-anterior.txt"))
                f.appendText(SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(cuando) + "  $texto\n")
            }
        }
    }
}
