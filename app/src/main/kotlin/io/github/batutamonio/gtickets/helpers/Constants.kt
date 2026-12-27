package io.github.batutamonio.gtickets.helpers

const val REPOSITORY_NAME = "GTickets"

// Pestañas de la pantalla principal
const val TAB_COMPRAS = 0
const val TAB_GARANTIAS = 1
const val TAB_TIENDAS = 2
const val NUM_PESTANAS = 3

// Extras de los Intent
const val EXTRA_COMPRA = "compra"
const val EXTRA_BORRADA = "borrada"

// Ajustes guardados
const val ULTIMA_PESTANA = "ultima_pestana"
const val TEMA_INICIAL = "tema_inicial"
const val ULTIMA_COPIA_MANUAL = "ultima_copia_manual"
const val COPIA_AUTO_CARPETA = "copia_auto_carpeta"
const val ULTIMA_COPIA_AUTO = "ultima_copia_auto"
const val COPIA_AUTO_ERROR = "copia_auto_error"

/** Garantía por defecto: la legal en España para compras desde 2022. */
const val GARANTIA_POR_DEFECTO = 36
const val GARANTIA_MAXIMA = 120

/** Tamaño máximo de cada archivo adjunto. */
const val MAX_ARCHIVO_BYTES = 25L * 1024 * 1024

/** Lado largo máximo de las fotos guardadas. */
const val MAX_LADO_FOTO = 2000

/** Días que se conservan los archivos de lo borrado antes de eliminarlos del todo. */
const val DIAS_PAPELERA = 30L

/** Importe máximo admitido, en céntimos (10 millones de euros). */
const val IMPORTE_MAXIMO = 1_000_000_000L
