package es.tvabuela

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * El tiempo de la zona (icono y grados) que se ve junto a la hora, como en las smart TV.
 * Usa Open-Meteo: gratuito y sin registro. Se actualiza como mucho cada 30 minutos.
 */
object Tiempo {
    // Ciudad de Murcia (coordenadas generales, no de una casa concreta)
    private const val LATITUD = 37.98
    private const val LONGITUD = -1.13
    private const val CADA_MS = 30 * 60 * 1000L

    data class Dato(val grados: Int, val icono: String) {
        override fun toString() = "$icono $grados°"
    }

    @Volatile var actual: Dato? = null
        private set
    @Volatile private var ultimaVez = 0L
    @Volatile private var pidiendo = false

    /** Pide el tiempo en segundo plano si toca; [listo] se llama (en otro hilo) cuando hay dato nuevo. */
    fun actualizar(listo: () -> Unit) {
        if (pidiendo || System.currentTimeMillis() - ultimaVez < CADA_MS) return
        pidiendo = true
        Thread {
            try {
                val url = URL(
                    "https://api.open-meteo.com/v1/forecast?latitude=$LATITUD&longitude=$LONGITUD" +
                        "&current=temperature_2m,weather_code,is_day&timezone=auto"
                )
                val con = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                }
                val json = con.inputStream.bufferedReader().use { it.readText() }
                con.disconnect()
                val c = JSONObject(json).getJSONObject("current")
                actual = Dato(
                    grados = c.getDouble("temperature_2m").roundToInt(),
                    icono = icono(c.getInt("weather_code"), c.optInt("is_day", 1) == 1),
                )
                ultimaVez = System.currentTimeMillis()
                listo()
            } catch (_: Exception) {
                // Sin internet o el servicio no responde: simplemente no se muestra el tiempo
            } finally {
                pidiendo = false
            }
        }.start()
    }

    /** Códigos del tiempo de la OMM (los que da Open-Meteo) a un icono sencillo. */
    private fun icono(codigo: Int, deDia: Boolean): String = when (codigo) {
        0 -> if (deDia) "☀️" else "🌙"
        1, 2 -> if (deDia) "🌤️" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..67, in 80..82 -> "🌧️"
        in 71..77, 85, 86 -> "❄️"
        in 95..99 -> "⛈️"
        else -> "☁️"
    }
}
