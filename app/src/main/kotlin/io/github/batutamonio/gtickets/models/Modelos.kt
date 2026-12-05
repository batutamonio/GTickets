package io.github.batutamonio.gtickets.models

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.util.UUID

fun nuevoUuid() = UUID.randomUUID().toString()

fun ahora() = System.currentTimeMillis()

/**
 * Una compra (un ticket). La fecha va como «aaaa-mm-dd» y el importe en céntimos, para no
 * arrastrar errores de redondeo. Negativo = devolución o abono. Garantía en meses (0 = sin garantía).
 */
@Entity(tableName = "compras")
data class Compra(
    @PrimaryKey val uuid: String = nuevoUuid(),
    val articulo: String,
    val tienda: String,
    val fecha: String,
    val importe: Long,
    val marca: String = "",
    val modelo: String = "",
    val numSerie: String = "",
    val garantiaMeses: Int = 36,
    val notas: String = "",
    val creado: Long = ahora(),
    val modificado: Long = ahora(),
    val borrado: Boolean = false
) {
    val dia: LocalDate get() = LocalDate.parse(fecha)
}

/**
 * Archivo de una compra (foto o PDF). La app guarda su propia copia en files/adjuntos.
 * [hash]: SHA-256 del archivo original, para avisar si se adjunta dos veces el mismo.
 */
@Entity(tableName = "adjuntos", indices = [Index("compraUuid")])
data class Adjunto(
    @PrimaryKey val uuid: String = nuevoUuid(),
    val compraUuid: String,
    val nombre: String,
    val archivo: String,
    val tipo: String,
    val tamano: Long,
    val hash: String,
    val anadido: Long = ahora(),
    val modificado: Long = ahora(),
    val borrado: Boolean = false
) {
    val esPdf get() = tipo == TIPO_PDF
}

const val TIPO_PDF = "application/pdf"
const val TIPO_JPEG = "image/jpeg"

/** Copia en memoria de lo que no está borrado, para pintar las pantallas sin tocar la base de datos. */
data class Datos(
    val compras: List<Compra> = emptyList(),
    val adjuntos: List<Adjunto> = emptyList()
) {
    private val porUuid by lazy { compras.associateBy { it.uuid } }
    private val adjuntosPorCompra by lazy { adjuntos.groupBy { it.compraUuid } }

    fun compra(uuid: String?) = uuid?.let { porUuid[it] }

    fun adjuntosDe(compraUuid: String) = adjuntosPorCompra[compraUuid].orEmpty()

    /** Tiendas usadas con su número de compras, la más usada primero. */
    fun tiendas(): List<Pair<String, Int>> = compras.filter { it.tienda.isNotBlank() }
        .groupBy { it.tienda.trim() }
        .map { (t, l) -> t to l.size }
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
}
