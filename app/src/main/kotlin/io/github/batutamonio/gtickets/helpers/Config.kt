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
