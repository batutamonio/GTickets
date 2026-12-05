package io.github.batutamonio.gtickets.helpers

import java.time.LocalDate

/** Lo sacado de un ticket. Cada dato es null si no se ha encontrado. */
data class Leido(val tienda: String?, val fecha: LocalDate?, val importe: Long?)

/**
 * Saca la tienda, la fecha y el importe del texto de un ticket (leído de un PDF o con el OCR).
 * No usa nada de Android, para poder probarlo aparte.
 */
object Interprete {
    private val FECHA_PRIMERO_DIA = Regex("""(?<!\d)(\d{1,2})\s?[/\-.]\s?(\d{1,2})\s?[/\-.]\s?(\d{4}|\d{2})(?!\d)""")
    private val FECHA_ISO = Regex("""(?<!\d)(\d{4})[/\-.](\d{1,2})[/\-.](\d{1,2})(?!\d)""")
    private val FECHA_MES = Regex("""(?<!\d)(\d{1,2})\s*(?:de\s+)?(ene|feb|mar|abr|may|jun|jul|ago|sep|set|oct|nov|dic)[a-z]*\.?\s*(?:de\s+|[/\-]\s*)?(\d{4}|\d{2})(?!\d)""")
    private val MESES = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

    /** «349,00», «1.129,50», «1 129,50», «-14,99», «349.00». Siempre con dos decimales. */
    private val IMPORTE = Regex("""(?<![\d.,])([-−]\s?)?(\d{1,3}(?:[.\s]\d{3})+|\d+)\s?[,.]\s?(\d{2})(?![\d%]|[.,/]\d)""")

    /** Renglones donde «total» no es lo pagado. */
    private val NO_ES_TOTAL = Regex("""subtotal|sub total|total iva|iva total|total base|base imponible|total art|total unid|total uds|total dto|total descuento|total ahorro|ahorro total|total puntos""")

    /** Renglones con dinero que no es el precio (lo entregado y la vuelta). */
    private val NO_ES_PRECIO = Regex("""entregad|efectivo|cambio|devuelto|vuelta|pendiente|iva\b|base imp|puntos|saldo""")

    /** Renglones que no son el nombre de la tienda. */
    private val NO_ES_TIENDA = Regex("""factura|ticket|tique|simplificad|cif|nif|n\.i\.f|c\.i\.f|tel[eé.f:]|www\.|http|@|fecha|hora|caja|cajer|calle|c/|avda|avenida|^\W*$""")

    /**
     * [tiendas]: las ya usadas, para reconocerlas aunque estén escritas distinto (mayúsculas, tildes).
     * [hoy]: las fechas posteriores no valen, ni las de antes del año 2000.
     */
    fun extraer(texto: String, tiendas: List<String>, hoy: LocalDate): Leido {
        val lineas = texto.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return Leido(tienda(lineas, tiendas), fecha(lineas, hoy), importe(lineas))
    }

    // ---------- Tienda ----------

    private fun tienda(lineas: List<String>, tiendas: List<String>): String? {
        // Primero, una tienda ya usada que aparezca en el texto (la que salga antes)
        val todo = " " + lineas.joinToString(" ") { soloLetras(Formato.normalizar(it)) } + " "
        val conocida = tiendas
            .map { it to soloLetras(Formato.normalizar(it)) }
            .filter { (_, n) -> n.replace(" ", "").length >= 3 }
            .mapNotNull { (t, n) ->
                val pos = todo.indexOf(" $n ").takeIf { it >= 0 } ?: todo.replace(" ", "").indexOf(n.replace(" ", "")).takeIf { it >= 0 && n.length >= 5 }
                pos?.let { Triple(t, it, n.length) }
            }
            .sortedWith(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third })
            .firstOrNull()
        if (conocida != null) return conocida.first
        // Si no, la primera línea con pinta de nombre, entre las primeras del ticket
        for (l in lineas.take(6)) {
            val n = Formato.normalizar(l)
            if (NO_ES_TIENDA.containsMatchIn(n)) continue
            val letras = l.count { it.isLetter() }
            if (letras < 3 || letras < l.count { it.isDigit() }) continue
            if (FECHA_PRIMERO_DIA.containsMatchIn(l) || IMPORTE.containsMatchIn(l)) continue
            val limpio = l.trim { !it.isLetterOrDigit() }.replace(Regex("""\s+"""), " ").take(60).trim()
            if (limpio.length < 3) continue
            return if (limpio.none { it.isLowerCase() }) aNombre(limpio) else limpio
        }
        return null
    }

    private fun soloLetras(t: String) = t.replace(Regex("""[^a-z0-9ñ]+"""), " ").trim()

    /** «MEDIA MARKT» → «Media Markt». */
    private fun aNombre(t: String) = t.lowercase().split(" ").joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }

    // ---------- Fecha ----------

    private fun fecha(lineas: List<String>, hoy: LocalDate): LocalDate? {
        val minima = LocalDate.of(2000, 1, 1)
        for (l in lineas) {
            val n = Formato.normalizar(l)
            val candidatas = mutableListOf<Pair<Int, LocalDate?>>()
            FECHA_PRIMERO_DIA.findAll(n).forEach { m ->
                candidatas.add(m.range.first to dia(m.groupValues[3], m.groupValues[2], m.groupValues[1]))
            }
            FECHA_ISO.findAll(n).forEach { m ->
                candidatas.add(m.range.first to dia(m.groupValues[1], m.groupValues[2], m.groupValues[3]))
            }
            FECHA_MES.findAll(n).forEach { m ->
                candidatas.add(m.range.first to dia(m.groupValues[3], (MESES.indexOf(m.groupValues[2].replace("set", "sep")) + 1).toString(), m.groupValues[1]))
            }
            candidatas.sortedBy { it.first }.mapNotNull { it.second }
                .firstOrNull { !it.isBefore(minima) && !it.isAfter(hoy) }
                ?.let { return it }
        }
        return null
    }

    private fun dia(ano: String, mes: String, dia: String): LocalDate? {
        var a = ano.toIntOrNull() ?: return null
        if (ano.length == 2) a += 2000
        return try {
            LocalDate.of(a, mes.toInt(), dia.toInt())
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Importe ----------

    private fun importes(l: String): List<Long> = IMPORTE.findAll(l).mapNotNull { m ->
        val negativo = m.groupValues[1].isNotBlank()
        val enteros = m.groupValues[2].replace(".", "").replace(" ", "")
        val c = Formato.leerImporte("$enteros,${m.groupValues[3]}") ?: return@mapNotNull null
        if (negativo) -c else c
    }.toList()

    /**
     * El importe de los renglones con «total» (o el del renglón siguiente, si el OCR lo ha
     * separado). Si hay varios, el mayor en valor absoluto. Sin «total», el mayor del ticket,
     * sin contar lo entregado, la vuelta ni el IVA.
     */
    private fun importe(lineas: List<String>): Long? {
        val totales = mutableListOf<Long>()
        lineas.forEachIndexed { i, l ->
            val n = Formato.normalizar(l)
            if (!n.contains("total") || NO_ES_TOTAL.containsMatchIn(n)) return@forEachIndexed
            val aqui = importes(l)
            if (aqui.isNotEmpty()) totales.add(aqui.last())
            else lineas.getOrNull(i + 1)?.let { importes(it).firstOrNull() }?.let { totales.add(it) }
        }
        totales.maxByOrNull { kotlin.math.abs(it) }?.let { return it }
        return lineas.filter { !NO_ES_PRECIO.containsMatchIn(Formato.normalizar(it)) }
            .flatMap { importes(it) }
            .maxByOrNull { kotlin.math.abs(it) }
    }
}
