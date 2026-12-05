package io.github.batutamonio.gtickets.activities

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.SugerenciasAdapter
import io.github.batutamonio.gtickets.databinding.ActivityCompraEditBinding
import io.github.batutamonio.gtickets.databinding.DialogLeyendoBinding
import io.github.batutamonio.gtickets.databinding.ItemAdjuntoBinding
import io.github.batutamonio.gtickets.extensions.botonPildora
import io.github.batutamonio.gtickets.extensions.config
import io.github.batutamonio.gtickets.extensions.pildoras
import io.github.batutamonio.gtickets.extensions.verdeClaro
import io.github.batutamonio.gtickets.helpers.AdjuntoException
import io.github.batutamonio.gtickets.helpers.Archivos
import io.github.batutamonio.gtickets.helpers.EXTRA_COMPRA
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.helpers.GARANTIA_MAXIMA
import io.github.batutamonio.gtickets.helpers.GARANTIA_POR_DEFECTO
import io.github.batutamonio.gtickets.helpers.Garantia
import io.github.batutamonio.gtickets.helpers.Interprete
import io.github.batutamonio.gtickets.helpers.LecturaException
import io.github.batutamonio.gtickets.helpers.Leido
import io.github.batutamonio.gtickets.helpers.Lector
import io.github.batutamonio.gtickets.helpers.Repositorio
import io.github.batutamonio.gtickets.models.Adjunto
import io.github.batutamonio.gtickets.models.Compra
import io.github.batutamonio.gtickets.models.Datos
import io.github.batutamonio.gtickets.models.ahora
import io.github.batutamonio.gtickets.models.nuevoUuid
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Nueva compra o editar una. Los adjuntos se añaden aquí mismo: con la cámara, eligiendo
 * archivos o compartiendo PDF e imágenes desde otra app (varios a la vez van a la misma compra).
 * Los archivos nuevos se copian enseguida y, si se sale sin guardar, se borran.
 * Al añadir una foto o un PDF se lee el ticket y se rellenan solo los campos vacíos
 * (tienda, fecha e importe), marcados con «Leído del ticket, revisa» hasta que se tocan.
 */
class CompraEditActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityCompraEditBinding::inflate)
    private var datos = Datos()
    private var compra: Compra? = null
    private var compraUuid = nuevoUuid()
    private var cargada = false

    private var fecha: LocalDate = LocalDate.now()
    private var garantia = GARANTIA_POR_DEFECTO
    private var garantiaOtra = false
    /** La fecha la ha puesto alguien (o la compra ya existía): el lector no la cambia. */
    private var fechaPuesta = false

    /** Campos rellenados por el lector y aún sin tocar. */
    private val leidos = HashSet<Int>()
    /** Mientras el lector escribe en los campos, para no quitar su propia marca. */
    private var rellenando = false
    private var dialogoLeyendo: AlertDialog? = null

    /** Adjuntos que tendrá la compra al guardar (los que ya tenía y los nuevos). */
    private val adjuntos = ArrayList<Adjunto>()
    /** Adjuntos copiados en esta pantalla y aún sin guardar. */
    private val nuevos = HashSet<String>()
    /** Adjuntos que ya tenía y se han quitado. */
    private val quitados = ArrayList<Adjunto>()

    private var inicial = ""
    private var guardando = false

    /** Archivos que llegan de Compartir, a la espera de tener los datos cargados. */
    private var compartidos = listOf<Uri>()

    private val hacerFoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { hecha ->
        if (hecha) anadir(listOf(Archivos.uriDe(this, Archivos.archivoFoto(this))), getString(R.string.nombre_foto, momentoParaNombre()))
    }

    private val elegirArchivos = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) anadir(uris, getString(R.string.documento))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        config.aplicarTemaInicial()
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.editScroll))
        setupMaterialScrollListener(binding.editScroll, binding.editAppbar)
        binding.editToolbar.inflateMenu(R.menu.menu_guardar)
        binding.editToolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.guardar) guardar()
            true
        }
        binding.editFecha.setOnClickListener {
            hideKeyboard()
            elegirFecha(fecha, R.string.fecha) {
                fecha = it
                fechaPuesta = true
                leidos.remove(R.id.edit_fecha)
                pintarFecha()
                pintarGarantia()
            }
        }
        binding.editGarantiaMeses.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (garantiaOtra) {
                    garantia = s?.toString()?.trim()?.toIntOrNull() ?: -1
                    pintarHasta()
                }
            }
        })
        quitarMarcaAlEscribir(binding.editTienda)
        quitarMarcaAlEscribir(binding.editImporte)
        binding.editHacerFoto.setOnClickListener { lanzarFoto() }
        binding.editAnadirArchivo.setOnClickListener {
            try {
                elegirArchivos.launch(arrayOf("application/pdf", "image/*"))
            } catch (e: ActivityNotFoundException) {
                toast(R.string.sin_app_para_esto)
            }
        }
        compartidos = leerCompartidos(intent)
        Repositorio.cargar(this) { preparar(it) }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.editAppbar, NavigationIcon.Arrow)
        binding.editToolbar.setNavigationOnClickListener { salir() }
        updateTextColors(binding.editHolder)
        botonPildora(binding.editHacerFoto, true)
        botonPildora(binding.editAnadirArchivo, false)
        arrayOf(binding.editArticuloCampo, binding.editTiendaCampo, binding.editFechaCampo, binding.editImporteCampo,
            binding.editMarcaCampo, binding.editModeloCampo, binding.editSerieCampo, binding.editGarantiaMesesCampo,
            binding.editNotasCampo).forEach { it.pintarColores() }
        if (cargada) {
            pintarFecha()
            pintarLeidos()
            pintarGarantia()
            pintarAdjuntos()
        }
    }

    override fun onDestroy() {
        dialogoLeyendo?.dismiss()
        dialogoLeyendo = null
        super.onDestroy()
    }

    override fun onBackPressedCompat(): Boolean {
        salir()
        return true
    }

    /** Uris de PDF o imágenes recibidas con Compartir. */
    @Suppress("DEPRECATION")
    private fun leerCompartidos(intent: Intent?): List<Uri> {
        intent ?: return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            )
            Intent.ACTION_SEND_MULTIPLE -> (
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                ).orEmpty().filterNotNull()
            else -> emptyList()
        }
    }

    private fun preparar(nuevosDatos: Datos) {
        datos = nuevosDatos
        val uuid = intent.getStringExtra(EXTRA_COMPRA)
        compra = datos.compra(uuid)
        if (uuid != null && compra == null) {
            finish()
            return
        }
        binding.editToolbar.title = getString(if (compra == null) R.string.nueva_compra else R.string.editar_compra)
        compra?.let { c ->
            compraUuid = c.uuid
            binding.editArticulo.setText(c.articulo)
            binding.editTienda.setText(c.tienda)
            binding.editImporte.setText(Formato.importeEditable(c.importe))
            binding.editMarca.setText(c.marca)
            binding.editModelo.setText(c.modelo)
            binding.editSerie.setText(c.numSerie)
            binding.editNotas.setText(c.notas)
            fecha = c.dia
            fechaPuesta = true
            garantia = c.garantiaMeses
            garantiaOtra = garantia !in OPCIONES_GARANTIA
            if (garantiaOtra) binding.editGarantiaMeses.setText(garantia.toString())
            adjuntos.addAll(datos.adjuntosDe(c.uuid))
        }
        sugerencias(binding.editTienda, datos.tiendas())
        sugerencias(binding.editMarca, datos.compras.filter { it.marca.isNotBlank() }.groupBy { it.marca.trim() }
            .map { (m, l) -> m to l.size }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() }))
        cargada = true
        pintarFecha()
        pintarGarantia()
        pintarAdjuntos()
        updateTextColors(binding.editHolder)
        inicial = estado()
        if (compartidos.isNotEmpty()) {
            val lista = compartidos
            compartidos = emptyList()
            anadir(lista, getString(R.string.documento), compartido = true)
        }
    }

    /** Lista desplegable con lo ya usado; sale al entrar en el campo y se filtra al escribir. */
    private fun sugerencias(campo: MaterialAutoCompleteTextView, valores: List<Pair<String, Int>>) {
        val adaptador = SugerenciasAdapter(this, valores)
        campo.setAdapter(adaptador)
        campo.setDropDownBackgroundDrawable(android.graphics.drawable.ColorDrawable(getProperBackgroundColor()))
        val mostrar = {
            campo.post {
                if (campo.isAttachedToWindow && campo.hasFocus() && valores.isNotEmpty()) {
                    adaptador.filter.filter(campo.text) { campo.showDropDown() }
                }
            }
        }
        val aviso = getString(R.string.escribir_o_seleccionar)
        campo.setOnFocusChangeListener { _, conFoco ->
            campo.hint = if (conFoco) aviso else null
            if (conFoco) mostrar()
        }
        campo.setOnClickListener { mostrar() }
    }

    // ---------- Pintar ----------

    private fun pintarFecha() {
        binding.editFecha.setText(Formato.fecha(fecha))
        when {
            fecha.isAfter(LocalDate.now()) -> binding.editFechaCampo.nota(getString(R.string.fecha_futura))
            R.id.edit_fecha in leidos -> binding.editFechaCampo.nota(getString(R.string.leido_revisa), verdeClaro)
            else -> binding.editFechaCampo.nota(null)
        }
    }

    /** Marca «Leído del ticket, revisa» en la tienda y el importe (la fecha va en pintarFecha). */
    private fun pintarLeidos() {
        if (R.id.edit_tienda in leidos) binding.editTiendaCampo.nota(getString(R.string.leido_revisa), verdeClaro)
        if (R.id.edit_importe in leidos) binding.editImporteCampo.nota(getString(R.string.leido_revisa), verdeClaro)
    }

    /** Al escribir en un campo rellenado por el lector, su marca desaparece. */
    private fun quitarMarcaAlEscribir(campo: android.widget.EditText) {
        campo.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (!rellenando && leidos.remove(campo.id)) (campo.parent as? io.github.batutamonio.gtickets.views.Campo)?.nota(null)
            }
        })
    }

    private fun pintarGarantia() {
        val textos = OPCIONES_GARANTIA.map { textoOpcion(it) } + getString(R.string.otra)
        val elegido = if (garantiaOtra) OPCIONES_GARANTIA.size else OPCIONES_GARANTIA.indexOf(garantia)
        pildoras(binding.editGarantia, textos, elegido) { i ->
            if (i == OPCIONES_GARANTIA.size) {
                garantiaOtra = true
                binding.editGarantiaMeses.setText(if (garantia >= 0) garantia.toString() else "")
                binding.editGarantiaMesesCampo.beVisibleIf(true)
                binding.editGarantiaMeses.requestFocus()
            } else {
                garantiaOtra = false
                garantia = OPCIONES_GARANTIA[i]
                binding.editGarantiaMesesCampo.error(null)
            }
            pintarGarantia()
        }
        binding.editGarantiaMesesCampo.beVisibleIf(garantiaOtra)
        pintarHasta()
    }

    private fun textoOpcion(meses: Int) = when (meses) {
        0 -> getString(R.string.sin_garantia)
        else -> resources.getQuantityString(R.plurals.n_anos, meses / 12, meses / 12)
    }

    private fun pintarHasta() {
        val fin = if (garantia in 1..GARANTIA_MAXIMA) Garantia.fin(fecha, garantia) else null
        binding.editHasta.text = when {
            garantiaOtra && garantia !in 0..GARANTIA_MAXIMA -> ""
            fin == null -> getString(R.string.sin_garantia)
            else -> getString(R.string.garantia_hasta, Formato.fecha(fin))
        }
        binding.editHasta.setTextColor(getProperTextColor().adjustAlpha(0.62f))
    }

    private fun pintarAdjuntos() {
        val h = binding.editAdjuntos
        h.removeAllViews()
        val texto = getProperTextColor()
        adjuntos.forEach { a ->
            val b = ItemAdjuntoBinding.inflate(layoutInflater, h, false)
            b.adjuntoIcono.setImageResource(if (a.esPdf) R.drawable.ic_documento_vector else R.drawable.ic_imagen_vector)
            b.adjuntoIcono.applyColorFilter(texto)
            b.adjuntoFondo.applyColorFilter(texto.adjustAlpha(0.08f))
            b.adjuntoNombre.text = a.nombre
            b.adjuntoNombre.setTextColor(texto)
            b.adjuntoTamano.text = getString(if (a.esPdf) R.string.pdf else R.string.foto) + " · " + Archivos.tamanoTexto(a.tamano)
            b.adjuntoTamano.setTextColor(texto.adjustAlpha(0.7f))
            b.adjuntoQuitar.applyColorFilter(texto)
            b.adjuntoQuitar.setOnClickListener { quitar(a) }
            h.addView(b.root)
        }
    }

    // ---------- Adjuntos ----------

    private fun lanzarFoto() {
        try {
            val archivo = Archivos.archivoFoto(this)
            archivo.delete()
            hacerFoto.launch(Archivos.uriDe(this, archivo))
        } catch (e: ActivityNotFoundException) {
            toast(R.string.sin_app_para_esto)
        }
    }

    /**
     * Copia los archivos en un hilo aparte. Los que no son PDF ni imagen, o pasan de 25 MB, se
     * descartan con un aviso. Si alguno ya está en otra compra (o en esta), se pregunta.
     */
    private fun anadir(uris: List<Uri>, nombrePorDefecto: String, compartido: Boolean = false) {
        toast(R.string.guardando_adjunto)
        ensureBackgroundThread {
            val copiados = ArrayList<Adjunto>()
            val errores = ArrayList<Int>()
            uris.forEach { uri ->
                try {
                    copiados.add(Archivos.guardar(this, uri, compraUuid, nombrePorDefecto))
                } catch (e: AdjuntoException) {
                    errores.add(e.mensaje)
                } catch (e: Exception) {
                    errores.add(R.string.error_leer_archivo)
                }
            }
            Archivos.archivoFoto(this).delete()
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    copiados.forEach { Archivos.borrarArchivo(this, it.archivo) }
                    return@runOnUiThread
                }
                if (errores.isNotEmpty()) {
                    val motivos = errores.distinct().joinToString("\n") { getString(it) }
                    toast(resources.getQuantityString(R.plurals.archivos_descartados, errores.size, errores.size) + "\n" + motivos, Toast.LENGTH_LONG)
                }
                revisarRepetidos(copiados) { aceptados ->
                    if (aceptados.isEmpty()) return@revisarRepetidos
                    adjuntos.addAll(aceptados)
                    nuevos.addAll(aceptados.map { it.uuid })
                    pintarAdjuntos()
                    if (hayQueLeer()) {
                        // Solo el primero: varios archivos suelen ser el ticket y sus anexos
                        leerTicket(aceptados.first())
                    } else if (compartido) {
                        toast(resources.getQuantityString(R.plurals.archivos_recibidos, aceptados.size, aceptados.size))
                    } else {
                        toast(resources.getQuantityString(R.plurals.archivos_anadidos, aceptados.size, aceptados.size))
                    }
                }
            }
        }
    }

    /** Pregunta uno por uno por los repetidos; los rechazados se borran del disco. */
    private fun revisarRepetidos(pendientes: List<Adjunto>, aceptados: List<Adjunto> = emptyList(), alTerminar: (List<Adjunto>) -> Unit) {
        if (pendientes.isEmpty()) {
            alTerminar(aceptados)
            return
        }
        val a = pendientes.first()
        val resto = pendientes.drop(1)
        val enEsta = (adjuntos + aceptados).firstOrNull { it.hash == a.hash }
        val enOtra = if (enEsta == null) datos.adjuntos.firstOrNull { it.hash == a.hash && it.compraUuid != compraUuid } else null
        val mensaje = when {
            enEsta != null -> getString(R.string.repetido_en_esta, enEsta.nombre)
            enOtra != null -> {
                val otra = datos.compra(enOtra.compraUuid)
                getString(R.string.repetido_en_otra, enOtra.nombre, otra?.articulo ?: "", otra?.let { Formato.fecha(it.dia) } ?: "")
            }
            else -> null
        }
        if (mensaje == null) {
            revisarRepetidos(resto, aceptados + a, alTerminar)
            return
        }
        preguntar(getString(R.string.archivo_repetido), mensaje, R.string.adjuntar_igualmente, org.fossify.commons.R.string.cancel, {
            Archivos.borrarArchivo(this, a.archivo)
            revisarRepetidos(resto, aceptados, alTerminar)
        }) {
            revisarRepetidos(resto, aceptados + a, alTerminar)
        }
    }

    // ---------- Lector de tickets ----------

    /** Hay algo que el lector puede rellenar: la tienda, el importe o la fecha sin poner. */
    private fun hayQueLeer() = binding.editTienda.value.isEmpty() || binding.editImporte.value.isEmpty() || !fechaPuesta

    private fun leerTicket(a: Adjunto) {
        val vista = DialogLeyendoBinding.inflate(layoutInflater)
        vista.leyendoTexto.text = getString(if (a.esPdf) R.string.leyendo_pdf else R.string.leyendo_foto)
        vista.leyendoProgreso.setIndicatorColor(getProperPrimaryColor())
        vista.leyendoProgreso.trackColor = getProperTextColor().adjustAlpha(0.15f)
        dialogoLeyendo?.dismiss()
        getAlertDialogBuilder()
            .setCancelable(false)
            .apply { setupDialogStuff(vista.root, this, cancelOnTouchOutside = false) { dialogoLeyendo = it } }
        val tiendas = datos.tiendas().map { it.first }
        val hoy = LocalDate.now()
        ensureBackgroundThread {
            val resultado: Any = try {
                Interprete.extraer(Lector.texto(this, a), tiendas, hoy)
            } catch (e: LecturaException) {
                e.mensaje
            } catch (e: Throwable) {
                R.string.no_leido
            }
            runOnUiThread {
                dialogoLeyendo?.dismiss()
                dialogoLeyendo = null
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (resultado) {
                    is Leido -> rellenar(resultado)
                    is Int -> toast(resultado, Toast.LENGTH_LONG)
                }
            }
        }
    }

    /** Rellena solo los campos vacíos con lo leído y dice qué se ha rellenado. */
    private fun rellenar(l: Leido) {
        val hechos = ArrayList<String>()
        rellenando = true
        if (l.tienda != null && binding.editTienda.value.isEmpty()) {
            binding.editTienda.setText(l.tienda)
            binding.editTienda.dismissDropDown()
            leidos.add(R.id.edit_tienda)
            hechos.add(getString(R.string.leido_tienda))
        }
        if (l.fecha != null && !fechaPuesta) {
            fecha = l.fecha
            fechaPuesta = true
            leidos.add(R.id.edit_fecha)
            hechos.add(getString(R.string.leido_fecha))
        }
        if (l.importe != null && binding.editImporte.value.isEmpty()) {
            binding.editImporte.setText(Formato.importeEditable(l.importe))
            leidos.add(R.id.edit_importe)
            hechos.add(getString(R.string.leido_importe))
        }
        rellenando = false
        pintarFecha()
        pintarGarantia()
        pintarLeidos()
        if (hechos.isEmpty()) {
            toast(R.string.no_leido, Toast.LENGTH_LONG)
        } else {
            val lista = if (hechos.size == 1) hechos[0] else hechos.dropLast(1).joinToString(", ") + " " + getString(R.string.leido_y) + " " + hechos.last()
            toast(getString(R.string.leido_campos, lista), Toast.LENGTH_LONG)
        }
    }

    private fun quitar(a: Adjunto) {
        adjuntos.remove(a)
        if (nuevos.remove(a.uuid)) Archivos.borrarArchivo(this, a.archivo) else quitados.add(a)
        pintarAdjuntos()
    }

    // ---------- Guardar y salir ----------

    /** Resumen de lo editado, para saber si hay cambios sin guardar. */
    private fun estado() = listOf(
        binding.editArticulo.value, binding.editTienda.value, fecha.toString(), binding.editImporte.value,
        binding.editMarca.value, binding.editModelo.value, binding.editSerie.value, binding.editNotas.value,
        garantia.toString(), garantiaOtra.toString(), adjuntos.joinToString(",") { it.uuid }
    ).joinToString("\u0000")

    private fun salir() {
        if (!cargada || estado() == inicial) {
            descartar()
            return
        }
        preguntar(getString(R.string.descartar_cambios), getString(R.string.descartar_cambios_mensaje), R.string.descartar, R.string.seguir_editando) {
            descartar()
        }
    }

    private fun descartar() {
        adjuntos.filter { it.uuid in nuevos }.forEach { Archivos.borrarArchivo(this, it.archivo) }
        nuevos.clear()
        finish()
    }

    private fun guardar() {
        if (!cargada || guardando) return
        val articulo = binding.editArticulo.value
        val tienda = binding.editTienda.value
        val importe = Formato.leerImporte(binding.editImporte.value)
        var bien = true
        binding.editArticuloCampo.error(if (articulo.isEmpty()) getString(R.string.error_articulo) else null)
        binding.editTiendaCampo.error(if (tienda.isEmpty()) getString(R.string.error_tienda) else null)
        binding.editImporteCampo.error(
            when {
                binding.editImporte.value.isEmpty() -> getString(R.string.error_importe_vacio)
                importe == null -> getString(R.string.error_importe)
                else -> null
            }
        )
        val garantiaValida = !garantiaOtra || garantia in 0..GARANTIA_MAXIMA
        binding.editGarantiaMesesCampo.error(if (garantiaValida) null else getString(R.string.error_garantia, GARANTIA_MAXIMA))
        if (articulo.isEmpty() || tienda.isEmpty() || importe == null || !garantiaValida) bien = false
        if (!bien) {
            toast(R.string.revisa_campos)
            return
        }
        // Tienda escrita igual que una ya usada salvo mayúsculas o tildes: se usa la ya guardada
        val tiendaFinal = datos.tiendas().map { it.first }.firstOrNull { Formato.normalizar(it) == Formato.normalizar(tienda) } ?: tienda
        val anterior = compra
        val guardada = (anterior ?: Compra(uuid = compraUuid, articulo = "", tienda = "", fecha = "", importe = 0)).copy(
            articulo = articulo,
            tienda = tiendaFinal,
            fecha = fecha.toString(),
            importe = importe!!,
            marca = binding.editMarca.value,
            modelo = binding.editModelo.value,
            numSerie = binding.editSerie.value,
            garantiaMeses = garantia,
            notas = binding.editNotas.value.trim(),
            modificado = ahora()
        )
        val aInsertar = adjuntos.filter { it.uuid in nuevos }
        val aQuitar = quitados.toList()
        guardando = true
        Repositorio.cambiar(this, { dao ->
            if (anterior == null) dao.insertarCompra(guardada) else dao.actualizarCompra(guardada)
            aInsertar.forEach { dao.insertarAdjunto(it) }
            val momento = ahora()
            aQuitar.forEach { dao.borrarAdjunto(it.uuid, momento) }
        }) {
            nuevos.clear()
            toast(R.string.compra_guardada)
            if (anterior == null) {
                startActivity(Intent(this, CompraActivity::class.java).putExtra(EXTRA_COMPRA, guardada.uuid))
            }
            finish()
        }
        // Si falla, Repositorio muestra el error y no llama al callback: se puede volver a intentar
        binding.root.postDelayed({ guardando = false }, 1500)
    }

    private fun momentoParaNombre(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH.mm"))

    companion object {
        private val OPCIONES_GARANTIA = listOf(0, 12, 24, 36)
    }
}
