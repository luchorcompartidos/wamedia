package com.luchor.wamedia.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// ---------------------------------------------------------------------------------------------
// En qué chat está cada archivo. Sale de la copia de seguridad local de WhatsApp cifrada con la
// clave de 64 dígitos (ver Cripto15.kt). De la copia se usa solo la lista de chats y de archivos:
// no se lee ni se guarda el texto de los mensajes.
// ---------------------------------------------------------------------------------------------

enum class TipoChat { PERSONA, GRUPO, CANAL, DIFUSION, ESTADOS, OTRO }

/**
 * Una conversación. La copia trae el nombre de los grupos y canales pero no el de las personas
 * (WhatsApp no los incluye): para esas queda el [numero] y la app lo busca en los contactos.
 */
class Chat(val clave: String, val tipo: TipoChat, val nombre: String?, val numero: String?) {
    companion object {
        const val CLAVE_ESTADOS = "status@broadcast"
        val ESTADOS = Chat(CLAVE_ESTADOS, TipoChat.ESTADOS, null, null)
        /** Archivos que no figuran en ningún chat de la copia. */
        val SIN_CHAT = Chat("", TipoChat.OTRO, null, null)
    }
}

/** Un mensaje con archivo: en qué chat, cuándo y si lo mandaste vos ([mio]). */
class Uso(val chat: Chat, val fecha: Long, val mio: Boolean)

/** Relación archivo → chats leída de una copia. */
class IndiceChats(
    val perfil: Perfil,
    /** Fecha del archivo de la copia, para saber si hay una más nueva. */
    val fechaCopia: Long,
    internal val usos: Map<String, List<Uso>>
) : ProveedorDeChats {
    override val nombre get() = "Copia de seguridad de ${perfil.nombre}"

    /** Por si el archivo cambió de carpeta: nombre (solo los que numera WhatsApp, que no se repiten) → ruta en la copia. */
    private val porNombre: Map<String, String> by lazy {
        val m = HashMap<String, String?>()
        for (ruta in usos.keys) {
            val n = ruta.substringAfterLast('/')
            if (RX_NUMERADO.containsMatchIn(n)) m[n] = if (n in m) null else ruta
        }
        m.filterValues { it != null }.mapValues { it.value!! }
    }

    override fun usosDe(archivo: ArchivoMedia): List<Uso> {
        if (archivo.perfil.id != perfil.id) return emptyList()
        return usos[archivo.relativa] ?: porNombre[archivo.nombre]?.let { usos[it] } ?: emptyList()
    }

    companion object {
        private val RX_NUMERADO = Regex("-\\d{8}-WA\\d+")
    }
}

// ---------------------------------------------------------------------------------------------
// Copias que hay en el teléfono
// ---------------------------------------------------------------------------------------------

class CopiaLocal(val archivo: File) {
    val fecha: Long = archivo.lastModified()
    val tamanio: Long = archivo.length()
}

/**
 * Lo que hay en la carpeta «Databases» de un WhatsApp.
 * [conClave]: copia completa más nueva cifrada de extremo a extremo (.crypt15), la que se puede leer.
 * [sinClave]: la más nueva de las comunes (.crypt14 y anteriores): su clave solo la tiene WhatsApp.
 * [cambios]: fecha del último archivo incremental (lo nuevo desde la copia completa), que no se lee; 0 si no hay.
 */
class CopiasLocales(val conClave: CopiaLocal?, val sinClave: CopiaLocal?, val cambios: Long) {
    companion object {
        private val COMPLETA = Regex("msgstore(-\\d{4}-\\d{2}-\\d{2}(\\.\\d+)?)?\\.db\\.crypt(\\d+)")
        private val INCREMENTAL = Regex("msgstore-increment.*\\.crypt\\d+")

        fun buscar(perfil: Perfil, escaner: Escaner = Escaner()): CopiasLocales {
            var con: File? = null
            var sin: File? = null
            var cambios = 0L
            for ((_, media) in escaner.raicesExistentes(listOf(perfil))) {
                val hijos = File(media.parentFile, "Databases").listFiles() ?: continue
                for (f in hijos) {
                    if (INCREMENTAL.matches(f.name)) { cambios = maxOf(cambios, f.lastModified()); continue }
                    val m = COMPLETA.matchEntire(f.name) ?: continue
                    if ((m.groupValues[3].toIntOrNull() ?: 0) >= 15) { if (masNuevo(f, con)) con = f }
                    else if (masNuevo(f, sin)) sin = f
                }
            }
            return CopiasLocales(con?.let { CopiaLocal(it) }, sin?.let { CopiaLocal(it) }, cambios)
        }

        private fun masNuevo(f: File, actual: File?) = actual == null || f.lastModified() > actual.lastModified()
    }
}

/** Abre una copia y arma el índice. Correr fuera del hilo principal. */
class LectorDeChats(ctx: Context) {
    private val app = ctx.applicationContext

    /** Tira [CopiaIlegible] si no se puede. La base descifrada se borra siempre al terminar. */
    fun leer(
        perfil: Perfil, copia: CopiaLocal, clave: ByteArray,
        cancelado: AtomicBoolean, progreso: (hechos: Long, total: Long) -> Unit
    ): IndiceChats {
        val tmp = File(app.cacheDir, "copia-${perfil.id}.db")
        borrar(tmp)
        try {
            Cripto15.descifrar(copia.archivo, clave, tmp, cancelado, progreso)
            val db = SQLiteDatabase.openDatabase(
                tmp.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
            return db.use { consultar(perfil, copia.fecha, it) }
        } catch (e: SQLiteException) {
            throw CopiaIlegible(FallaCopia.FORMATO_DESCONOCIDO, e)
        } finally {
            borrar(tmp)
        }
    }

    /** Borra la base descifrada que pudo quedar si Android cerró la app en plena lectura. */
    fun limpiarRestos() {
        app.cacheDir.listFiles { f -> f.name.startsWith("copia-") }?.forEach { it.delete() }
    }

    private fun borrar(f: File) {
        for (sufijo in listOf("", "-journal", "-wal", "-shm")) File(f.path + sufijo).delete()
    }

    private fun consultar(perfil: Perfil, fecha: Long, db: SQLiteDatabase): IndiceChats {
        val chats = leerChats(db)
        val usos = HashMap<String, MutableList<Uso>>()
        db.rawQuery(
            "SELECT a.file_path, m.chat_row_id, m.timestamp, m.from_me FROM message_media a " +
                "JOIN message m ON m._id = a.message_row_id WHERE a.file_path IS NOT NULL", null
        ).use { c ->
            while (c.moveToNext()) {
                val chat = chats[c.getLong(1)] ?: continue
                usos.getOrPut(relativa(c.getString(0))) { ArrayList(1) }.add(Uso(chat, c.getLong(2), c.getInt(3) == 1))
            }
        }
        return IndiceChats(perfil, fecha, usos)
    }

    private fun leerChats(db: SQLiteDatabase): Map<Long, Chat> {
        // Los chats más nuevos usan un identificador (lid) en lugar del número; jid_map dice qué número es.
        val hayMapa = tiene(db, "jid_map", "lid_row_id", "jid_row_id")
        val canales = HashMap<Long, String>()
        if (tiene(db, "newsletter", "chat_row_id", "name")) {
            db.rawQuery("SELECT chat_row_id, name FROM newsletter WHERE name IS NOT NULL", null).use { c ->
                while (c.moveToNext()) canales[c.getLong(0)] = c.getString(1)
            }
        }
        val sql = "SELECT c._id, c.subject, j.user, j.server, j.raw_string, " + (if (hayMapa) "n.user" else "NULL") +
            " FROM chat c LEFT JOIN jid j ON j._id = c.jid_row_id" +
            (if (hayMapa) " LEFT JOIN jid_map x ON x.lid_row_id = c.jid_row_id LEFT JOIN jid n ON n._id = x.jid_row_id" else "")
        val porFila = HashMap<Long, Chat>()
        val porClave = HashMap<String, Chat>()              // el mismo contacto puede tener dos filas (número y lid)
        db.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val fila = c.getLong(0)
                val chat = armar(fila, c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), canales[fila])
                porFila[fila] = porClave.getOrPut(chat.clave) { chat }
            }
        }
        return porFila
    }

    private fun armar(
        fila: Long, asunto: String?, usuario: String?, servidor: String?, jid: String?, numeroReal: String?, canal: String?
    ): Chat {
        if (jid == Chat.CLAVE_ESTADOS || servidor == "status_me") return Chat.ESTADOS
        val nombre = asunto?.trim()?.ifEmpty { null } ?: canal?.trim()?.ifEmpty { null }
        val tipo = when (servidor) {
            "g.us" -> TipoChat.GRUPO
            "newsletter" -> TipoChat.CANAL
            "broadcast" -> TipoChat.DIFUSION
            null -> TipoChat.OTRO
            else -> TipoChat.PERSONA
        }
        val numero = when {
            tipo != TipoChat.PERSONA -> null
            servidor == "s.whatsapp.net" -> usuario
            else -> numeroReal
        }?.filter { it.isDigit() }?.ifEmpty { null }
        return Chat(numero ?: jid ?: "chat-$fila", tipo, nombre, numero)
    }

    private fun tiene(db: SQLiteDatabase, tabla: String, vararg columnas: String): Boolean {
        val hay = HashSet<String>()
        db.rawQuery("PRAGMA table_info($tabla)", null).use { c ->
            val i = c.getColumnIndex("name")
            while (c.moveToNext()) hay.add(c.getString(i))
        }
        return columnas.all { it in hay }
    }

    /** «Media/WhatsApp Images/x.jpg» o una ruta completa → «WhatsApp Images/x.jpg», igual que [ArchivoMedia.relativa]. */
    private fun relativa(ruta: String): String =
        if (ruta.startsWith("Media/")) ruta.substring(6) else ruta.substringAfter("/Media/", ruta)
}

/** Guarda los índices ya leídos para no descifrar la copia cada vez. Usa el SQLite de Android, sin librerías. */
class BaseChats(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "wamedia_chats.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE copia (perfil TEXT PRIMARY KEY, fecha INTEGER)")
        db.execSQL("CREATE TABLE chat (id INTEGER PRIMARY KEY, perfil TEXT, clave TEXT, tipo TEXT, nombre TEXT, numero TEXT)")
        db.execSQL("CREATE TABLE uso (chat INTEGER, ruta TEXT, fecha INTEGER, mio INTEGER)")
        db.execSQL("CREATE INDEX uso_chat ON uso (chat)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        for (t in listOf("copia", "chat", "uso")) db.execSQL("DROP TABLE IF EXISTS $t")
        onCreate(db)
    }

    fun guardar(i: IndiceChats) = enTransaccion { db ->
        vaciar(db, i.perfil)
        db.execSQL("INSERT INTO copia VALUES (?, ?)", arrayOf<Any>(i.perfil.id, i.fechaCopia))
        val altaChat = db.compileStatement("INSERT INTO chat (perfil, clave, tipo, nombre, numero) VALUES (?, ?, ?, ?, ?)")
        val altaUso = db.compileStatement("INSERT INTO uso VALUES (?, ?, ?, ?)")
        val ids = HashMap<String, Long>()
        for ((ruta, lista) in i.usos) for (u in lista) {
            val id = ids.getOrPut(u.chat.clave) {
                altaChat.clearBindings()
                altaChat.bindString(1, i.perfil.id); altaChat.bindString(2, u.chat.clave); altaChat.bindString(3, u.chat.tipo.name)
                u.chat.nombre?.let { altaChat.bindString(4, it) }
                u.chat.numero?.let { altaChat.bindString(5, it) }
                altaChat.executeInsert()
            }
            altaUso.bindLong(1, id); altaUso.bindString(2, ruta)
            altaUso.bindLong(3, u.fecha); altaUso.bindLong(4, if (u.mio) 1 else 0)
            altaUso.executeInsert()
        }
    }

    /** El último índice guardado de ese WhatsApp, o null si nunca se leyó una copia. */
    fun cargar(perfil: Perfil): IndiceChats? {
        val db = readableDatabase
        val fecha = db.rawQuery("SELECT fecha FROM copia WHERE perfil = ?", arrayOf(perfil.id)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else return null
        }
        val chats = HashMap<Long, Chat>()
        db.rawQuery("SELECT id, clave, tipo, nombre, numero FROM chat WHERE perfil = ?", arrayOf(perfil.id)).use { c ->
            while (c.moveToNext()) chats[c.getLong(0)] =
                Chat(c.getString(1), TipoChat.valueOf(c.getString(2)), c.getString(3), c.getString(4))
        }
        val usos = HashMap<String, MutableList<Uso>>()
        db.rawQuery("SELECT chat, ruta, fecha, mio FROM uso WHERE chat IN (SELECT id FROM chat WHERE perfil = ?)", arrayOf(perfil.id)).use { c ->
            while (c.moveToNext()) {
                val chat = chats[c.getLong(0)] ?: continue
                usos.getOrPut(c.getString(1)) { ArrayList(1) }.add(Uso(chat, c.getLong(2), c.getInt(3) == 1))
            }
        }
        return IndiceChats(perfil, fecha, usos)
    }

    fun olvidar(perfil: Perfil) = enTransaccion { vaciar(it, perfil) }

    private fun vaciar(db: SQLiteDatabase, perfil: Perfil) {
        db.execSQL("DELETE FROM uso WHERE chat IN (SELECT id FROM chat WHERE perfil = ?)", arrayOf<Any>(perfil.id))
        db.execSQL("DELETE FROM chat WHERE perfil = ?", arrayOf<Any>(perfil.id))
        db.execSQL("DELETE FROM copia WHERE perfil = ?", arrayOf<Any>(perfil.id))
    }

    private fun enTransaccion(tarea: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try { tarea(db); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
}

// ---------------------------------------------------------------------------------------------
// Los archivos del teléfono repartidos por chat
// ---------------------------------------------------------------------------------------------

/** Un archivo dentro de un chat, con la fecha del mensaje y si lo mandaste vos ahí. */
class ArchivoEnChat(val archivo: ArchivoMedia, val fecha: Long, val mio: Boolean)

class GrupoChat(val chat: Chat, val archivos: List<ArchivoEnChat>) {
    val total: Long = archivos.sumOf { it.archivo.tamanio }
    val ultimo: Long = archivos.maxOfOrNull { it.fecha } ?: 0L
}

class PorChat(val perfil: Perfil, val fechaCopia: Long, val grupos: List<GrupoChat>) {
    fun grupo(clave: String): GrupoChat? = grupos.firstOrNull { it.chat.clave == clave }

    /** Copia sin los archivos indicados (por ejemplo, después de moverlos o borrarlos). */
    fun sin(rutas: Set<String>): PorChat = PorChat(perfil, fechaCopia, grupos.mapNotNull { g ->
        val quedan = g.archivos.filter { it.archivo.ruta !in rutas }
        when (quedan.size) { g.archivos.size -> g; 0 -> null; else -> GrupoChat(g.chat, quedan) }
    })

    companion object {
        /**
         * Reparte [archivos] según el índice. Un archivo reenviado aparece en cada chat donde está; el que no
         * figura en ninguno queda en «Estados» (si es de esa carpeta) o en [Chat.SIN_CHAT].
         */
        fun agrupar(indice: IndiceChats, archivos: List<ArchivoMedia>): PorChat {
            val chats = HashMap<String, Chat>()
            val listas = HashMap<String, MutableList<ArchivoEnChat>>()
            fun sumar(c: Chat, e: ArchivoEnChat) {
                chats.getOrPut(c.clave) { c }
                listas.getOrPut(c.clave) { ArrayList() }.add(e)
            }
            for (a in archivos) {
                if (a.perfil.id != indice.perfil.id) continue
                val usos = indice.usosDe(a)
                if (usos.isEmpty()) {
                    sumar(if (a.tipo == Tipo.ESTADO) Chat.ESTADOS else Chat.SIN_CHAT, ArchivoEnChat(a, a.modificado, a.enviado))
                } else for ((_, enUnChat) in usos.groupBy { it.chat.clave }) {
                    val u = enUnChat.maxByOrNull { it.fecha }!!
                    sumar(u.chat, ArchivoEnChat(a, u.fecha, u.mio))
                }
            }
            return PorChat(indice.perfil, indice.fechaCopia, listas.map { (k, l) -> GrupoChat(chats.getValue(k), l) })
        }
    }
}
