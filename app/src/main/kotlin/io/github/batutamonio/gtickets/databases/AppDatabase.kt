package io.github.batutamonio.gtickets.databases

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import io.github.batutamonio.gtickets.models.Adjunto
import io.github.batutamonio.gtickets.models.Compra

@Dao
interface DatosDao {
    @Query("SELECT * FROM compras WHERE borrado = 0")
    fun compras(): List<Compra>

    @Query("SELECT * FROM adjuntos WHERE borrado = 0 AND compraUuid IN (SELECT uuid FROM compras WHERE borrado = 0)")
    fun adjuntos(): List<Adjunto>

    @Insert
    fun insertarCompra(compra: Compra)

    @Update
    fun actualizarCompra(compra: Compra)

    @Insert
    fun insertarAdjunto(adjunto: Adjunto)

    @Query("UPDATE compras SET borrado = 1, modificado = :momento WHERE uuid = :uuid")
    fun borrarCompra(uuid: String, momento: Long)

    /** Deshacer un borrado (solo si se hace enseguida, antes de que se eliminen los archivos). */
    @Query("UPDATE compras SET borrado = 0, modificado = :momento WHERE uuid = :uuid")
    fun recuperarCompra(uuid: String, momento: Long)

    @Query("UPDATE adjuntos SET borrado = 1, modificado = :momento WHERE uuid = :uuid")
    fun borrarAdjunto(uuid: String, momento: Long)

    /** Archivos de adjuntos borrados (o de compras borradas) antes de [limite]: se pueden eliminar del disco. */
    @Query(
        "SELECT a.archivo FROM adjuntos a LEFT JOIN compras c ON a.compraUuid = c.uuid " +
            "WHERE (a.borrado = 1 AND a.modificado < :limite) OR (c.borrado = 1 AND c.modificado < :limite)"
    )
    fun archivosCaducados(limite: Long): List<String>

    /** Todos los archivos que siguen en uso o en la papelera (para no borrarlos al limpiar huérfanos). */
    @Query("SELECT archivo FROM adjuntos")
    fun todosLosArchivos(): List<String>

    // ---------- Copias de seguridad ----------

    /** Todas las compras, también las borradas (las necesita la sincronización). */
    @Query("SELECT * FROM compras")
    fun todasCompras(): List<Compra>

    /** Todos los adjuntos, también los borrados. */
    @Query("SELECT * FROM adjuntos")
    fun todosAdjuntos(): List<Adjunto>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun ponerCompras(lista: List<Compra>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun ponerAdjuntos(lista: List<Adjunto>)

    @Query("DELETE FROM adjuntos")
    fun vaciarAdjuntos()

    @Query("DELETE FROM compras")
    fun vaciarCompras()
}

/**
 * Base de datos. Cada cambio de las tablas sube la versión y trae su Migration en [MIGRACIONES];
 * nunca se usa fallbackToDestructiveMigration, que borraría los datos.
 * 1: compras y adjuntos.
 */
@Database(entities = [Compra::class, Adjunto::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): DatosDao

    companion object {
        /** Versión actual de las tablas (la misma que en @Database): una copia con una versión mayor es de una app más nueva. */
        const val VERSION = 1

        private val MIGRACIONES = arrayOf<Migration>()

        /**
         * Abre una base de datos suelta (la de una copia), aplicándole las migraciones si es de
         * una versión anterior. En un solo archivo, sin -wal, para poder copiarlo. Cerrarla al terminar.
         */
        fun abrirArchivo(context: Context, archivo: java.io.File): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, archivo.absolutePath)
                .addMigrations(*MIGRACIONES)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .build()

        @Volatile
        private var instancia: AppDatabase? = null

        fun get(context: Context): AppDatabase {
            return instancia ?: synchronized(this) {
                instancia ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "gtickets.db")
                    .addMigrations(*MIGRACIONES)
                    .build()
                    .also { instancia = it }
            }
        }
    }
}
