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

// Sincronización
const val SYNC_ACTIVA = "sync_activa"
const val SYNC_SERVIDOR = "sync_servidor"
const val SYNC_USUARIO = "sync_usuario"
const val SYNC_CLAVE_APP = "sync_clave_app"
const val SYNC_CONTRASENA = "sync_contrasena"
const val SYNC_MOVIL_ID = "sync_movil_id"
const val SYNC_MOVIL_NOMBRE = "sync_movil_nombre"
const val SYNC_SAL = "sync_sal"
const val SYNC_GENERACION = "sync_generacion"
const val SYNC_VISTOS = "sync_vistos"
const val SYNC_FIRMA_SUBIDA = "sync_firma_subida"
const val SYNC_ULTIMA_BIEN = "sync_ultima_bien"
const val SYNC_ERROR = "sync_error"
const val SYNC_ERROR_DESDE = "sync_error_desde"
const val SYNC_ERROR_NOTIFICADO = "sync_error_notificado"
const val SYNC_DESFASE = "sync_desfase"
const val SYNC_REEMPLAZO_PENDIENTE = "sync_reemplazo_pendiente"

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
