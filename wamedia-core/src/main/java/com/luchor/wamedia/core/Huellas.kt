package com.luchor.wamedia.core

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Huellas de contenido (SHA-256). La parcial (tamaño + primeros y últimos 64 KB) descarta rápido
 * los que no son iguales; la completa confirma. Si el archivo entra entero en la parcial, la parcial ya es completa.
 */
object Huellas {
    const val BLOQUE = 64 * 1024

    fun parcial(f: File, tam: Long): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(tam.toString().toByteArray())
        RandomAccessFile(f, "r").use { raf ->
            val buf = ByteArray(BLOQUE)
            val n = raf.read(buf, 0, minOf(BLOQUE.toLong(), tam).toInt())
            if (n > 0) md.update(buf, 0, n)
            if (tam > 2L * BLOQUE) {
                raf.seek(tam - BLOQUE)
                val m = raf.read(buf, 0, BLOQUE)
                if (m > 0) md.update(buf, 0, m)
            } else if (tam > BLOQUE) {
                val m = raf.read(buf, 0, (tam - BLOQUE).toInt())
                if (m > 0) md.update(buf, 0, m)
            }
        }
        return hex(md.digest())
    }

    fun completa(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { ent ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = ent.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    fun parcialEsCompleta(tam: Long) = tam <= 2L * BLOQUE

    private fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) sb.append(String.format("%02x", x.toInt() and 0xff))
        return sb.toString()
    }
}

/**
 * Guarda las huellas ya calculadas (por ruta, tamaño y fecha) para que el próximo escaneo sea rápido.
 * Usa el SQLite de Android, sin librerías.
 */
class CacheHuellas(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "wamedia_huellas.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE h (ruta TEXT PRIMARY KEY, tam INTEGER, mod INTEGER, parcial TEXT, completa TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS h"); onCreate(db)
    }

    /** Huellas guardadas (parcial, completa) si el archivo no cambió; null si no hay o cambió. */
    fun leer(a: ArchivoMedia): Pair<String?, String?>? {
        readableDatabase.rawQuery(
            "SELECT tam, mod, parcial, completa FROM h WHERE ruta = ?", arrayOf(a.ruta)
        ).use { c ->
            if (!c.moveToFirst()) return null
            if (c.getLong(0) != a.tamanio || c.getLong(1) != a.modificado) return null
            val p = if (c.isNull(2)) null else c.getString(2)
            val k = if (c.isNull(3)) null else c.getString(3)
            return p to k
        }
    }

    fun guardar(a: ArchivoMedia, parcial: String?, completa: String?) {
        val v = ContentValues().apply {
            put("ruta", a.ruta); put("tam", a.tamanio); put("mod", a.modificado)
            put("parcial", parcial); put("completa", completa)
        }
        writableDatabase.insertWithOnConflict("h", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Borra las huellas de archivos que ya no existen. */
    fun limpiar(vigentes: Set<String>) {
        val db = writableDatabase
        val viejas = ArrayList<String>()
        db.rawQuery("SELECT ruta FROM h", null).use { c ->
            while (c.moveToNext()) { val r = c.getString(0); if (r !in vigentes) viejas.add(r) }
        }
        db.beginTransaction()
        try {
            for (r in viejas) db.delete("h", "ruta = ?", arrayOf(r))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
