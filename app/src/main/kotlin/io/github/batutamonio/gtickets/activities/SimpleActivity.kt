package io.github.batutamonio.gtickets.activities

import android.content.Intent
import com.google.android.material.datepicker.MaterialDatePicker
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databinding.DialogMensajeBinding
import io.github.batutamonio.gtickets.helpers.REPOSITORY_NAME
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.activities.CustomizationActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.setupDialogStuff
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
}
