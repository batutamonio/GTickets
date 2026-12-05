package io.github.batutamonio.gtickets.fragments

import android.content.Context
import android.util.AttributeSet
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.extensions.estadoGarantia
import io.github.batutamonio.gtickets.extensions.textoQueda
import io.github.batutamonio.gtickets.extensions.verdeClaro
import io.github.batutamonio.gtickets.helpers.Formato
import org.fossify.commons.extensions.beGone

/**
 * Pestaña Garantías: las vigentes, la que vence antes arriba, y debajo las vencidas atenuadas,
 * la más reciente arriba. Las compras sin garantía no salen.
 */
class GarantiasFragment(context: Context, attributeSet: AttributeSet) : ListaFragment(context, attributeSet) {
    override fun pintar() {
        lista.listaFab.beGone()
        lista.listaFiltrosScroll.beGone()
        val conGarantia = datos.compras.filter { it.garantiaMeses > 0 && coincide(it) }.map { it to it.estadoGarantia() }
        val (vigentes, vencidas) = conGarantia.partition { it.second.vigente }
        val filas = ArrayList<Fila>()
        if (vigentes.isNotEmpty()) {
            filas.add(seccion(context.getString(R.string.en_garantia), vigentes.size.toString()))
            vigentes.sortedBy { it.second.fin }.forEach { (c, e) ->
                filas.add(filaCompra(c, context.textoQueda(e), context.verdeClaro))
            }
        }
        if (vencidas.isNotEmpty()) {
            filas.add(seccion(context.getString(R.string.vencidas), vencidas.size.toString()))
            vencidas.sortedByDescending { it.second.fin }.forEach { (c, e) ->
                filas.add(filaCompra(c, context.getString(R.string.vencio_el, Formato.fecha(e.fin!!))).copy(atenuada = true))
            }
        }
        mostrarFilas(filas, context.getString(R.string.sin_garantias))
    }
}
