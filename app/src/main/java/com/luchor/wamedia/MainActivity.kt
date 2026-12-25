package com.luchor.wamedia

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.view.View
import com.luchor.wamedia.core.Etapa
import com.luchor.wamedia.core.Inspector
import com.luchor.wamedia.core.LectorDeChats
import java.util.concurrent.atomic.AtomicBoolean

/** Pantalla principal: permiso, escaneo, resumen y accesos a las listas. */
class MainActivity : Pantalla() {
    private var trabajando = false
    private var cancelado = AtomicBoolean(false)
    private lateinit var estado: TextView
    private lateinit var barra: ProgressBar
    private lateinit var resumen: LinearLayout
    private lateinit var botonEscanear: android.widget.Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "WAMedia"
        if (TrabajoChats.perfil == null) LectorDeChats(this).limpiarRestos()
    }

    override fun onResume() {
        super.onResume()
        if (!trabajando) armar()
    }

    private fun armar() {
        nuevaColumna()
        if (!Permisos.archivos()) {
            titulo("Falta un permiso")
            texto("Para revisar los archivos de WhatsApp, WAMedia necesita «Acceso a todos los archivos». " +
                "Solo lee la carpeta Media de WhatsApp y su propia carpeta «WAMedia-Revisar».")
            boton("Dar acceso a todos los archivos") { Permisos.pedirArchivos(this) }
            pie()
            return
        }

        titulo("Escanear WhatsApp Media")
        opciones()
        estado = texto("", tam = 14f)
        barra = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE; isIndeterminate = true
        }
        col.addView(barra)
        botonEscanear = boton(if (Estado.resultado == null) "Escanear" else "Escanear de nuevo") { escanear() }

        resumen = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(resumen)
        mostrarResumen()
        pie()
    }

    private fun opciones() {
        val fila = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        TextView(this).apply { text = "Tamaño mínimo: "; textSize = 15f }.also { fila.addView(it) }
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, Ajustes.MINIMOS.map { it.second })
        val actual = Ajustes.MINIMOS.indexOfFirst { it.first == Ajustes.minimo(this) }
        sp.setSelection(if (actual >= 0) actual else 1)
        sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { Ajustes.setMinimo(this@MainActivity, Ajustes.MINIMOS[pos].first) }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        fila.addView(sp)
        col.addView(fila)
        CheckBox(this).apply {
            text = "Incluir WhatsApp Business"; isChecked = Ajustes.business(this@MainActivity)
            setOnCheckedChangeListener { _, c -> Ajustes.setBusiness(this@MainActivity, c) }
        }.also { col.addView(it) }
        CheckBox(this).apply {
            text = "Buscar duplicados (compara el contenido; la primera vez tarda más)"
            isChecked = Ajustes.duplicados(this@MainActivity)
            setOnCheckedChangeListener { _, c -> Ajustes.setDuplicados(this@MainActivity, c) }
        }.also { col.addView(it) }
    }

    private fun escanear() {
        if (trabajando) { cancelado.set(true); return }
        trabajando = true
        cancelado = AtomicBoolean(false)
        val corte = cancelado
        barra.visibility = View.VISIBLE
        barra.isIndeterminate = true
        resumen.removeAllViews()
        estado.text = "Buscando archivos…"
        botonEscanear.text = "Cancelar"
        val perfiles = Ajustes.perfiles(this)
        val minimo = Ajustes.minimo(this)
        val dup = Ajustes.duplicados(this)
        Thread {
            // Si ya se leyó la copia de WhatsApp, los listados muestran en qué chat está cada archivo.
            val indices = try { perfiles.mapNotNull { Estado.baseChats(this).cargar(it) } } catch (e: Exception) { emptyList() }
            if (indices.isNotEmpty()) Contactos.cargar(this)
            val r = try {
                Inspector(this).inspeccionar(perfiles, minimo, dup, corte) { etapa, hechos, total, bytes ->
                    ui.post {
                        when (etapa) {
                            Etapa.ESCANEANDO -> estado.text = "Buscando archivos… $hechos (${fmtBytes(bytes)})"
                            Etapa.HUELLAS -> {
                                barra.isIndeterminate = total == 0
                                if (total > 0) { barra.max = total; barra.progress = hechos }
                                estado.text = "Comparando contenidos… $hechos de $total"
                            }
                            Etapa.LISTO -> {}
                        }
                    }
                }
            } catch (e: Exception) { null }
            ui.post {
                trabajando = false
                for (i in indices) Estado.indices.getOrPut(i.perfil.id) { i }
                if (r == null) toast("No se pudo escanear.")
                else if (corte.get()) toast("Escaneo cancelado.")
                else Estado.resultado = r
                if (!isDestroyed) armar()
            }
        }.start()
    }

    private fun mostrarResumen() {
        val r = Estado.resultado
        val rev = Estado.revisar(this)
        if (r == null) {
            texto("Todavía no escaneaste. El escaneo mira la carpeta Media de WhatsApp (imágenes, videos, audios, " +
                "documentos, notas de voz, stickers y estados) y, si lo dejás marcado, busca archivos repetidos.", resumen)
        } else {
            titulo("Resultado", resumen)
            texto("${fmtBytes(r.total)} en ${r.archivos.size} archivos (escaneo del ${fmtFecha(r.fecha)}).", resumen)
            for ((t, n, b) in r.porTipo()) texto("• ${t.etiqueta}: ${fmtBytes(b)} ($n)", resumen, 14f)
            texto("Enviados por vos (carpetas «Sent»): ${fmtBytes(r.enviados)}", resumen, 14f)
            if (r.duplicadosBuscados) {
                texto(if (r.grupos.isEmpty()) "Sin archivos repetidos."
                    else "Repetidos: ${r.grupos.size} archivos con copias; dejando una sola copia se liberan ${fmtBytes(r.recuperable)}.", resumen)
            }
            boton("Más pesados", resumen) { startActivity(Intent(this, ListaActivity::class.java)) }
            if (r.duplicadosBuscados) {
                boton("Repetidos (${r.grupos.size})", resumen) { startActivity(Intent(this, DuplicadosActivity::class.java)) }
            }
        }
        boton("Por chat (buscar por contacto o grupo)", resumen) { startActivity(Intent(this, ChatsActivity::class.java)) }
        val n = rev.movidos().size
        boton("Carpeta Revisar ($n · ${fmtBytes(rev.totalBytes())})", resumen) { startActivity(Intent(this, RevisarActivity::class.java)) }
        texto("Mover a «Revisar» saca el archivo de WhatsApp sin borrarlo: después lo restaurás o lo borrás definitivamente. " +
            "Ojo: un archivo repetido o reenviado suele ser el mismo para todos los chats donde aparece.", resumen, 13f)
    }

    private fun pie() {
        texto("WAMedia ${versionApp(this)}", tam = 12f)
        boton("Buscar versión nueva") { Actualizador.buscarAhora(this) }
        boton("Ver versiones en GitHub") {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$REPO/releases"))) } catch (e: Exception) { }
        }
    }
}
