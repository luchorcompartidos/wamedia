package com.luchor.wamedia

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.luchor.wamedia.core.Movido

/** Archivos sacados de WhatsApp que esperan: restaurar a su lugar o borrar definitivamente. */
class RevisarActivity : Pantalla() {
    private var lista: List<Movido> = emptyList()
    private lateinit var adaptador: Adaptador
    private lateinit var info: TextView
    private lateinit var bRestaurar: Button
    private lateinit var bVaciar: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Carpeta Revisar"
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        info = TextView(this).apply { textSize = 13f; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        raiz.addView(info)
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bRestaurar = Button(this).apply { text = "Restaurar todo"; isAllCaps = false; setOnClickListener { restaurarTodo() } }
        bVaciar = Button(this).apply { text = "Vaciar (borrar todo)"; isAllCaps = false; setOnClickListener { vaciar() } }
        fila.addView(bRestaurar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(bVaciar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        raiz.addView(fila)
        val lv = ListView(this)
        adaptador = Adaptador()
        lv.adapter = adaptador
        lv.setOnItemClickListener { _, _, pos, _ -> opciones(lista[pos]) }
        raiz.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(raiz)
        refrescar()
    }

    private fun refrescar() {
        val rev = Estado.revisar(this)
        lista = rev.movidos().sortedByDescending { it.fecha }
        info.text = if (lista.isEmpty()) "La carpeta está vacía."
            else "${lista.size} archivos · ${fmtBytes(rev.totalBytes())} (siguen ocupando lugar en el teléfono hasta que los borres).\n" +
                "Carpeta: ${rev.carpeta.absolutePath}. Tocá un archivo para restaurarlo, abrirlo o borrarlo."
        bRestaurar.isEnabled = lista.isNotEmpty(); bVaciar.isEnabled = lista.isNotEmpty()
        adaptador.notifyDataSetChanged()
    }

    private fun opciones(m: Movido) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        c.addView(TextView(this).apply { textSize = 14f; text = "${fmtBytes(m.tamanio)} · movido el ${fmtFecha(m.fecha)}\nLugar original: ${m.original}" })
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fila.addView(Button(this).apply { text = "Abrir"; isAllCaps = false; setOnClickListener { abrirArchivo(this@RevisarActivity, m.actual) } },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(Button(this).apply { text = "Abrir ubicación"; isAllCaps = false; setOnClickListener { abrirUbicacion(this@RevisarActivity, m.actual) } },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(fila)
        AlertDialog.Builder(this).setTitle(m.nombre).setView(c)
            .setPositiveButton("Restaurar") { _, _ -> trabajar("Restaurando…") { Estado.revisar(this).restaurar(m) } }
            .setNeutralButton("Cerrar", null)
            .setNegativeButton("Borrar") { _, _ ->
                confirmar("Borrar definitivamente", "${m.nombre} (${fmtBytes(m.tamanio)}). No se puede deshacer.", "Borrar") {
                    trabajar("Borrando…") { Estado.revisar(this).borrar(m) }
                }
            }.show()
    }

    private fun restaurarTodo() {
        confirmar("Restaurar todo", "Vuelven a su lugar en WhatsApp ${lista.size} archivos (${fmtBytes(lista.sumOf { it.tamanio })}).", "Restaurar") {
            val copia = lista.toList()
            trabajar("Restaurando…") { copia.count { Estado.revisar(this).restaurar(it) } == copia.size }
        }
    }

    private fun vaciar() {
        confirmar("Vaciar la carpeta", "Se borran definitivamente ${lista.size} archivos (${fmtBytes(lista.sumOf { it.tamanio })}). No se puede deshacer.", "Borrar todo") {
            val copia = lista.toList()
            trabajar("Borrando…") { copia.count { Estado.revisar(this).borrar(it) } == copia.size }
        }
    }

    private fun trabajar(msj: String, tarea: () -> Boolean) {
        val d = AlertDialog.Builder(this).setMessage(msj).setCancelable(false).show()
        Thread {
            val ok = try { tarea() } catch (e: Exception) { false }
            ui.post {
                d.dismiss()
                if (!ok) toast("Algún archivo no se pudo procesar (por ejemplo, si ya existe otro con el mismo nombre en el lugar original).")
                // Un archivo restaurado vuelve a WhatsApp: el próximo escaneo lo vuelve a contar.
                Estado.porChat.clear()
                refrescar()
            }
        }.start()
    }

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = lista.size
        override fun getItem(p: Int) = lista[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
            val t = (convertView as? TextView) ?: TextView(this@RevisarActivity).apply { textSize = 13f; setPadding(dp(8), dp(8), dp(8), dp(8)) }
            val m = lista[pos]
            t.text = "${m.nombre}\n${fmtBytes(m.tamanio)} · ${fmtFecha(m.fecha)} · ${m.original.substringBeforeLast('/').substringAfterLast("/Media/", "")}"
            return t
        }
    }
}
