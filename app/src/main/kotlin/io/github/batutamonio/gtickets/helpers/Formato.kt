package io.github.batutamonio.gtickets.helpers

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

private val ES = Locale.forLanguageTag("es-ES")
private val FORMATO_EUROS = DecimalFormat("#,##0.00", DecimalFormatSymbols(ES))
private val MILES = Regex("""\d{1,3}(\.\d{3})+""")
private val NUMERO = Regex("""\d+(\.\d{1,2})?""")

/** Textos de importes, fechas y búsquedas. */
object Formato {
    /** «1.129,00 €», «−14,99 €». */
    fun euros(centimos: Long): String {
        val texto = synchronized(FORMATO_EUROS) { FORMATO_EUROS.format(abs(centimos) / 100.0) }
        return (if (centimos < 0) "−" else "") + texto + " €"
    }

    /** Importe para el campo de edición: «1129,5» → «1129,50». */
    fun importeEditable(centimos: Long): String {
        val signo = if (centimos < 0) "-" else ""
        val a = abs(centimos)
        return "$signo${a / 100},${(a % 100).toString().padStart(2, '0')}"
    }

    /**
     * Lee un importe escrito a mano: «649», «649,9», «1.129,50», «1129.5», «-14,99».
     * Un punto seguido de grupos de tres cifras es separador de miles («1.129»); si no, es decimal.
     * Devuelve céntimos, o null si no es un importe válido (más de dos decimales, letras, demasiado grande).
     */
    fun leerImporte(texto: String): Long? {
        var t = texto.trim().replace(" ", "").replace("€", "").replace('−', '-')
        if (t.isEmpty()) return null
        val negativo = t.startsWith("-")
        if (negativo || t.startsWith("+")) t = t.substring(1)
        if (t.isEmpty()) return null
        t = when {
            t.contains(',') -> t.replace(".", "").replace(',', '.')
            MILES.matches(t) -> t.replace(".", "")
            else -> t
        }
        if (!NUMERO.matches(t)) return null
        val partes = t.split('.')
        val enteros = partes[0].toLongOrNull() ?: return null
        if (enteros > IMPORTE_MAXIMO / 100) return null
        val decimales = partes.getOrNull(1)?.padEnd(2, '0')?.toLongOrNull() ?: 0L
        val total = enteros * 100 + decimales
        if (total > IMPORTE_MAXIMO) return null
        return if (negativo) -total else total
    }

    /** «12/03/2025» */
    fun fecha(dia: LocalDate) =
        "${dia.dayOfMonth.toString().padStart(2, '0')}/${dia.monthValue.toString().padStart(2, '0')}/${dia.year}"

    /** «27/12/2026 10:40» */
    fun momento(milis: Long): String {
        val m = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(milis), java.time.ZoneId.systemDefault())
        return fecha(m.toLocalDate()) + " " + "%02d:%02d".format(m.hour, m.minute)
    }

    /** Texto sin tildes y en minúsculas, para buscar y comparar tiendas. */
    fun normalizar(texto: String): String =
        Normalizer.normalize(texto, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(ES).trim()
}

/** Estado de la garantía de una compra en una fecha. */
data class EstadoGarantia(
    /** Último día cubierto, o null si no tiene garantía. */
    val fin: LocalDate?,
    val vigente: Boolean,
    /** Meses completos que quedan (si está vigente). */
    val mesesQuedan: Int,
    /** Días que quedan (si está vigente). */
    val diasQuedan: Long,
    /** Parte ya pasada, de 0 a 1 (para la barra de la ficha). */
    val pasado: Float
)

object Garantia {
    /** Fin de la garantía: la fecha de compra más los meses. */
    fun fin(compra: LocalDate, meses: Int): LocalDate? = if (meses <= 0) null else compra.plusMonths(meses.toLong())

    fun estado(compra: LocalDate, meses: Int, hoy: LocalDate = LocalDate.now()): EstadoGarantia {
        val fin = fin(compra, meses) ?: return EstadoGarantia(null, false, 0, 0, 0f)
        val vigente = !hoy.isAfter(fin)
        val total = ChronoUnit.DAYS.between(compra, fin).coerceAtLeast(1)
        val pasados = ChronoUnit.DAYS.between(compra, hoy).coerceIn(0, total)
        return EstadoGarantia(
            fin = fin,
            vigente = vigente,
            mesesQuedan = if (vigente) Period.between(hoy, fin).toTotalMonths().toInt() else 0,
            diasQuedan = if (vigente) ChronoUnit.DAYS.between(hoy, fin) else 0,
            pasado = pasados.toFloat() / total
        )
    }
}
