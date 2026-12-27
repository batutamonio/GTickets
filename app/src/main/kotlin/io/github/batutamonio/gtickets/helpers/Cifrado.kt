package io.github.batutamonio.gtickets.helpers

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** La contraseña no abre el archivo. */
class ContrasenaIncorrectaException : IOException()

/**
 * Cifrado de las copias con contraseña: AES-256-GCM con la clave sacada de la contraseña
 * (PBKDF2-SHA256). El archivo va en trozos de [TROZO] bytes, cada uno con su propia
 * comprobación, para no tener que cargar entera en memoria una copia con muchas fotos.
 * El último trozo va marcado: un archivo cortado se detecta en vez de restaurarse a medias.
 *
 * Formato: «GTICKET1» · iteraciones (4 bytes) · sal (16) · nonce base (12) ·
 * trozos [longitud (4, el bit alto marca el último) · datos cifrados].
 */
object Cifrado {
    val MAGIA = "GTICKET1".toByteArray(Charsets.US_ASCII)
    private const val ITERACIONES = 120_000
    private const val TROZO = 64 * 1024
    private const val ULTIMO = 0x80000000.toInt()

    fun esCifrado(cabecera: ByteArray) = cabecera.size >= MAGIA.size && cabecera.copyOf(MAGIA.size).contentEquals(MAGIA)

    /**
     * Claves ya calculadas (la sincronización cifra muchos archivos con la misma contraseña y la
     * misma sal: así PBKDF2 se calcula una sola vez). El nonce sigue siendo distinto en cada archivo.
     */
    private val calculadas = object : LinkedHashMap<String, SecretKeySpec>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SecretKeySpec>?) = size > 4
    }

    private fun clave(contrasena: String, sal: ByteArray, iteraciones: Int): SecretKeySpec {
        val id = iteraciones.toString() + ":" + sal.joinToString("") { "%02x".format(it) } + ":" + contrasena
        synchronized(calculadas) { calculadas[id]?.let { return it } }
        val calculada = calcular(contrasena, sal, iteraciones)
        synchronized(calculadas) { calculadas[id] = calculada }
        return calculada
    }

    private fun calcular(contrasena: String, sal: ByteArray, iteraciones: Int): SecretKeySpec {
        val spec = PBEKeySpec(contrasena.toCharArray(), sal, iteraciones, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    /** Nonce del trozo [n]: el base con los 4 últimos bytes mezclados con el número de trozo. */
    private fun nonce(base: ByteArray, n: Int): ByteArray {
        val r = base.copyOf()
        for (i in 0 until 4) r[8 + i] = (r[8 + i].toInt() xor (n ushr (24 - 8 * i))).toByte()
        return r
    }

    /** Datos asociados del trozo: número y si es el último, para que no se puedan reordenar ni cortar. */
    private fun asociados(n: Int, ultimo: Boolean) = ByteBuffer.allocate(5).putInt(n).put(if (ultimo) 1 else 0).array()

    /** Sal nueva al azar (16 bytes). */
    fun nuevaSal() = ByteArray(16).also { SecureRandom().nextBytes(it) }

    /**
     * Flujo que cifra lo que se escribe en [destino]. Al cerrarlo escribe el último trozo y cierra [destino].
     * Sin [salFija], cada archivo lleva una sal nueva al azar.
     */
    class Salida(private val destino: OutputStream, contrasena: String, salFija: ByteArray? = null) : OutputStream() {
        private val clave: SecretKeySpec
        private val base = ByteArray(12)
        private val buffer = ByteArray(TROZO)
        private var lleno = 0
        private var numero = 0
        private var cerrado = false

        init {
            val sal = salFija?.copyOf(16) ?: nuevaSal()
            SecureRandom().nextBytes(base)
            clave = clave(contrasena, sal, ITERACIONES)
            destino.write(MAGIA)
            destino.write(ByteBuffer.allocate(4).putInt(ITERACIONES).array())
            destino.write(sal)
            destino.write(base)
        }

        private fun volcar(ultimo: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, clave, GCMParameterSpec(128, nonce(base, numero)))
            c.updateAAD(asociados(numero, ultimo))
            val cifrado = c.doFinal(buffer, 0, lleno)
            destino.write(ByteBuffer.allocate(4).putInt(cifrado.size or (if (ultimo) ULTIMO else 0)).array())
            destino.write(cifrado)
            numero++
            lleno = 0
        }

        override fun write(b: Int) {
            if (lleno == TROZO) volcar(false)
            buffer[lleno++] = b.toByte()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var o = off
            var quedan = len
            while (quedan > 0) {
                if (lleno == TROZO) volcar(false)
                val n = minOf(quedan, TROZO - lleno)
                System.arraycopy(b, o, buffer, lleno, n)
                lleno += n
                o += n
                quedan -= n
            }
        }

        override fun flush() = destino.flush()

        override fun close() {
            if (cerrado) return
            cerrado = true
            try {
                volcar(true)
                destino.flush()
            } finally {
                destino.close()
            }
        }
    }

    /**
     * Flujo que descifra [origen] (ya leída la magia o no: se comprueba aquí). Si la contraseña
     * no vale, lanza [ContrasenaIncorrectaException] al leer el primer trozo.
     */
    class Entrada(origen: InputStream, contrasena: String) : InputStream() {
        private val entrada = DataInputStream(origen)
        private val clave: SecretKeySpec
        private val base = ByteArray(12)
        private var actual = ByteArray(0)
        private var pos = 0
        private var numero = 0
        private var terminado = false

        init {
            val magia = ByteArray(MAGIA.size)
            entrada.readFully(magia)
            if (!magia.contentEquals(MAGIA)) throw IOException("no cifrado")
            val iteraciones = entrada.readInt()
            if (iteraciones !in 1_000..10_000_000) throw IOException("cabecera")
            val sal = ByteArray(16)
            entrada.readFully(sal)
            entrada.readFully(base)
            clave = clave(contrasena, sal, iteraciones)
        }

        /** Lee y descifra el siguiente trozo. false si ya no hay más. */
        private fun siguiente(): Boolean {
            if (terminado) return false
            val cabecera = try {
                entrada.readInt()
            } catch (e: EOFException) {
                throw IOException("archivo cortado")
            }
            val ultimo = cabecera and ULTIMO != 0
            val largo = cabecera and ULTIMO.inv()
            if (largo < 16 || largo > TROZO + 16) throw IOException("trozo")
            val cifrado = ByteArray(largo)
            entrada.readFully(cifrado)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, clave, GCMParameterSpec(128, nonce(base, numero)))
            c.updateAAD(asociados(numero, ultimo))
            actual = try {
                c.doFinal(cifrado)
            } catch (e: AEADBadTagException) {
                // En el primer trozo es la contraseña; más adelante, el archivo está dañado
                if (numero == 0) throw ContrasenaIncorrectaException() else throw IOException("dañado")
            }
            pos = 0
            numero++
            if (ultimo) terminado = true
            return true
        }

        override fun read(): Int {
            while (pos >= actual.size) if (!siguiente()) return -1
            return actual[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= actual.size) if (!siguiente()) return -1
            val n = minOf(len, actual.size - pos)
            System.arraycopy(actual, pos, b, off, n)
            pos += n
            return n
        }

        override fun close() = entrada.close()
    }
}
