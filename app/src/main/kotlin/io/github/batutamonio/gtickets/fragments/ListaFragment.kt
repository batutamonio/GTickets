package io.github.batutamonio.gtickets.fragments

import android.content.Context
import android.util.AttributeSet
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.adapters.FilaAdapter
import io.github.batutamonio.gtickets.databinding.FragmentListaBinding
import io.github.batutamonio.gtickets.extensions.estadoGarantia
import io.github.batutamonio.gtickets.extensions.textoGarantia
import io.github.batutamonio.gtickets.extensions.verdeClaro
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.models.Compra
import io.github.batutamonio.gtickets.models.Datos
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf

/** Pestaña con una lista de filas agrupadas en secciones. */
abstract class ListaFragment(context: Context, attributeSet: AttributeSet) : MyViewPagerFragment(context, attributeSet) {
    protected val lista by lazy { FragmentListaBinding.bind(findViewById(R.id.contenido)) }
    protected var datos = Datos()
    protected var busqueda = ""

    /** Si se pueden elegir varias filas con una pulsación larga para borrarlas. */
    protected open val seleccionable = false

    override fun mostrar(datos: Datos) {
        this.datos = datos
        pintar()
    }

    override fun buscar(texto: String) {
        if (texto == busqueda) return
        busqueda = texto
        pintar()
    }

    protected abstract fun pintar()

    protected open fun abrir(fila: Fila) = actividad.abrirCompra(fila.id)

    /** La compra coincide con la búsqueda: artículo, tienda, marca, modelo, nº de serie o Notas, sin tildes. */
    protected fun coincide(c: Compra): Boolean {
        if (busqueda.isBlank()) return true
        val q = Formato.normalizar(busqueda)
        return listOf(c.articulo, c.tienda, c.marca, c.modelo, c.numSerie, c.notas).any { Formato.normalizar(it).contains(q) }
    }

    /** Fila de una compra: inicial, artículo, tienda y fecha, garantía y, a la derecha, [derecha] o el importe. */
    protected fun filaCompra(c: Compra, derecha: String? = null, derechaColor: Int = 0): Fila {
        val e = c.estadoGarantia()
        val verde = context.verdeClaro
        return Fila(
            id = c.uuid,
            titulo = c.articulo,
            subtitulo = listOf(c.tienda, Formato.fecha(c.dia)).filter { it.isNotBlank() }.joinToString(" · "),
            linea2 = context.textoGarantia(e),
            linea2Color = if (e.vigente) verde else 0,
            linea2Atenuada = !e.vigente,
            derecha = derecha ?: Formato.euros(c.importe),
            derechaColor = if (derecha == null && c.importe < 0) verde else derechaColor,
            avatarTexto = c.articulo.trim().take(1).uppercase(),
            avatarColor = if (c.importe < 0) verde else 0,
            clip = datos.adjuntosDe(c.uuid).isNotEmpty()
        )
    }

    /** Pinta las filas, o el mensaje [vacio] si no hay ninguna. */
    protected fun mostrarFilas(filas: List<Fila>, vacio: String, pie: String = "") {
        lista.listaPie.text = pie
        lista.listaPie.beVisibleIf(pie.isNotEmpty())
        if (filas.none { !it.seccion }) {
            vacia(if (busqueda.isNotEmpty()) context.getString(R.string.nada_encontrado, busqueda) else vacio, "") {}
            return
        }
        lista.listaVacia.beGone()
        lista.listaVacia2.beGone()
        lista.listaFastscroller.beVisible()
        val adapter = lista.listaLista.adapter as? FilaAdapter
        if (adapter == null) {
            lista.listaLista.adapter = FilaAdapter(actividad, lista.listaLista, filas, seleccionable, { abrir(it as Fila) }) { ids ->
                actividad.borrarCompras(ids)
            }
        } else {
            adapter.actualizar(filas, busqueda)
        }
    }

    /** Mensaje de lista vacía con un enlace de acción (sin enlace si [boton] está vacío). */
    protected fun vacia(mensaje: String, boton: String, accion: () -> Unit) {
        lista.listaFastscroller.beGone()
        lista.listaVacia.text = mensaje
        lista.listaVacia.beVisible()
        lista.listaVacia2.text = boton
        lista.listaVacia2.beVisibleIf(boton.isNotEmpty())
        lista.listaVacia2.setOnClickListener { accion() }
    }

    /** Fila de título de sección, con un dato a la derecha. */
    protected fun seccion(texto: String, derecha: String = "") = Fila(id = "seccion_$texto", titulo = texto, derecha = derecha, seccion = true)

    override fun setupColors(textColor: Int, primaryColor: Int) {
        lista.listaVacia.setTextColor(textColor)
        lista.listaVacia2.setTextColor(context.verdeClaro)
        lista.listaPie.setTextColor(textColor)
        lista.listaFastscroller.updateColors(primaryColor)
        (lista.listaLista.adapter as? FilaAdapter)?.actualizarColores(textColor)
    }

    override fun finishActMode() {
        (lista.listaLista.adapter as? FilaAdapter)?.finishActMode()
    }
}
