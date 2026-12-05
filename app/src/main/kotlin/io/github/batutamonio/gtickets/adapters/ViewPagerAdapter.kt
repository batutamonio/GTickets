package io.github.batutamonio.gtickets.adapters

import android.view.View
import android.view.ViewGroup
import androidx.viewpager.widget.PagerAdapter
import io.github.batutamonio.gtickets.activities.MainActivity
import io.github.batutamonio.gtickets.databinding.FragmentComprasBinding
import io.github.batutamonio.gtickets.databinding.FragmentGarantiasBinding
import io.github.batutamonio.gtickets.databinding.FragmentTiendasBinding
import io.github.batutamonio.gtickets.fragments.MyViewPagerFragment
import io.github.batutamonio.gtickets.helpers.NUM_PESTANAS
import io.github.batutamonio.gtickets.helpers.TAB_COMPRAS
import io.github.batutamonio.gtickets.helpers.TAB_GARANTIAS
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor

class ViewPagerAdapter(private val activity: MainActivity) : PagerAdapter() {
    private val fragmentos = HashMap<Int, MyViewPagerFragment>()

    override fun instantiateItem(container: ViewGroup, position: Int): Any {
        val inflater = activity.layoutInflater
        val fragmento: MyViewPagerFragment = when (position) {
            TAB_COMPRAS -> FragmentComprasBinding.inflate(inflater, container, false).root
            TAB_GARANTIAS -> FragmentGarantiasBinding.inflate(inflater, container, false).root
            else -> FragmentTiendasBinding.inflate(inflater, container, false).root
        }
        fragmentos[position] = fragmento
        container.addView(fragmento)
        fragmento.setupColors(activity.getProperTextColor(), activity.getProperPrimaryColor())
        fragmento.mostrar(activity.datos)
        fragmento.buscar(activity.busqueda)
        return fragmento
    }

    override fun destroyItem(container: ViewGroup, position: Int, item: Any) {
        fragmentos.remove(position)
        container.removeView(item as View)
    }

    override fun getCount() = NUM_PESTANAS

    override fun isViewFromObject(view: View, item: Any) = view == item

    fun todos(): Collection<MyViewPagerFragment> = fragmentos.values

    fun en(posicion: Int) = fragmentos[posicion]
}
