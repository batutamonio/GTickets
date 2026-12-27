package io.github.batutamonio.gtickets.activities

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.viewpager.widget.ViewPager
import com.google.android.material.snackbar.Snackbar
import io.github.batutamonio.gtickets.BuildConfig
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.ViewPagerAdapter
import io.github.batutamonio.gtickets.databinding.ActivityMainBinding
import io.github.batutamonio.gtickets.extensions.config
import io.github.batutamonio.gtickets.extensions.rojoError
import io.github.batutamonio.gtickets.extensions.verdeClaro
import io.github.batutamonio.gtickets.helpers.EXTRA_BORRADA
import io.github.batutamonio.gtickets.helpers.EXTRA_COMPRA
import io.github.batutamonio.gtickets.helpers.NUM_PESTANAS
import io.github.batutamonio.gtickets.helpers.CopiaAutomatica
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.helpers.Papelera
import io.github.batutamonio.gtickets.helpers.Repositorio
import io.github.batutamonio.gtickets.helpers.Sincronizacion
import io.github.batutamonio.gtickets.helpers.TAB_COMPRAS
import io.github.batutamonio.gtickets.models.Datos
import io.github.batutamonio.gtickets.models.ahora
import org.fossify.commons.databinding.BottomTablayoutItemBinding
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.appLaunched
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getBottomNavigationBackgroundColor
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.onTabSelectionChanged
import org.fossify.commons.extensions.updateBottomTabItemColors
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true

    private val binding by viewBinding(ActivityMainBinding::inflate)
    var datos = Datos()
        private set

    /** Texto buscado (se aplica a las tres pestañas). */
    var busqueda = ""
        private set

    /** Tienda elegida en la pestaña Tiendas para filtrar Compras, o null. */
    var filtroTienda: String? = null
        private set

    private val abrirFicha = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val borrada = r.data?.getStringExtra(EXTRA_BORRADA)
        if (r.resultCode == Activity.RESULT_OK && borrada != null) avisarBorradas(listOf(borrada))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        config.aplicarTemaInicial()
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)
        configurarMenu()
        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.mainTabsHolder))
        configurarPestanas()
        binding.viewPager.adapter = ViewPagerAdapter(this)
        binding.viewPager.offscreenPageLimit = NUM_PESTANAS - 1
        binding.viewPager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
            override fun onPageSelected(position: Int) {
                binding.mainTabsHolder.getTabAt(position)?.select()
                adaptador()?.todos()?.forEach { it.finishActMode() }
            }
        })
        binding.viewPager.currentItem = config.ultimaPestana.coerceIn(0, NUM_PESTANAS - 1)
        // Archivos de lo borrado hace más de 30 días y restos de compras sin guardar
        Papelera.limpiar(this)
        // Copia automática semanal: se programa (por si se reinstaló) y se hace si ya toca
        CopiaAutomatica.programar(this)
        CopiaAutomatica.siToca(this)
    }

    override fun onResume() {
        super.onResume()
        binding.mainMenu.updateColors()
        updateTextColors(binding.mainHolder)
        colorearPestanas()
        val texto = getProperTextColor()
        val primario = getProperPrimaryColor()
        adaptador()?.todos()?.forEach { it.setupColors(texto, primario) }
        Repositorio.cargar(this) { pintar(it) }
        // Sincronización: traer lo de los otros móviles al entrar y repintar si llega algo
        Sincronizacion.oyentes.add(alSincronizar)
        Sincronizacion.alAbrir(this)
    }

    private val alSincronizar: () -> Unit = {
        runOnUiThread { if (!isFinishing && !isDestroyed) Repositorio.cargar(this) { pintar(it) } }
    }

    override fun onPause() {
        super.onPause()
        Sincronizacion.oyentes.remove(alSincronizar)
        config.ultimaPestana = binding.viewPager.currentItem
    }

    override fun onBackPressedCompat(): Boolean {
        return when {
            binding.mainMenu.isSearchOpen -> {
                binding.mainMenu.closeSearch()
                true
            }
            filtroTienda != null && binding.viewPager.currentItem == TAB_COMPRAS -> {
                filtrarTienda(null)
                true
            }
            else -> false
        }
    }

    private fun adaptador() = binding.viewPager.adapter as? ViewPagerAdapter

    fun pintar(nuevos: Datos) {
        datos = nuevos
        if (filtroTienda != null && datos.compras.none { it.tienda.trim() == filtroTienda }) filtroTienda = null
        adaptador()?.todos()?.forEach { it.mostrar(datos) }
        pintarSync()
    }

    /** Línea pequeña y gris bajo la barra de arriba con la última sincronización (en rojo si falla). */
    private fun pintarSync() {
        val v = binding.mainSync
        if (!Sincronizacion.activa(this)) {
            v.beGone()
            return
        }
        v.beVisible()
        val c = config
        val falla = c.syncError.isNotEmpty()
        v.text = when {
            falla && c.syncUltimaBien > 0 -> getString(R.string.sync_linea_falla, haceCuanto(c.syncUltimaBien))
            falla -> getString(R.string.sync_linea_falla_nunca)
            c.syncUltimaBien > 0 -> getString(R.string.sync_linea_bien, haceCuanto(c.syncUltimaBien))
            else -> getString(R.string.sync_linea_aun_no)
        }
        v.setTextColor(if (falla) rojoError else getProperTextColor().adjustAlpha(0.7f))
        v.setOnClickListener { startActivity(Intent(this, SincronizacionActivity::class.java)) }
    }

    /** «ahora mismo», «hace 5 min», «hace 3 h» o la fecha. */
    private fun haceCuanto(milis: Long): String {
        val minutos = (System.currentTimeMillis() - milis) / 60_000L
        return when {
            minutos < 1 -> getString(R.string.ahora_mismo)
            minutos < 60 -> getString(R.string.hace_min, minutos)
            minutos < 24 * 60 -> getString(R.string.hace_h, minutos / 60)
            else -> Formato.momento(milis)
        }
    }

    // ---------- Menú y pestañas ----------

    private fun configurarMenu() {
        val barra = binding.mainMenu.requireToolbar()
        barra.inflateMenu(R.menu.menu_main)
        binding.mainMenu.toggleHideOnScroll(false)
        binding.mainMenu.setupMenu()
        binding.mainMenu.updateHintText(getString(R.string.buscar_compras))
        binding.mainMenu.onSearchTextChangedListener = { texto ->
            busqueda = texto
            adaptador()?.todos()?.forEach { it.buscar(texto) }
        }
        binding.mainMenu.onSearchClosedListener = {
            busqueda = ""
            adaptador()?.todos()?.forEach { it.buscar("") }
        }
        barra.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.ajustes -> startActivity(Intent(this, AjustesActivity::class.java))
                R.id.acerca_de -> startActivity(Intent(this, AcercaDeActivity::class.java))
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
    }

    private fun configurarPestanas() {
        val iconos = listOf(R.drawable.ic_ticket_vector, R.drawable.ic_garantia_vector, R.drawable.ic_tienda_vector)
        val textos = resources.getStringArray(R.array.pestanas)
        binding.mainTabsHolder.removeAllTabs()
        iconos.forEachIndexed { i, icono ->
            binding.mainTabsHolder.newTab().setCustomView(org.fossify.commons.R.layout.bottom_tablayout_item).apply {
                val item = BottomTablayoutItemBinding.bind(customView!!)
                item.tabItemIcon.setImageDrawable(resources.getColoredDrawableWithColor(icono, getProperTextColor()))
                item.tabItemLabel.text = textos[i]
                binding.mainTabsHolder.addTab(this)
            }
        }
        binding.mainTabsHolder.onTabSelectionChanged(
            tabUnselectedAction = { updateBottomTabItemColors(it.customView, false) },
            tabSelectedAction = {
                binding.viewPager.currentItem = it.position
                updateBottomTabItemColors(it.customView, true)
            }
        )
    }

    private fun colorearPestanas() {
        for (i in 0 until binding.mainTabsHolder.tabCount) {
            updateBottomTabItemColors(binding.mainTabsHolder.getTabAt(i)?.customView, i == binding.viewPager.currentItem)
        }
        binding.mainTabsHolder.setBackgroundColor(getBottomNavigationBackgroundColor())
    }

    // ---------- Acciones ----------

    fun nuevaCompra() {
        startActivity(Intent(this, CompraEditActivity::class.java))
    }

    fun abrirCompra(uuid: String) {
        abrirFicha.launch(Intent(this, CompraActivity::class.java).putExtra(EXTRA_COMPRA, uuid))
    }

    /** Desde Tiendas: muestra Compras solo de esa tienda (null quita el filtro). */
    fun filtrarTienda(tienda: String?) {
        filtroTienda = tienda
        if (tienda != null) binding.viewPager.currentItem = TAB_COMPRAS
        adaptador()?.todos()?.forEach { it.mostrar(datos) }
    }

    /** Borrado de varias compras desde la selección múltiple, con Deshacer. */
    fun borrarCompras(uuids: List<String>) {
        if (uuids.isEmpty()) return
        val momento = ahora()
        Repositorio.cambiar(this, { dao -> uuids.forEach { dao.borrarCompra(it, momento) } }) {
            pintar(it)
            avisarBorradas(uuids)
        }
    }

    /** Aviso abajo con el botón Deshacer, que recupera las compras borradas. */
    private fun avisarBorradas(uuids: List<String>) {
        val texto = resources.getQuantityString(R.plurals.compras_borradas, uuids.size, uuids.size)
        Snackbar.make(binding.mainCoordinator, texto, Snackbar.LENGTH_LONG)
            .setAnchorView(binding.mainTabsHolder)
            .setActionTextColor(verdeClaro)
            .setAction(R.string.deshacer) {
                val momento = ahora()
                Repositorio.cambiar(this, { dao -> uuids.forEach { dao.recuperarCompra(it, momento) } }) { pintar(it) }
            }
            .show()
    }
}
