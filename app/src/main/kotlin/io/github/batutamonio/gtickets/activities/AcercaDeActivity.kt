package io.github.batutamonio.gtickets.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import io.github.batutamonio.gtickets.BuildConfig
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databinding.ActivityAcercaDeBinding
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon

/** Pantalla «Acerca de», como en GSalud: versión, licencia y código fuente. */
class AcercaDeActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityAcercaDeBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.acercaScroll))
        setupMaterialScrollListener(binding.acercaScroll, binding.acercaAppbar)
        binding.acercaVersionLabel.text = getString(org.fossify.commons.R.string.version_placeholder, BuildConfig.VERSION_NAME)
        binding.acercaVersionPaquete.text = packageName
        binding.acercaCodigoHolder.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.codigo_fuente_url))))
            } catch (e: Exception) {
                toast(R.string.sin_app_para_abrir)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.acercaAppbar, NavigationIcon.Arrow)
        updateTextColors(binding.acercaScroll)
        binding.acercaSeccion.setTextColor(getProperPrimaryColor())
    }
}
