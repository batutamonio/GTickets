package io.github.batutamonio.gtickets.activities

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.adapters.Fila
import io.github.batutamonio.gtickets.databinding.ActivitySincronizacionBinding
import io.github.batutamonio.gtickets.extensions.anadirBoton
import io.github.batutamonio.gtickets.extensions.anadirDato
import io.github.batutamonio.gtickets.extensions.anadirFila
import io.github.batutamonio.gtickets.extensions.anadirSeccion
import io.github.batutamonio.gtickets.extensions.anadirTexto
import io.github.batutamonio.gtickets.extensions.config
import io.github.batutamonio.gtickets.extensions.rojoError
import io.github.batutamonio.gtickets.helpers.EstadoSync
import io.github.batutamonio.gtickets.helpers.Formato
import io.github.batutamonio.gtickets.helpers.Llavero
import io.github.batutamonio.gtickets.helpers.Sincronizacion
import io.github.batutamonio.gtickets.helpers.SyncException
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Ajustes → Sincronización, como en GSalud. Desactivada: formulario para configurarla
 * (servidor, usuario, contraseña de aplicación y nombre del móvil) con las instrucciones para
 * sacar la contraseña de aplicación de Koofr, y después la contraseña común. Activa: estado,
 * sincronizar ahora, ver la contraseña común, cambiar la contraseña de aplicación y desactivar.
 */
class SincronizacionActivity : SimpleActivity() {
    private val binding by viewBinding(ActivitySincronizacionBinding::inflate)
    private var trabajando = false

    private val alSincronizar: () -> Unit = {
        runOnUiThread { if (!isFinishing && !isDestroyed) pintar() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.syncScroll))
        setupMaterialScrollListener(binding.syncScroll, binding.syncAppbar)
        binding.syncServidor.setText(config.syncServidor.ifEmpty { Sincronizacion.SERVIDOR_KOOFR })
        binding.syncUsuario.setText(config.syncUsuario)
        binding.syncNombre.setText(config.syncMovilNombre.ifEmpty { nombreDelMovil() })
        binding.syncComo.setOnClickListener { comoConseguirla() }
        anadirBoton(binding.syncBotones, getString(R.string.sync_probar)) { probar() }
        anadirBoton(binding.syncBotones, getString(R.string.sync_activar)) { activar() }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.syncAppbar, NavigationIcon.Arrow)
        updateTextColors(binding.syncScroll)
        arrayOf(binding.syncServidorHint, binding.syncUsuarioHint, binding.syncClaveHint, binding.syncNombreHint).forEach { it.pintarColores() }
        binding.syncComo.setTextColor(getProperPrimaryColor())
        Sincronizacion.oyentes.add(alSincronizar)
        pintar()
    }

    override fun onPause() {
        super.onPause()
        Sincronizacion.oyentes.remove(alSincronizar)
    }

    private fun nombreDelMovil(): String {
        val modelo = Build.MODEL ?: ""
        val marca = (Build.MANUFACTURER ?: "").replaceFirstChar { it.uppercase() }
        return if (modelo.startsWith(marca, ignoreCase = true)) modelo else "$marca $modelo".trim()
    }

    private fun pintar() {
        if (!Sincronizacion.activa(this)) {
            binding.syncForm.beVisible()
            binding.syncEstado.beGone()
            return
        }
        binding.syncForm.beGone()
        val h = binding.syncEstado
        h.beVisible()
        h.removeAllViews()
        val c = config

        anadirSeccion(h, getString(R.string.estado))
        val ultima = when {
            trabajando || Sincronizacion.enMarcha -> getString(R.string.sync_en_marcha)
            c.syncUltimaBien > 0 -> getString(R.string.sync_ultima, Formato.momento(c.syncUltimaBien))
            else -> getString(R.string.sync_aun_no)
        }
        anadirTexto(h, ultima)
        if (c.syncError.isNotEmpty() && !trabajando) {
            val desde = if (c.syncErrorDesde > 0) getString(R.string.sync_falla_desde, Formato.momento(c.syncErrorDesde)) else ""
            anadirTexto(h, getString(R.string.sync_error_estado_texto, c.syncError) + desde, rojoError)
        }
        if (Sincronizacion.relojMal(this)) {
            anadirTexto(h, getString(R.string.sync_notif_reloj_texto, kotlin.math.abs(c.syncDesfase) / 60_000L), rojoError)
        }
        anadirBoton(h, getString(R.string.sync_ahora)) { sincronizarAhora() }

        anadirSeccion(h, getString(R.string.sync_este_movil))
        anadirDato(h, getString(R.string.sync_nombre_movil), c.syncMovilNombre)
        anadirFila(h, Fila("contrasena", getString(R.string.sync_ver_contrasena), getString(R.string.sync_ver_contrasena_sub))) { verContrasena() }

        anadirSeccion(h, getString(R.string.sync_servidor_seccion))
        anadirDato(h, getString(R.string.sync_servidor), c.syncServidor)
        anadirDato(h, getString(R.string.sync_usuario), c.syncUsuario)
        anadirFila(h, Fila("clave", getString(R.string.sync_cambiar_clave), getString(R.string.sync_cambiar_clave_sub))) { cambiarClave() }
        anadirFila(h, Fila("desactivar", getString(R.string.sync_desactivar), getString(R.string.sync_desactivar_sub))) { desactivar() }
    }

    // ---------- Configurar ----------

    private fun comoConseguirla() {
        dosOpciones(
            getString(R.string.sync_como_conseguirla), getString(R.string.sync_como_texto),
            R.string.sync_abrir_koofr, R.string.cerrar,
            {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Sincronizacion.WEB_KOOFR)))
                } catch (e: ActivityNotFoundException) {
                    toast(R.string.sin_app_para_abrir)
                }
            },
            {}
        )
    }

    /** Lo escrito en el formulario, o null (con el error ya mostrado) si falta algo. */
    private fun formulario(): Triple<String, String, String>? {
        val servidor = binding.syncServidor.value.trim()
        val usuario = binding.syncUsuario.value.trim()
        val clave = binding.syncClave.value.trim()
        when {
            !servidor.startsWith("https://") -> toast(R.string.sync_error_https)
            usuario.isEmpty() -> toast(R.string.sync_error_falta_usuario)
            clave.isEmpty() -> toast(R.string.sync_error_falta_clave)
            else -> return Triple(servidor, usuario, clave)
        }
        return null
    }

    /** Comprueba la conexión en segundo plano; [despues] recibe el estado del servidor (null si aún no hay datos). */
    private fun conectar(servidor: String, usuario: String, clave: String, despues: (EstadoSync?) -> Unit) {
        val dialogo = espera(getString(R.string.sync_probando))
        ensureBackgroundThread {
            var estado: EstadoSync? = null
            val error = try {
                estado = Sincronizacion.probar(servidor, usuario, clave)
                null
            } catch (e: SyncException) {
                e.mensaje
            } catch (e: Exception) {
                R.string.sync_error_desconocido
            }
            runOnUiThread {
                dialogo?.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) avisar(getString(R.string.sync_titulo_error), getString(error)) else despues(estado)
            }
        }
    }

    private fun probar() {
        val (servidor, usuario, clave) = formulario() ?: return
        conectar(servidor, usuario, clave) { estado ->
            avisar(
                getString(R.string.sync_conexion_correcta),
                if (estado == null) getString(R.string.sync_conexion_vacia) else getString(R.string.sync_conexion_con_datos, estado.movil.ifEmpty { "?" })
            )
        }
    }

    private fun activar() {
        val (servidor, usuario, clave) = formulario() ?: return
        val nombre = binding.syncNombre.value.trim()
        if (nombre.isEmpty()) {
            toast(R.string.sync_error_falta_nombre)
            return
        }
        conectar(servidor, usuario, clave) { estado ->
            if (estado == null) primerMovil(servidor, usuario, clave, nombre) else otroMovil(servidor, usuario, clave, nombre, estado)
        }
    }

    private fun primerMovil(servidor: String, usuario: String, clave: String, nombre: String) {
        pedirContrasena(R.string.sync_contrasena, getString(R.string.sync_contrasena_nueva), true, minimo = 8, obligatoria = true) { c ->
            val contrasena = c ?: return@pedirContrasena
            enSegundoPlano(R.string.sync_activando, { Sincronizacion.crear(this, servidor, usuario, clave, contrasena, nombre) }) { activada() }
        }
    }

    private fun otroMovil(servidor: String, usuario: String, clave: String, nombre: String, estado: EstadoSync) {
        pedirContrasena(R.string.sync_contrasena, getString(R.string.sync_contrasena_existente, estado.movil.ifEmpty { "?" }), false) { c ->
            val contrasena = c ?: return@pedirContrasena
            var bien = false
            enSegundoPlano(R.string.sync_activando, { bien = Sincronizacion.unirse(this, servidor, usuario, clave, contrasena, nombre, estado) }) {
                if (bien) {
                    activada()
                } else {
                    dosOpciones(
                        getString(R.string.sync_contrasena_incorrecta), getString(R.string.sync_contrasena_incorrecta_texto),
                        R.string.sync_volver_a_probar, R.string.sync_empezar_de_cero,
                        { otroMovil(servidor, usuario, clave, nombre, estado) },
                        { empezarDeCero(servidor, usuario, clave, nombre) }
                    )
                }
            }
        }
    }

    private fun empezarDeCero(servidor: String, usuario: String, clave: String, nombre: String) {
        preguntar(getString(R.string.sync_empezar_de_cero), getString(R.string.sync_empezar_de_cero_texto), R.string.sync_borrar_servidor, org.fossify.commons.R.string.cancel) {
            enSegundoPlano(R.string.borrando, { Sincronizacion.borrarServidor(servidor, usuario, clave) }) {
                primerMovil(servidor, usuario, clave, nombre)
            }
        }
    }

    /** Hace [trabajo] fuera del hilo principal con un mensaje de espera; si lanza [SyncException], se muestra el error. */
    private fun enSegundoPlano(texto: Int, trabajo: () -> Unit, despues: () -> Unit) {
        val dialogo = espera(getString(texto))
        ensureBackgroundThread {
            val error = try {
                trabajo()
                null
            } catch (e: SyncException) {
                e.mensaje
            } catch (e: Exception) {
                R.string.sync_error_desconocido
            }
            runOnUiThread {
                dialogo?.dismiss()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error != null) avisar(getString(R.string.sync_titulo_error), getString(error)) else despues()
            }
        }
    }

    private fun activada() {
        binding.syncClave.setText("")
        toast(R.string.sync_activada)
        // Para avisar si la sincronización falla un día entero, la hora está mal o hace falta la contraseña
        handleNotificationPermission { sincronizarAhora() }
    }

    // ---------- Activa ----------

    private fun sincronizarAhora() {
        if (trabajando) return
        trabajando = true
        pintar()
        ensureBackgroundThread {
            val error = Sincronizacion.sincronizar(applicationContext, esperar = true)
            runOnUiThread {
                trabajando = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (error == null) toast(R.string.sync_hecha)
                pintar()
            }
        }
    }

    /** Muestra la contraseña común de sincronización, para escribirla en otro móvil. */
    private fun verContrasena() {
        val contrasena = Llavero.descifrar(config.syncContrasena)
        if (contrasena == null) {
            avisar(getString(R.string.sync_ver_contrasena), getString(R.string.sync_error_claves_perdidas))
            return
        }
        dosOpciones(
            getString(R.string.sync_ver_contrasena), getString(R.string.sync_ver_contrasena_texto, contrasena),
            R.string.copiar, R.string.cerrar,
            {
                val portapapeles = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText(getString(R.string.sync_contrasena), contrasena)
                // Android 13+: que no se vea en la vista previa del portapapeles
                clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                portapapeles.setPrimaryClip(clip)
                toast(R.string.sync_contrasena_copiada)
            },
            {}
        )
    }

    private fun cambiarClave() {
        pedirContrasena(R.string.sync_cambiar_clave, getString(R.string.sync_cambiar_clave_texto), false) { c ->
            val clave = c?.trim() ?: return@pedirContrasena
            enSegundoPlano(R.string.sync_probando, { Sincronizacion.cambiarClave(this, clave) }) {
                toast(R.string.sync_clave_cambiada)
                sincronizarAhora()
            }
        }
    }

    private fun desactivar() {
        preguntar(getString(R.string.sync_desactivar), getString(R.string.sync_desactivar_texto), R.string.sync_desactivar, org.fossify.commons.R.string.cancel) {
            Sincronizacion.desactivar(this)
            toast(R.string.sync_desactivada)
            pintar()
        }
    }
}
