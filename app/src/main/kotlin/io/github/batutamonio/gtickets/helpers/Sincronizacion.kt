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
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.activities.SincronizacionActivity
import io.github.batutamonio.gtickets.databases.AppDatabase
import io.github.batutamonio.gtickets.extensions.config
import io.github.batutamonio.gtickets.models.Adjunto
import io.github.batutamonio.gtickets.models.Datos
import io.github.batutamonio.gtickets.models.ahora
import io.github.batutamonio.gtickets.models.nuevoUuid
import org.fossify.commons.helpers.ensureBackgroundThread
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.locks.ReentrantLock
import kotlin.math.abs

/** Error de la sincronización, con el texto para el usuario. */
class SyncException(val mensaje: Int) : Exception()

/** estado.json del servidor: lo común a todos los móviles (sin datos de las compras). */
data class EstadoSync(
    val generacion: String,
    val sal: String,
    /** Texto conocido cifrado con la contraseña de sincronización, para comprobarla. */
    val comprobacion: String,
    /** Archivo del móvil que restauró la copia de esta generación (lo adoptan los demás). */
    val origen: String,
    val movil: String
) {
    fun json(): String = JSONObject()
        .put("version", 1)
        .put("generacion", generacion)
        .put("sal", sal)
        .put("comprobacion", comprobacion)
        .put("origen", origen)
        .put("movil", movil)
        .put("creado", ahora())
        .toString(2)

    companion object {
        fun de(texto: String): EstadoSync? = try {
            val j = JSONObject(texto)
            EstadoSync(j.getString("generacion"), j.getString("sal"), j.getString("comprobacion"), j.optString("origen"), j.optString("movil"))
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Sincronización entre móviles por WebDAV (Koofr), como en GSalud. Se sincronizan todas las
 * compras con sus adjuntos. En la carpeta GTickets/ del servidor:
 * - estado.json: generación, sal y comprobación de la contraseña.
 * - datos-<móvil>.gtickets: todas las compras y adjuntos de cada móvil (incluido lo borrado), cifrados, sin archivos.
 * - adjuntos/<archivo>.gtickets: cada archivo adjunto cifrado, subido una sola vez.
 *
 * Cada móvil baja los archivos de los demás que hayan cambiado, los fusiona registro a registro
 * (gana el modificado más tarde, también los borrados) y sube el suyo si sus datos han cambiado.
 * Todo se cifra en el móvil: el servidor no puede leer nada. Si el reloj del móvil va más de
 * 5 minutos desfasado respecto al servidor, no se sincroniza, para no pisar cambios más nuevos.
 */
object Sincronizacion {
    const val SERVIDOR_KOOFR = "https://app.koofr.net/dav/Koofr"
    const val WEB_KOOFR = "https://app.koofr.net"

    private const val CARPETA = "GTickets"
    private const val CARPETA_ADJUNTOS = "$CARPETA/adjuntos"
    private const val ESTADO = "$CARPETA/estado.json"
    private const val PREFIJO_DATOS = "datos-"
    private const val TEMPORAL = ".subiendo-"
    private const val COMPROBACION = "GTickets-sincronizacion"

    private const val TRABAJO_PRONTO = 7411
    private const val TRABAJO_HORA = 7412
    private const val CANAL = "sincronizacion"
    private const val NOTIF_ERROR = 7413
    private const val NOTIF_CLAVE = 7414
    private const val NOTIF_RELOJ = 7415
    private const val NOTIF_REEMPLAZO = 7416

    private const val MINUTO = 60_000L
    private const val HORA = 60 * MINUTO
    private const val DIA = 24 * HORA
    const val MAX_DESFASE = 5 * MINUTO
    private const val DIAS_BORRAR_ADJUNTOS = 30L

    private val cerrojo = ReentrantLock()

    @Volatile
    private var otraVez = false

    @Volatile
    var enMarcha = false
        private set

    /** Pantallas abiertas que quieren repintar cuando llegan datos de otro móvil. Se llaman fuera del hilo principal. */
    val oyentes = CopyOnWriteArraySet<() -> Unit>()

    fun activa(context: Context) = context.config.syncActiva

    // ---------- Cuándo ----------

    /** Programa (o quita) la sincronización de cada hora. */
    fun programar(context: Context) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        if (!activa(context)) {
            js.cancel(TRABAJO_HORA)
            js.cancel(TRABAJO_PRONTO)
            return
        }
        if (js.getPendingJob(TRABAJO_HORA) != null) return
        js.schedule(
            JobInfo.Builder(TRABAJO_HORA, ComponentName(context, SincronizacionJob::class.java))
                .setPeriodic(HORA)
                .setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build()
        )
    }

    @Volatile
    private var ultimaAlAbrir = 0L

    /** Al abrir la app: en cuanto haya red (no más de una vez cada 2 minutos al ir y volver entre pantallas). */
    fun alAbrir(context: Context) {
        programar(context)
        val momento = ahora()
        if (momento - ultimaAlAbrir < 2 * MINUTO) return
        ultimaAlAbrir = momento
        pedir(context, 0L)
    }

    /** Tras un cambio: un minuto después del último (varios cambios seguidos van juntos). */
    fun trasCambio(context: Context) = pedir(context, MINUTO)

    private fun pedir(context: Context, retraso: Long) {
        if (!activa(context)) return
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val b = JobInfo.Builder(TRABAJO_PRONTO, ComponentName(context, SincronizacionJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        if (retraso > 0) b.setMinimumLatency(retraso)
        try {
            js.schedule(b.build())
        } catch (e: Exception) {
            // Demasiados trabajos pendientes: ya se hará en la de cada hora
        }
    }

    /** Tras restaurar una copia: el servidor pasa a tener solo los datos de la copia. */
    fun trasRestaurar(context: Context) {
        if (!activa(context)) return
        context.config.syncReemplazoPendiente = true
        pedir(context, 0L)
    }

    // ---------- Sincronizar ----------

    /**
     * Sincroniza ahora. Devuelve null si ha ido bien o el texto del error. Si ya hay una en
     * marcha: con [esperar] espera a que termine y hace otra; sin él, deja pedida otra al terminar.
     * Llamar fuera del hilo principal.
     */
    fun sincronizar(context: Context, esperar: Boolean = false): Int? {
        val app = context.applicationContext
        if (!activa(app)) return null
        if (esperar) cerrojo.lock() else if (!cerrojo.tryLock()) {
            otraVez = true
            return null
        }
        enMarcha = true
        var error: Int? = null
        try {
            do {
                otraVez = false
                error = try {
                    ejecutar(app)
                    null
                } catch (e: Exception) {
                    traducir(app, e)
                }
            } while (otraVez && error == null && activa(app))
            anotar(app, error)
        } finally {
            enMarcha = false
            cerrojo.unlock()
        }
        // Repintar el estado (y los datos) de lo que esté abierto
        oyentes.forEach { runCatching { it() } }
        return error
    }

    private fun traducir(context: Context, e: Exception): Int = when (e) {
        is SyncException -> e.mensaje
        is WebDavException -> when {
            e.credenciales -> {
                notificar(context, NOTIF_CLAVE, R.string.sync_notif_clave_titulo, context.getString(R.string.sync_notif_clave_texto))
                R.string.sync_error_credenciales
            }
            e.sinEspacio -> R.string.sync_error_sin_espacio_servidor
            e.codigo == 404 -> R.string.sync_error_no_encontrado
            else -> R.string.sync_error_servidor
        }
        is CopiaException -> if (e.mensaje == R.string.error_copia_mas_nueva) R.string.sync_error_version else e.mensaje
        is ContrasenaIncorrectaException -> R.string.sync_error_contrasena
        is IOException -> R.string.sync_error_conexion
        else -> R.string.sync_error_desconocido
    }

    /** Guarda el resultado y avisa si lleva un día entero fallando. */
    private fun anotar(context: Context, error: Int?) {
        val config = context.config
        if (error == null) {
            config.syncUltimaBien = ahora()
            config.syncError = ""
            config.syncErrorDesde = 0L
            config.syncErrorNotificado = false
            quitarNotificacion(context, NOTIF_ERROR)
            quitarNotificacion(context, NOTIF_CLAVE)
            return
        }
        config.syncError = context.getString(error)
        if (config.syncErrorDesde == 0L) config.syncErrorDesde = ahora()
        if (!config.syncErrorNotificado && ahora() - config.syncErrorDesde >= DIA) {
            notificar(context, NOTIF_ERROR, R.string.sync_notif_error_titulo, context.getString(error))
            config.syncErrorNotificado = true
        }
    }

    private class Conexion(val dav: WebDav, val contrasena: String, val sal: ByteArray, val prefijo: String)

    private fun conectar(context: Context): Conexion {
        val config = context.config
        val clave = Llavero.descifrar(config.syncClaveApp)
        val contrasena = Llavero.descifrar(config.syncContrasena)
        if (clave == null || contrasena == null) throw SyncException(R.string.sync_error_claves_perdidas)
        val sal = try {
            Base64.decode(config.syncSal, Base64.NO_WRAP)
        } catch (e: Exception) {
            throw SyncException(R.string.sync_error_claves_perdidas)
        }
        if (sal.size != 16) throw SyncException(R.string.sync_error_claves_perdidas)
        val dav = try {
            WebDav(config.syncServidor, config.syncUsuario, clave)
        } catch (e: IllegalArgumentException) {
            throw SyncException(R.string.sync_error_direccion)
        }
        return Conexion(dav, contrasena, sal, TEMPORAL + config.syncMovilId + "-")
    }

    private fun archivoPropio(context: Context) = PREFIJO_DATOS + context.config.syncMovilId + Copias.EXTENSION

    private fun ejecutar(context: Context) {
        val config = context.config
        val c = conectar(context)
        val dav = c.dav
        val lista = dav.listar(CARPETA) ?: run {
            dav.crearCarpeta(CARPETA)
            emptyList()
        }
        // Con la hora mal no se toca nada: podría ganar un cambio antiguo
        revisarReloj(context, dav)
        val propio = archivoPropio(context)

        // Estado común: si falta (se borró la carpeta), lo rehace este móvil con lo suyo
        val estado = dav.leerTexto(ESTADO)?.let { EstadoSync.de(it) }
        if (estado == null) {
            if (config.syncGeneracion.isEmpty()) config.syncGeneracion = nuevoUuid()
            dav.subirTextoSeguro(ESTADO, nuevoEstado(context, c, config.syncGeneracion).json(), c.prefijo)
            config.syncFirmaSubida = ""
        } else if (estado.sal != config.syncSal) {
            // Alguien empezó de cero con otra contraseña
            throw SyncException(R.string.sync_error_contrasena_cambiada)
        }

        if (config.syncReemplazoPendiente) {
            reemplazarServidor(context, c, lista)
        } else if (estado != null && estado.generacion != config.syncGeneracion) {
            adoptar(context, c, estado)
        }

        // Datos de los demás móviles que hayan cambiado
        val vistos = leerVistos(config.syncVistos)
        val nuevosVistos = HashMap<String, String>()
        var cambiado = false
        var errorOtro: Int? = null
        for (e in lista) {
            if (e.carpeta || !e.nombre.startsWith(PREFIJO_DATOS) || !e.nombre.endsWith(Copias.EXTENSION) || e.nombre == propio) continue
            if (vistos[e.nombre] == e.firma) {
                nuevosVistos[e.nombre] = e.firma
                continue
            }
            try {
                val p = bajarDatos(context, c, "$CARPETA/${e.nombre}")
                try {
                    // Los de otra generación (anteriores a restaurar una copia) no se mezclan
                    if (p.manifiesto.extra.optString("generacion") == config.syncGeneracion) {
                        if (fusionar(context, p.datos)) cambiado = true
                    }
                } finally {
                    p.limpiar()
                }
                nuevosVistos[e.nombre] = e.firma
            } catch (ex: WebDavException) {
                // Se borró mientras tanto: se mirará en la próxima
                if (ex.codigo != 404) throw ex
            } catch (ex: CopiaException) {
                // Uno que no se puede leer (versión más nueva, dañado) no para a los demás
                errorOtro = if (ex.mensaje == R.string.error_copia_mas_nueva) R.string.sync_error_version else ex.mensaje
            }
        }
        config.syncVistos = JSONObject(nuevosVistos.toMap()).toString()
        if (cambiado) trasTraer(context)

        sincronizarAdjuntos(context, c)
        subirPropio(context, c, lista.any { it.nombre == propio })

        // Temporales de este móvil que quedaron de una subida cortada
        lista.filter { it.nombre.startsWith(c.prefijo) }.forEach { runCatching { dav.borrar("$CARPETA/${it.nombre}") } }

        if (errorOtro != null) throw SyncException(errorOtro)
    }

    /** Recarga los datos en memoria y repinta lo que esté abierto. */
    private fun trasTraer(context: Context) {
        Repositorio.cargarSync(context)
        oyentes.forEach { runCatching { it() } }
    }

    private fun leerVistos(texto: String): Map<String, String> = try {
        val j = JSONObject(texto)
        j.keys().asSequence().associateWith { j.getString(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    private fun nuevoEstado(context: Context, c: Conexion, generacion: String) = EstadoSync(
        generacion, context.config.syncSal, comprobacion(c.contrasena, c.sal), archivoPropio(context), context.config.syncMovilNombre
    )

    /** Baja y abre el archivo de datos de un móvil. Llamar a limpiar() al terminar. */
    private fun bajarDatos(context: Context, c: Conexion, ruta: String): Paquete {
        val temporal = File(context.cacheDir, "sync-" + nuevoUuid())
        try {
            c.dav.bajar(ruta, temporal)
            return Copias.abrir(context, Uri.fromFile(temporal), c.contrasena, Copias.TIPO_SYNC)
        } finally {
            temporal.delete()
        }
    }

    /** Sube los datos de este móvil si han cambiado desde la última vez (o si no están en el servidor). */
    private fun subirPropio(context: Context, c: Conexion, estaEnServidor: Boolean) {
        val config = context.config
        val todo = Copias.leerTodo(AppDatabase.get(context).dao())
        val firma = firma(todo)
        if (estaEnServidor && firma == config.syncFirmaSubida) return
        val temporal = File(context.cacheDir, "sync-" + nuevoUuid())
        try {
            val extra = JSONObject()
                .put("generacion", config.syncGeneracion)
                .put("movil", config.syncMovilNombre)
                .put("id", config.syncMovilId)
            Copias.escribir(context, FileOutputStream(temporal), todo, c.contrasena, Copias.TIPO_SYNC, conAdjuntos = false, sal = c.sal, extra = extra)
            c.dav.subirSeguro("$CARPETA/${archivoPropio(context)}", temporal, c.prefijo)
            config.syncFirmaSubida = firma
        } finally {
            temporal.delete()
        }
    }

    /** Huella de todos los registros (identificador, fecha de cambio y si está borrado). */
    fun firma(d: Datos): String {
        val lineas = ArrayList<String>(d.compras.size + d.adjuntos.size)
        d.compras.forEach { lineas.add("${it.uuid}:${it.modificado}:${it.borrado}") }
        d.adjuntos.forEach { lineas.add("${it.uuid}:${it.modificado}:${it.borrado}") }
        lineas.sort()
        val md = MessageDigest.getInstance("SHA-256")
        lineas.forEach { md.update(it.toByteArray(Charsets.UTF_8)); md.update(10) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ---------- Fusionar ----------

    /** De [entrantes], los que no están en [actuales] o están cambiados más tarde. */
    fun <T> masNuevos(entrantes: List<T>, actuales: List<T>, uuid: (T) -> String, modificado: (T) -> Long): List<T> {
        val porUuid = actuales.associateBy(uuid)
        return entrantes.filter { e -> porUuid[uuid(e)]?.let { modificado(e) > modificado(it) } ?: true }
    }

    /** Mete en la base de datos lo que traen los datos de otro móvil y sea más nuevo. true si ha cambiado algo. */
    private fun fusionar(context: Context, d: Datos): Boolean {
        val db = AppDatabase.get(context)
        var cambiado = false
        db.runInTransaction {
            val dao = db.dao()
            val local = Copias.leerTodo(dao)
            val compras = masNuevos(d.compras, local.compras, { it.uuid }, { it.modificado })
            val adjuntos = masNuevos(d.adjuntos, local.adjuntos, { it.uuid }, { it.modificado })
            if (compras.isNotEmpty()) dao.ponerCompras(compras)
            if (adjuntos.isNotEmpty()) dao.ponerAdjuntos(adjuntos)
            cambiado = compras.isNotEmpty() || adjuntos.isNotEmpty()
        }
        return cambiado
    }

    // ---------- Restaurar con la sincronización activa ----------

    /** Este móvil restauró una copia: el servidor se queda solo con sus datos, en una generación nueva. */
    private fun reemplazarServidor(context: Context, c: Conexion, lista: List<EntradaDav>) {
        val config = context.config
        val propio = archivoPropio(context)
        val generacion = nuevoUuid()
        for (e in lista) {
            if (!e.carpeta && e.nombre.startsWith(PREFIJO_DATOS) && e.nombre != propio) c.dav.borrar("$CARPETA/${e.nombre}")
        }
        config.syncGeneracion = generacion
        config.syncFirmaSubida = ""
        subirPropio(context, c, false)
        // El estado va el último: los demás no cambian de generación hasta que el archivo está subido
        c.dav.subirTextoSeguro(ESTADO, nuevoEstado(context, c, generacion).json(), c.prefijo)
        config.syncVistos = ""
        config.syncReemplazoPendiente = false
    }

    /** Otro móvil restauró una copia: todo lo de este móvil se sustituye por lo que trae su archivo. */
    private fun adoptar(context: Context, c: Conexion, estado: EstadoSync) {
        val config = context.config
        val p = bajarDatos(context, c, "$CARPETA/${estado.origen}")
        try {
            if (p.manifiesto.extra.optString("generacion") != estado.generacion) throw SyncException(R.string.sync_error_reemplazo)
            val db = AppDatabase.get(context)
            db.runInTransaction {
                val dao = db.dao()
                dao.vaciarAdjuntos()
                dao.vaciarCompras()
                dao.ponerCompras(p.datos.compras)
                dao.ponerAdjuntos(p.datos.adjuntos)
            }
        } finally {
            p.limpiar()
        }
        config.syncGeneracion = estado.generacion
        config.syncVistos = ""
        config.syncFirmaSubida = ""
        trasTraer(context)
        notificar(
            context, NOTIF_REEMPLAZO, R.string.sync_notif_reemplazo_titulo,
            context.getString(R.string.sync_notif_reemplazo_texto, estado.movil.ifEmpty { "?" })
        )
    }

    // ---------- Adjuntos ----------

    private fun nombreValido(archivo: String) = archivo.isNotEmpty() && !archivo.contains("..") && archivo.all { it.isLetterOrDigit() || it in "._-" }

    /** Adjuntos en uso: sin borrar y de una compra sin borrar. */
    fun adjuntosVivos(d: Datos): List<Adjunto> {
        val vivas = d.compras.filter { !it.borrado }.map { it.uuid }.toSet()
        return d.adjuntos.filter { !it.borrado && it.compraUuid in vivas }
    }

    private fun sincronizarAdjuntos(context: Context, c: Conexion) {
        val dav = c.dav
        val remotos = (dav.listar(CARPETA_ADJUNTOS) ?: run {
            dav.crearCarpeta(CARPETA_ADJUNTOS)
            emptyList()
        }).filter { !it.carpeta }.map { it.nombre }.toSet()
        val todo = Copias.leerTodo(AppDatabase.get(context).dao())
        val carpeta = Archivos.carpeta(context)
        val vivos = adjuntosVivos(todo).filter { nombreValido(it.archivo) }
        val archivosVivos = vivos.map { it.archivo }.toSet()
        var bajados = false
        for (a in vivos.distinctBy { it.archivo }) {
            val local = File(carpeta, a.archivo)
            val remoto = a.archivo + Copias.EXTENSION
            if (local.exists()) {
                if (remoto !in remotos) subirAdjunto(context, c, local, "$CARPETA_ADJUNTOS/$remoto")
            } else if (remoto in remotos) {
                if (bajarAdjunto(context, c, "$CARPETA_ADJUNTOS/$remoto", local)) bajados = true
            }
        }
        // Los archivos de lo borrado se quitan del servidor pasados 30 días (en el móvil los quita la papelera)
        val limite = ahora() - DIAS_BORRAR_ADJUNTOS * DIA
        val compras = todo.compras.associateBy { it.uuid }
        for (a in todo.adjuntos) {
            if (!nombreValido(a.archivo) || a.archivo in archivosVivos) continue
            val compra = compras[a.compraUuid]
            val borradoEn = when {
                a.borrado -> a.modificado
                compra == null || compra.borrado -> compra?.modificado ?: a.modificado
                else -> continue
            }
            val remoto = a.archivo + Copias.EXTENSION
            if (borradoEn < limite && remoto in remotos) runCatching { dav.borrar("$CARPETA_ADJUNTOS/$remoto") }
        }
        if (bajados) oyentes.forEach { runCatching { it() } }
    }

    private fun subirAdjunto(context: Context, c: Conexion, local: File, ruta: String) {
        val temporal = File(context.cacheDir, "sync-" + nuevoUuid())
        try {
            Cifrado.Salida(FileOutputStream(temporal), c.contrasena, c.sal).use { salida -> local.inputStream().use { it.copyTo(salida, 64 * 1024) } }
            c.dav.subirSeguro(ruta, temporal, c.prefijo)
        } finally {
            temporal.delete()
        }
    }

    /** Baja y descifra un adjunto. false si el del servidor está dañado (se salta). */
    private fun bajarAdjunto(context: Context, c: Conexion, ruta: String, destino: File): Boolean {
        val cifrado = File(context.cacheDir, "sync-" + nuevoUuid())
        val parcial = File(destino.parentFile, ".bajando-" + destino.name)
        try {
            try {
                c.dav.bajar(ruta, cifrado)
            } catch (e: WebDavException) {
                if (e.codigo == 404) return false
                throw e
            }
            try {
                Cifrado.Entrada(cifrado.inputStream(), c.contrasena).use { entrada -> FileOutputStream(parcial).use { entrada.copyTo(it, 64 * 1024) } }
            } catch (e: IOException) {
                parcial.delete()
                if ((destino.parentFile?.usableSpace ?: 0L) < 20_000_000L) throw SyncException(R.string.error_sin_espacio)
                return false
            }
            return parcial.renameTo(destino)
        } finally {
            cifrado.delete()
            parcial.delete()
        }
    }

    // ---------- Reloj ----------

    /** Guarda el desfase con el servidor. Si pasa de 5 minutos, avisa y para la sincronización. */
    private fun revisarReloj(context: Context, dav: WebDav) {
        if (dav.horaServidor == 0L) return
        val config = context.config
        val desfase = dav.horaLocal - dav.horaServidor
        val antes = abs(config.syncDesfase) > MAX_DESFASE
        config.syncDesfase = desfase
        if (abs(desfase) > MAX_DESFASE) {
            if (!antes) {
                notificar(context, NOTIF_RELOJ, R.string.sync_notif_reloj_titulo, context.getString(R.string.sync_notif_reloj_texto, abs(desfase) / MINUTO))
            }
            throw SyncException(R.string.sync_error_reloj)
        }
        quitarNotificacion(context, NOTIF_RELOJ)
    }

    fun relojMal(context: Context) = abs(context.config.syncDesfase) > MAX_DESFASE

    // ---------- Configurar ----------

    private fun comprobacion(contrasena: String, sal: ByteArray): String {
        val salida = ByteArrayOutputStream()
        Cifrado.Salida(salida, contrasena, sal).use { it.write(COMPROBACION.toByteArray(Charsets.UTF_8)) }
        return Base64.encodeToString(salida.toByteArray(), Base64.NO_WRAP)
    }

    private fun comprobar(estado: EstadoSync, contrasena: String): Boolean = try {
        val bytes = Base64.decode(estado.comprobacion, Base64.NO_WRAP)
        val texto = Cifrado.Entrada(ByteArrayInputStream(bytes), contrasena).use { it.readBytes() }
        String(texto, Charsets.UTF_8) == COMPROBACION
    } catch (e: Exception) {
        false
    }

    /**
     * Comprueba la conexión y lee el estado del servidor. Devuelve el estado (null si el servidor
     * aún no tiene datos de GTickets). Lanza [SyncException] con el texto del error.
     */
    fun probar(servidor: String, usuario: String, clave: String): EstadoSync? {
        try {
            val dav = WebDav(servidor, usuario, clave)
            dav.listar("", 0) ?: throw SyncException(R.string.sync_error_no_encontrado)
            val texto = dav.leerTexto(ESTADO) ?: return null
            return EstadoSync.de(texto) ?: throw SyncException(R.string.sync_error_estado)
        } catch (e: IllegalArgumentException) {
            throw SyncException(R.string.sync_error_direccion)
        } catch (e: SyncException) {
            throw e
        } catch (e: WebDavException) {
            throw SyncException(
                when {
                    e.credenciales -> R.string.sync_error_credenciales
                    e.codigo == 404 -> R.string.sync_error_no_encontrado
                    else -> R.string.sync_error_servidor
                }
            )
        } catch (e: IOException) {
            throw SyncException(R.string.sync_error_conexion)
        }
    }

    /** Primer móvil: crea la carpeta y el estado con una contraseña nueva, y activa. Llamar fuera del hilo principal. */
    fun crear(context: Context, servidor: String, usuario: String, clave: String, contrasena: String, nombre: String) {
        val sal = Cifrado.nuevaSal()
        val salTexto = Base64.encodeToString(sal, Base64.NO_WRAP)
        val generacion = nuevoUuid()
        val movilId = nuevoUuid()
        try {
            val dav = WebDav(servidor, usuario, clave)
            dav.crearCarpeta(CARPETA)
            dav.crearCarpeta(CARPETA_ADJUNTOS)
            val estado = EstadoSync(generacion, salTexto, comprobacion(contrasena, sal), PREFIJO_DATOS + movilId + Copias.EXTENSION, nombre)
            dav.subirTextoSeguro(ESTADO, estado.json(), TEMPORAL + movilId + "-")
        } catch (e: IllegalArgumentException) {
            throw SyncException(R.string.sync_error_direccion)
        } catch (e: WebDavException) {
            throw SyncException(if (e.credenciales) R.string.sync_error_credenciales else R.string.sync_error_servidor)
        } catch (e: IOException) {
            throw SyncException(R.string.sync_error_conexion)
        }
        guardar(context, servidor, usuario, clave, contrasena, nombre, salTexto, generacion, movilId)
    }

    /** Otro móvil: comprueba la contraseña con el estado del servidor y activa. false si no es la contraseña. */
    fun unirse(context: Context, servidor: String, usuario: String, clave: String, contrasena: String, nombre: String, estado: EstadoSync): Boolean {
        if (!comprobar(estado, contrasena)) return false
        guardar(context, servidor, usuario, clave, contrasena, nombre, estado.sal, estado.generacion, nuevoUuid())
        return true
    }

    /** Borra todo lo de GTickets del servidor (si se olvidó la contraseña). Los datos de cada móvil no se tocan. */
    fun borrarServidor(servidor: String, usuario: String, clave: String) {
        try {
            WebDav(servidor, usuario, clave).borrar(CARPETA)
        } catch (e: IllegalArgumentException) {
            throw SyncException(R.string.sync_error_direccion)
        } catch (e: WebDavException) {
            throw SyncException(if (e.credenciales) R.string.sync_error_credenciales else R.string.sync_error_servidor)
        } catch (e: IOException) {
            throw SyncException(R.string.sync_error_conexion)
        }
    }

    private fun guardar(
        context: Context, servidor: String, usuario: String, clave: String, contrasena: String, nombre: String,
        sal: String, generacion: String, movilId: String
    ) {
        val config = context.config
        config.syncServidor = servidor.trim().trimEnd('/')
        config.syncUsuario = usuario.trim()
        config.syncClaveApp = Llavero.cifrar(clave)
        config.syncContrasena = Llavero.cifrar(contrasena)
        config.syncMovilNombre = nombre.trim()
        config.syncSal = sal
        config.syncGeneracion = generacion
        config.syncMovilId = movilId
        config.syncVistos = ""
        config.syncFirmaSubida = ""
        config.syncError = ""
        config.syncErrorDesde = 0L
        config.syncErrorNotificado = false
        config.syncDesfase = 0L
        config.syncReemplazoPendiente = false
        config.syncActiva = true
        programar(context)
    }

    /** Cambia la contraseña de aplicación (tras comprobarla). Lanza [SyncException]. */
    fun cambiarClave(context: Context, clave: String) {
        val config = context.config
        probar(config.syncServidor, config.syncUsuario, clave)
        config.syncClaveApp = Llavero.cifrar(clave)
        quitarNotificacion(context, NOTIF_CLAVE)
    }

    /** Desactiva en este móvil. No se borra nada: ni los datos del móvil ni los del servidor. */
    fun desactivar(context: Context) {
        val app = context.applicationContext
        val config = app.config
        config.syncActiva = false
        programar(app)
        config.syncClaveApp = ""
        config.syncContrasena = ""
        config.syncError = ""
        config.syncErrorDesde = 0L
        config.syncDesfase = 0L
        listOf(NOTIF_ERROR, NOTIF_CLAVE, NOTIF_RELOJ).forEach { quitarNotificacion(app, it) }
    }

    // ---------- Notificaciones ----------

    private fun notificar(context: Context, id: Int, titulo: Int, texto: String) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val gestor = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            gestor.createNotificationChannel(NotificationChannel(CANAL, context.getString(R.string.canal_sincronizacion), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val abrir = Intent(context, SincronizacionActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }
        val pendiente = PendingIntent.getActivity(context, id, abrir, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_ticket_vector)
            .setContentTitle(context.getString(titulo))
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setContentIntent(pendiente)
            .setAutoCancel(true)
            .build()
        try {
            gestor.notify(id, n)
        } catch (e: SecurityException) {
            // Sin permiso de notificaciones
        }
    }

    private fun quitarNotificacion(context: Context, id: Int) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id)
    }
}

/** Trabajo de JobScheduler que sincroniza (el de cada hora y el de tras un cambio o al abrir). */
class SincronizacionJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        ensureBackgroundThread {
            Sincronizacion.sincronizar(app)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
