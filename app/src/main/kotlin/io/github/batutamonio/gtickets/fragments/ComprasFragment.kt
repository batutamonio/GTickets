package io.github.batutamonio.gtickets.fragments

import android.content.Context
import android.util.AttributeSet
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.extensions.pildoras
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.helpers.Formato
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible

/**
 * Pestaña Compras: todas, la más reciente arriba, agrupadas por año con su total.
 * Se puede filtrar por una tienda (desde la pestaña Tiendas) y buscar.
 */
class ComprasFragment(context: Context, attributeSet: AttributeSet) : ListaFragment(context, attributeSet) {
    override val seleccionable = true

    override fun pintar() {
        lista.listaFab.beVisible()
        lista.listaFab.contentDescription = context.getString(R.string.anadir_compra)
        lista.listaFab.setOnClickListener { actividad.nuevaCompra() }
        if (datos.compras.isEmpty()) {
            lista.listaFiltrosScroll.beGone()
            lista.listaPie.beGone()
            vacia(context.getString(R.string.sin_compras), context.getString(R.string.anadir_primera_compra)) { actividad.nuevaCompra() }
            return
        }
        val tienda = actividad.filtroTienda
        if (tienda != null) {
            lista.listaFiltrosScroll.beVisible()
            actividad.pildoras(lista.listaFiltros, listOf("$tienda  ✕"), 0) { actividad.filtrarTienda(null) }
        } else {
            lista.listaFiltrosScroll.beGone()
        }
        val compras = datos.compras
            .filter { (tienda == null || it.tienda.trim() == tienda) && coincide(it) }
            .sortedWith(compareByDescending<io.github.batutamonio.gtickets.models.Compra> { it.fecha }.thenByDescending { it.creado })
        val filas = ArrayList<Fila>()
        compras.groupBy { it.dia.year }.forEach { (ano, delAno) ->
            filas.add(seccion(ano.toString(), Formato.euros(delAno.sumOf { it.importe })))
            delAno.forEach { filas.add(filaCompra(it)) }
        }
        val pie = if (compras.isEmpty()) "" else
            context.resources.getQuantityString(R.plurals.n_compras, compras.size, compras.size) + " · " + Formato.euros(compras.sumOf { it.importe })
        mostrarFilas(filas, context.getString(R.string.sin_compras_tienda), pie)
    }
}
