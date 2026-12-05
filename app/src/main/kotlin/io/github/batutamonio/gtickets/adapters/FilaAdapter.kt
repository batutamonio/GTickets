package io.github.batutamonio.gtickets.adapters

import android.view.Menu
import android.view.ViewGroup
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databinding.ItemFilaBinding
import io.github.batutamonio.gtickets.databinding.ItemSeccionBinding
import io.github.batutamonio.gtickets.extensions.pintarFila
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.highlightTextPart
import org.fossify.commons.extensions.setupViewBackground
import org.fossify.commons.views.MyRecyclerView

/**
 * Fila de lista: miniatura redonda de 40 dp con la inicial, título de 16 sp, una o dos líneas
 * de 12 sp debajo y un dato a la derecha. Las secciones llevan su título y un dato a la derecha.
 */
data class Fila(
    val id: String,
    val titulo: String,
    val subtitulo: String = "",
    val linea2: String = "",
    /** Color de la segunda línea (0 = texto secundario). */
    val linea2Color: Int = 0,
    val linea2Atenuada: Boolean = false,
    val derecha: String = "",
    /** Color del dato de la derecha (0 = color del texto). */
    val derechaColor: Int = 0,
    val avatarTexto: String = "",
    val avatarIcono: Int = 0,
    /** Color de la inicial (0 = color del texto). */
    val avatarColor: Int = 0,
    val atenuada: Boolean = false,
    /** Título de sección: no es pulsable. */
    val seccion: Boolean = false,
    /** Tiene adjuntos: se ve un clip a la derecha. */
    val clip: Boolean = false
)

private const val TIPO_FILA = 0
private const val TIPO_SECCION = 1

class FilaAdapter(
    activity: BaseSimpleActivity,
    recyclerView: MyRecyclerView,
    var items: List<Fila>,
    private val seleccionable: Boolean,
    itemClick: (Any) -> Unit,
    private val borrar: (ids: List<String>) -> Unit = {}
) : MyRecyclerViewAdapter(activity, recyclerView, itemClick) {

    var textoResaltado = ""

    init {
        setupDragListener(seleccionable)
    }

    override fun getActionMenuId() = R.menu.cab_borrar

    override fun prepareActionMode(menu: Menu) {}

    override fun actionItemPressed(id: Int) {
        when (id) {
            R.id.cab_borrar -> borrar(items.filter { selectedKeys.contains(it.id.hashCode()) }.map { it.id })
            R.id.cab_seleccionar_todo -> selectAll()
        }
    }

    override fun getSelectableItemCount() = if (seleccionable) items.count { !it.seccion } else 0

    override fun getIsItemSelectable(position: Int) = seleccionable && items.getOrNull(position)?.seccion == false

    override fun getItemSelectionKey(position: Int) = items.getOrNull(position)?.id?.hashCode()

    override fun getItemKeyPosition(key: Int) = items.indexOfFirst { it.id.hashCode() == key }

    override fun onActionModeCreated() {}

    override fun onActionModeDestroyed() {}

    override fun getItemCount() = items.size

    override fun getItemViewType(position: Int) = if (items.getOrNull(position)?.seccion == true) TIPO_SECCION else TIPO_FILA

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return if (viewType == TIPO_SECCION) {
            createViewHolder(ItemSeccionBinding.inflate(layoutInflater, parent, false).root)
        } else {
            createViewHolder(ItemFilaBinding.inflate(layoutInflater, parent, false).root)
        }
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val fila = items.getOrNull(position) ?: return
        if (fila.seccion) {
            ItemSeccionBinding.bind(holder.itemView).apply {
                seccionTitulo.text = fila.titulo
                seccionTitulo.setTextColor(properPrimaryColor)
                seccionDerecha.text = fila.derecha
                seccionDerecha.setTextColor(textColor.adjustAlpha(0.7f))
            }
            return
        }
        holder.bindView(fila, allowSingleClick = true, allowLongClick = seleccionable) { itemView, _ ->
            ItemFilaBinding.bind(itemView).apply {
                activity.pintarFila(this, fila)
                root.setupViewBackground(activity)
                filaFrame.isSelected = selectedKeys.contains(fila.id.hashCode())
                if (textoResaltado.isNotEmpty()) {
                    filaTitulo.text = fila.titulo.highlightTextPart(textoResaltado, properPrimaryColor)
                }
            }
        }
        bindViewHolder(holder)
    }

    fun actualizar(nuevos: List<Fila>, resaltado: String = "") {
        items = nuevos
        textoResaltado = resaltado
        finishActMode()
        notifyDataSetChanged()
    }

    fun actualizarColores(nuevoTexto: Int) {
        updateTextColor(nuevoTexto)
        updatePrimaryColor()
        notifyDataSetChanged()
    }
}
