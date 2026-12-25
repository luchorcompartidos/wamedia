package com.luchor.wamedia

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.LruCache
import android.util.Size
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.luchor.wamedia.core.ArchivoMedia
import com.luchor.wamedia.core.BaseChats
import com.luchor.wamedia.core.IndiceChats
import com.luchor.wamedia.core.Perfiles
import com.luchor.wamedia.core.PorChat
import com.luchor.wamedia.core.Resultado
import com.luchor.wamedia.core.Revisar
import com.luchor.wamedia.core.Tipo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

// ---------------------------------------------------------------------------------------------
// Formatos
// ---------------------------------------------------------------------------------------------
val ES: Locale = Locale("es", "AR")
private const val GB = 1073741824.0
private const val MB = 1048576.0
const val REPO = "luchorcompartidos/wamedia"

fun fmtBytes(b: Long): String {
    val a = Math.abs(b)
    return when {
        a >= GB * 0.95 -> String.format(ES, "%.1f GB", a / GB)
        a >= MB * 0.95 -> String.format(ES, "%.0f MB", a / MB)
        a >= 1024 -> String.format(ES, "%.0f KB", a / 1024.0)
        else -> "$a B"
    }
}

fun fmtFecha(t: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", ES).format(Date(t))
fun fmtDia(t: Long): String = SimpleDateFormat("dd/MM/yyyy", ES).format(Date(t))

fun versionApp(ctx: Context): String = try {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
} catch (e: Exception) { "?" }

/** Línea de detalle de un archivo: tamaño · tipo · enviado/recibido · fecha · app. */
fun detalle(a: ArchivoMedia, fecha: String = fmtDia(a.fechaNombre ?: a.modificado), mio: Boolean = a.enviado): String {
    val partes = ArrayList<String>()
    partes.add(fmtBytes(a.tamanio))
    partes.add(a.tipo.etiqueta)
    partes.add(if (mio) "Enviado" else "Recibido")
    if (a.privado) partes.add("Privado")
    partes.add(fecha)
    if (a.perfil.id != Perfiles.WHATSAPP.id) partes.add(a.perfil.nombre)
    return partes.joinToString(" · ")
}

// ---------------------------------------------------------------------------------------------
// Estado compartido entre pantallas y ajustes
// ---------------------------------------------------------------------------------------------
object Estado {
    var resultado: Resultado? = null
    private var revisar: Revisar? = null

    /** Por WhatsApp (Perfil.id): en qué chats está cada archivo, y los archivos del teléfono ya repartidos. */
    val indices = HashMap<String, IndiceChats>()
    val porChat = HashMap<String, PorChat>()
    /** Lo que se sacó desde que empezó la última lectura, para que no reaparezca cuando termine. */
    val quitados = HashSet<String>()
    private var base: BaseChats? = null

    fun revisar(ctx: Context): Revisar = revisar ?: Revisar(ctx).also { revisar = it }

    @Synchronized
    fun baseChats(ctx: Context): BaseChats = base ?: BaseChats(ctx).also { base = it }

    /** Saca del último resultado los archivos movidos o borrados. */
    fun quitar(rutas: Set<String>) {
        resultado = resultado?.sin(rutas)
        quitados.addAll(rutas)
        for ((id, p) in porChat.toMap()) porChat[id] = p.sin(rutas)
    }
}

object Ajustes {
    private fun p(ctx: Context) = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    /** Tamaños mínimos ofrecidos (bytes) y su texto. */
    val MINIMOS = listOf(0L to "Todos", 100L * 1024 to "100 KB", 1024L * 1024 to "1 MB", 5L * 1024 * 1024 to "5 MB",
        20L * 1024 * 1024 to "20 MB", 50L * 1024 * 1024 to "50 MB")

    fun minimo(ctx: Context): Long = p(ctx).getLong("minimo", 100L * 1024)
    fun setMinimo(ctx: Context, v: Long) = p(ctx).edit().putLong("minimo", v).apply()
    fun business(ctx: Context): Boolean = p(ctx).getBoolean("business", true)
    fun setBusiness(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("business", v).apply()
    fun duplicados(ctx: Context): Boolean = p(ctx).getBoolean("duplicados", true)
    fun setDuplicados(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("duplicados", v).apply()
    /** Si ya se pidió una vez el permiso de contactos (para no insistir cada vez que se entra a «Por chat»). */
    fun contactosPedidos(ctx: Context): Boolean = p(ctx).getBoolean("contactosPedidos", false)
    fun setContactosPedidos(ctx: Context) = p(ctx).edit().putBoolean("contactosPedidos", true).apply()

    fun perfiles(ctx: Context) = if (business(ctx)) Perfiles.TODOS else listOf(Perfiles.WHATSAPP)
}

object Permisos {
    fun archivos(): Boolean = Environment.isExternalStorageManager()

    fun pedirArchivos(a: Activity) {
        try {
            a.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + a.packageName)))
        } catch (e: Exception) {
            try { a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (e2: Exception) { }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Miniaturas (hilo aparte, con caché en memoria)
// ---------------------------------------------------------------------------------------------
object Miniaturas {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val hilos = Executors.newFixedThreadPool(2)
    private val GRIS = ColorStateList.valueOf(0xFF9E9E9E.toInt())
    private val ui = Handler(Looper.getMainLooper())

    fun cargar(iv: ImageView, a: ArchivoMedia, lado: Int) {
        iv.tag = a.ruta
        val c = cache.get(a.ruta)
        iv.imageTintList = null
        if (c != null) { iv.setImageBitmap(c); return }
        iv.setImageResource(iconoTipo(a.tipo))
        iv.imageTintList = GRIS                 // algunos íconos de Android son blancos y no se verían
        if (a.tipo != Tipo.IMAGEN && a.tipo != Tipo.VIDEO && a.tipo != Tipo.GIF && a.tipo != Tipo.ESTADO && a.tipo != Tipo.STICKER) return
        hilos.execute {
            val bmp = try {
                val f = File(a.ruta)
                val s = Size(lado, lado)
                if (a.tipo == Tipo.VIDEO || a.ruta.endsWith(".mp4", true)) ThumbnailUtils.createVideoThumbnail(f, s, null)
                else ThumbnailUtils.createImageThumbnail(f, s, null)
            } catch (e: Exception) { null }
            if (bmp != null) {
                cache.put(a.ruta, bmp)
                ui.post { if (iv.tag == a.ruta) { iv.imageTintList = null; iv.setImageBitmap(bmp) } }
            }
        }
    }

    private fun iconoTipo(t: Tipo): Int = when (t) {
        Tipo.AUDIO, Tipo.NOTA_VOZ -> android.R.drawable.ic_lock_silent_mode_off
        Tipo.DOCUMENTO -> android.R.drawable.ic_menu_agenda
        else -> android.R.drawable.ic_menu_gallery
    }
}

/** Abre el archivo con otra app (galería, reproductor, visor de PDF…). */
fun abrirArchivo(a: Activity, ruta: String) {
    MediaScannerConnection.scanFile(a, arrayOf(ruta), null) { _, uri ->
        a.runOnUiThread {
            // Sin dirección de Android (carpeta oculta): lo presta la propia app.
            val dir = uri ?: ArchivoProvider.direccion(a, ruta)
            val tipo = a.contentResolver.getType(dir)?.takeIf { it != "application/octet-stream" } ?: ArchivoProvider.tipoMime(ruta)
            try {
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(dir, tipo)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                a.startActivity(Intent.createChooser(i, "Abrir con…"))
            } catch (e: Exception) {
                Toast.makeText(a, "No hay una app para abrirlo.", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/**
 * Abre en el explorador de archivos (app «Archivos» de Android) la carpeta donde está el archivo.
 * Android no deja pedirle al explorador que marque un archivo, así que se avisa el nombre y se copia
 * al portapapeles para buscarlo o pegarlo en la búsqueda de la carpeta.
 */
fun abrirUbicacion(a: Activity, ruta: String) {
    val archivo = java.io.File(ruta)
    val carpeta = archivo.parentFile ?: return
    val raiz = Environment.getExternalStorageDirectory().absolutePath
    val relativa = carpeta.absolutePath.removePrefix(raiz).trimStart('/')
    try {
        (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Archivo", archivo.name))
    } catch (e: Exception) { }
    val aviso = "Buscá «${archivo.name}» (el nombre quedó copiado)."
    if (carpeta.absolutePath.startsWith(raiz)) {
        val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$relativa")
        val intentos = listOf(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR),
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "resource/folder")
        )
        for (i in intentos) {
            try {
                a.startActivity(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                Toast.makeText(a, aviso, Toast.LENGTH_LONG).show()
                return
            } catch (e: Exception) { }
        }
    }
    AlertDialog.Builder(a).setTitle("Ubicación del archivo")
        .setMessage("No hay un explorador que abra la carpeta directamente. Está en:\n\n${carpeta.absolutePath}\n\n$aviso")
        .setPositiveButton("Cerrar", null).show()
}

// ---------------------------------------------------------------------------------------------
// Pantalla base: todo se arma con código, sin XML ni librerías.
// ---------------------------------------------------------------------------------------------
abstract class Pantalla : Activity() {
    lateinit var col: LinearLayout
    val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (this !is MainActivity) actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    // Versión nueva: consulta al abrir, al volver y cada 30 min con la app a la vista (Actualizador.kt).
    override fun onResume() { super.onResume(); Actualizador.mostrada(this) }
    override fun onPause() { Actualizador.oculta(this); super.onPause() }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    fun nuevaColumna(): LinearLayout {
        val sv = ScrollView(this)
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }
        sv.addView(col)
        setContentView(sv)
        return col
    }

    fun titulo(t: String, padre: ViewGroup = col): TextView = TextView(this).apply {
        text = t; textSize = 18f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(16), 0, dp(6))
    }.also { padre.addView(it) }

    fun texto(t: CharSequence, padre: ViewGroup = col, tam: Float = 15f): TextView = TextView(this).apply {
        text = t; textSize = tam; setPadding(0, dp(4), 0, dp(4))
    }.also { padre.addView(it) }

    fun boton(t: String, padre: ViewGroup = col, accion: () -> Unit): Button = Button(this).apply {
        text = t; isAllCaps = false; setOnClickListener { accion() }
    }.also {
        padre.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    fun confirmar(titulo: String, mensaje: String, si: String, accion: () -> Unit) {
        AlertDialog.Builder(this).setTitle(titulo).setMessage(mensaje)
            .setPositiveButton(si) { _, _ -> accion() }
            .setNegativeButton("Cancelar", null).show()
    }

    /**
     * Mueve a «Revisar» o borra los archivos en un hilo aparte y avisa el resultado.
     * Después actualiza el estado y llama a [listo].
     */
    fun aplicar(archivos: List<ArchivoMedia>, borrar: Boolean, listo: () -> Unit) {
        val esperando = AlertDialog.Builder(this).setMessage(if (borrar) "Borrando…" else "Moviendo a Revisar…")
            .setCancelable(false).show()
        Thread {
            val hechos = HashSet<String>()
            var bytes = 0L
            val rev = Estado.revisar(this)
            for (a in archivos) {
                val ok = if (borrar) com.luchor.wamedia.core.Borrado.borrar(this, a) else rev.mover(a)
                if (ok) { hechos.add(a.ruta); bytes += a.tamanio }
            }
            ui.post {
                esperando.dismiss()
                Estado.quitar(hechos)
                val fallaron = archivos.size - hechos.size
                toast((if (borrar) "Borrados" else "Movidos a Revisar") + ": ${hechos.size} (${fmtBytes(bytes)})" +
                    (if (fallaron > 0) ". No se pudieron: $fallaron" else ""))
                listo()
            }
        }.start()
    }

    companion object {
        const val AVISO_CHATS = "El archivo se quita de todos los chats donde aparece: los mensajes quedan, pero sin el archivo. " +
            "Deja de ocupar lugar en WhatsApp y no entra en la próxima copia de seguridad."
    }
}
