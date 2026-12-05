package io.github.batutamonio.gtickets.helpers

import android.content.Context
import io.github.batutamonio.gtickets.databases.AppDatabase
import org.fossify.commons.helpers.ensureBackgroundThread
import java.io.File

/**
 * Limpieza de archivos. Lo borrado se marca en la base de datos (borrado lógico) y sus archivos
 * se conservan [DIAS_PAPELERA] días; después se eliminan del disco. También se eliminan los
 * archivos que no son de ningún adjunto (de una compra que no se llegó a guardar) con más de un día.
 */
object Papelera {
    private const val DIA = 24L * 60 * 60 * 1000

    fun limpiar(context: Context) {
        val app = context.applicationContext
        ensureBackgroundThread {
            runCatching {
                val dao = AppDatabase.get(app).dao()
                val ahora = System.currentTimeMillis()
                dao.archivosCaducados(ahora - DIAS_PAPELERA * DIA).forEach { Archivos.borrarArchivo(app, it) }
                val conocidos = dao.todosLosArchivos().toHashSet()
                Archivos.carpeta(app).listFiles()?.forEach { f: File ->
                    if (f.name !in conocidos && ahora - f.lastModified() > DIA) f.delete()
                }
            }
        }
    }
}
