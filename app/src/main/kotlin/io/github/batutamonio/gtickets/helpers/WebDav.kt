package io.github.batutamonio.gtickets.helpers

import android.util.Xml
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Respuesta de error del servidor ([codigo] HTTP). 401/403: usuario o contraseña de aplicación. */
class WebDavException(val codigo: Int) : IOException("HTTP $codigo") {
    val credenciales get() = codigo == 401 || codigo == 403
    val sinEspacio get() = codigo == 507
}

/** Archivo o carpeta de un listado. [firma] cambia cuando cambia el archivo. */
data class EntradaDav(val nombre: String, val carpeta: Boolean, val tamano: Long, val modificado: String, val etag: String) {
    val firma get() = etag.ifEmpty { "$modificado|$tamano" }
}

/**
 * Cliente WebDAV mínimo (listar, crear carpeta, bajar, subir, mover, borrar) para la
 * sincronización. [base] es la dirección del servidor; las rutas van relativas a ella.
 * Todo es bloqueante: llamar fuera del hilo principal.
 */
class WebDav(base: String, usuario: String, claveApp: String) {
    private val raiz: HttpUrl = (base.trim().trimEnd('/') + "/").toHttpUrlOrNull() ?: throw IllegalArgumentException("dirección")
    private val autorizacion = Credentials.basic(usuario.trim(), claveApp, Charsets.UTF_8)
    private val cliente = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    /** Hora del servidor (cabecera Date) de la última respuesta, en milisegundos; 0 si no la dio. */
    @Volatile
    var horaServidor = 0L
        private set

    /** Momento (reloj del móvil) en que llegó esa respuesta. */
    @Volatile
    var horaLocal = 0L
        private set

    private fun url(ruta: String): HttpUrl {
        val b = raiz.newBuilder()
        ruta.split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        return b.build()
    }

    private fun peticion(ruta: String) = Request.Builder().url(url(ruta)).header("Authorization", autorizacion)

    private fun ejecutar(r: Request): Response {
        val respuesta = cliente.newCall(r).execute()
        respuesta.headers.getDate("Date")?.let {
            horaServidor = it.time
            horaLocal = System.currentTimeMillis()
        }
        return respuesta
    }

    /** Ejecuta y cierra; devuelve el código si es uno de [validos], si no lanza [WebDavException]. */
    private fun simple(r: Request, vararg validos: Int): Int {
        ejecutar(r).use { resp ->
            if (resp.isSuccessful || resp.code in validos) return resp.code
            throw WebDavException(resp.code)
        }
    }

    /**
     * Contenido de una carpeta (sin ella misma), o null si no existe. Con [profundidad] 0 solo
     * comprueba que la ruta existe y que el usuario y la contraseña valen.
     */
    fun listar(ruta: String, profundidad: Int = 1): List<EntradaDav>? {
        val cuerpo = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>"""
        val r = peticion(ruta)
            .header("Depth", profundidad.toString())
            .method("PROPFIND", cuerpo.toRequestBody(XML))
            .build()
        ejecutar(r).use { resp ->
            if (resp.code == 404) return null
            if (resp.code != 207 && !resp.isSuccessful) throw WebDavException(resp.code)
            val texto = resp.body?.string() ?: ""
            val propia = decodificar(url(ruta).encodedPath).trimEnd('/')
            return leerListado(texto).filter { decodificar(rutaDe(it.first)).trimEnd('/') != propia }.map { it.second }
        }
    }

    /** Crea la carpeta si no existe. */
    fun crearCarpeta(ruta: String) {
        // 405: ya existe
        simple(peticion(ruta).method("MKCOL", null).build(), 405)
    }

    /** Baja el archivo a [destino]. Lanza [WebDavException] 404 si no existe. */
    fun bajar(ruta: String, destino: File) {
        ejecutar(peticion(ruta).get().build()).use { resp ->
            if (!resp.isSuccessful) throw WebDavException(resp.code)
            val cuerpo = resp.body ?: throw IOException("sin cuerpo")
            destino.outputStream().use { salida -> cuerpo.byteStream().use { it.copyTo(salida, 64 * 1024) } }
        }
    }

    /** Texto de un archivo pequeño, o null si no existe. */
    fun leerTexto(ruta: String): String? {
        ejecutar(peticion(ruta).get().build()).use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw WebDavException(resp.code)
            return resp.body?.string() ?: ""
        }
    }

    private fun subir(ruta: String, cuerpo: RequestBody) {
        simple(peticion(ruta).put(cuerpo).build())
    }

    fun borrar(ruta: String) {
        simple(peticion(ruta).delete().build(), 404)
    }

    /** Mueve (renombra) sustituyendo el destino. Si el servidor no deja sustituir, borra el destino y lo vuelve a intentar. */
    fun mover(desde: String, hasta: String) {
        fun moverUnaVez() = ejecutar(
            peticion(desde)
                .header("Destination", url(hasta).toString())
                .header("Overwrite", "T")
                .method("MOVE", null)
                .build()
        ).use { it.code }
        val codigo = moverUnaVez()
        if (codigo in 200..299) return
        if (codigo == 401 || codigo == 403 || codigo == 404 || codigo == 507) throw WebDavException(codigo)
        borrar(hasta)
        val otra = moverUnaVez()
        if (otra !in 200..299) throw WebDavException(otra)
    }

    /**
     * Sube con un nombre temporal y luego lo mueve a [ruta]: quien lea a la vez nunca ve un
     * archivo a medio subir. [prefijo] identifica los temporales de este móvil para limpiarlos.
     */
    fun subirSeguro(ruta: String, archivo: File, prefijo: String) {
        subirCuerpoSeguro(ruta, archivo.asRequestBody(BINARIO), prefijo)
    }

    fun subirTextoSeguro(ruta: String, texto: String, prefijo: String) {
        subirCuerpoSeguro(ruta, texto.toRequestBody(JSON), prefijo)
    }

    private fun subirCuerpoSeguro(ruta: String, cuerpo: RequestBody, prefijo: String) {
        val carpeta = ruta.substringBeforeLast('/', "")
        val temporal = (if (carpeta.isEmpty()) "" else "$carpeta/") + prefijo + UUID.randomUUID() + ".tmp"
        try {
            subir(temporal, cuerpo)
            mover(temporal, ruta)
        } catch (e: Exception) {
            runCatching { borrar(temporal) }
            throw e
        }
    }

    // ---------- Respuesta de PROPFIND ----------

    /** (href, entrada) de cada respuesta. */
    private fun leerListado(xml: String): List<Pair<String, EntradaDav>> {
        val lista = ArrayList<Pair<String, EntradaDav>>()
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        p.setInput(xml.reader())
        var href = ""
        var carpeta = false
        var tamano = 0L
        var modificado = ""
        var etag = ""
        var dentro = false
        var texto = StringBuilder()
        while (true) {
            when (p.next()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.START_TAG -> {
                    texto = StringBuilder()
                    when (p.name) {
                        "response" -> {
                            dentro = true
                            href = ""
                            carpeta = false
                            tamano = 0L
                            modificado = ""
                            etag = ""
                        }
                        "collection" -> if (dentro) carpeta = true
                    }
                }
                XmlPullParser.TEXT -> texto.append(p.text)
                XmlPullParser.END_TAG -> {
                    val t = texto.toString().trim()
                    when (p.name) {
                        "href" -> href = t
                        "getcontentlength" -> tamano = t.toLongOrNull() ?: 0L
                        "getlastmodified" -> modificado = t
                        "getetag" -> etag = t
                        "response" -> {
                            dentro = false
                            val nombre = decodificar(rutaDe(href)).trimEnd('/').substringAfterLast('/')
                            if (href.isNotEmpty()) lista.add(href to EntradaDav(nombre, carpeta, tamano, modificado, etag))
                        }
                    }
                    texto = StringBuilder()
                }
            }
        }
        return lista
    }

    /** La ruta de un href, venga como dirección completa o solo como ruta. */
    private fun rutaDe(href: String): String =
        if (href.startsWith("http://") || href.startsWith("https://")) href.toHttpUrlOrNull()?.encodedPath ?: href else href

    private fun decodificar(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) {
        s
    }

    companion object {
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val BINARIO = "application/octet-stream".toMediaType()
    }
}
