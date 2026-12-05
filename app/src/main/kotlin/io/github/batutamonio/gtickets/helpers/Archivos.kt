package io.github.batutamonio.gtickets.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.models.Adjunto
import io.github.batutamonio.gtickets.models.TIPO_JPEG
import io.github.batutamonio.gtickets.models.TIPO_PDF
import io.github.batutamonio.gtickets.models.nuevoUuid
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/** Proveedor propio para abrir los adjuntos con el visor del móvil (sin chocar con el de la librería). */
class AdjuntosProvider : FileProvider()

/** Error al añadir un adjunto, con el texto para el usuario. */
class AdjuntoException(val mensaje: Int) : Exception()

/**
 * Copias propias de los adjuntos en files/adjuntos. Se aceptan PDF e imágenes, hasta
 * [MAX_ARCHIVO_BYTES]. Las fotos se reducen a [MAX_LADO_FOTO] px por el lado largo, se
 * enderezan según el EXIF y se guardan en JPEG; los PDF se copian tal cual.
 */
object Archivos {
    fun carpeta(context: Context) = File(context.filesDir, "adjuntos").apply { mkdirs() }

    fun archivo(context: Context, a: Adjunto) = File(carpeta(context), a.archivo)

    /** Archivo temporal para la cámara del sistema. */
    fun archivoFoto(context: Context): File {
        val dir = File(context.cacheDir, "fotos").apply { mkdirs() }
        return File(dir, "foto.jpg")
    }

    fun uriDe(context: Context, archivo: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.adjuntos", archivo)

    /** Nombre del archivo elegido, o [porDefecto]. */
    private fun nombreDe(context: Context, uri: Uri, porDefecto: String): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: porDefecto
        } catch (e: Exception) {
            porDefecto
        }.ifBlank { porDefecto }
    }

    private fun abrir(context: Context, uri: Uri): InputStream =
        try {
            context.contentResolver.openInputStream(uri)
        } catch (e: Exception) {
            null
        } ?: throw AdjuntoException(R.string.error_leer_archivo)

    /** Si empieza por «%PDF-». */
    private fun esPdf(context: Context, uri: Uri): Boolean {
        val cabecera = ByteArray(5)
        val leidos = abrir(context, uri).use { it.read(cabecera) }
        return leidos == 5 && String(cabecera, Charsets.US_ASCII) == "%PDF-"
    }

    /** Si Android sabe leerla como imagen. */
    private fun esImagen(context: Context, uri: Uri): Boolean {
        val opciones = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        abrir(context, uri).use { BitmapFactory.decodeStream(it, null, opciones) }
        return opciones.outWidth > 0 && opciones.outHeight > 0
    }

    /**
     * Copia un archivo (PDF o imagen) para la compra [compraUuid] y devuelve el adjunto, sin
     * guardarlo en la base de datos. Llamar fuera del hilo principal.
     */
    fun guardar(context: Context, uri: Uri, compraUuid: String, nombrePorDefecto: String): Adjunto {
        return when {
            esPdf(context, uri) -> guardarPdf(context, uri, compraUuid, nombrePorDefecto)
            esImagen(context, uri) -> guardarImagen(context, uri, compraUuid, nombrePorDefecto)
            else -> throw AdjuntoException(R.string.error_tipo_archivo)
        }
    }

    /** SHA-256 del contenido y su tamaño; corta si pasa del máximo. */
    private fun huella(context: Context, uri: Uri): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        abrir(context, uri).use { e ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = e.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_ARCHIVO_BYTES) throw AdjuntoException(R.string.error_archivo_grande)
                digest.update(buffer, 0, n)
            }
        }
        return hex(digest.digest()) to total
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private fun guardarPdf(context: Context, uri: Uri, compraUuid: String, nombrePorDefecto: String): Adjunto {
        val nombreArchivo = nuevoUuid() + ".pdf"
        val destino = File(carpeta(context), nombreArchivo)
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            abrir(context, uri).use { e ->
                FileOutputStream(destino).use { s ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = e.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_ARCHIVO_BYTES) throw AdjuntoException(R.string.error_archivo_grande)
                        digest.update(buffer, 0, n)
                        s.write(buffer, 0, n)
                    }
                }
            }
        } catch (e: Exception) {
            destino.delete()
            throw e
        }
        var nombre = nombreDe(context, uri, nombrePorDefecto)
        if (!nombre.lowercase(Locale.ROOT).endsWith(".pdf")) nombre += ".pdf"
        return Adjunto(compraUuid = compraUuid, nombre = nombre, archivo = nombreArchivo, tipo = TIPO_PDF, tamano = total, hash = hex(digest.digest()))
    }

    private fun guardarImagen(context: Context, uri: Uri, compraUuid: String, nombrePorDefecto: String): Adjunto {
        val (hash, _) = huella(context, uri)
        val opciones = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        abrir(context, uri).use { BitmapFactory.decodeStream(it, null, opciones) }
        if (opciones.outWidth <= 0 || opciones.outHeight <= 0) throw AdjuntoException(R.string.error_tipo_archivo)

        // Se decodifica ya reducida (potencia de 2) para no agotar la memoria con fotos enormes
        var muestra = 1
        while (max(opciones.outWidth, opciones.outHeight) / (muestra * 2) >= MAX_LADO_FOTO) muestra *= 2
        val lectura = BitmapFactory.Options().apply { inSampleSize = muestra }
        var bitmap = abrir(context, uri).use { BitmapFactory.decodeStream(it, null, lectura) }
            ?: throw AdjuntoException(R.string.error_tipo_archivo)

        val lado = max(bitmap.width, bitmap.height)
        if (lado > MAX_LADO_FOTO) {
            val f = MAX_LADO_FOTO.toFloat() / lado
            bitmap = Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).roundToInt(), (bitmap.height * f).roundToInt(), true)
        }
        val giro = try {
            abrir(context, uri).use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        } catch (e: Exception) {
            0f
        }
        if (giro != 0f) {
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(giro) }, true)
        }

        val nombreArchivo = nuevoUuid() + ".jpg"
        val destino = File(carpeta(context), nombreArchivo)
        try {
            FileOutputStream(destino).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        } catch (e: Exception) {
            destino.delete()
            throw e
        }
        var nombre = nombreDe(context, uri, nombrePorDefecto)
        val minusculas = nombre.lowercase(Locale.ROOT)
        if (!minusculas.endsWith(".jpg") && !minusculas.endsWith(".jpeg")) nombre = nombre.substringBeforeLast('.') + ".jpg"
        return Adjunto(compraUuid = compraUuid, nombre = nombre, archivo = nombreArchivo, tipo = TIPO_JPEG, tamano = destino.length(), hash = hash)
    }

    /** «640 KB», «1,8 MB». */
    fun tamanoTexto(bytes: Long): String {
        val kb = bytes / 1024.0
        return if (kb < 1024) "${kb.roundToInt().coerceAtLeast(1)} KB" else "${String.format(Locale.forLanguageTag("es-ES"), "%.1f", kb / 1024)} MB"
    }

    /** Espacio que ocupan los adjuntos guardados (incluidos los de la papelera). */
    fun espacioUsado(context: Context): Long = carpeta(context).listFiles()?.sumOf { it.length() } ?: 0L

    fun borrarArchivo(context: Context, archivo: String) {
        runCatching { File(carpeta(context), archivo).delete() }
    }
}
