package io.github.batutamonio.gtickets.helpers

import io.github.batutamonio.gtickets.models.Compra
import java.io.OutputStream
import kotlin.math.abs

/**
 * Exportación de las compras a CSV para Excel: separador «;», coma decimal, fechas dd/mm/aaaa,
 * UTF-8 con BOM y saltos de línea de Windows. Los adjuntos no van (para eso está la copia).
 */
object Csv {
    private const val SEP = ';'

    val CABECERA = listOf("Artículo", "Tienda", "Fecha", "Importe", "Marca", "Modelo", "Nº de serie", "Garantía hasta", "Notas")

    /** Entre comillas si lleva «;», comillas, saltos de línea o espacios al principio o al final. */
    fun celda(texto: String): String {
        val necesita = texto.any { it == SEP || it == '"' || it == '\n' || it == '\r' } || texto.startsWith(" ") || texto.endsWith(" ")
        return if (necesita) "\"" + texto.replace("\"", "\"\"") + "\"" else texto
    }

    /** «1129,50», «-14,99»: sin separador de miles, para que Excel lo lea como número. */
    fun importe(centimos: Long): String {
        val a = abs(centimos)
        return (if (centimos < 0) "-" else "") + "${a / 100},${(a % 100).toString().padStart(2, '0')}"
    }

    /** Filas de las compras, de la más antigua a la más reciente, con la cabecera. */
    fun filas(compras: List<Compra>): List<List<String>> =
        listOf(CABECERA) + compras.sortedWith(compareBy<Compra> { it.fecha }.thenBy { it.creado }).map { c ->
            val fin = if (c.garantiaMeses > 0) Garantia.fin(c.dia, c.garantiaMeses)?.let { Formato.fecha(it) } ?: "" else ""
            listOf(c.articulo, c.tienda, Formato.fecha(c.dia), importe(c.importe), c.marca, c.modelo, c.numSerie, fin, c.notas)
        }

    /** Escribe [compras] en [salida] y la cierra. Devuelve cuántas compras. */
    fun exportar(compras: List<Compra>, salida: OutputStream): Int {
        val filas = filas(compras)
        salida.use { s ->
            s.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            val texto = StringBuilder()
            for (f in filas) {
                texto.append(f.joinToString(SEP.toString()) { celda(it) }).append("\r\n")
                if (texto.length > 64 * 1024) {
                    s.write(texto.toString().toByteArray(Charsets.UTF_8))
                    texto.setLength(0)
                }
            }
            s.write(texto.toString().toByteArray(Charsets.UTF_8))
        }
        return filas.size - 1
    }
}
