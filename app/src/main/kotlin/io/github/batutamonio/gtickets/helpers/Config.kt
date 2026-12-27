package io.github.batutamonio.gtickets.helpers

import android.content.Context
import org.fossify.commons.helpers.BaseConfig

class Config(context: Context) : BaseConfig(context) {
    companion object {
        fun newInstance(context: Context) = Config(context)
    }

    var ultimaPestana: Int
        get() = prefs.getInt(ULTIMA_PESTANA, TAB_COMPRAS)
        set(valor) = prefs.edit().putInt(ULTIMA_PESTANA, valor).apply()

    /** Momento de la última copia manual guardada bien (0 = nunca). */
    var ultimaCopiaManual: Long
        get() = prefs.getLong(ULTIMA_COPIA_MANUAL, 0L)
        set(valor) = prefs.edit().putLong(ULTIMA_COPIA_MANUAL, valor).apply()

    /** Carpeta de la copia automática (uri de árbol); vacía = desactivada. */
    var copiaAutoCarpeta: String
        get() = prefs.getString(COPIA_AUTO_CARPETA, "") ?: ""
        set(valor) = prefs.edit().putString(COPIA_AUTO_CARPETA, valor).apply()

    /** Momento de la última copia automática guardada bien (0 = ninguna). */
    var ultimaCopiaAuto: Long
        get() = prefs.getLong(ULTIMA_COPIA_AUTO, 0L)
        set(valor) = prefs.edit().putLong(ULTIMA_COPIA_AUTO, valor).apply()

    /** La última copia automática falló. */
    var copiaAutoError: Boolean
        get() = prefs.getBoolean(COPIA_AUTO_ERROR, false)
        set(valor) = prefs.edit().putBoolean(COPIA_AUTO_ERROR, valor).apply()

    // ---------- Sincronización ----------

    var syncActiva: Boolean
        get() = prefs.getBoolean(SYNC_ACTIVA, false)
        set(valor) = prefs.edit().putBoolean(SYNC_ACTIVA, valor).apply()

    var syncServidor: String
        get() = prefs.getString(SYNC_SERVIDOR, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_SERVIDOR, valor).apply()

    var syncUsuario: String
        get() = prefs.getString(SYNC_USUARIO, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_USUARIO, valor).apply()

    /** Contraseña de aplicación del servidor, cifrada con [Llavero]. */
    var syncClaveApp: String
        get() = prefs.getString(SYNC_CLAVE_APP, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_CLAVE_APP, valor).apply()

    /** Contraseña común de sincronización (cifra los datos), cifrada con [Llavero]. */
    var syncContrasena: String
        get() = prefs.getString(SYNC_CONTRASENA, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_CONTRASENA, valor).apply()

    /** Identificador de este móvil en el servidor (nuevo en cada activación). */
    var syncMovilId: String
        get() = prefs.getString(SYNC_MOVIL_ID, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_MOVIL_ID, valor).apply()

    var syncMovilNombre: String
        get() = prefs.getString(SYNC_MOVIL_NOMBRE, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_MOVIL_NOMBRE, valor).apply()

    /** Sal del cifrado de la sincronización (Base64), la misma en todos los móviles. */
    var syncSal: String
        get() = prefs.getString(SYNC_SAL, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_SAL, valor).apply()

    /** Generación de los datos del servidor: cambia al restaurar una copia con la sincronización activa. */
    var syncGeneracion: String
        get() = prefs.getString(SYNC_GENERACION, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_GENERACION, valor).apply()

    /** Archivo de cada móvil → firma con la que se fusionó por última vez (JSON). */
    var syncVistos: String
        get() = prefs.getString(SYNC_VISTOS, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_VISTOS, valor).apply()

    /** Firma de los datos subidos la última vez (si no cambian, no se vuelven a subir). */
    var syncFirmaSubida: String
        get() = prefs.getString(SYNC_FIRMA_SUBIDA, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_FIRMA_SUBIDA, valor).apply()

    var syncUltimaBien: Long
        get() = prefs.getLong(SYNC_ULTIMA_BIEN, 0L)
        set(valor) = prefs.edit().putLong(SYNC_ULTIMA_BIEN, valor).apply()

    /** Texto del último error (vacío si la última fue bien). */
    var syncError: String
        get() = prefs.getString(SYNC_ERROR, "") ?: ""
        set(valor) = prefs.edit().putString(SYNC_ERROR, valor).apply()

    /** Desde cuándo falla (0 si no falla). */
    var syncErrorDesde: Long
        get() = prefs.getLong(SYNC_ERROR_DESDE, 0L)
        set(valor) = prefs.edit().putLong(SYNC_ERROR_DESDE, valor).apply()

    var syncErrorNotificado: Boolean
        get() = prefs.getBoolean(SYNC_ERROR_NOTIFICADO, false)
        set(valor) = prefs.edit().putBoolean(SYNC_ERROR_NOTIFICADO, valor).apply()

    /** Diferencia entre el reloj del móvil y el del servidor en la última sincronización (ms, con signo). */
    var syncDesfase: Long
        get() = prefs.getLong(SYNC_DESFASE, 0L)
        set(valor) = prefs.edit().putLong(SYNC_DESFASE, valor).apply()

    /** Se restauró una copia y falta sustituir con ella los datos del servidor. */
    var syncReemplazoPendiente: Boolean
        get() = prefs.getBoolean(SYNC_REEMPLAZO_PENDIENTE, false)
        set(valor) = prefs.edit().putBoolean(SYNC_REEMPLAZO_PENDIENTE, valor).apply()

    /**
     * La primera vez: tema oscuro y verde de la librería, no los colores de Material You.
     * Después se respeta lo que el usuario elija en Personalizar colores.
     */
    fun aplicarTemaInicial() {
        if (prefs.getBoolean(TEMA_INICIAL, false)) return
        isSystemThemeEnabled = false
        prefs.edit().putBoolean(TEMA_INICIAL, true).apply()
    }
}
