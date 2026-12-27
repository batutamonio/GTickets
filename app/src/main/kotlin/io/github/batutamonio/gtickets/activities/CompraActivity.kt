package io.github.batutamonio.gtickets.activities

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.databinding.ActivityFichaBinding
import io.github.batutamonio.gtickets.extensions.anadirDato
import io.github.batutamonio.gtickets.extensions.anadirFila
import io.github.batutamonio.gtickets.extensions.anadirSeccion
import io.github.batutamonio.gtickets.extensions.anadirTexto
import io.github.batutamonio.gtickets.extensions.estadoGarantia
import io.github.batutamonio.gtickets.extensions.textoGarantia
import io.github.batutamonio.gtickets.extensions.textoQueda
import io.github.batutamonio.gtickets.extensions.verdeClaro
import io.github.batutamonio.gtickets.helpers.Archivos
import io.github.batutamonio.gtickets.helpers.EXTRA_BORRADA
import io.github.batutamonio.gtickets.helpers.EXTRA_COMPRA
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.helpers.Repositorio
import io.github.batutamonio.gtickets.helpers.Sincronizacion
import io.github.batutamonio.gtickets.models.Adjunto
import io.github.batutamonio.gtickets.models.Compra
import io.github.batutamonio.gtickets.models.Datos
import io.github.batutamonio.gtickets.models.ahora
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon

/** Ficha de una compra: datos, garantía con su barra, adjuntos y Notas. */
class CompraActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityFichaBinding::inflate)
    private var datos = Datos()
    private var uuid = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.fichaScroll))
        setupMaterialScrollListener(binding.fichaScroll, binding.fichaAppbar)
        uuid = intent.getStringExtra(EXTRA_COMPRA) ?: ""
        binding.fichaToolbar.inflateMenu(R.menu.menu_ficha)
        binding.fichaToolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.editar -> editar()
                R.id.borrar -> borrar()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        binding.fichaFab.setOnClickListener { editar() }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.fichaAppbar, NavigationIcon.Arrow)
        val primario = getProperPrimaryColor()
        binding.fichaFab.backgroundTintList = android.content.res.ColorStateList.valueOf(primario)
        binding.fichaFab.applyColorFilter(primario.getContrastColor())
        Repositorio.cargar(this) {
            datos = it
            pintar()
        }
        Sincronizacion.oyentes.add(alSincronizar)
    }

    /** Si la sincronización trae cambios o adjuntos que faltaban, se repinta. */
    private val alSincronizar: () -> Unit = {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) Repositorio.cargar(this) {
                datos = it
                pintar()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        Sincronizacion.oyentes.remove(alSincronizar)
    }

    private fun pintar() {
        val c = datos.compra(uuid)
        if (c == null) {
            finish()
            return
        }
        binding.fichaToolbar.title = c.articulo
        val h = binding.fichaHolder
        h.removeAllViews()

        // Datos, de dos en dos
        val pares = listOf(
            getString(R.string.tienda) to c.tienda,
            getString(R.string.fecha) to Formato.fecha(c.dia),
            getString(R.string.importe) to Formato.euros(c.importe),
            getString(R.string.marca) to c.marca,
            getString(R.string.modelo) to c.modelo,
            getString(R.string.num_serie) to c.numSerie
        ).filter { it.second.isNotBlank() }
        pares.chunked(2).forEach { par ->
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            par.forEach { (etiqueta, valor) ->
                val color = if (etiqueta == getString(R.string.importe) && c.importe < 0) verdeClaro else 0
                val d = anadirDato(fila, etiqueta, valor, color)
                d.root.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                d.datoValor.setTextIsSelectable(true)
            }
            if (par.size == 1) fila.addView(android.view.View(this), LinearLayout.LayoutParams(0, 0, 1f))
            h.addView(fila)
        }

        pintarGarantia(h, c)
        pintarAdjuntos(h, c)

        if (c.notas.isNotBlank()) {
            anadirSeccion(h, getString(R.string.notas))
            anadirTexto(h, c.notas, getProperTextColor())
        }
    }

    private fun pintarGarantia(h: LinearLayout, c: Compra) {
        anadirSeccion(h, getString(R.string.garantia))
        val e = c.estadoGarantia()
        val texto = getProperTextColor()
        if (e.fin == null) {
            anadirTexto(h, getString(R.string.sin_garantia))
            return
        }
        val detalle = resources.getQuantityString(R.plurals.meses_desde_compra, c.garantiaMeses, c.garantiaMeses) +
            if (e.vigente) " · " + textoQueda(e) else ""
        val d = anadirDato(h, detalle, textoGarantia(e), if (e.vigente) verdeClaro else 0)
        // La etiqueta pequeña va debajo del valor en esta sección
        d.root.removeView(d.datoEtiqueta)
        d.root.addView(d.datoEtiqueta)
        if (!e.vigente) d.datoValor.alpha = 0.6f
        val barra = LinearProgressIndicator(this).apply {
            max = 1000
            progress = (e.pasado * 1000).toInt()
            setIndicatorColor(getProperPrimaryColor())
            trackColor = texto.adjustAlpha(0.08f)
            trackCornerRadius = (3 * resources.displayMetrics.density).toInt()
            trackThickness = (6 * resources.displayMetrics.density).toInt()
        }
        val margen = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        h.addView(barra, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = margen
            marginEnd = margen
            topMargin = margen / 4
        })
    }

    private fun pintarAdjuntos(h: LinearLayout, c: Compra) {
        anadirSeccion(h, getString(R.string.adjuntos))
        val lista = datos.adjuntosDe(c.uuid)
        if (lista.isEmpty()) {
            anadirTexto(h, getString(R.string.sin_adjuntos))
            return
        }
        val sync = Sincronizacion.activa(this)
        lista.forEach { a ->
            // Con la sincronización, un adjunto añadido en otro móvil puede no haber llegado aún
            val sinBajar = sync && !Archivos.archivo(this, a).exists()
            anadirFila(
                h,
                Fila(
                    id = a.uuid,
                    titulo = a.nombre,
                    subtitulo = if (sinBajar) getString(R.string.sin_bajar) else
                        getString(if (a.esPdf) R.string.pdf else R.string.foto) + " · " + Archivos.tamanoTexto(a.tamano),
                    avatarIcono = if (a.esPdf) R.drawable.ic_documento_vector else R.drawable.ic_imagen_vector
                )
            ) { abrirAdjunto(a) }
        }
    }

    private fun abrirAdjunto(a: Adjunto) {
        val archivo = Archivos.archivo(this, a)
        if (!archivo.exists()) {
            toast(if (Sincronizacion.activa(this)) R.string.adjunto_sin_bajar else R.string.adjunto_no_existe)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Archivos.uriDe(this@CompraActivity, archivo), a.tipo)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.sin_app_para_abrir)
        }
    }

    private fun editar() {
        startActivity(Intent(this, CompraEditActivity::class.java).putExtra(EXTRA_COMPRA, uuid))
    }

    private fun borrar() {
        val c = datos.compra(uuid) ?: return
        ConfirmationDialog(
            this, getString(R.string.borrar_compra_mensaje, c.articulo),
            positive = R.string.borrar, negative = org.fossify.commons.R.string.cancel
        ) {
            Repositorio.cambiar(this, { dao -> dao.borrarCompra(c.uuid, ahora()) }) {
                setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_BORRADA, c.uuid))
                finish()
            }
        }
    }
}
