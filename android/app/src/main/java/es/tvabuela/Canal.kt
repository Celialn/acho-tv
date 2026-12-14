package es.tvabuela

import org.json.JSONArray

/**
 * Un canal de la lista. O tiene [url] (emisión gratuita que reproducimos nosotros)
 * o tiene [app] (nombre de la app oficial que hay que abrir, p. ej. "Atresplayer").
 */
data class Canal(
    val nombre: String,
    val url: String? = null,
    val userAgent: String? = null,
    val app: String? = null,
    /** Enlace al directo dentro de la app oficial (p. ej. https://www.atresplayer.com/directos/antena3/). */
    val directo: String? = null,
    /** Logo dentro de la app (ruta en assets, p. ej. "logos/antena3.png"). */
    val icono: String? = null,
) {
    val esApp get() = app != null

    companion object {
        fun leer(json: String): List<Canal> {
            val arr = JSONArray(json)
            return (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Canal(
                    nombre = o.getString("nombre"),
                    url = o.optString("url").ifBlank { null },
                    userAgent = o.optString("user_agent").ifBlank { null },
                    app = o.optString("app").ifBlank { null },
                    directo = o.optString("directo").ifBlank { null },
                    icono = o.optString("icono").ifBlank { null },
                )
            }
        }
    }
}
