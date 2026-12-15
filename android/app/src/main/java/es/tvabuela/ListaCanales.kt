package es.tvabuela

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView

/** Filas que caben en pantalla con letra de "sin gafas". */
private const val FILAS = 6

/**
 * Dibuja en [caja] los canales que rodean al [elegido]. El que se está viendo ([actual]) lleva un
 * punto rojo.
 */
fun pintarFilas(caja: LinearLayout, canales: List<Canal>, elegido: Int, actual: Int, logo: (Canal) -> Bitmap?) {
    caja.removeAllViews()
    val desde = (elegido - FILAS / 2).coerceAtMost(canales.size - FILAS).coerceAtLeast(0)
    for (i in desde until minOf(desde + FILAS, canales.size)) {
        val margen = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = caja.dp(4) }
        caja.addView(fila(caja, i + 1, canales[i].nombre, logo(canales[i]), i == elegido, i == actual), margen)
    }
}

private fun fila(
    caja: LinearLayout, numero: Int, nombre: String, logo: Bitmap?, elegida: Boolean, viendose: Boolean,
): View {
    val ctx = caja.context
    val letra = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val fila = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(10), dp(16), dp(10))
        if (elegida) setBackgroundResource(R.drawable.fondo_fila_sel)
    }
    fila.addView(TextView(ctx).apply {
        text = numero.toString()
        textSize = 22f
        minWidth = dp(44)
        typeface = letra
        setTextColor(Color.parseColor(if (elegida) "#5A6070" else "#8A90A0"))
    })
    // Logo en su tarjeta blanca (o un hueco igual de grande, para que todo quede alineado)
    fila.addView(FrameLayout(ctx).apply {
        if (logo != null) {
            setBackgroundResource(R.drawable.fondo_logo)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            addView(ImageView(ctx).apply {
                setImageBitmap(logo)
                scaleType = ImageView.ScaleType.FIT_CENTER
            })
        }
        layoutParams = LayoutParams(dp(64), dp(40)).apply { marginEnd = dp(16) }
    })
    fila.addView(TextView(ctx).apply {
        text = nombre
        textSize = 26f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        typeface = letra
        setTextColor(if (elegida) Color.parseColor("#14161C") else Color.WHITE)
        layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
    })
    if (viendose) fila.addView(View(ctx).apply {
        setBackgroundResource(R.drawable.punto_directo)
        layoutParams = LayoutParams(dp(14), dp(14))
    })
    return fila
}

private fun View.dp(n: Int) = (n * resources.displayMetrics.density).toInt()
