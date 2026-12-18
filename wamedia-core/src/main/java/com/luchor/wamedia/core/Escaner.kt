package com.luchor.wamedia.core

import android.os.Environment
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Recorre las carpetas Media de los perfiles y devuelve los archivos de [minimo] bytes o más.
 * Necesita que la app tenga acceso a los archivos (en Android 11+, «Acceso a todos los archivos").
 */
class Escaner(private val raizExterna: File = Environment.getExternalStorageDirectory()) {

    /** Carpetas Media que existen en este equipo para los perfiles dados. */
    fun raicesExistentes(perfiles: List<Perfil>): List<Pair<Perfil, File>> {
        val vistas = HashSet<String>()
        val r = ArrayList<Pair<Perfil, File>>()
        for (p in perfiles) for (rel in p.raices) {
            val f = File(raizExterna, rel)
            if (!f.isDirectory) continue
            val canon = try { f.canonicalPath } catch (e: Exception) { f.absolutePath }
            if (vistas.add(canon)) r.add(p to f)
        }
        return r
    }

    fun escanear(
        perfiles: List<Perfil>,
        minimo: Long,
        cancelado: AtomicBoolean,
        progreso: (archivos: Int, bytes: Long) -> Unit
    ): List<ArchivoMedia> {
        val salida = ArrayList<ArchivoMedia>()
        var bytes = 0L
        var ultimoAviso = 0L
        for ((perfil, raiz) in raicesExistentes(perfiles)) {
            val pila = ArrayDeque<File>()
            pila.addLast(raiz)
            while (pila.isNotEmpty()) {
                if (cancelado.get()) return salida
                val dir = pila.removeLast()
                val hijos = dir.listFiles() ?: continue
                for (f in hijos) {
                    if (f.isDirectory) { pila.addLast(f); continue }
                    if (f.name == ".nomedia") continue
                    val tam = f.length()
                    if (tam < minimo || tam <= 0) continue
                    val rel = f.absolutePath.removePrefix(raiz.absolutePath).trimStart('/')
                    val partes = rel.split('/')
                    val carpeta = if (partes.size > 1) partes[0] else ""
                    val carpetasInternas = partes.dropLast(1)
                    salida.add(
                        ArchivoMedia(
                            ruta = f.absolutePath,
                            tamanio = tam,
                            modificado = f.lastModified(),
                            tipo = ArchivoMedia.tipoDe(carpeta, f.name),
                            carpeta = carpeta,
                            enviado = carpetasInternas.any { it.equals("Sent", ignoreCase = true) },
                            privado = carpetasInternas.any { it.equals("Private", ignoreCase = true) },
                            perfil = perfil,
                            fechaNombre = ArchivoMedia.fechaDelNombre(f.name)
                        )
                    )
                    bytes += tam
                    val ahora = System.currentTimeMillis()
                    if (ahora - ultimoAviso > 250) { ultimoAviso = ahora; progreso(salida.size, bytes) }
                }
            }
        }
        progreso(salida.size, bytes)
        return salida
    }
}
