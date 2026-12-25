package com.luchor.wamedia.core

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

// ---------------------------------------------------------------------------------------------
// Copia de seguridad de WhatsApp «cifrada de extremo a extremo» (archivos .crypt15).
// Se abre con la clave de 64 dígitos que WhatsApp le da al usuario al activarla. Sin librerías.
// ---------------------------------------------------------------------------------------------

/** Por qué no se pudo leer una copia (la pantalla lo traduce a un mensaje). */
enum class FallaCopia { CLAVE_NO_ABRE, FORMATO_DESCONOCIDO, COPIA_ROTA, SIN_ESPACIO, CANCELADA }

class CopiaIlegible(val falla: FallaCopia, causa: Throwable? = null) : Exception(falla.name, causa)

/** La clave de 64 dígitos (hexadecimal: del 0 al 9 y de la a a la f). */
object Clave64 {
    const val LARGO = 64

    /**
     * Deja solo los dígitos: saca espacios, guiones y saltos de línea, y corrige la O por 0 y la L o la I
     * por 1 (la clave no usa esas letras). Lo que no puede ser de una clave queda como «?».
     */
    fun limpiar(texto: String): String {
        val sb = StringBuilder(LARGO)
        for (c in texto.lowercase(Locale.ROOT)) when {
            c in '0'..'9' || c in 'a'..'f' -> sb.append(c)
            c == 'o' -> sb.append('0')
            c == 'l' || c == 'i' -> sb.append('1')
            c.isWhitespace() || c == '-' || c == '\u200b' -> {}
            else -> sb.append('?')
        }
        return sb.toString()
    }

    fun esValida(limpia: String): Boolean = limpia.length == LARGO && '?' !in limpia

    fun aBytes(limpia: String): ByteArray =
        ByteArray(LARGO / 2) { limpia.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

object Cripto15 {
    private const val BLOQUE = 64 * 1024
    private val SQLITE = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** Prueba rápida (lee solo el principio): ¿la clave abre esta copia? */
    fun probar(copia: File, clave: ByteArray): Boolean {
        FileInputStream(copia).use { f ->
            val ent = try { abrir(f, clave) } catch (e: ZipException) { return false } catch (e: EOFException) { return false }
            return empiezaComoBase(ent)
        }
    }

    /** Descifra y descomprime [copia] en [destino], que queda como una base SQLite común. */
    fun descifrar(
        copia: File, clave: ByteArray, destino: File,
        cancelado: AtomicBoolean, progreso: (hechos: Long, total: Long) -> Unit
    ) {
        if (!probar(copia, clave)) throw CopiaIlegible(FallaCopia.CLAVE_NO_ABRE)
        val total = copia.length()
        var hechos = 0L
        val contada = object : InputStream() {
            val f = FileInputStream(copia)
            override fun read(): Int = f.read().also { if (it >= 0) hechos++ }
            override fun read(b: ByteArray, off: Int, len: Int): Int = f.read(b, off, len).also { if (it > 0) hechos += it }
            override fun close() = f.close()
        }
        contada.use {
            val ent = abrir(contada, clave)
            FileOutputStream(destino).use { sal ->
                val buf = ByteArray(BLOQUE)
                var ultimoAviso = 0L
                while (true) {
                    if (cancelado.get()) throw CopiaIlegible(FallaCopia.CANCELADA)
                    val n = try { ent.read(buf) } catch (e: IOException) { throw CopiaIlegible(FallaCopia.COPIA_ROTA, e) }
                    if (n < 0) break
                    try { sal.write(buf, 0, n) } catch (e: IOException) {
                        throw CopiaIlegible(FallaCopia.SIN_ESPACIO, e)
                    }
                    val ahora = System.currentTimeMillis()
                    if (ahora - ultimoAviso > 250) { ultimoAviso = ahora; progreso(hechos, total) }
                }
            }
        }
        progreso(total, total)
    }

    // ---------- Formato ----------

    /** Devuelve el contenido descifrado y descomprimido. */
    private fun abrir(archivo: InputStream, clave: ByteArray): InputStream {
        val base = BufferedInputStream(archivo, BLOQUE)
        val cabecera = leerCabecera(base)
        val aes = claveDeCifrado(clave)
        val claro = PushbackInputStream(Descifrado(base, aes, contadorInicial(aes, cabecera)), 4)
        val inicio = ByteArray(4)
        val n = leerTodo(claro, inicio)
        if (n < 4) throw EOFException()
        // Un ZIP es una copia incremental o de varios archivos: la clave sirve, pero no es la base de mensajes.
        if (inicio[0] == 'P'.code.toByte() && inicio[1] == 'K'.code.toByte() && inicio[2].toInt() == 3 && inicio[3].toInt() == 4) {
            throw CopiaIlegible(FallaCopia.FORMATO_DESCONOCIDO)
        }
        claro.unread(inicio, 0, n)
        return InflaterInputStream(claro, java.util.zip.Inflater(), BLOQUE)
    }

    private fun empiezaComoBase(ent: InputStream): Boolean {
        val b = ByteArray(SQLITE.size)
        val n = try { leerTodo(ent, b) } catch (e: IOException) { return false }
        return n == b.size && b.contentEquals(SQLITE)
    }

    private fun leerTodo(ent: InputStream, b: ByteArray): Int {
        var n = 0
        while (n < b.size) { val r = ent.read(b, n, b.size - n); if (r <= 0) break; n += r }
        return n
    }

    /**
     * Cabecera del archivo: largo + mensaje protobuf, y enseguida lo cifrado. Del mensaje interesa el IV
     * (campo 3, subcampo 1, 16 bytes). Deja [ent] parado donde empieza lo cifrado.
     */
    private fun leerCabecera(ent: BufferedInputStream): ByteArray {
        val b = ByteArray(1024)
        ent.mark(b.size + 1)
        val n = leerTodo(ent, b)
        // El largo es un varint; algunas herramientas escriben un byte de largo y un 0x01 suelto.
        val opciones = ArrayList<Pair<Int, Int>>()          // dónde empieza el mensaje, largo
        varint(b, 0, n)?.let { (largo, sigue) -> if (largo in 1..b.size.toLong()) opciones.add(sigue to largo.toInt()) }
        if (n > 2) {
            val uno = b[0].toInt() and 0xff
            opciones.add(1 to uno)
            if (b[1].toInt() == 1) opciones.add(2 to uno)
        }
        for ((desde, largo) in opciones) {
            val hasta = desde + largo
            if (largo <= 0 || hasta > n) continue
            val c15 = campo(b, desde, hasta, 3) ?: continue
            val iv = campo(b, c15.first, c15.second, 1) ?: continue
            if (iv.second - iv.first != 16) continue
            ent.reset()
            var saltar = hasta
            while (saltar > 0) { val s = ent.skip(saltar.toLong()).toInt(); if (s <= 0) break; saltar -= s }
            return b.copyOfRange(iv.first, iv.second)
        }
        throw CopiaIlegible(FallaCopia.FORMATO_DESCONOCIDO)
    }

    /** Lee un varint en [i]; devuelve (valor, posición siguiente) o null si no hay uno entero. */
    private fun varint(b: ByteArray, i: Int, hasta: Int): Pair<Long, Int>? {
        var v = 0L
        var k = i
        var corrimiento = 0
        while (k < hasta && corrimiento < 64) {
            val x = b[k++].toInt() and 0xff
            v = v or ((x and 0x7f).toLong() shl corrimiento)
            if (x and 0x80 == 0) return v to k
            corrimiento += 7
        }
        return null
    }

    /** Busca el campo [numero] (de los que llevan largo) en un mensaje protobuf; null si no está o el mensaje no cierra justo. */
    private fun campo(b: ByteArray, desde: Int, hasta: Int, numero: Long): Pair<Int, Int>? {
        var i = desde
        var hallado: Pair<Int, Int>? = null
        while (i < hasta) {
            val (etiqueta, s) = varint(b, i, hasta) ?: return null
            i = s
            when ((etiqueta and 7).toInt()) {
                0 -> i = (varint(b, i, hasta) ?: return null).second
                1 -> i += 8
                5 -> i += 4
                2 -> {
                    val (largo, d) = varint(b, i, hasta) ?: return null
                    if (largo < 0 || largo > hasta - d) return null
                    if (etiqueta ushr 3 == numero) hallado = d to d + largo.toInt()
                    i = d + largo.toInt()
                }
                else -> return null
            }
        }
        return if (i == hasta) hallado else null
    }

    // ---------- Cifrado ----------

    private fun hmac(clave: ByteArray, datos: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(clave, "HmacSHA256")); doFinal(datos) }

    /** WhatsApp no usa los 64 dígitos directamente: deriva de ellos la clave de la copia (HKDF con SHA-256). */
    private fun claveDeCifrado(raiz: ByteArray): ByteArray =
        hmac(hmac(ByteArray(32), raiz), "backup encryption".toByteArray(Charsets.US_ASCII) + 1.toByte())

    /** Contador inicial de AES-GCM para un IV de 16 bytes. */
    private fun contadorInicial(aes: ByteArray, iv: ByteArray): ByteArray {
        val h = Cipher.getInstance("AES/ECB/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(aes, "AES")); doFinal(ByteArray(16))
        }
        val x = multiplicar(iv, h)
        x[15] = (x[15].toInt() xor 0x80).toByte()           // largo del IV: 128 bits
        return multiplicar(x, h)
    }

    /** Producto en GF(2^128), como lo define GCM. */
    private fun multiplicar(x: ByteArray, y: ByteArray): ByteArray {
        var zAlto = 0L; var zBajo = 0L
        var vAlto = leerLong(y, 0); var vBajo = leerLong(y, 8)
        for (i in 0 until 128) {
            if ((x[i ushr 3].toInt() ushr (7 - (i and 7))) and 1 == 1) { zAlto = zAlto xor vAlto; zBajo = zBajo xor vBajo }
            val sale = vBajo and 1L
            vBajo = (vBajo ushr 1) or (vAlto shl 63)
            vAlto = vAlto ushr 1
            if (sale == 1L) vAlto = vAlto xor (0xE1L shl 56)
        }
        return ByteArray(16) { i -> ((if (i < 8) zAlto else zBajo) ushr (56 - 8 * (i and 7))).toByte() }
    }

    private fun leerLong(b: ByteArray, i: Int): Long {
        var v = 0L
        for (k in 0 until 8) v = (v shl 8) or (b[i + k].toLong() and 0xff)
        return v
    }

    /**
     * La copia usa AES-GCM, pero Android recién entrega lo descifrado al final y lo junta todo en memoria:
     * con una copia de cientos de MB la app se cae. Por eso se descifra por partes con AES-CTR y el mismo
     * contador de GCM. Que los datos están bien lo confirman la compresión (que trae su control) y el
     * encabezado de la base; los bytes de control del final del archivo se ignoran.
     */
    private class Descifrado(private val base: InputStream, aes: ByteArray, contador: ByteArray) : InputStream() {
        private val llave = SecretKeySpec(aes, "AES")
        private val cifra = Cipher.getInstance("AES/CTR/NoPadding")
        private val ctr = contador.copyOf()
        private val ent = ByteArray(BLOQUE)
        private val sal = ByteArray(BLOQUE + 32)
        private var pos = 0
        private var fin = 0
        private var quedan = 0L         // bloques hasta que el contador de 32 bits de GCM vuelve a cero

        init {
            val bajo = leerLong(ctr, 8) and 0xffffffffL
            iniciar((bajo + 1) and 0xffffffffL)             // el primer bloque de datos usa el contador + 1
        }

        /** GCM solo incrementa los últimos 32 bits, sin arrastrar al resto; CTR sí arrastra: se reinicia al dar la vuelta. */
        private fun iniciar(bajo: Long) {
            for (k in 0 until 4) ctr[12 + k] = (bajo ushr (24 - 8 * k)).toByte()
            cifra.init(Cipher.DECRYPT_MODE, llave, IvParameterSpec(ctr))
            quedan = 0x100000000L - bajo
        }

        private fun llenar(): Boolean {
            if (quedan == 0L) iniciar(0)
            val tope = minOf(ent.size.toLong(), quedan * 16).toInt()
            var n = 0
            while (n < tope) { val r = base.read(ent, n, tope - n); if (r <= 0) break; n += r }
            if (n == 0) return false
            quedan -= (n + 15) / 16
            fin = cifra.update(ent, 0, n, sal, 0)
            pos = 0
            return fin > 0
        }

        override fun read(): Int {
            if (pos >= fin && !llenar()) return -1
            return sal[pos++].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= fin && !llenar()) return -1
            val n = minOf(len, fin - pos)
            System.arraycopy(sal, pos, b, off, n)
            pos += n
            return n
        }
    }
}
