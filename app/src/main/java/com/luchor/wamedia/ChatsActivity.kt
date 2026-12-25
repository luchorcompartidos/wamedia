package com.luchor.wamedia

import android.Manifest
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import com.luchor.wamedia.core.Chat
import com.luchor.wamedia.core.Clave64
import com.luchor.wamedia.core.CopiaIlegible
import com.luchor.wamedia.core.CopiasLocales
import com.luchor.wamedia.core.Cripto15
import com.luchor.wamedia.core.Escaner
import com.luchor.wamedia.core.FallaCopia
import com.luchor.wamedia.core.GrupoChat
import com.luchor.wamedia.core.Perfil
import com.luchor.wamedia.core.Perfiles
import com.luchor.wamedia.core.PorChat
import com.luchor.wamedia.core.TipoChat
import java.text.Normalizer

/**
 * Archivos agrupados por conversación: se busca el contacto o el grupo y se ve lo que se mandó y recibió ahí.
 * Si todavía no hay una copia de WhatsApp con clave, explica cómo activarla; si falta la clave, la pide.
 */
class ChatsActivity : Pantalla() {
    private enum class Vista { LISTA, CLAVE, AYUDA, LEYENDO, FALLA }

    private var perfiles: List<Perfil> = emptyList()
    private var perfil = Perfiles.WHATSAPP
    private var vista: Vista? = null
    private var cambiarClave = false
    private var pedidoConBoton = false

    // Partes de la pantalla que se actualizan sin rearmarla
    private var progreso: TextView? = null
    private var barra: ProgressBar? = null
    private var avisos: LinearLayout? = null
    private var ultimosAvisos = ""
    private var info: TextView? = null
    private val adaptador = Adaptador()
    private var mostrado: PorChat? = null          // los datos con los que se armó la lista
    private var visibles: List<GrupoChat> = emptyList()
    private var busqueda = ""
    private var orden = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Por chat"
        perfiles = Escaner().raicesExistentes(Ajustes.perfiles(this)).map { it.first }.distinct()
        perfil = perfiles.firstOrNull { ClaveGuardada.hay(this, it) } ?: perfiles.firstOrNull() ?: Perfiles.WHATSAPP
        TrabajoChats.iniciar(this, perfil)
    }

    override fun onResume() {
        super.onResume()
        TrabajoChats.alCambiar = { refrescar() }
        refrescar()
    }

    override fun onPause() {
        TrabajoChats.alCambiar = null
        super.onPause()
    }

    // ---------- Qué mostrar ----------

    private fun cual(): Vista = when {
        cambiarClave -> Vista.CLAVE
        Estado.porChat[perfil.id] != null -> Vista.LISTA
        TrabajoChats.perfil != null -> Vista.LEYENDO
        CopiasLocales.buscar(perfil).conClave == null -> Vista.AYUDA
        !ClaveGuardada.hay(this, perfil) || TrabajoChats.fallas[perfil.id] == FallaCopia.CLAVE_NO_ABRE -> Vista.CLAVE
        else -> Vista.FALLA
    }

    private fun refrescar() {
        if (isDestroyed) return
        val v = cual()
        if (v != vista) {
            vista = v
            progreso = null; barra = null; avisos = null; info = null; ultimosAvisos = ""; mostrado = null
            // La clave no tiene que salir en capturas ni en la lista de apps recientes.
            bandera(WindowManager.LayoutParams.FLAG_SECURE, v == Vista.CLAVE)
            bandera(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, v == Vista.LEYENDO)
            when (v) {
                Vista.LISTA -> armarLista()
                Vista.CLAVE -> armarClave()
                Vista.AYUDA -> armarAyuda()
                Vista.LEYENDO -> armarLeyendo()
                Vista.FALLA -> armarFalla()
            }
            invalidateOptionsMenu()
        }
        mostrarAvance()
        if (v == Vista.LISTA) {
            mostrarAvisos()
            if (Estado.porChat[perfil.id] !== mostrado) filtrar()
        }
    }

    private fun bandera(cual: Int, poner: Boolean) = if (poner) window.addFlags(cual) else window.clearFlags(cual)

    private fun leer(releer: Boolean) {
        TrabajoChats.iniciar(this, perfil, releer)
        refrescar()
    }

    private fun mostrarAvance() {
        val trabaja = TrabajoChats.perfil != null
        progreso?.apply {
            visibility = if (trabaja) View.VISIBLE else View.GONE
            text = TrabajoChats.paso + (if (TrabajoChats.avance >= 0) " ${TrabajoChats.avance} %" else "")
        }
        barra?.apply {
            isIndeterminate = TrabajoChats.avance < 0
            if (TrabajoChats.avance >= 0) progress = TrabajoChats.avance
        }
    }

    /** Para elegir entre WhatsApp y WhatsApp Business; no aparece si hay uno solo. */
    private fun selector(padre: ViewGroup) {
        if (perfiles.size < 2) return
        padre.addView(desplegable(perfiles.map { it.nombre }, perfiles.indexOf(perfil)) {
            if (perfiles[it].id != perfil.id) {
                perfil = perfiles[it]; cambiarClave = false; vista = null
                leer(false)
            }
        })
    }

    private fun desplegable(opciones: List<String>, inicial: Int, alElegir: (Int) -> Unit) = Spinner(this).apply {
        adapter = ArrayAdapter(this@ChatsActivity, android.R.layout.simple_spinner_dropdown_item, opciones)
        setSelection(inicial)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = alElegir(pos)
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    // ---------- Sin copia con clave: cómo activarla ----------

    private fun armarAyuda() {
        nuevaColumna()
        selector(col)
        val app = perfil.nombre
        titulo("Falta activar la copia con clave")
        texto("Para saber de qué chat es cada archivo, WAMedia lee la copia de seguridad que $app guarda en el teléfono. " +
            "Hoy esa copia está cerrada con una clave que solo tiene WhatsApp. Si activás la copia cifrada con una clave " +
            "de 64 dígitos, la clave la tenés vos.")
        texto("1. En $app: Ajustes → Chats → Copia de seguridad → Copia de seguridad cifrada de extremo a extremo → Activar.")
        texto("2. Elegí «clave de cifrado de 64 dígitos» (puede estar en «Más opciones»). Con contraseña o llave de acceso no alcanza: " +
            "en ese caso WhatsApp no te muestra la clave.")
        texto("3. Guardala bien. WhatsApp la muestra una sola vez, y sin ella no se puede restaurar la copia en otro teléfono.")
        texto("4. Esperá a que termine la copia y volvé a esta pantalla: te va a pedir la clave.")
        CopiasLocales.buscar(perfil).sinClave?.let {
            texto("Copia que hay ahora: ${it.archivo.name}, del ${fmtFecha(it.fecha)}.", tam = 13f)
        }
        boton("Abrir $app") {
            val i = perfil.paquete?.let { packageManager.getLaunchIntentForPackage(it) }
            if (i != null) startActivity(i) else toast("No se encontró $app en este teléfono.")
        }
        boton("Ya la activé: revisar de nuevo") {
            refrescar()
            if (vista == Vista.AYUDA) toast("Todavía no aparece la copia con clave.")
        }
        texto(PRIVACIDAD, tam = 13f)
    }

    // ---------- Pedir la clave ----------

    private fun armarClave() {
        nuevaColumna()
        selector(col)
        titulo("Clave de la copia de ${perfil.nombre}")
        if (TrabajoChats.fallas[perfil.id] == FallaCopia.CLAVE_NO_ABRE) {
            texto("La clave guardada no abre la última copia. Si generaste otra en WhatsApp, cargá la nueva.")
        }
        texto("Escribí la clave de 64 dígitos que te mostró WhatsApp al activar la copia cifrada. Lleva números y letras de la A a la F. " +
            "Los espacios no importan.")
        val campo = EditText(this).apply {
            hint = "Clave de 64 dígitos"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSaveEnabled = false
            typeface = Typeface.MONOSPACE
        }
        col.addView(campo)
        val control = texto("", tam = 14f).apply { typeface = Typeface.MONOSPACE }
        val guardar = boton("Probar y guardar") { }
        guardar.setOnClickListener { probarClave(Clave64.limpiar(campo.text.toString()), guardar, control) }
        fun controlar() {
            val c = Clave64.limpiar(campo.text.toString())
            // De a cuatro, como la muestra WhatsApp, para compararla a ojo.
            control.text = when {
                c.isEmpty() -> ""
                '?' in c -> "Hay algo que no es de la clave (marcado con ?):\n" + deACuatro(c)
                else -> "${c.length} de ${Clave64.LARGO}\n" + deACuatro(c)
            }
            guardar.isEnabled = Clave64.esValida(c)
        }
        campo.addTextChangedListener(alEscribir { controlar() })
        controlar()
        if (cambiarClave) boton("Cancelar") { cambiarClave = false; refrescar() }
        texto("¿No la tenés? Si protegiste la copia con contraseña o llave de acceso, en ${perfil.nombre} desactivá la copia cifrada " +
            "(Ajustes → Chats → Copia de seguridad) y volvé a activarla con la clave de 64 dígitos.", tam = 13f)
        texto("Queda guardada y cifrada en este teléfono. Si desinstalás WAMedia hay que volver a cargarla.", tam = 13f)
        texto(PRIVACIDAD, tam = 13f)
    }

    private fun deACuatro(c: String) = c.chunked(16).joinToString("\n") { it.chunked(4).joinToString(" ") }

    private fun probarClave(limpia: String, boton: Button, control: TextView) {
        val copia = CopiasLocales.buscar(perfil).conClave ?: return refrescar()
        val para = perfil
        boton.isEnabled = false
        Thread {
            val clave = Clave64.aBytes(limpia)
            val problema: FallaCopia? = try {
                if (Cripto15.probar(copia.archivo, clave)) null else FallaCopia.CLAVE_NO_ABRE
            } catch (e: CopiaIlegible) { e.falla } catch (e: Exception) { FallaCopia.COPIA_ROTA }
            val guardada = problema == null && try { ClaveGuardada.guardar(this, para, clave); true } catch (e: Exception) { false }
            ui.post {
                if (isDestroyed || para.id != perfil.id) return@post
                boton.isEnabled = true
                when {
                    problema == FallaCopia.CLAVE_NO_ABRE -> control.text = "Esa clave no abre la copia del ${fmtFecha(copia.fecha)}. " +
                        "Compará los dígitos con los que guardaste:\n" + deACuatro(limpia)
                    problema != null -> control.text = explicar(problema)
                    !guardada -> control.text = "Android no dejó guardar la clave en su almacén seguro. Probá de nuevo."
                    else -> { cambiarClave = false; leer(true) }
                }
            }
        }.start()
    }

    // ---------- Leyendo / no se pudo ----------

    private fun armarLeyendo() {
        nuevaColumna()
        selector(col)
        titulo("Preparando la lista de chats")
        progreso = texto("")
        barra = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        col.addView(barra, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        texto("Con muchos mensajes puede tardar un minuto. Se vuelve a leer solo cuando WhatsApp hace una copia nueva.", tam = 13f)
    }

    private fun armarFalla() {
        nuevaColumna()
        selector(col)
        titulo("No se pudo leer la copia")
        texto(explicar(TrabajoChats.fallas[perfil.id]))
        boton("Probar de nuevo") { leer(true) }
        boton("Cambiar la clave") { cambiarClave = true; refrescar() }
    }

    private fun explicar(f: FallaCopia?): String = when (f) {
        FallaCopia.CLAVE_NO_ABRE -> "La clave guardada no abre la última copia."
        FallaCopia.FORMATO_DESCONOCIDO -> "Esta versión de WAMedia no reconoce el formato de la copia."
        FallaCopia.COPIA_ROTA -> "La copia está incompleta o dañada. Si WhatsApp la está haciendo ahora, esperá a que termine; si no, hacé una nueva."
        FallaCopia.SIN_ESPACIO -> "No hay lugar para abrir la copia: hace falta espacio libre por unas cuatro veces su tamaño."
        FallaCopia.CANCELADA, null -> "Todavía no se leyó la copia."
    }

    // ---------- La lista ----------

    private fun armarLista() {
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        selector(raiz)
        progreso = texto("", raiz, 13f)
        avisos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { raiz.addView(it) }
        raiz.addView(EditText(this).apply {
            hint = "Buscar contacto, grupo o número"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setText(busqueda)
            addTextChangedListener(alEscribir { busqueda = it; filtrar() })
        })
        raiz.addView(desplegable(listOf("Más recientes", "Más pesados", "Por nombre"), orden) { if (it != orden) { orden = it; filtrar() } })
        info = texto("", raiz, 13f)
        val lv = ListView(this)
        lv.adapter = adaptador
        lv.setOnItemClickListener { _, _, pos, _ ->
            startActivity(Intent(this, ListaActivity::class.java)
                .putExtra(ListaActivity.PERFIL, perfil.id).putExtra(ListaActivity.CHAT, visibles[pos].chat.clave))
        }
        raiz.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(raiz)
        // Los nombres salen de los contactos: el permiso se pide solo la primera vez, después queda el botón.
        if (!Contactos.permiso(this) && !Ajustes.contactosPedidos(this)) {
            Ajustes.setContactosPedidos(this)
            pedidoConBoton = false
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 1)
        }
    }

    private fun mostrarAvisos() {
        val a = avisos ?: return
        val falla = TrabajoChats.fallas[perfil.id]
        val faltanNombres = !Contactos.permiso(this)
        if (ultimosAvisos == "$falla $faltanNombres") return
        ultimosAvisos = "$falla $faltanNombres"
        a.removeAllViews()
        if (falla != null) {
            texto(explicar(falla) + " Se muestran los datos de la anterior.", a, 13f)
            if (falla == FallaCopia.CLAVE_NO_ABRE) boton("Cargar la clave nueva", a) { cambiarClave = true; refrescar() }
        }
        if (faltanNombres) boton("Mostrar los nombres de tus contactos", a) {
            pedidoConBoton = true
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (Contactos.permiso(this)) {
            Thread { Contactos.cargar(this); ui.post { mostrado = null; refrescar() } }.start()
        } else if (pedidoConBoton && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
            // Android ya no vuelve a preguntar: hay que darlo desde los ajustes de la app.
            toast("Entrá a Permisos y activá Contactos.")
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun filtrar() {
        val datos = Estado.porChat[perfil.id] ?: return
        mostrado = datos
        val q = plano(busqueda).trim()
        val cifras = q.filter { !it.isWhitespace() && it != '-' && it != '+' }.takeIf { t -> t.length >= 3 && t.all { it.isDigit() } }
        val nombres = datos.grupos.associate { it.chat.clave to plano(nombreDe(it.chat)) }
        val lista = datos.grupos.filter { g ->
            q.isEmpty() || nombres.getValue(g.chat.clave).contains(q) || (cifras != null && g.chat.numero?.contains(cifras) == true)
        }
        val porOrden: Comparator<GrupoChat> = when (orden) {
            1 -> compareByDescending { it.total }
            2 -> compareBy { nombres.getValue(it.chat.clave) }
            else -> compareByDescending { it.ultimo }
        }
        // «Estados» y «Sin chat» siempre al final.
        visibles = lista.sortedWith(compareBy<GrupoChat> {
            when (it.chat.clave) { Chat.SIN_CHAT.clave -> 2; Chat.CLAVE_ESTADOS -> 1; else -> 0 }
        }.then(porOrden))
        val n = lista.count { it.chat.clave != Chat.SIN_CHAT.clave && it.chat.clave != Chat.CLAVE_ESTADOS }
        info?.text = (if (n == 1) "1 chat" else "$n chats") + (if (q.isEmpty()) " con archivos" else " con ese nombre o número") +
            " · copia del ${fmtFecha(datos.fechaCopia)}. Lo más nuevo aparece después de la próxima copia de WhatsApp."
        adaptador.notifyDataSetChanged()
    }

    /** Sin mayúsculas ni acentos, para buscar y ordenar. */
    private fun plano(t: String): String =
        Normalizer.normalize(t, Normalizer.Form.NFD).replace(MARCAS, "").lowercase(ES)

    private fun alEscribir(accion: (String) -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = accion(s?.toString() ?: "")
    }

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = visibles.size
        override fun getItem(p: Int) = visibles[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
            val fila = (convertView as? LinearLayout) ?: LinearLayout(this@ChatsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(10), dp(8), dp(10))
                addView(TextView(context).apply { textSize = 16f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                addView(TextView(context).apply { textSize = 13f })
            }
            val g = visibles[pos]
            (fila.getChildAt(0) as TextView).text = nombreDe(g.chat)
            val partes = ArrayList<String>()
            if (g.chat.tipo == TipoChat.GRUPO) partes.add("Grupo")
            if (g.chat.tipo == TipoChat.CANAL) partes.add("Canal")
            partes.add(if (g.archivos.size == 1) "1 archivo" else "${g.archivos.size} archivos")
            partes.add(fmtBytes(g.total))
            partes.add("último: ${fmtDia(g.ultimo)}")
            (fila.getChildAt(1) as TextView).text = partes.joinToString(" · ") +
                (if (g.chat.clave == Chat.SIN_CHAT.clave) "\nMás nuevos que la copia, de mensajes borrados o que no son de un chat." else "")
            return fila
        }
    }

    // ---------- Menú ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        if (vista == Vista.LISTA) {
            menu.add(0, 1, 0, "Actualizar").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
            menu.add(0, 2, 1, "Cambiar la clave")
            menu.add(0, 3, 2, "Olvidar la clave y los chats")
        }
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId !in 1..3) return super.onOptionsItemSelected(item)
        if (TrabajoChats.perfil != null) { toast("Esperá a que termine de leer."); return true }
        when (item.itemId) {
            1 -> leer(false)
            2 -> if (CopiasLocales.buscar(perfil).conClave == null) toast("Ahora no hay una copia con clave en el teléfono.")
                else { cambiarClave = true; refrescar() }
            3 -> confirmar("Olvidar la clave y los chats", "WAMedia borra la clave guardada y la lista de chats de ${perfil.nombre}. " +
                "No toca nada de WhatsApp ni tus archivos.", "Olvidar") {
                ClaveGuardada.olvidar(this, perfil)
                Estado.baseChats(this).olvidar(perfil)
                Estado.indices.remove(perfil.id); Estado.porChat.remove(perfil.id); TrabajoChats.fallas.remove(perfil.id)
                refrescar()
            }
        }
        return true
    }

    private companion object {
        val MARCAS = Regex("\\p{Mn}+")
        const val PRIVACIDAD = "Todo se hace en el teléfono: WAMedia no manda a ningún lado la clave, los chats ni los archivos. " +
            "De la copia usa solo la lista de chats y de archivos, no el texto de los mensajes."
    }
}
