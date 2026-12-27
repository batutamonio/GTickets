package io.github.batutamonio.gtickets.helpers

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Guarda las contraseñas de la sincronización cifradas con una clave del Android Keystore,
 * que no sale del móvil. Si los ajustes llegan a otro móvil (copia de Google, cambio de
 * móvil), allí no se pueden descifrar y hay que volver a escribirlas.
 */
object Llavero {
    private const val ALIAS = "gtickets_sincronizacion"
    private const val PROVEEDOR = "AndroidKeyStore"

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance(PROVEEDOR).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVEEDOR)
        generador.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generador.generateKey()
    }

    /** Texto cifrado para guardar en los ajustes. Vacío si [texto] está vacío. */
    fun cifrar(texto: String): String {
        if (texto.isEmpty()) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, clave())
        val cifrado = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv + cifrado, Base64.NO_WRAP)
    }

    /** El texto guardado con [cifrar], o null si no hay o no se puede descifrar en este móvil. */
    fun descifrar(guardado: String): String? {
        if (guardado.isEmpty()) return null
        return try {
            val bytes = Base64.decode(guardado, Base64.NO_WRAP)
            if (bytes.size < 13) return null
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, bytes, 0, 12))
            String(c.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}
