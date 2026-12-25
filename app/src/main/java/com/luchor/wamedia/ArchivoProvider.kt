package com.luchor.wamedia

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.util.Locale

/**
 * Le presta un archivo a la app elegida en «Abrir con…» cuando Android no le da una dirección propia (puede
 * pasar en las carpetas ocultas de WhatsApp: notas de voz, «Private», enviados). Es de solo lectura y no está
 * exportado: cada app ve únicamente el archivo que se le mandó a abrir.
 */
class ArchivoProvider : ContentProvider() {
    override fun onCreate() = true

    private fun archivo(uri: Uri): File {
        val f = File(uri.path ?: "").canonicalFile
        val raiz = Environment.getExternalStorageDirectory().canonicalPath + "/"
        if (!f.path.startsWith(raiz) || !f.isFile) throw FileNotFoundException(uri.toString())
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Solo lectura")
        return ParcelFileDescriptor.open(archivo(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = tipoMime(uri.lastPathSegment ?: "")

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, orden: String?): Cursor {
        val f = archivo(uri)
        val columnas = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columnas, 1).apply {
            addRow(columnas.map { if (it == OpenableColumns.DISPLAY_NAME) f.name else if (it == OpenableColumns.SIZE) f.length() else null })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        fun direccion(ctx: Context, ruta: String): Uri =
            Uri.Builder().scheme("content").authority(ctx.packageName + ".archivos").path(ruta).build()

        fun tipoMime(nombre: String): String {
            val ext = nombre.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext == "opus") return "audio/ogg"            // notas de voz
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }
    }
}
