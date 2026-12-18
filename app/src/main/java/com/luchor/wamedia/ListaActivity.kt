package com.luchor.wamedia

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import com.luchor.wamedia.core.ArchivoMedia
import com.luchor.wamedia.core.Tipo

/** Archivos de mayor a menor, con filtros, selección y acciones. */
class ListaActivity : Pantalla() {
    private var visibles: List<ArchivoMedia> = emptyList()
    private val marcados = LinkedHashSet<String>()
    private var filtroTipo: Tipo? = null
    private var filtroOrigen = 0          // 0 todos, 1 recibidos, 2 enviados
    private lateinit var adaptador: Adaptador
    private lateinit var info: TextView
    private lateinit var bMover: Button
    private lateinit var bBorrar: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Más pesados"
        if (Estado.resultado == null) { finish(); return }

        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }

        val filtros = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tipos = listOf<Tipo?>(null) + Tipo.values().toList()
        filtros.addView(spinner(tipos.map { it?.etiqueta ?: "Todos los tipos" }) { filtroTipo = tipos[it]; filtrar() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        filtros.addView(spinner(listOf("Recibidos y enviados", "Solo recibidos", "Solo enviados")) { filtroOrigen = it; filtrar() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        raiz.addView(filtros)

        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        info = TextView(this).apply { textSize = 13f }
        fila.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(Button(this).apply {
            text = "Marcar todo"; isAllCaps = false
            setOnClickListener {
                if (marcados.size == visibles.size && visibles.isNotEmpty()) marcados.clear()
                else visibles.forEach { marcados.add(it.ruta) }
                adaptador.notifyDataSetChanged(); actualizarBotones()
            }
        })
        raiz.addView(fila)

        val lv = ListView(this)
        adaptador = Adaptador()
        lv.adapter = adaptador
        lv.setOnItemClickListener { _, _, pos, _ -> abrirArchivo(this, visibles[pos].ruta) }
        lv.setOnItemLongClickListener { _, _, pos, _ -> menuArchivo(visibles[pos]); true }
        raiz.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val acciones = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bMover = Button(this).apply { isAllCaps = false; setOnClickListener { accion(false) } }
        bBorrar = Button(this).apply { isAllCaps = false; setOnClickListener { accion(true) } }
        acciones.addView(bMover, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        acciones.addView(bBorrar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        raiz.addView(acciones)

        setContentView(raiz)
        filtrar()
    }

    private fun spinner(opciones: List<String>, alElegir: (Int) -> Unit): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@ListaActivity, android.R.layout.simple_spinner_dropdown_item, opciones)
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            var primera = true
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (primera) { primera = false; return }
                alElegir(pos)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun filtrar() {
        val r = Estado.resultado ?: return finish()
        visibles = r.archivos.filter { a ->
            (filtroTipo == null || a.tipo == filtroTipo) &&
                (filtroOrigen == 0 || (filtroOrigen == 1 && !a.enviado) || (filtroOrigen == 2 && a.enviado))
        }
        val rutas = visibles.mapTo(HashSet()) { it.ruta }
        marcados.retainAll(rutas)
        adaptador.notifyDataSetChanged()
        actualizarBotones()
    }

    /** Menú al mantener apretado un archivo. */
    private fun menuArchivo(a: ArchivoMedia) {
        val opciones = arrayOf(if (a.ruta in marcados) "Desmarcar" else "Marcar", "Abrir", "Abrir ubicación...")
        AlertDialog.Builder(this).setTitle(a.nombre).setItems(opciones) { _, i ->
            when (i) {
                0 -> alternar(a.ruta)
                1 -> abrirArchivo(this, a.ruta)
                2 -> abrirUbicacion(this, a.ruta)
            }
        }.show()
    }

    private fun alternar(ruta: String) {
        if (!marcados.add(ruta)) marcados.remove(ruta)
        adaptador.notifyDataSetChanged(); actualizarBotones()
    }

    private fun actualizarBotones() {
        val total = visibles.sumOf { it.tamanio }
        val sel = visibles.filter { it.ruta in marcados }
        info.text = "${visibles.size} archivos · ${fmtBytes(total)}" +
            (if (sel.isNotEmpty()) "\nMarcados: ${sel.size} · ${fmtBytes(sel.sumOf { it.tamanio })}" else "\nTocá para abrir; usá la casilla para marcar; mantené apretado para más opciones (Abrir ubicación...).")
        bMover.text = "Mover a Revisar"
        bBorrar.text = "Borrar"
        bMover.isEnabled = sel.isNotEmpty(); bBorrar.isEnabled = sel.isNotEmpty()
    }

    private fun accion(borrar: Boolean) {
        val sel = visibles.filter { it.ruta in marcados }
        if (sel.isEmpty()) return
        val cuanto = "${sel.size} archivo(s), ${fmtBytes(sel.sumOf { it.tamanio })}."
        if (borrar) confirmar("Borrar definitivamente", "$cuanto\n\n$AVISO_CHATS\n\nNo se puede deshacer.", "Borrar") { ejecutar(sel, true) }
        else confirmar("Mover a Revisar", "$cuanto\n\n$AVISO_CHATS\n\nDesde «Carpeta Revisar» lo podés restaurar.", "Mover") { ejecutar(sel, false) }
    }

    private fun ejecutar(sel: List<ArchivoMedia>, borrar: Boolean) {
        aplicar(sel, borrar) { marcados.clear(); filtrar() }
    }

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = visibles.size
        override fun getItem(p: Int) = visibles[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
            val fila = (convertView as? LinearLayout) ?: nuevaFila()
            val a = visibles[pos]
            val cb = fila.getChildAt(0) as CheckBox
            val iv = fila.getChildAt(1) as ImageView
            val textos = fila.getChildAt(2) as LinearLayout
            cb.setOnCheckedChangeListener(null)
            cb.isChecked = a.ruta in marcados
            cb.setOnCheckedChangeListener { _, _ -> alternar(a.ruta) }
            Miniaturas.cargar(iv, a, dp(56))
            (textos.getChildAt(0) as TextView).text = a.nombre
            (textos.getChildAt(1) as TextView).text = detalle(a)
            return fila
        }

        private fun nuevaFila(): LinearLayout = LinearLayout(this@ListaActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(CheckBox(context).apply { isFocusable = false })
            addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, LinearLayout.LayoutParams(dp(56), dp(56)))
            val t = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
            t.addView(TextView(context).apply { textSize = 14f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            t.addView(TextView(context).apply { textSize = 12f })
            addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }
}
