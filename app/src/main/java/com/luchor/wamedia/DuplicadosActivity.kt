package com.luchor.wamedia

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import com.luchor.wamedia.core.ArchivoMedia
import com.luchor.wamedia.core.GrupoDuplicado

/** Archivos con el mismo contenido en varios lugares (reenviados, enviados y recibidos, etc.). */
class DuplicadosActivity : Pantalla() {
    private var grupos: List<GrupoDuplicado> = emptyList()
    private lateinit var adaptador: Adaptador
    private lateinit var info: TextView
    private lateinit var bTodos: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Repetidos"
        if (Estado.resultado == null) { finish(); return }

        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(4), dp(8), dp(4)) }
        info = TextView(this).apply { textSize = 13f; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        raiz.addView(info)
        bTodos = Button(this).apply { isAllCaps = false; setOnClickListener { dejarUnaEnTodos() } }
        raiz.addView(bTodos)

        val lv = ListView(this)
        adaptador = Adaptador()
        lv.adapter = adaptador
        lv.setOnItemClickListener { _, _, pos, _ -> abrirGrupo(grupos[pos]) }
        raiz.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(raiz)
        refrescar()
    }

    private fun refrescar() {
        grupos = Estado.resultado?.grupos ?: emptyList()
        val rec = grupos.sumOf { it.recuperable }
        info.text = if (grupos.isEmpty()) "No quedan archivos repetidos."
            else "${grupos.size} archivos tienen copias. Dejando una sola copia de cada uno se liberan ${fmtBytes(rec)}.\n" +
                "Tocá uno para ver dónde está cada copia y elegir cuáles sacar."
        bTodos.text = "Dejar una sola copia en todos (${fmtBytes(rec)})"
        bTodos.isEnabled = grupos.isNotEmpty()
        adaptador.notifyDataSetChanged()
    }

    private fun lugar(a: ArchivoMedia): String {
        val partes = ArrayList<String>()
        partes.add(a.carpeta.ifEmpty { "Media" })
        if (a.enviado) partes.add("Sent")
        if (a.privado) partes.add("Private")
        if (a.perfil.id != "wa") partes.add(a.perfil.nombre)
        return partes.joinToString(" / ")
    }

    private fun abrirGrupo(g: GrupoDuplicado) {
        val conservar = g.sugerirConservar()
        val marcados = HashSet<String>()
        g.archivos.forEach { if (it.ruta != conservar.ruta) marcados.add(it.ruta) }

        val sv = ScrollView(this)
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        sv.addView(c)
        c.addView(TextView(this).apply {
            textSize = 13f
            text = "${g.archivos.size} copias de ${fmtBytes(g.tamanio)}. Marcá las que querés sacar " +
                "(viene marcado todo menos la copia sugerida para conservar). Tocá «Abrir» para verla o «Ubicación» para ver su carpeta."
        })
        for (a in g.archivos.sortedBy { it.modificado }) {
            val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            val cb = CheckBox(this).apply {
                isChecked = a.ruta in marcados
                text = a.nombre + "\n" + lugar(a) + " · " + fmtDia(a.fechaNombre ?: a.modificado) +
                    (if (a.ruta == conservar.ruta) " · sugerida para conservar" else "") +
                    (enChats(a)?.let { "\n$it" } ?: "")
                textSize = 13f
                setOnCheckedChangeListener { _, ch -> if (ch) marcados.add(a.ruta) else marcados.remove(a.ruta) }
            }
            fila.addView(cb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val botones = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            botones.addView(Button(this).apply { text = "Abrir"; isAllCaps = false; setOnClickListener { abrirArchivo(this@DuplicadosActivity, a.ruta) } })
            botones.addView(Button(this).apply { text = "Ubicación"; isAllCaps = false; setOnClickListener { abrirUbicacion(this@DuplicadosActivity, a.ruta) } })
            fila.addView(botones)
            c.addView(fila)
        }

        AlertDialog.Builder(this).setTitle("Copias").setView(sv)
            .setPositiveButton("Mover marcadas a Revisar") { _, _ -> aplicarMarcadas(g, marcados, false) }
            .setNeutralButton("Borrar marcadas") { _, _ -> aplicarMarcadas(g, marcados, true) }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun aplicarMarcadas(g: GrupoDuplicado, marcados: Set<String>, borrar: Boolean) {
        val sel = g.archivos.filter { it.ruta in marcados }
        if (sel.isEmpty()) return
        val msj = "${sel.size} copia(s), ${fmtBytes(sel.sumOf { it.tamanio })}." +
            (if (sel.size == g.archivos.size) "\n\nOjo: marcaste todas las copias, no queda ninguna." else "") +
            "\n\n$AVISO_CHATS"
        if (borrar) confirmar("Borrar definitivamente", "$msj\n\nNo se puede deshacer.", "Borrar") { aplicar(sel, true) { refrescar() } }
        else confirmar("Mover a Revisar", msj, "Mover") { aplicar(sel, false) { refrescar() } }
    }

    private fun dejarUnaEnTodos() {
        val sel = grupos.flatMap { g -> val k = g.sugerirConservar(); g.archivos.filter { it.ruta != k.ruta } }
        if (sel.isEmpty()) return
        confirmar("Dejar una sola copia",
            "Se mueven a Revisar ${sel.size} copias (${fmtBytes(sel.sumOf { it.tamanio })}) y de cada archivo queda la copia " +
                "recibida más vieja (si no hay recibida, la enviada más vieja).\n\n$AVISO_CHATS\n\nDesde «Carpeta Revisar» se pueden restaurar.",
            "Mover") { aplicar(sel, false) { refrescar() } }
    }

    private inner class Adaptador : BaseAdapter() {
        override fun getCount() = grupos.size
        override fun getItem(p: Int) = grupos[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
            val fila = (convertView as? LinearLayout) ?: nuevaFila()
            val g = grupos[pos]
            val k = g.sugerirConservar()
            Miniaturas.cargar(fila.getChildAt(0) as ImageView, k, dp(56))
            val t = fila.getChildAt(1) as LinearLayout
            (t.getChildAt(0) as TextView).text = "${g.archivos.size} copias · ${fmtBytes(g.tamanio)} c/u · se liberan ${fmtBytes(g.recuperable)}"
            val enviadas = g.archivos.count { it.enviado }
            (t.getChildAt(1) as TextView).text = "${k.tipo.etiqueta} · ${g.archivos.size - enviadas} recibida(s), $enviadas enviada(s)\n" +
                g.archivos.map { lugar(it) }.distinct().joinToString(", ")
            return fila
        }

        private fun nuevaFila(): LinearLayout = LinearLayout(this@DuplicadosActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, LinearLayout.LayoutParams(dp(56), dp(56)))
            val t = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
            t.addView(TextView(context).apply { textSize = 14f })
            t.addView(TextView(context).apply { textSize = 12f })
            addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }
}
