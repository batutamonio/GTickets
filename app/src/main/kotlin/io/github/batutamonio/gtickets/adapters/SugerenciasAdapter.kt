package io.github.batutamonio.gtickets.adapters

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Filter
import android.widget.Filterable
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databinding.ItemSugerenciaBinding
import io.github.batutamonio.gtickets.helpers.Formato
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperTextColor

/**
 * Lista desplegable de un campo «Escribir o seleccionar» (tiendas, marcas): todas las usadas,
 * la más usada primero, con su número de compras. Al escribir se filtra por cualquier parte
 * del nombre, sin distinguir mayúsculas ni tildes.
 */
class SugerenciasAdapter(private val context: Context, private val todas: List<Pair<String, Int>>) : BaseAdapter(), Filterable {
    private var visibles: List<Pair<String, Int>> = todas
    private val normalizadas = todas.map { Formato.normalizar(it.first) }

    override fun getCount() = visibles.size

    override fun getItem(position: Int): String = visibles[position].first

    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val b = if (convertView != null) ItemSugerenciaBinding.bind(convertView) else ItemSugerenciaBinding.inflate(LayoutInflater.from(context), parent, false)
        val (nombre, veces) = visibles[position]
        val texto = context.getProperTextColor()
        b.sugerenciaNombre.text = nombre
        b.sugerenciaNombre.setTextColor(texto)
        b.sugerenciaVeces.text = context.resources.getQuantityString(R.plurals.n_compras, veces, veces)
        b.sugerenciaVeces.setTextColor(texto.adjustAlpha(0.62f))
        return b.root
    }

    override fun getFilter() = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val q = Formato.normalizar(constraint?.toString() ?: "")
            val lista = if (q.isEmpty()) todas else todas.filterIndexed { i, _ -> normalizadas[i].contains(q) }
            return FilterResults().apply {
                values = lista
                count = lista.size
            }
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            visibles = (results?.values as? List<Pair<String, Int>>) ?: todas
            if (visibles.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?) = (resultValue as? Pair<*, *>)?.first?.toString() ?: resultValue?.toString() ?: ""
    }
}
