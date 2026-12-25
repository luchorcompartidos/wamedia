package com.luchor.wamedia

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.telephony.PhoneNumberUtils
import android.util.Base64
import com.luchor.wamedia.core.ArchivoMedia
import com.luchor.wamedia.core.Chat
import com.luchor.wamedia.core.CopiaIlegible
import com.luchor.wamedia.core.CopiasLocales
import com.luchor.wamedia.core.Escaner
import com.luchor.wamedia.core.FallaCopia
import com.luchor.wamedia.core.IndiceChats
import com.luchor.wamedia.core.LectorDeChats
import com.luchor.wamedia.core.Perfil
import com.luchor.wamedia.core.PorChat
import com.luchor.wamedia.core.TipoChat
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// ---------------------------------------------------------------------------------------------
// La clave de la copia
// ---------------------------------------------------------------------------------------------

/**
 * Guarda la clave de 64 dígitos cifrada con una llave del almacén seguro de Android (Keystore), que no se
 * puede sacar del teléfono. El archivo queda fuera de la copia de seguridad de Android (res/xml/respaldo.xml).
 */
object ClaveGuardada {
    private const val ALIAS = "wamedia_clave_copia"
    private const val CIFRADO = "AES/GCM/NoPadding"
    private fun p(ctx: Context) = ctx.getSharedPreferences("clave_copia", Context.MODE_PRIVATE)

    fun hay(ctx: Context, perfil: Perfil): Boolean = p(ctx).contains(perfil.id)

    fun guardar(ctx: Context, perfil: Perfil, clave: ByteArray) {
        val c = Cipher.getInstance(CIFRADO)
        c.init(Cipher.ENCRYPT_MODE, llave())
        val dato = c.iv + c.doFinal(clave)              // 12 bytes de IV y después lo cifrado
        p(ctx).edit().putString(perfil.id, Base64.encodeToString(dato, Base64.NO_WRAP)).apply()
    }

    fun leer(ctx: Context, perfil: Perfil): ByteArray? {
        val texto = p(ctx).getString(perfil.id, null) ?: return null
        return try {
            val dato = Base64.decode(texto, Base64.NO_WRAP)
            val c = Cipher.getInstance(CIFRADO)
            c.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, dato, 0, 12))
            c.doFinal(dato, 12, dato.size - 12)
        } catch (e: Exception) { null }
    }

    fun olvidar(ctx: Context, perfil: Perfil) = p(ctx).edit().remove(perfil.id).apply()

    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return g.generateKey()
    }
}

// ---------------------------------------------------------------------------------------------
// Nombres
// ---------------------------------------------------------------------------------------------

/** Nombres de los contactos del teléfono por número: la copia de WhatsApp no los trae. */
object Contactos {
    private const val CIFRAS = 7
    /** Últimas 7 cifras → (número entero, nombre). */
    @Volatile private var porFinal: Map<String, List<Pair<String, String>>> = emptyMap()

    fun permiso(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Correr fuera del hilo principal. Sin permiso no hace nada. */
    fun cargar(ctx: Context) {
        if (!permiso(ctx)) return
        val m = HashMap<String, MutableList<Pair<String, String>>>()
        try {
            ctx.contentResolver.query(
                Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.NORMALIZED_NUMBER), null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val nombre = c.getString(0) ?: continue
                    // Como lo escribió el usuario y como lo entiende Android (con país y sin el 15).
                    for (numero in setOfNotNull(c.getString(1), c.getString(2))) {
                        val n = numero.filter { it.isDigit() }
                        if (n.length >= CIFRAS) m.getOrPut(n.takeLast(CIFRAS)) { ArrayList(1) }.add(n to nombre)
                    }
                }
            }
        } catch (e: Exception) { return }
        porFinal = m
    }

    /** El contacto que más cifras finales comparte con [numero], si comparte al menos 7. */
    fun nombre(numero: String): String? =
        porFinal[numero.takeLast(CIFRAS)]?.maxByOrNull { numero.commonSuffixWith(it.first).length }?.second
}

/** Nombre para mostrar: el del grupo, el del contacto del teléfono o el número. */
fun nombreDe(c: Chat): String {
    if (c.clave == Chat.SIN_CHAT.clave) return "Sin chat identificado"
    if (c.tipo == TipoChat.ESTADOS) return "Estados"
    val numero = c.numero
    if (numero != null) return Contactos.nombre(numero) ?: PhoneNumberUtils.formatNumber("+$numero", "AR") ?: "+$numero"
    return c.nombre ?: when (c.tipo) {
        TipoChat.GRUPO -> "Grupo sin nombre"
        TipoChat.CANAL -> "Canal sin nombre"
        TipoChat.DIFUSION -> "Lista de difusión"
        else -> "Contacto sin número"
    }
}

/** «En: Juan, Trabajo y 2 más», si ya se leyó la copia. Con [menos] saltea ese chat: «También en: …». */
fun enChats(a: ArchivoMedia, menos: Chat? = null): String? {
    val usos = Estado.indices[a.perfil.id]?.usosDe(a) ?: return null
    val chats = usos.map { it.chat }.distinctBy { it.clave }.filter { it.clave != menos?.clave }
    if (chats.isEmpty()) return null
    return (if (menos == null) "En: " else "También en: ") + chats.take(2).joinToString(", ") { nombreDe(it) } +
        (if (chats.size > 2) " y ${chats.size - 2} más" else "")
}

// ---------------------------------------------------------------------------------------------
// Lectura en segundo plano
// ---------------------------------------------------------------------------------------------

/**
 * Lee la copia (si hay una más nueva) y reparte los archivos por chat, en un hilo aparte. Vive fuera de la
 * pantalla para que no se corte ni se repita al salir y volver a entrar. Se usa desde el hilo principal.
 */
object TrabajoChats {
    private val ui = Handler(Looper.getMainLooper())

    /** El WhatsApp que se está leyendo, o null si no hay nada en curso. */
    var perfil: Perfil? = null
        private set
    var paso = ""
        private set
    /** De 0 a 100, o -1 si no se sabe cuánto falta. */
    var avance = -1
        private set
    /** Qué salió mal la última vez, por WhatsApp (Perfil.id). */
    val fallas = HashMap<String, FallaCopia>()
    /** La pantalla a la vista se anota acá para enterarse de los cambios. */
    var alCambiar: (() -> Unit)? = null

    private var cancelado = AtomicBoolean(false)
    private var enEspera: Perfil? = null

    /** Con [releer] vuelve a abrir la copia aunque sea la misma de la última vez. */
    fun iniciar(ctx: Context, p: Perfil, releer: Boolean = false) {
        if (perfil != null) {
            if (perfil?.id != p.id) { enEspera = p; cancelado.set(true) }
            return
        }
        val app = ctx.applicationContext
        val corte = AtomicBoolean(false)
        cancelado = corte
        perfil = p
        fallas.remove(p.id)
        Estado.quitados.clear()
        informar("Buscando la copia…", -1)
        val enMemoria = Estado.indices[p.id]
        Thread {
            var indice = enMemoria
            var porChat: PorChat? = null
            var falla: FallaCopia? = null
            try {
                val base = Estado.baseChats(app)
                if (indice == null) indice = base.cargar(p)
                val copia = CopiasLocales.buscar(p).conClave
                val clave = ClaveGuardada.leer(app, p)
                if (copia != null && clave != null && (releer || indice?.fechaCopia != copia.fecha)) {
                    try {
                        val nuevo = LectorDeChats(app).leer(p, copia, clave, corte) { h, t ->
                            ui.post { informar("Leyendo la copia de WhatsApp…", (h * 100 / t).toInt()) }
                        }
                        base.guardar(nuevo)
                        indice = nuevo
                    } catch (e: CopiaIlegible) { falla = e.falla }
                }
                if (indice != null && !corte.get()) {
                    Contactos.cargar(app)
                    val archivos = Escaner().escanear(listOf(p), 0, corte) { n, _ ->
                        ui.post { informar("Buscando los archivos… $n", -1) }
                    }
                    porChat = PorChat.agrupar(indice, archivos)
                }
            } catch (e: Exception) { falla = FallaCopia.COPIA_ROTA }
            val leido = indice
            val repartido = porChat
            ui.post { terminar(app, p, leido, repartido, falla, corte.get()) }
        }.start()
    }

    private fun terminar(app: Context, p: Perfil, indice: IndiceChats?, porChat: PorChat?, falla: FallaCopia?, cortado: Boolean) {
        perfil = null
        if (!cortado) {
            if (falla != null) fallas[p.id] = falla
            if (indice != null) Estado.indices[p.id] = indice
            if (porChat != null) Estado.porChat[p.id] = porChat.sin(Estado.quitados)
        }
        val sigue = enEspera
        enEspera = null
        if (sigue != null) iniciar(app, sigue) else alCambiar?.invoke()
    }

    private fun informar(texto: String, cuanto: Int) {
        if (perfil == null) return              // un aviso que llegó tarde
        paso = texto; avance = cuanto
        alCambiar?.invoke()
    }
}
