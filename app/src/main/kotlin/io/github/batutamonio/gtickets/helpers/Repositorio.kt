package io.github.batutamonio.gtickets.helpers

import android.app.Activity
import android.content.Context
import io.github.batutamonio.gtickets.databases.AppDatabase
import io.github.batutamonio.gtickets.databases.DatosDao
import io.github.batutamonio.gtickets.models.Datos
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Acceso a los datos. Room no permite consultas en el hilo principal, así que todo se lee
 * y escribe en un hilo aparte y las pantallas pintan la copia en memoria.
 */
object Repositorio {
    @Volatile
    var datos = Datos()
        private set

    /** Lee todo de la base de datos. Llamar solo fuera del hilo principal. */
    fun cargarSync(context: Context): Datos {
        val dao = AppDatabase.get(context).dao()
        datos = Datos(dao.compras(), dao.adjuntos())
        return datos
    }

    fun cargar(activity: Activity, callback: (Datos) -> Unit) = ejecutar(activity, null, callback)

    /**
     * Ejecuta un cambio en una transacción, recarga los datos y avisa en el hilo principal.
     * Si el cambio falla no se guarda nada, se muestra el error y no se llama a [callback].
     */
    fun cambiar(activity: Activity, operacion: (DatosDao) -> Unit, callback: (Datos) -> Unit = {}) = ejecutar(activity, operacion, callback)

    private fun ejecutar(activity: Activity, operacion: ((DatosDao) -> Unit)?, callback: (Datos) -> Unit) {
        val context = activity.applicationContext
        ensureBackgroundThread {
            var bien = true
            try {
                if (operacion != null) {
                    val db = AppDatabase.get(context)
                    db.runInTransaction { operacion(db.dao()) }
                    // Con la sincronización activa, el cambio se sube un minuto después
                    Sincronizacion.trasCambio(context)
                }
            } catch (e: Exception) {
                bien = false
                activity.runOnUiThread { activity.showErrorToast(e) }
            }
            val d = try {
                cargarSync(context)
            } catch (e: Exception) {
                bien = false
                activity.runOnUiThread { activity.showErrorToast(e) }
                datos
            }
            activity.runOnUiThread {
                if (bien && !activity.isFinishing && !activity.isDestroyed) callback(d)
            }
        }
    }
}
