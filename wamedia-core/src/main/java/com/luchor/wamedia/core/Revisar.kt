package com.luchor.wamedia.core

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Un archivo que se sacó de WhatsApp y espera en la carpeta «Revisar». */
class Movido(val original: String, val actual: String, val tamanio: Long, val fecha: Long) {
    val nombre: String get() = original.substringAfterLast('/')
}

/**
 * Carpeta de espera: los archivos se mueven acá (con la misma estructura de carpetas) en lugar
 * de borrarse. Se pueden restaurar a su lugar o borrar definitivamente. La carpeta lleva .nomedia
 * para que no aparezca en la galería. Mientras están acá, ya no ocupan lugar dentro de WhatsApp
 * ni entran en su copia de seguridad, pero siguen ocupando espacio en el teléfono.
 */
class Revisar(
    ctx: Context,
    val carpeta: File = File(Environment.getExternalStorageDirectory(), "WAMedia-Revisar"),
    private val raizExterna: File = Environment.getExternalStorageDirectory()
) {
    private val app = ctx.applicationContext
    private val archivoRegistro = File(app.filesDir, "revisar.json")
    private val lista = ArrayList<Movido>()

    init { cargar() }

    fun movidos(): List<Movido> = lista.toList()
    fun totalBytes(): Long = lista.sumOf { it.tamanio }

    @Synchronized
    fun mover(a: ArchivoMedia): Boolean {
        val origen = File(a.ruta)
        if (!origen.isFile) return false
        val rel = a.ruta.removePrefix(raizExterna.absolutePath).trimStart('/')
        var destino = File(carpeta, rel)
        var i = 1
        while (destino.exists()) { destino = File(carpeta, "$rel.$i"); i++ }
        asegurarCarpeta()
        destino.parentFile?.mkdirs()
        if (!moverArchivo(origen, destino)) return false
        lista.add(Movido(a.ruta, destino.absolutePath, a.tamanio, System.currentTimeMillis()))
        guardar()
        avisarGaleria(a.ruta)
        return true
    }

    @Synchronized
    fun restaurar(m: Movido): Boolean {
        val f = File(m.actual)
        val o = File(m.original)
        if (!f.isFile) { lista.remove(m); guardar(); return false }
        if (o.exists()) return false
        o.parentFile?.mkdirs()
        if (!moverArchivo(f, o)) return false
        lista.remove(m); guardar()
        avisarGaleria(m.original)
        return true
    }

    @Synchronized
    fun borrar(m: Movido): Boolean {
        val f = File(m.actual)
        val ok = !f.exists() || f.delete()
        if (ok) { lista.remove(m); guardar() }
        return ok
    }

    private fun asegurarCarpeta() {
        if (!carpeta.isDirectory) carpeta.mkdirs()
        val nm = File(carpeta, ".nomedia")
        if (!nm.exists()) try { nm.createNewFile() } catch (e: Exception) { }
    }

    private fun moverArchivo(de: File, a: File): Boolean {
        if (de.renameTo(a)) return true
        // Otro volumen o rename rechazado: copiar y borrar.
        return try {
            de.inputStream().use { i -> a.outputStream().use { o -> i.copyTo(o, 256 * 1024) } }
            a.setLastModified(de.lastModified())
            if (a.length() == de.length() && de.delete()) true else { a.delete(); false }
        } catch (e: Exception) { a.delete(); false }
    }

    private fun avisarGaleria(ruta: String) {
        try { MediaScannerConnection.scanFile(app, arrayOf(ruta), null, null) } catch (e: Exception) { }
    }

    private fun cargar() {
        lista.clear()
        try {
            if (!archivoRegistro.exists()) return
            val arr = JSONArray(archivoRegistro.readText())
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                lista.add(Movido(o.getString("o"), o.getString("a"), o.getLong("t"), o.getLong("f")))
            }
        } catch (e: Exception) { }
    }

    private fun guardar() {
        try {
            val arr = JSONArray()
            for (m in lista) arr.put(JSONObject().put("o", m.original).put("a", m.actual).put("t", m.tamanio).put("f", m.fecha))
            val tmp = File(archivoRegistro.path + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(archivoRegistro)
        } catch (e: Exception) { }
    }
}

/** Borrado definitivo directo (sin pasar por «Revisar»). */
object Borrado {
    fun borrar(ctx: Context, a: ArchivoMedia): Boolean {
        val f = File(a.ruta)
        val ok = !f.exists() || f.delete()
        if (ok) try { MediaScannerConnection.scanFile(ctx.applicationContext, arrayOf(a.ruta), null, null) } catch (e: Exception) { }
        return ok
    }
}
