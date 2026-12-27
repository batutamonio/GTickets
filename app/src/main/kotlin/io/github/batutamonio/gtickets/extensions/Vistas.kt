package io.github.batutamonio.gtickets.extensions

import android.app.Activity
import android.graphics.Paint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.databinding.ItemDatoBinding
import io.github.batutamonio.gtickets.databinding.ItemFilaBinding
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

/**
 * Fila de botones tipo «pastilla» (Sin garantía, 1 año...). El elegido va con el color
 * principal; el resto con el fondo de controles de la paleta común.
 */
fun Activity.pildoras(contenedor: LinearLayout, textos: List<String>, elegido: Int, alPulsar: (Int) -> Unit) {
    contenedor.removeAllViews()
    val primario = getProperPrimaryColor()
    val texto = getProperTextColor()
    val dp = resources.displayMetrics.density
    textos.forEachIndexed { i, t ->
        val vista = TextView(this).apply {
            text = t
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(org.fossify.commons.R.dimen.normal_text_size))
            setPadding((14 * dp).toInt(), (6 * dp).toInt(), (14 * dp).toInt(), (6 * dp).toInt())
            minHeight = (36 * dp).toInt()
            setBackgroundResource(R.drawable.pildora)
            val activo = i == elegido
            background.mutate().applyColorFilter(if (activo) primario else texto.adjustAlpha(0.08f))
            setTextColor(if (activo) primario.getContrastColor() else texto)
            foreground = ContextCompat.getDrawable(this@pildoras, org.fossify.commons.R.drawable.ripple_all_corners)
            setOnClickListener { alPulsar(i) }
            contentDescription = t
        }
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.marginEnd = (8 * dp).toInt()
        params.topMargin = (4 * dp).toInt()
        params.bottomMargin = (4 * dp).toInt()
        contenedor.addView(vista, params)
    }
}

/** Pinta una fila de lista (miniatura, título, dos líneas debajo y dato a la derecha) en [b]. */
fun Activity.pintarFila(b: ItemFilaBinding, fila: Fila) {
    val texto = getProperTextColor()
    b.filaTitulo.text = fila.titulo
    b.filaTitulo.setTextColor(texto)
    b.filaTitulo.paintFlags = b.filaTitulo.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
    b.filaSubtitulo.text = fila.subtitulo
    b.filaSubtitulo.setTextColor(texto.adjustAlpha(0.7f))
    b.filaSubtitulo.visibility = if (fila.subtitulo.isEmpty()) View.GONE else View.VISIBLE
    b.filaLinea2.text = fila.linea2
    b.filaLinea2.setTextColor(if (fila.linea2Color != 0) fila.linea2Color else texto.adjustAlpha(0.7f))
    b.filaLinea2.alpha = if (fila.linea2Atenuada) 0.6f else 1f
    b.filaLinea2.visibility = if (fila.linea2.isEmpty()) View.GONE else View.VISIBLE
    b.filaDerecha.text = fila.derecha
    b.filaDerecha.setTextColor(if (fila.derechaColor != 0) fila.derechaColor else texto)
    b.root.alpha = if (fila.atenuada) 0.5f else 1f
    b.filaClip.visibility = if (fila.clip) View.VISIBLE else View.GONE
    if (fila.clip) b.filaClip.applyColorFilter(texto.adjustAlpha(0.7f))
    b.filaAvatarFondo.applyColorFilter(texto.adjustAlpha(0.08f))
    b.filaAvatarTexto.text = fila.avatarTexto
    b.filaAvatarTexto.setTextColor(if (fila.avatarColor != 0) fila.avatarColor else texto)
    b.filaAvatarTexto.visibility = if (fila.avatarIcono == 0) View.VISIBLE else View.GONE
    b.filaAvatarIcono.visibility = if (fila.avatarIcono != 0) View.VISIBLE else View.GONE
    if (fila.avatarIcono != 0) {
        b.filaAvatarIcono.setImageResource(fila.avatarIcono)
        b.filaAvatarIcono.applyColorFilter(texto)
    }
}

/** Añade al [contenedor] una fila pulsable. */
fun Activity.anadirFila(contenedor: LinearLayout, fila: Fila, alPulsar: () -> Unit): ItemFilaBinding {
    val b = ItemFilaBinding.inflate(layoutInflater, contenedor, false)
    pintarFila(b, fila)
    b.root.setBackgroundResource(org.fossify.commons.R.drawable.ripple_background)
    b.root.setOnClickListener { alPulsar() }
    contenedor.addView(b.root)
    return b
}

/** Añade al [contenedor] un dato de dos líneas: etiqueta pequeña y valor. [color] 0 = color del texto. */
fun Activity.anadirDato(contenedor: LinearLayout, etiqueta: String, valor: String, color: Int = 0): ItemDatoBinding {
    val b = ItemDatoBinding.inflate(layoutInflater, contenedor, false)
    val texto = getProperTextColor()
    b.datoEtiqueta.text = etiqueta
    b.datoValor.text = valor
    b.datoEtiqueta.setTextColor(texto.adjustAlpha(0.7f))
    b.datoValor.setTextColor(if (color != 0) color else texto)
    contenedor.addView(b.root)
    return b
}

/** Título de sección. */
fun Activity.anadirSeccion(contenedor: LinearLayout, texto: String) {
    val v = layoutInflater.inflate(R.layout.item_seccion_ficha, contenedor, false) as TextView
    v.text = texto
    v.setTextColor(getProperPrimaryColor())
    contenedor.addView(v)
}

/** Botón en pastilla. [principal]: con el color principal de fondo; si no, con el fondo de controles. */
fun Activity.botonPildora(v: TextView, principal: Boolean) {
    val primario = getProperPrimaryColor()
    val texto = getProperTextColor()
    v.background.mutate().applyColorFilter(if (principal) primario else texto.adjustAlpha(0.08f))
    v.setTextColor(if (principal) primario.getContrastColor() else texto)
    v.foreground = ContextCompat.getDrawable(this, org.fossify.commons.R.drawable.ripple_all_corners)
}

/** Párrafo de texto. [color] 0 = texto secundario. */
fun Activity.anadirTexto(contenedor: LinearLayout, texto: String, color: Int = 0) {
    val v = layoutInflater.inflate(R.layout.item_info, contenedor, false) as TextView
    v.text = texto
    v.setTextColor(if (color != 0) color else getProperTextColor().adjustAlpha(0.7f))
    contenedor.addView(v)
}

/** Botón en pastilla del color principal al final de [contenedor]. */
fun Activity.anadirBoton(contenedor: LinearLayout, texto: String, alPulsar: () -> Unit) {
    val v = layoutInflater.inflate(R.layout.item_boton, contenedor, false) as TextView
    v.text = texto
    botonPildora(v, true)
    v.setOnClickListener { alPulsar() }
    // En los formularios el contenedor ya tiene margen: no sumar otro
    if (contenedor.paddingStart > 0 || ((contenedor.parent as? View)?.paddingStart ?: 0) > 0) {
        (v.layoutParams as? LinearLayout.LayoutParams)?.marginStart = 0
    }
    contenedor.addView(v)
}
