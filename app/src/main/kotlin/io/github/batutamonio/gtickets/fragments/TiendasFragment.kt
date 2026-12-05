package io.github.batutamonio.gtickets.fragments

import android.content.Context
import android.util.AttributeSet
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.helpers.Formato
import org.fossify.commons.extensions.beGone

/** Pestaña Tiendas: cada tienda con su número de compras, la última y el total. Al tocarla se filtra Compras. */
class TiendasFragment(context: Context, attributeSet: AttributeSet) : ListaFragment(context, attributeSet) {
    override fun pintar() {
        lista.listaFab.beGone()
        lista.listaFiltrosScroll.beGone()
        val q = Formato.normalizar(busqueda)
        val filas = datos.compras.filter { it.tienda.isNotBlank() }
            .groupBy { it.tienda.trim() }
            .filter { (t, _) -> q.isEmpty() || Formato.normalizar(t).contains(q) }
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, List<io.github.batutamonio.gtickets.models.Compra>>> { it.value.size }.thenBy { it.key.lowercase() })
            .map { (t, compras) ->
                val n = compras.size
                val ultima = compras.maxOf { it.fecha }
                Fila(
                    id = t,
                    titulo = t,
                    subtitulo = context.resources.getQuantityString(R.plurals.n_compras, n, n) + " · " +
                        context.getString(R.string.ultima_el, Formato.fecha(java.time.LocalDate.parse(ultima))),
                    derecha = Formato.euros(compras.sumOf { it.importe }),
                    avatarTexto = t.take(1).uppercase()
                )
            }
        mostrarFilas(filas, context.getString(R.string.sin_tiendas))
    }

    override fun abrir(fila: Fila) = actividad.filtrarTienda(fila.id)
}
