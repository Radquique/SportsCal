package com.quique.sportscal

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Toast
import android.widget.ListView
import android.widget.TextView

class MainActivity : Activity() {
    private var all = listOf<Ev>()
    private var filter = "all"
    private lateinit var lv: ListView

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        setContentView(R.layout.activity_main)
        lv = findViewById(R.id.list)
        lv.emptyView = findViewById(R.id.empty)
        lv.setOnItemClickListener { _, _, pos, _ ->
            val e = lv.adapter.getItem(pos) as Ev
            val opciones = ArrayList<String>()
            val destinos = ArrayList<String>()
            if (e.mapsLink().isNotBlank()) {
                opciones.add("📍 Cómo llegar (Google Maps)")
                destinos.add(e.mapsLink())
            }
            if (e.url.isNotBlank()) {
                opciones.add("🔗 Ver fuente")
                destinos.add(e.url)
            }
            if (destinos.size == 1) {
                abrir(destinos[0])
            } else if (destinos.size > 1) {
                AlertDialog.Builder(this)
                    .setTitle(e.title)
                    .setItems(opciones.toTypedArray()) { _, i -> abrir(destinos[i]) }
                    .show()
            }
        }
        val bar = findViewById<LinearLayout>(R.id.bar)
        for (i in 0 until bar.childCount) {
            val b = bar.getChildAt(i)
            b.setOnClickListener { filter = b.tag as String; show() }
        }
        findViewById<View>(R.id.btnRefresh).setOnClickListener { reload(true) }
        reload(false)
    }

    private fun abrir(u: String) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
    }

    private fun reload(notify: Boolean) {
        Thread {
            val l = Repo.load(this)
            runOnUiThread {
                all = l
                show()
                if (notify) Toast.makeText(this, "Actualizado", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun show() {
        val l = all.filter { filter == "all" || it.sport == filter }
        lv.adapter = object : ArrayAdapter<Ev>(this, 0, l) {
            override fun getView(p: Int, v: View?, g: ViewGroup): View {
                val r = v ?: layoutInflater.inflate(R.layout.item_event, g, false)
                val e = getItem(p)!!
                r.setBackgroundColor(e.rowColor())
                r.findViewById<TextView>(R.id.t1).text = e.title
                r.findViewById<TextView>(R.id.t2).text = e.whenText()
                val place = listOf(e.comp, e.venue).filter { it.isNotBlank() }.joinToString(" · ")
                val tv = if (e.tv.isBlank()) "" else "\n📺 ${e.tv}"
                val mapa = if (e.mapsLink().isBlank()) "" else "\n📍 Cómo llegar"
                val link = if (e.url.isBlank()) "" else "\n🔗 Ver fuente"
                val st = e.standingText().let { if (it.isBlank()) "" else "\n$it" }
                r.findViewById<TextView>(R.id.t3).text = place + tv + st + mapa + link
                return r
            }
        }
    }
}
