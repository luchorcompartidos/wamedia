package com.luchor.wamedia.core

import java.text.SimpleDateFormat
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Modelo del módulo: qué carpetas se revisan (perfiles) y qué se sabe de cada archivo.
// Sin pantallas ni dependencias de la app: cualquier app puede usarlo.
// ---------------------------------------------------------------------------------------------

enum class Tipo(val etiqueta: String) {
    IMAGEN("Imágenes"), VIDEO("Videos"), AUDIO("Audios"), NOTA_VOZ("Notas de voz"),
    DOCUMENTO("Documentos"), STICKER("Stickers"), GIF("GIF"), ESTADO("Estados"), OTRO("Otros")
}

/**
 * Un origen a revisar. [raices] son rutas relativas a la memoria interna (/sdcard).
 * Para usar el motor con otras carpetas alcanza con armar otro Perfil. [paquete] es la app de la que son.
 */
data class Perfil(val id: String, val nombre: String, val raices: List<String>, val paquete: String? = null)

object Perfiles {
    val WHATSAPP = Perfil(
        "wa", "WhatsApp",
        listOf("Android/media/com.whatsapp/WhatsApp/Media", "WhatsApp/Media"), "com.whatsapp"
    )
    val BUSINESS = Perfil(
        "w4b", "WhatsApp Business",
        listOf("Android/media/com.whatsapp.w4b/WhatsApp Business/Media", "WhatsApp Business/Media"), "com.whatsapp.w4b"
    )
    val TODOS = listOf(WHATSAPP, BUSINESS)
}

class ArchivoMedia(
    val ruta: String,
    val tamanio: Long,
    val modificado: Long,
    val tipo: Tipo,
    /** Primera carpeta dentro de Media (ej. «WhatsApp Video»). */
    val carpeta: String,
    /** Está en una subcarpeta «Sent» (lo enviaste vos). */
    val enviado: Boolean,
    /** Está en una subcarpeta «Private» (oculta de la galería). */
    val privado: Boolean,
    val perfil: Perfil,
    /** Fecha que WhatsApp pone en el nombre (IMG-20261201-WA0005.jpg), o null. */
    val fechaNombre: Long?
) {
    val nombre: String get() = ruta.substringAfterLast('/')
    /** Ruta dentro de la carpeta Media (ej. «WhatsApp Video/Sent/VID-….mp4»). */
    val relativa: String get() = ruta.substringAfter("/Media/", nombre)
    /** Huella completa (SHA-256) si se calculó al buscar duplicados. */
    var huella: String? = null

    companion object {
        private val RX_FECHA = Regex("-(\\d{8})-WA")

        fun fechaDelNombre(nombre: String): Long? {
            val m = RX_FECHA.find(nombre) ?: return null
            return try {
                SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }.parse(m.groupValues[1])?.time
            } catch (e: Exception) { null }
        }

        fun tipoDe(carpeta: String, nombre: String): Tipo {
            val c = carpeta.lowercase(Locale.ROOT)
            return when {
                c.contains("voice") -> Tipo.NOTA_VOZ
                c.contains("statuses") -> Tipo.ESTADO
                c.contains("sticker") -> Tipo.STICKER
                c.contains("gif") -> Tipo.GIF
                c.contains("image") -> Tipo.IMAGEN
                c.contains("video") -> Tipo.VIDEO
                c.contains("audio") -> Tipo.AUDIO
                c.contains("document") -> Tipo.DOCUMENTO
                else -> tipoPorExtension(nombre)
            }
        }

        private fun tipoPorExtension(nombre: String): Tipo = when (nombre.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "jpg", "jpeg", "png", "webp", "heic" -> Tipo.IMAGEN
            "mp4", "3gp", "mkv", "mov", "webm" -> Tipo.VIDEO
            "opus", "ogg", "m4a", "mp3", "aac", "amr" -> Tipo.AUDIO
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "zip", "rar", "apk" -> Tipo.DOCUMENTO
            else -> Tipo.OTRO
        }
    }
}

/** Archivos con el mismo contenido (misma huella), en distintos lugares. */
class GrupoDuplicado(val huella: String, val tamanio: Long, val archivos: List<ArchivoMedia>) {
    /** Espacio que se libera dejando una sola copia. */
    val recuperable: Long get() = tamanio * (archivos.size - 1)

    /** Copia sugerida para conservar: la recibida (no «Sent»), no privada y más vieja. */
    fun sugerirConservar(): ArchivoMedia =
        archivos.sortedWith(compareBy<ArchivoMedia>({ it.enviado }, { it.privado }, { it.modificado })).first()
}

class Resultado(
    val archivos: List<ArchivoMedia>,
    val grupos: List<GrupoDuplicado>,
    val fecha: Long,
    val duplicadosBuscados: Boolean
) {
    val total: Long get() = archivos.sumOf { it.tamanio }
    val enviados: Long get() = archivos.filter { it.enviado }.sumOf { it.tamanio }
    val recuperable: Long get() = grupos.sumOf { it.recuperable }

    /** Cantidad y bytes por tipo, de mayor a menor. */
    fun porTipo(): List<Triple<Tipo, Int, Long>> =
        archivos.groupBy { it.tipo }
            .map { (t, l) -> Triple(t, l.size, l.sumOf { it.tamanio }) }
            .sortedByDescending { it.third }

    /** Copia sin los archivos indicados (por ejemplo, después de moverlos o borrarlos). */
    fun sin(rutas: Set<String>): Resultado {
        val quedan = archivos.filter { it.ruta !in rutas }
        val gr = grupos.mapNotNull { g ->
            val l = g.archivos.filter { it.ruta !in rutas }
            if (l.size >= 2) GrupoDuplicado(g.huella, g.tamanio, l) else null
        }.sortedByDescending { it.recuperable }
        return Resultado(quedan, gr, fecha, duplicadosBuscados)
    }
}

/**
 * Punto de extensión para saber en qué chats aparece un archivo. Hoy lo cumple [IndiceChats] (copia de
 * seguridad con clave); otra opción sería leer exportaciones de chat.
 */
interface ProveedorDeChats {
    val nombre: String
    fun usosDe(archivo: ArchivoMedia): List<Uso>
}

/** Etapas que informa el inspector mientras trabaja. */
enum class Etapa { ESCANEANDO, HUELLAS, LISTO }
