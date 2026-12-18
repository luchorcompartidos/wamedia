package com.luchor.wamedia.core

import android.content.Context
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Agrupa los archivos con el mismo contenido: primero por tamaño, después por huella parcial
 * y al final por huella completa (solo los que siguen empatados). Lo calculado queda en [cache].
 */
object Duplicados {

    fun agrupar(
        archivos: List<ArchivoMedia>,
        cache: CacheHuellas?,
        cancelado: AtomicBoolean,
        progreso: (hechos: Int, total: Int) -> Unit
    ): List<GrupoDuplicado> {
        val candidatos = archivos.groupBy { it.tamanio }.values.filter { it.size >= 2 }
        val total = candidatos.sumOf { it.size }
        var hechos = 0
        var ultimoAviso = 0L
        val grupos = ArrayList<GrupoDuplicado>()

        for (mismoTam in candidatos) {
            if (cancelado.get()) break
            val tam = mismoTam[0].tamanio
            // 1) Huella parcial
            val porParcial = HashMap<String, MutableList<Pair<ArchivoMedia, String?>>>()
            for (a in mismoTam) {
                if (cancelado.get()) break
                val guardada = try { cache?.leer(a) } catch (e: Exception) { null }
                val p = guardada?.first ?: try { Huellas.parcial(File(a.ruta), tam) } catch (e: Exception) { null }
                hechos++
                if (p == null) continue
                porParcial.getOrPut(p) { ArrayList() }.add(a to guardada?.second)
                if (guardada?.first == null) try { cache?.guardar(a, p, null) } catch (e: Exception) { }
                val ahora = System.currentTimeMillis()
                if (ahora - ultimoAviso > 250) { ultimoAviso = ahora; progreso(hechos, total) }
            }
            // 2) Huella completa
            for ((parcial, lista) in porParcial) {
                if (lista.size < 2 || cancelado.get()) continue
                val porCompleta = HashMap<String, MutableList<ArchivoMedia>>()
                for ((a, guardadaCompleta) in lista) {
                    if (cancelado.get()) break
                    val k = when {
                        Huellas.parcialEsCompleta(tam) -> parcial
                        guardadaCompleta != null -> guardadaCompleta
                        else -> try {
                            Huellas.completa(File(a.ruta)).also { cache?.guardar(a, parcial, it) }
                        } catch (e: Exception) { null }
                    } ?: continue
                    a.huella = k
                    porCompleta.getOrPut(k) { ArrayList() }.add(a)
                }
                for ((k, iguales) in porCompleta) if (iguales.size >= 2) grupos.add(GrupoDuplicado(k, tam, iguales))
            }
        }
        progreso(hechos, total)
        return grupos.sortedByDescending { it.recuperable }
    }
}

/**
 * Punto de entrada del módulo: escanea y, si se pide, busca duplicados.
 * Correr fuera del hilo principal.
 */
class Inspector(ctx: Context, private val escaner: Escaner = Escaner()) {
    private val cache = CacheHuellas(ctx)

    fun inspeccionar(
        perfiles: List<Perfil>,
        minimo: Long,
        buscarDuplicados: Boolean,
        cancelado: AtomicBoolean,
        aviso: (etapa: Etapa, hechos: Int, total: Int, bytes: Long) -> Unit
    ): Resultado {
        val archivos = escaner.escanear(perfiles, minimo, cancelado) { n, b -> aviso(Etapa.ESCANEANDO, n, 0, b) }
        val grupos = if (buscarDuplicados && !cancelado.get()) {
            Duplicados.agrupar(archivos, cache, cancelado) { h, t -> aviso(Etapa.HUELLAS, h, t, 0) }
        } else emptyList()
        if (!cancelado.get()) try { cache.limpiar(archivos.mapTo(HashSet()) { it.ruta }) } catch (e: Exception) { }
        aviso(Etapa.LISTO, archivos.size, archivos.size, archivos.sumOf { it.tamanio })
        return Resultado(archivos.sortedByDescending { it.tamanio }, grupos, System.currentTimeMillis(), buscarDuplicados)
    }
}
