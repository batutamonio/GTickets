package io.github.batutamonio.gtickets.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databases.AppDatabase
import io.github.batutamonio.gtickets.databinding.ActivityAjustesBinding
import io.github.batutamonio.gtickets.extensions.config
import io.github.batutamonio.gtickets.helpers.Archivos
import io.github.batutamonio.gtickets.helpers.CopiaAutomatica
import io.github.batutamonio.gtickets.helpers.CopiaException
import io.github.batutamonio.gtickets.helpers.Copias
import io.github.batutamonio.gtickets.helpers.Csv
import io.github.batutamonio.gtickets.helpers.DIAS_PAPELERA
import io.github.batutamonio.gtickets.helpers.FaltaContrasenaException
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.helpers.Paquete
import io.github.batutamonio.gtickets.helpers.Repositorio
import io.github.batutamonio.gtickets.helpers.Sincronizacion
import io.github.batutamonio.gtickets.models.Datos
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.RadioItem
import java.time.LocalDate

/** Ajustes: colores, copias de seguridad, exportar a CSV y espacio que ocupan los adjuntos. */
class AjustesActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityAjustesBinding::inflate)
    private var datos = Datos()

    /** Copia esperando a que se elija dónde guardarla. */
    private var pendienteDatos: Datos? = null
    private var pendienteContrasena: String? = null

    private val crearCopia = registerForActivityResult(ActivityResultContracts.CreateDocument(Copias.MIME)) { uri: Uri? ->
        if (uri != null) escribirCopia(uri) else pendienteDatos = null
    }
    private val abrirCopia = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) abrirArchivo(uri, null)
    }
    private val elegirCarpeta = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) activarAutomatica(uri)
    }
    private val crearCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) escribirCsv(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.ajustesScroll))
        setupMaterialScrollListener(binding.ajustesScroll, binding.ajustesAppbar)
        binding.ajustesColoresHolder.setOnClickListener { abrirPersonalizarColores() }
        binding.ajustesCopiaHolder.setOnClickListener { hacerCopia() }
        binding.ajustesRestaurarHolder.setOnClickListener { lanzar { abrirCopia.launch(arrayOf("*/*")) } }
        binding.ajustesCopiaAutoHolder.setOnClickListener { copiaAutomatica() }
        binding.ajustesCsvHolder.setOnClickListener { exportarCsv() }
        binding.ajustesSyncHolder.setOnClickListener { startActivity(Intent(this, SincronizacionActivity::class.java)) }
        binding.ajustesRestaurar.text = getString(R.string.restaurar_explicacion_corta)
        binding.ajustesPapelera.text = getString(R.string.papelera_texto, DIAS_PAPELERA)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.ajustesAppbar, NavigationIcon.Arrow)
        updateTextColors(binding.ajustesScroll)
        arrayOf(binding.ajustesSeccionColores, binding.ajustesSeccionCopias, binding.ajustesSeccionSync, binding.ajustesSeccionAlmacenamiento).forEach {
            it.setTextColor(getProperPrimaryColor())
        }
        pintarCopias()
        binding.ajustesSync.text = when {
            !Sincronizacion.activa(this) -> getString(R.string.desactivada)
            config.syncError.isNotEmpty() -> getString(R.string.sync_estado_error_corto, config.syncError)
            config.syncUltimaBien > 0 -> getString(R.string.sync_estado_corto, Formato.momento(config.syncUltimaBien))
            else -> getString(R.string.sync_activa_corto)
        }
        Repositorio.cargar(this) { d ->
            datos = d
            binding.ajustesCsv.text = resources.getQuantityString(R.plurals.n_compras, d.compras.size, d.compras.size)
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

    private fun pintarCopias() {
        val manual = config.ultimaCopiaManual
        binding.ajustesCopia.text = if (manual > 0) getString(R.string.ultima_copia, Formato.momento(manual)) else getString(R.string.copia_nunca)
        binding.ajustesCopiaAuto.text = when {
            !CopiaAutomatica.activa(this) -> getString(R.string.desactivada)
            config.copiaAutoError -> getString(R.string.copia_auto_fallo_corto, CopiaAutomatica.nombreCarpeta(this))
            config.ultimaCopiaAuto > 0 -> getString(R.string.copia_auto_estado, CopiaAutomatica.nombreCarpeta(this), Formato.momento(config.ultimaCopiaAuto))
            else -> getString(R.string.copia_auto_estado_sin, CopiaAutomatica.nombreCarpeta(this))
        }
    }

    /** Abre el selector de archivos del sistema; si no hay ninguno, avisa. */
    private fun lanzar(accion: () -> Unit) {
        try {
            accion()
        } catch (e: Exception) {
            toast(R.string.sin_app_para_esto)
        }
    }

    // ---------- Copia manual ----------

    private fun hacerCopia() {
        ensureBackgroundThread {
            val todo = Copias.leer(AppDatabase.get(this).dao())
            val tamano = Copias.tamanoEstimado(this, todo)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val texto = getString(
                    R.string.copia_explicacion,
                    resources.getQuantityString(R.plurals.n_compras, todo.compras.size, todo.compras.size),
                    todo.adjuntos.size,
                    Archivos.tamanoTexto(tamano)
                ) + "\n\n" + getString(R.string.contrasena_explicacion)
                pedirContrasena(R.string.hacer_copia, texto, true) { c ->
                    pendienteDatos = todo
                    pendienteContrasena = c
                    lanzar { crearCopia.launch(Copias.nombreArchivo()) }
                }
            }
        }
    }

    /** Escribe la copia en [uri] y comprueba que se lee entera; si falla, la borra. */
    private fun escribirCopia(uri: Uri) {
        val d = pendienteDatos ?: return
        val contrasena = pendienteContrasena
        pendienteDatos = null
        pendienteContrasena = null
        val dialogo = espera(getString(R.string.guardando_copia))
        ensureBackgroundThread {
            val bien = try {
                val salida = contentResolver.openOutputStream(uri, "w") ?: throw CopiaException(R.string.error_guardar_copia)
                Copias.escribir(this, salida, d, contrasena)
                Copias.verificar(this, uri, contrasena)
            } catch (e: Exception) {
                false
            }
            if (!bien) runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }
            if (bien) config.ultimaCopiaManual = System.currentTimeMillis()
            runOnUiThread {
                dialogo?.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (bien) {
                    toast(if (contrasena != null) R.string.copia_guardada_cifrada else R.string.copia_guardada)
                } else {
                    avisar(getString(R.string.error_titulo_copia), getString(R.string.error_guardar_copia))
                }
                pintarCopias()
            }
        }
    }

    // ---------- Restaurar ----------

    /** Abre la copia; si está cifrada, pide la contraseña (y la vuelve a pedir si es incorrecta). */
    private fun abrirArchivo(uri: Uri, contrasena: String?) {
        var cancelado = false
        val dialogo = espera(getString(R.string.leyendo_copia)) { cancelado = true }
        ensureBackgroundThread {
            val resultado: Any = try {
                Copias.abrir(this, uri, contrasena)
            } catch (e: FaltaContrasenaException) {
                e
            } catch (e: CopiaException) {
                e
            } catch (e: Exception) {
                CopiaException(R.string.error_archivo_danado)
            }
            runOnUiThread {
                dialogo?.dismiss()
                if (cancelado || isFinishing || isDestroyed) {
                    (resultado as? Paquete)?.limpiar()
                    return@runOnUiThread
                }
                when (resultado) {
                    is Paquete -> confirmarRestaurar(resultado)
                    is FaltaContrasenaException -> pedirContrasena(R.string.contrasena, getString(R.string.archivo_cifrado), false) {
                        abrirArchivo(uri, it)
                    }
                    is CopiaException -> if (resultado.mensaje == R.string.error_contrasena) {
                        toast(R.string.error_contrasena)
                        pedirContrasena(R.string.contrasena, getString(R.string.archivo_cifrado), false) { abrirArchivo(uri, it) }
                    } else {
                        avisar(getString(R.string.error_titulo_abrir), getString(resultado.mensaje))
                    }
                }
            }
        }
    }

    private fun confirmarRestaurar(p: Paquete) {
        val m = p.manifiesto
        val mensaje = getString(
            R.string.restaurar_mensaje,
            if (m.creado > 0) Formato.momento(m.creado) else "?",
            resources.getQuantityString(R.plurals.n_compras, p.datos.compras.size, p.datos.compras.size),
            p.datos.adjuntos.size,
            resources.getQuantityString(R.plurals.n_compras, datos.compras.size, datos.compras.size)
        ) + if (Sincronizacion.activa(this)) "\n\n" + getString(R.string.restaurar_con_sync) else ""
        preguntar(getString(R.string.restaurar_copia), mensaje, R.string.reemplazar_todo, org.fossify.commons.R.string.cancel, { p.limpiar() }) {
            val dialogo = espera(getString(R.string.restaurando))
            ensureBackgroundThread {
                val error = try {
                    Copias.restaurar(this, p)
                    Repositorio.cargarSync(this)
                    // Con la sincronización activa, los demás móviles pasan a tener lo de la copia
                    Sincronizacion.trasRestaurar(this)
                    null
                } catch (e: CopiaException) {
                    e.mensaje
                } catch (e: Exception) {
                    R.string.error_restaurar
                } finally {
                    p.limpiar()
                }
                runOnUiThread {
                    dialogo?.dismiss()
                    if (error != null) {
                        avisar(getString(R.string.error_titulo_abrir), getString(error))
                    } else {
                        toast(R.string.copia_restaurada)
                        // Volver a empezar desde la pantalla principal con los datos nuevos
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                        finish()
                    }
                }
            }
        }
    }

    // ---------- Copia automática ----------

    private fun copiaAutomatica() {
        if (!CopiaAutomatica.activa(this)) {
            preguntar(getString(R.string.copia_automatica), getString(R.string.copia_auto_explicacion), R.string.elegir_carpeta, org.fossify.commons.R.string.cancel) {
                // El permiso de notificaciones solo sirve para avisar si una copia falla: se pide, pero no es obligatorio
                handleNotificationPermission { lanzar { elegirCarpeta.launch(null) } }
            }
            return
        }
        val opciones = arrayListOf(
            RadioItem(0, getString(R.string.hacer_ahora)),
            RadioItem(1, getString(R.string.cambiar_carpeta)),
            RadioItem(2, getString(R.string.desactivar))
        )
        RadioGroupDialog(this, opciones, -1, R.string.copia_automatica) {
            when (it as Int) {
                0 -> copiaAutomaticaAhora()
                1 -> lanzar { elegirCarpeta.launch(null) }
                else -> {
                    soltarCarpeta()
                    config.copiaAutoCarpeta = ""
                    config.copiaAutoError = false
                    CopiaAutomatica.programar(this)
                    toast(R.string.copia_auto_desactivada)
                    pintarCopias()
                }
            }
        }
    }

    private fun soltarCarpeta() {
        val anterior = config.copiaAutoCarpeta
        if (anterior.isEmpty()) return
        runCatching {
            contentResolver.releasePersistableUriPermission(
                Uri.parse(anterior), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    private fun activarAutomatica(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: Exception) {
            avisar(getString(R.string.copia_automatica), getString(R.string.error_carpeta_copia))
            return
        }
        if (config.copiaAutoCarpeta != uri.toString()) soltarCarpeta()
        config.copiaAutoCarpeta = uri.toString()
        CopiaAutomatica.programar(this)
        // La primera se hace ya, para comprobar que la carpeta sirve
        copiaAutomaticaAhora()
    }

    private fun copiaAutomaticaAhora() {
        val dialogo = espera(getString(R.string.guardando_copia))
        ensureBackgroundThread {
            val error = CopiaAutomatica.hacer(applicationContext)
            runOnUiThread {
                dialogo?.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error == null) toast(R.string.copia_guardada) else avisar(getString(R.string.copia_automatica), getString(error))
                pintarCopias()
            }
        }
    }

    // ---------- CSV ----------

    private fun exportarCsv() {
        if (datos.compras.isEmpty()) {
            toast(R.string.csv_sin_compras)
            return
        }
        lanzar { crearCsv.launch("GTickets-compras-" + LocalDate.now() + ".csv") }
    }

    private fun escribirCsv(uri: Uri) {
        val compras = datos.compras
        ensureBackgroundThread {
            val total = try {
                val salida = contentResolver.openOutputStream(uri, "w") ?: throw CopiaException(R.string.error_guardar_csv)
                Csv.exportar(compras, salida)
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }
                -1
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (total < 0) {
                    avisar(getString(R.string.exportar_csv), getString(R.string.error_guardar_csv))
                } else {
                    toast(resources.getQuantityString(R.plurals.csv_exportadas, total, total))
                }
            }
        }
    }
}
