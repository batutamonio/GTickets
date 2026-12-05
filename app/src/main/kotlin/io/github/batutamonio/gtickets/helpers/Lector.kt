package io.github.batutamonio.gtickets.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.github.batutamonio.gtickets.R
import io.github.batutamonio.gtickets.models.Adjunto
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Error al leer un ticket, con el texto que se muestra. */
class LecturaException(val mensaje: Int) : Exception()

/**
 * Lee el texto de un ticket: de un PDF con texto, directamente; de una foto o de un PDF escaneado,
 * con el OCR (Tesseract, con el español dentro de la app, sin internet). Como en GSalud.
 * Llamar fuera del hilo principal.
 */
object Lector {
    /** Páginas de un PDF que se leen como mucho. */
    const val MAX_PAGINAS = 3
    private const val LADO_OCR = 2400
    private const val LADO_PRUEBA_GIRO = 1200

    fun texto(context: Context, a: Adjunto): String {
        val f = Archivos.archivo(context, a)
        if (!f.exists()) throw LecturaException(R.string.adjunto_no_existe)
        return if (a.esPdf) textoPdf(context, f) else Ocr(context).use { ocr ->
            val b = imagenFoto(f)
            try {
                ocr.leer(b)
            } finally {
                b.recycle()
            }
        }
    }

    // ---------- PDF ----------

    private fun textoPdf(context: Context, f: File): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        val directo = try {
            PDDocument.load(f).use { doc ->
                val stripper = PDFTextStripper()
                stripper.sortByPosition = true
                stripper.startPage = 1
                stripper.endPage = MAX_PAGINAS
                stripper.getText(doc)
            }
        } catch (e: InvalidPasswordException) {
            throw LecturaException(R.string.pdf_con_contrasena)
        } catch (e: Exception) {
            ""
        }
        if (directo.count { it.isLetterOrDigit() } >= 20) return directo
        // PDF escaneado (sin texto): se pasan sus primeras páginas por el OCR
        return Ocr(context).use { ocr ->
            abrirPdf(f) { r ->
                (0 until minOf(r.pageCount, MAX_PAGINAS)).joinToString("\n") { i ->
                    val b = r.openPage(i).use { p ->
                        val escala = LADO_OCR.toFloat() / max(p.width, p.height)
                        val bmp = Bitmap.createBitmap(max(1, (p.width * escala).roundToInt()), max(1, (p.height * escala).roundToInt()), Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, Matrix().apply { setScale(escala, escala) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                    try {
                        ocr.leer(b)
                    } finally {
                        b.recycle()
                    }
                }
            }
        }
    }

    private fun <T> abrirPdf(f: File, uso: (PdfRenderer) -> T): T {
        val pfd = try {
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            throw LecturaException(R.string.error_leer_archivo)
        }
        val renderer = try {
            PdfRenderer(pfd)
        } catch (e: SecurityException) {
            pfd.close()
            throw LecturaException(R.string.pdf_con_contrasena)
        } catch (e: Exception) {
            pfd.close()
            throw LecturaException(R.string.pdf_danado)
        }
        return try {
            uso(renderer)
        } finally {
            renderer.close()
            pfd.close()
        }
    }

    // ---------- Fotos ----------

    /** La foto con el lado largo de [LADO_OCR] px como mucho. */
    private fun imagenFoto(f: File): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, o)
        if (o.outWidth <= 0) throw LecturaException(R.string.error_no_imagen)
        var muestra = 1
        while (max(o.outWidth, o.outHeight) / (muestra * 2) >= LADO_OCR) muestra *= 2
        val leida = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = muestra })
            ?: throw LecturaException(R.string.error_no_imagen)
        return escalar(leida, LADO_OCR).also { if (it != leida) leida.recycle() }
    }

    private fun escalar(b: Bitmap, lado: Int): Bitmap {
        val l = max(b.width, b.height)
        if (l <= lado) return b
        val e = lado.toFloat() / l
        return Bitmap.createScaledBitmap(b, max(1, (b.width * e).roundToInt()), max(1, (b.height * e).roundToInt()), true)
    }

    private fun girar(b: Bitmap, giro: Int): Bitmap =
        Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(giro.toFloat()) }, true)

    // ---------- OCR ----------

    /** Copia el idioma español del OCR a los archivos de la app (una vez). Devuelve la carpeta para Tesseract. */
    private fun datosOcr(context: Context): File {
        val base = File(context.filesDir, "tesseract")
        val destino = File(base, "tessdata/spa.traineddata")
        if (!destino.exists()) {
            destino.parentFile?.mkdirs()
            // Se copia a un temporal y se renombra: una copia a medias nunca queda como buena
            val tmp = File(destino.parentFile, "spa.tmp")
            try {
                context.assets.open("tessdata/spa.traineddata").use { e -> tmp.outputStream().use { s -> e.copyTo(s) } }
            } catch (e: Exception) {
                tmp.delete()
                throw LecturaException(R.string.ocr_no_disponible)
            }
            if (!tmp.renameTo(destino)) throw LecturaException(R.string.ocr_no_disponible)
        }
        return base
    }

    private class Ocr(context: Context) : Closeable {
        private val tess = TessBaseAPI()

        init {
            if (!tess.init(datosOcr(context).absolutePath, "spa", TessBaseAPI.OEM_LSTM_ONLY)) {
                tess.recycle()
                throw LecturaException(R.string.ocr_no_disponible)
            }
            tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
        }

        /** Texto y número de palabras fiables (para saber si la imagen está derecha). */
        private fun reconocer(b: Bitmap): Pair<String, Int> {
            tess.setImage(b)
            val texto = tess.getUTF8Text() ?: ""
            var buenas = 0
            val it = tess.getResultIterator()
            if (it != null) {
                val nivel = TessBaseAPI.PageIteratorLevel.RIL_WORD
                try {
                    it.begin()
                    do {
                        val t = it.getUTF8Text(nivel)?.trim() ?: continue
                        if (it.confidence(nivel) >= 60 && t.count { c -> c.isLetter() } >= 3) buenas++
                    } while (it.next(nivel))
                } finally {
                    it.delete()
                }
            }
            tess.clear()
            return texto to buenas
        }

        /**
         * Texto de una imagen. Si casi nada se lee bien, se prueba girada (90°, 270° y 180°)
         * en pequeño y, si así se lee claramente mejor, se vuelve a leer entera girada.
         */
        fun leer(imagen: Bitmap): String {
            val (texto, buenas) = reconocer(imagen)
            if (buenas >= 12) return texto
            val pequena = escalar(imagen, LADO_PRUEBA_GIRO)
            var mejor = 0
            var mejores = buenas * (LADO_PRUEBA_GIRO.toFloat() / max(imagen.width, imagen.height)).coerceAtMost(1f)
            for (g in listOf(90, 270, 180)) {
                val girada = girar(pequena, g)
                val pt = reconocer(girada).second
                girada.recycle()
                if (pt > max(12f, mejores * 1.5f)) {
                    mejor = g
                    mejores = pt.toFloat()
                }
            }
            if (pequena != imagen) pequena.recycle()
            if (mejor == 0) return texto
            val girada = girar(imagen, mejor)
            return try {
                reconocer(girada).first
            } finally {
                girada.recycle()
            }
        }

        override fun close() = tess.recycle()
    }
}
