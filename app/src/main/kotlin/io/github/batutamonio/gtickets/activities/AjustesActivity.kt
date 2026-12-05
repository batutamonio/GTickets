package io.github.batutamonio.gtickets.activities

import android.os.Bundle
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databinding.ActivityAjustesBinding
import io.github.batutamonio.gtickets.helpers.Archivos
import io.github.batutamonio.gtickets.helpers.DIAS_PAPELERA
import io.github.batutamonio.gtickets.helpers.Repositorio
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread

/** Ajustes: colores y espacio que ocupan los adjuntos. */
class AjustesActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityAjustesBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.ajustesScroll))
        setupMaterialScrollListener(binding.ajustesScroll, binding.ajustesAppbar)
        binding.ajustesColoresHolder.setOnClickListener { abrirPersonalizarColores() }
        binding.ajustesPapelera.text = getString(R.string.papelera_texto, DIAS_PAPELERA)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.ajustesAppbar, NavigationIcon.Arrow)
        updateTextColors(binding.ajustesScroll)
        arrayOf(binding.ajustesSeccionColores, binding.ajustesSeccionAlmacenamiento).forEach { it.setTextColor(getProperPrimaryColor()) }
        Repositorio.cargar(this) { d ->
            ensureBackgroundThread {
                val bytes = Archivos.espacioUsado(this)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    binding.ajustesEspacio.text = getString(
                        R.string.espacio_usado_valor,
                        Archivos.tamanoTexto(bytes),
                        resources.getQuantityString(R.plurals.n_compras, d.compras.size, d.compras.size)
                    )
                }
            }
        }
    }
}
