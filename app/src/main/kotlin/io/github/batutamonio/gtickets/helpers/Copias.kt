package io.github.batutamonio.gtickets.helpers

import android.content.Context
import android.net.Uri
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.databases.AppDatabase
import io.github.batutamonio.gtickets.databases.DatosDao
import io.github.batutamonio.gtickets.models.Datos
import io.github.batutamonio.gtickets.models.ahora
import io.github.batutamonio.gtickets.models.nuevoUuid
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Error de una copia, con el texto para el usuario. */
class CopiaException(val mensaje: Int) : Exception()

/** Hace falta contraseña para abrir el archivo. */
class FaltaContrasenaException : Exception()

/** Datos de una copia de GTickets (manifiesto.json). */
data class Manifiesto(
    val tipo: String,
    val formato: Int,
    val bd: Int,
    val creado: Long,
    val app: String,
    val compras: Int,
    val adjuntos: Int,
    /** Datos de la sincronización (generación, móvil); vacío en las copias. */
    val extra: JSONObject = JSONObject()
)

/** Copia ya abierta en una carpeta temporal. Llamar a [limpiar] al terminar. */
class Paquete(val manifiesto: Manifiesto, val datos: Datos, val carpeta: File) {
    fun limpiar() {
        carpeta.deleteRecursively()
    }
}

/**
 * Copias de seguridad completas, como en GSalud. El archivo es un zip (cifrado si se pone
 * contraseña) con manifiesto.json, datos.db (una base de datos de Room con las mismas tablas)
 * y la carpeta adjuntos/. La copia solo lleva lo que no está borrado; el archivo de cada móvil
 * en la sincronización lleva también lo borrado y no lleva adjuntos. Al abrir una copia de una versión
 * anterior, Room le aplica las migraciones; una de una versión más nueva se rechaza.
 */
object Copias {
    const val FORMATO = 1
    const val TIPO_COPIA = "copia"
    /** Archivo de datos de un móvil en el servidor de sincronización (sin adjuntos). */
    const val TIPO_SYNC = "sincronizacion"
    const val EXTENSION = ".gtickets"
    const val MIME = "application/octet-stream"

    private const val MANIFIESTO = "manifiesto.json"
    private const val BD = "datos.db"
    private const val ADJUNTOS = "adjuntos/"

    /** Lo que va en la copia: las compras y adjuntos sin borrar. Llamar fuera del hilo principal. */
    fun leer(dao: DatosDao) = Datos(dao.compras(), dao.adjuntos())

    /** Todo lo guardado, también lo borrado (para la sincronización). Llamar fuera del hilo principal. */
    fun leerTodo(dao: DatosDao) = Datos(dao.todasCompras(), dao.todosAdjuntos())

    /** Lo que ocupará más o menos el archivo (los adjuntos pesan casi todo). */
    fun tamanoEstimado(context: Context, d: Datos): Long =
        d.adjuntos.sumOf { a -> Archivos.archivo(context, a).takeIf { it.exists() }?.length() ?: 0L } +
            (d.compras.size + d.adjuntos.size) * 300L + 40_000L

    /** «GTickets-copia-2026-12-27.gtickets». */
    fun nombreArchivo(prefijo: String = "GTickets-copia-") = prefijo + LocalDate.now() + EXTENSION

    private fun versionApp(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    // ---------- Escribir ----------

    /**
     * Escribe en [salida] un archivo con [d] y sus adjuntos (si [conAdjuntos]). Con [contrasena]
     * va cifrado ([sal]: la fija de la sincronización). [extra] va en el manifiesto.
     * Cierra [salida]. Llamar fuera del hilo principal.
     */
    fun escribir(
        context: Context, salida: OutputStream, d: Datos, contrasena: String?,
        tipo: String = TIPO_COPIA, conAdjuntos: Boolean = true, sal: ByteArray? = null, extra: JSONObject? = null
    ) {
        val temporal = File(context.cacheDir, "copia-" + nuevoUuid()).apply { mkdirs() }
        try {
            val bd = File(temporal, BD)
            val db = AppDatabase.abrirArchivo(context, bd)
            try {
                db.runInTransaction {
                    db.dao().ponerCompras(d.compras)
                    db.dao().ponerAdjuntos(d.adjuntos)
                }
            } finally {
                db.close()
            }
            val vivas = d.compras.filter { !it.borrado }.map { it.uuid }.toSet()
            val adjuntosVivos = d.adjuntos.filter { !it.borrado && it.compraUuid in vivas }
            val manifiesto = JSONObject()
                .put("tipo", tipo)
                .put("formato", FORMATO)
                .put("bd", AppDatabase.VERSION)
                .put("creado", ahora())
                .put("app", versionApp(context))
                .put("compras", vivas.size)
                .put("adjuntos", if (conAdjuntos) adjuntosVivos.size else 0)
            if (extra != null) manifiesto.put("extra", extra)
            val destino: OutputStream = if (contrasena.isNullOrEmpty()) salida else Cifrado.Salida(salida, contrasena, sal)
            ZipOutputStream(BufferedOutputStream(destino, 64 * 1024)).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFIESTO))
                zip.write(manifiesto.toString(2).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(BD))
                bd.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                for (a in if (conAdjuntos) adjuntosVivos else emptyList()) {
                    val archivo = Archivos.archivo(context, a)
                    if (!archivo.exists()) continue
                    zip.putNextEntry(ZipEntry(ADJUNTOS + a.archivo))
                    archivo.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } finally {
            temporal.deleteRecursively()
        }
    }

    // ---------- Leer ----------

    private fun leerHasta(entrada: InputStream, b: ByteArray): Int {
        var total = 0
        while (total < b.size) {
            val n = entrada.read(b, total, b.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    /** Flujo con el zip de dentro del archivo, descifrado si hace falta. */
    private fun flujoZip(context: Context, uri: Uri, contrasena: String?): InputStream {
        val bruto = BufferedInputStream(context.contentResolver.openInputStream(uri) ?: throw CopiaException(R.string.error_leer_archivo), 64 * 1024)
        bruto.mark(16)
        val cabecera = ByteArray(Cifrado.MAGIA.size)
        val leidos = leerHasta(bruto, cabecera)
        bruto.reset()
        return when {
            leidos == cabecera.size && Cifrado.esCifrado(cabecera) -> {
                if (contrasena.isNullOrEmpty()) {
                    bruto.close()
                    throw FaltaContrasenaException()
                }
                Cifrado.Entrada(bruto, contrasena)
            }
            leidos >= 2 && cabecera[0] == 'P'.code.toByte() && cabecera[1] == 'K'.code.toByte() -> bruto
            else -> {
                bruto.close()
                throw CopiaException(R.string.error_no_es_copia)
            }
        }
    }

    /**
     * Abre una copia en una carpeta temporal y lee sus datos. Comprueba que esté entera, que sea
     * de GTickets, del [tipo] pedido y que no sea de una versión más nueva. Llamar fuera del hilo principal.
     */
    fun abrir(context: Context, uri: Uri, contrasena: String?, tipo: String = TIPO_COPIA): Paquete {
        val carpeta = File(context.cacheDir, "abierto-" + nuevoUuid()).apply { mkdirs() }
        try {
            File(carpeta, "adjuntos").mkdirs()
            var hayManifiesto = false
            var hayBd = false
            flujoZip(context, uri, contrasena).use { flujo ->
                ZipInputStream(flujo).use { zip ->
                    while (true) {
                        val entrada = zip.nextEntry ?: break
                        val nombre = entrada.name
                        val destino: File? = when {
                            entrada.isDirectory -> null
                            nombre == MANIFIESTO -> File(carpeta, MANIFIESTO).also { hayManifiesto = true }
                            nombre == BD -> File(carpeta, BD).also { hayBd = true }
                            // Solo nombres simples dentro de adjuntos/: nada de rutas que salgan de la carpeta
                            nombre.startsWith(ADJUNTOS) && nombre.length > ADJUNTOS.length &&
                                !nombre.substring(ADJUNTOS.length).contains('/') && !nombre.contains("..") ->
                                File(carpeta, nombre)
                            else -> null
                        }
                        if (destino != null) FileOutputStream(destino).use { zip.copyTo(it) }
                        zip.closeEntry()
                    }
                }
            }
            if (!hayManifiesto || !hayBd) throw CopiaException(R.string.error_no_es_copia)
            val manifiesto = leerManifiesto(File(carpeta, MANIFIESTO).readText())
            if (manifiesto.formato > FORMATO || manifiesto.bd > AppDatabase.VERSION) throw CopiaException(R.string.error_copia_mas_nueva)
            if (manifiesto.tipo != tipo) throw CopiaException(R.string.error_no_es_copia)
            val db = AppDatabase.abrirArchivo(context, File(carpeta, BD))
            val datos = try {
                leerTodo(db.dao())
            } finally {
                db.close()
            }
            return Paquete(manifiesto, datos, carpeta)
        } catch (e: Exception) {
            carpeta.deleteRecursively()
            throw when (e) {
                is CopiaException, is FaltaContrasenaException -> e
                is ContrasenaIncorrectaException -> CopiaException(R.string.error_contrasena)
                is ZipException -> CopiaException(R.string.error_archivo_danado)
                is IOException -> CopiaException(if ((carpeta.parentFile?.usableSpace ?: 0L) < 20_000_000L) R.string.error_sin_espacio else R.string.error_archivo_danado)
                else -> CopiaException(R.string.error_archivo_danado)
            }
        }
    }

    private fun leerManifiesto(texto: String): Manifiesto = try {
        val j = JSONObject(texto)
        Manifiesto(
            tipo = j.optString("tipo", TIPO_COPIA),
            formato = j.getInt("formato"),
            bd = j.getInt("bd"),
            creado = j.optLong("creado"),
            app = j.optString("app"),
            compras = j.optInt("compras"),
            adjuntos = j.optInt("adjuntos"),
            extra = j.optJSONObject("extra") ?: JSONObject()
        )
    } catch (e: Exception) {
        throw CopiaException(R.string.error_no_es_copia)
    }

    /**
     * Comprueba que un archivo recién escrito se lee entero: zip correcto, con manifiesto y
     * base de datos, y (si va cifrado) con la contraseña. Sin extraer nada.
     */
    fun verificar(context: Context, uri: Uri, contrasena: String?): Boolean = try {
        var manifiesto = false
        var bd = false
        flujoZip(context, uri, contrasena).use { flujo ->
            ZipInputStream(flujo).use { zip ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == MANIFIESTO) manifiesto = true
                    if (e.name == BD) bd = true
                    while (zip.read(buffer) >= 0) { /* leer hasta el final para comprobarlo */ }
                }
            }
        }
        manifiesto && bd
    } catch (e: Exception) {
        false
    }

    // ---------- Restaurar ----------

    /**
     * Sustituye todos los datos del móvil por los de la copia. Primero se copian los adjuntos a
     * una carpeta nueva; si algo falla antes de cambiar la base de datos, no se toca nada.
     * Llamar fuera del hilo principal.
     */
    fun restaurar(context: Context, p: Paquete) {
        val filesDir = context.filesDir
        val nuevos = File(filesDir, "adjuntos-nuevos")
        nuevos.deleteRecursively()
        nuevos.mkdirs()
        try {
            File(p.carpeta, "adjuntos").listFiles()?.forEach { it.copyTo(File(nuevos, it.name), overwrite = true) }
        } catch (e: Exception) {
            nuevos.deleteRecursively()
            throw CopiaException(R.string.error_sin_espacio)
        }
        try {
            val db = AppDatabase.get(context)
            db.runInTransaction {
                val dao = db.dao()
                dao.vaciarAdjuntos()
                dao.vaciarCompras()
                dao.ponerCompras(p.datos.compras)
                dao.ponerAdjuntos(p.datos.adjuntos)
            }
        } catch (e: Exception) {
            nuevos.deleteRecursively()
            throw CopiaException(R.string.error_restaurar)
        }
        // La base de datos ya es la de la copia: se cambian los adjuntos
        val actuales = File(filesDir, "adjuntos")
        val viejos = File(filesDir, "adjuntos-viejos")
        viejos.deleteRecursively()
        actuales.renameTo(viejos)
        if (!nuevos.renameTo(actuales)) {
            actuales.mkdirs()
            nuevos.listFiles()?.forEach { it.copyTo(File(actuales, it.name), overwrite = true) }
            nuevos.deleteRecursively()
        }
        viejos.deleteRecursively()
    }
}
