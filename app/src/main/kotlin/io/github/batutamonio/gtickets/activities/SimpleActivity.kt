package io.github.batutamonio.gtickets.activities

import android.content.Intent
import androidx.appcompat.app.AlertDialog
import com.google.android.material.datepicker.MaterialDatePicker
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databinding.DialogContrasenaBinding
import io.github.batutamonio.gtickets.databinding.DialogMensajeBinding
import io.github.batutamonio.gtickets.helpers.REPOSITORY_NAME
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.activities.CustomizationActivity
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.value
import org.fossify.commons.helpers.APP_ICON_IDS
import org.fossify.commons.helpers.APP_LAUNCHER_NAME
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

open class SimpleActivity : BaseSimpleActivity() {
    // Un solo icono: no usar el cambio de color del icono en Personalizar colores
    override fun getAppIconIDs() = arrayListOf(R.mipmap.ic_launcher)

    override fun getAppLauncherName() = getString(R.string.app_launcher_name)

    override fun getRepositoryName() = REPOSITORY_NAME

    /**
     * Abre Personalizar colores directamente, igual que startCustomizationActivity()
     * pero sin el aviso de «versión falsa», que no aplica a esta app.
     */
    fun abrirPersonalizarColores() {
        Intent(applicationContext, CustomizationActivity::class.java).apply {
            putExtra(APP_ICON_IDS, getAppIconIDs())
            putExtra(APP_LAUNCHER_NAME, getAppLauncherName())
            startActivity(this)
        }
    }

    /** Calendario de Android (Material) para elegir un día. */
    fun elegirFecha(inicial: LocalDate, titulo: Int, callback: (LocalDate) -> Unit) {
        val milis = inicial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(titulo)
            .setSelection(milis)
            .build()
        picker.addOnPositiveButtonClickListener { seleccion ->
            callback(Instant.ofEpochMilli(seleccion).atZone(ZoneOffset.UTC).toLocalDate())
        }
        picker.show(supportFragmentManager, "fecha")
    }

    /** Pregunta con dos respuestas. [alNo] se llama también si se cierra el diálogo sin responder. */
    fun preguntar(titulo: String, mensaje: String, si: Int, no: Int, alNo: () -> Unit = {}, alSi: () -> Unit) {
        val vista = DialogMensajeBinding.inflate(layoutInflater)
        vista.mensajeTexto.text = mensaje
        var respondido = false
        getAlertDialogBuilder()
            .setPositiveButton(si) { _, _ ->
                respondido = true
                alSi()
            }
            .setNegativeButton(no, null)
            .setOnDismissListener { if (!respondido) alNo() }
            .apply { setupDialogStuff(vista.root, this, titleText = titulo) }
    }

    /** Mensaje con un solo botón. [despues] se llama al cerrarlo. */
    fun avisar(titulo: String, mensaje: String, despues: () -> Unit = {}) {
        val vista = DialogMensajeBinding.inflate(layoutInflater)
        vista.mensajeTexto.text = mensaje
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setOnDismissListener { despues() }
            .apply { setupDialogStuff(vista.root, this, titleText = titulo) }
    }

    /** Pregunta con dos opciones y Cancelar. */
    fun dosOpciones(titulo: String, mensaje: String, primera: Int, segunda: Int, alPrimera: () -> Unit, alSegunda: () -> Unit) {
        val vista = DialogMensajeBinding.inflate(layoutInflater)
        vista.mensajeTexto.text = mensaje
        getAlertDialogBuilder()
            .setPositiveButton(primera) { _, _ -> alPrimera() }
            .setNeutralButton(segunda) { _, _ -> alSegunda() }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply { setupDialogStuff(vista.root, this, titleText = titulo) }
    }

    /** Diálogo de espera sin botones (o con Cancelar si se da [alCancelar]). Cerrarlo al terminar. */
    fun espera(texto: String, alCancelar: (() -> Unit)? = null): AlertDialog? {
        val vista = DialogMensajeBinding.inflate(layoutInflater)
        vista.mensajeTexto.text = texto
        var dialogo: AlertDialog? = null
        val builder = getAlertDialogBuilder().setCancelable(false)
        if (alCancelar != null) builder.setNegativeButton(org.fossify.commons.R.string.cancel) { _, _ -> alCancelar() }
        builder.apply {
            setupDialogStuff(vista.root, this, titleText = "", cancelOnTouchOutside = false) { dialogo = it }
        }
        return dialogo
    }

    /**
     * Pide una contraseña. [nueva]: para cifrar (opcional, se escribe dos veces; vacía = sin
     * cifrar, al menos [minimo] letras); si no, para abrir un archivo cifrado.
     * [callback] recibe la contraseña (null = sin contraseña).
     */
    fun pedirContrasena(
        titulo: Int, explicacion: String, nueva: Boolean, minimo: Int = 6, obligatoria: Boolean = false, callback: (String?) -> Unit
    ) {
        val vista = DialogContrasenaBinding.inflate(layoutInflater)
        vista.contrasenaExplicacion.text = explicacion
        if (!nueva) vista.contrasenaRepetirCampo.beGone()
        getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                setupDialogStuff(vista.root, this, titulo) { d ->
                    d.showKeyboard(vista.contrasena)
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val c = vista.contrasena.value
                        when {
                            (!nueva || obligatoria) && c.isEmpty() -> toast(R.string.error_falta_contrasena)
                            nueva && c != vista.contrasenaRepetir.value -> toast(R.string.error_contrasenas_distintas)
                            nueva && c.isNotEmpty() && c.length < minimo -> toast(getString(R.string.error_contrasena_minimo, minimo))
                            else -> {
                                d.dismiss()
                                callback(c.ifEmpty { null })
                            }
                        }
                    }
                }
            }
    }
}
