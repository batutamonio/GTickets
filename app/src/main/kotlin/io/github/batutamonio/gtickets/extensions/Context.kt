package io.github.batutamonio.gtickets.extensions

import android.content.Context
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.helpers.Config
import io.github.batutamonio.gtickets.helpers.EstadoGarantia
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.helpers.Garantia
import io.github.batutamonio.gtickets.models.Compra
import org.fossify.commons.extensions.getProperPrimaryColor

val Context.config: Config get() = Config.newInstance(applicationContext)

/** Rojo de los errores, legible sobre el fondo oscuro. */
val Context.rojoError: Int get() = getColor(R.color.rojo_error)

/**
 * Verde para texto sobre fondo oscuro: el color principal aclarado un 35 % hacia blanco
 * (paleta común de las apps). Sigue a Personalizar colores.
 */
val Context.verdeClaro: Int get() = aclarar(getProperPrimaryColor(), 0.35f)

fun aclarar(color: Int, cuanto: Float): Int {
    fun canal(c: Int) = (c + (255 - c) * cuanto).toInt().coerceIn(0, 255)
    val a = (color ushr 24) and 0xFF
    val r = canal((color shr 16) and 0xFF)
    val g = canal((color shr 8) and 0xFF)
    val b = canal(color and 0xFF)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

fun Compra.estadoGarantia(): EstadoGarantia = Garantia.estado(dia, garantiaMeses)

/** «Garantía hasta 12/03/2028», «Garantía vencida» o «Sin garantía». */
fun Context.textoGarantia(e: EstadoGarantia): String = when {
    e.fin == null -> getString(R.string.sin_garantia)
    e.vigente -> getString(R.string.garantia_hasta, Formato.fecha(e.fin))
    else -> getString(R.string.garantia_vencida)
}

/** «Quedan 15 meses», «Queda 1 mes», «Quedan 12 días», «Vence hoy». */
fun Context.textoQueda(e: EstadoGarantia): String = when {
    e.mesesQuedan >= 1 -> resources.getQuantityString(R.plurals.quedan_meses, e.mesesQuedan, e.mesesQuedan)
    e.diasQuedan >= 1 -> resources.getQuantityString(R.plurals.quedan_dias, e.diasQuedan.toInt(), e.diasQuedan.toInt())
    else -> getString(R.string.vence_hoy)
}
