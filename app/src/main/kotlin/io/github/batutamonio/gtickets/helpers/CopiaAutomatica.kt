package io.github.batutamonio.gtickets.helpers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.activities.AjustesActivity
import io.github.batutamonio.gtickets.databases.AppDatabase
import io.github.batutamonio.gtickets.extensions.config
import io.github.batutamonio.gtickets.models.ahora
import org.fossify.commons.helpers.ensureBackgroundThread

/**
 * Copia automática semanal, sin contraseña, en una carpeta elegida por el usuario. Se guarda
 * solo la última: la anterior se borra cuando la nueva está escrita y comprobada. Si falla, la
 * anterior se queda y se avisa con una notificación. Si la carpeta ya no existe o se ha quitado
 * el permiso, se desactiva.
 *
 * Un trabajo diario de JobScheduler (sobrevive a reinicios) mira si ya ha pasado una semana;
 * también se mira al abrir la app.
 */
object CopiaAutomatica {
    private const val TRABAJO = 7401
    private const val CANAL = "copias"
    private const val NOTIFICACION = 7402
    const val PREFIJO = "GTickets-copia-automatica-"
    private const val SEMANA = 7L * 24 * 60 * 60 * 1000
    /** Margen para que un trabajo diario que llega un poco antes de la semana no la salte. */
    private const val MARGEN = 3L * 60 * 60 * 1000

    @Volatile
    private var enMarcha = false

    fun activa(context: Context) = context.config.copiaAutoCarpeta.isNotEmpty()

    /** Programa (o quita, si está desactivada) la comprobación diaria. */
    fun programar(context: Context) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (!activa(context)) {
            js.cancel(TRABAJO)
            return
        }
        if (js.getPendingJob(TRABAJO) != null) return
        val info = JobInfo.Builder(TRABAJO, ComponentName(context, CopiaJob::class.java))
            .setPeriodic(24L * 60 * 60 * 1000)
            .setPersisted(true)
            .setRequiresStorageNotLow(true)
            .build()
        js.schedule(info)
    }

    fun toca(context: Context) = activa(context) && ahora() - context.config.ultimaCopiaAuto >= SEMANA - MARGEN

    /** Hace la copia si toca, en segundo plano. */
    fun siToca(context: Context) {
        if (!toca(context)) return
        val app = context.applicationContext
        ensureBackgroundThread { hacer(app) }
    }

    /** Si la app sigue teniendo permiso sobre la carpeta elegida. */
    private fun conPermiso(context: Context, arbol: Uri) = context.contentResolver.persistedUriPermissions.any {
        it.uri == arbol && it.isWritePermission
    }

    /**
     * Hace la copia ahora. Devuelve null si ha ido bien, o el texto del error. No lanza
     * excepciones. Llamar fuera del hilo principal.
     */
    fun hacer(context: Context): Int? {
        if (enMarcha) return null
        enMarcha = true
        try {
            val config = context.config
            if (config.copiaAutoCarpeta.isEmpty()) return R.string.error_carpeta_copia
            val arbol = Uri.parse(config.copiaAutoCarpeta)
            val error = if (!conPermiso(context, arbol) || !carpetaExiste(context, arbol)) {
                // Carpeta borrada o permiso quitado: se desactiva y se avisa
                config.copiaAutoCarpeta = ""
                programar(context)
                R.string.copia_auto_carpeta_perdida
            } else {
                escribir(context, arbol)
            }
            if (error == null) {
                config.ultimaCopiaAuto = ahora()
                config.copiaAutoError = false
                quitarNotificacion(context)
            } else {
                config.copiaAutoError = true
                notificarError(context, error)
            }
            return error
        } catch (e: Exception) {
            return R.string.error_copia_automatica
        } finally {
            enMarcha = false
        }
    }

    private fun carpetaExiste(context: Context, arbol: Uri): Boolean = try {
        val carpeta = DocumentsContract.buildDocumentUriUsingTree(arbol, DocumentsContract.getTreeDocumentId(arbol))
        context.contentResolver.query(carpeta, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } ?: false
    } catch (e: Exception) {
        false
    }

    private fun escribir(context: Context, arbol: Uri): Int? {
        val resolver = context.contentResolver
        val carpeta = try {
            DocumentsContract.buildDocumentUriUsingTree(arbol, DocumentsContract.getTreeDocumentId(arbol))
        } catch (e: Exception) {
            return R.string.error_carpeta_copia
        }
        val nuevo = try {
            DocumentsContract.createDocument(resolver, carpeta, Copias.MIME, Copias.nombreArchivo(PREFIJO))
        } catch (e: Exception) {
            null
        } ?: return R.string.error_carpeta_copia

        val bien = try {
            val datos = Copias.leer(AppDatabase.get(context).dao())
            val salida = resolver.openOutputStream(nuevo, "w") ?: throw CopiaException(R.string.error_carpeta_copia)
            Copias.escribir(context, salida, datos, null)
            Copias.verificar(context, nuevo, null)
        } catch (e: Exception) {
            false
        }
        if (!bien) {
            runCatching { DocumentsContract.deleteDocument(resolver, nuevo) }
            return R.string.error_copia_automatica
        }

        // La nueva está bien: se borran las automáticas anteriores
        val idNuevo = runCatching { DocumentsContract.getDocumentId(nuevo) }.getOrNull()
        try {
            val hijos = DocumentsContract.buildChildDocumentsUriUsingTree(arbol, DocumentsContract.getTreeDocumentId(arbol))
            resolver.query(
                hijos, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val n = c.getString(1) ?: continue
                    if (id != idNuevo && n.startsWith(PREFIJO)) {
                        runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(arbol, id)) }
                    }
                }
            }
        } catch (e: Exception) {
            // Si no se pueden borrar las viejas, la copia nueva sigue valiendo
        }
        return null
    }

    /** Nombre legible de la carpeta elegida: «primary:Documents/GTickets» → «Documents/GTickets». */
    fun nombreCarpeta(context: Context): String {
        val texto = context.config.copiaAutoCarpeta
        if (texto.isEmpty()) return ""
        return try {
            val id = DocumentsContract.getTreeDocumentId(Uri.parse(texto))
            id.substringAfter(':', id).ifEmpty { id }
        } catch (e: Exception) {
            texto
        }
    }

    private fun notificarError(context: Context, error: Int) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val gestor = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            gestor.createNotificationChannel(NotificationChannel(CANAL, context.getString(R.string.canal_copias), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val abrir = Intent(context, AjustesActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        val pendiente = PendingIntent.getActivity(context, NOTIFICACION, abrir, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val texto = context.getString(error)
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_ticket_vector)
            .setContentTitle(context.getString(R.string.copia_automatica_fallo))
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setContentIntent(pendiente)
            .setAutoCancel(true)
            .build()
        try {
            gestor.notify(NOTIFICACION, n)
        } catch (e: SecurityException) {
            // Sin permiso de notificaciones: el fallo se ve en Ajustes
        }
    }

    private fun quitarNotificacion(context: Context) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICACION)
    }
}

/** Trabajo diario: hace la copia automática si ya ha pasado una semana. */
class CopiaJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!CopiaAutomatica.toca(this)) return false
        ensureBackgroundThread {
            CopiaAutomatica.hacer(applicationContext)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
