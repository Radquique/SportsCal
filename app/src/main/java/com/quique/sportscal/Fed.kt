package com.quique.sportscal

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Partidos y clasificación de la hija: se leen DIRECTAMENTE desde el móvil
// (los servidores de GitHub no pueden entrar en la web de la federación).
object Fed {
    private const val BASE = "https://resultadosvoleibol.isquad.es/maqueta/"
    private const val TORNEO = "4148"
    private const val TEAM = 3017
    private const val VISTA =
        BASE + "#v=equipo&t=17&am=0&s=1&se=0&temp=2627&cat=362&comp=1394&id=4148&team=3017"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    private val MAD = ZoneId.of("Europe/Madrid")
    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val MESES = arrayOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
    private val MINUS = setOf("DE", "DEL", "LA", "EL", "I", "DELS", "LES")
    private val SIGLAS = setOf("CV", "CF", "CE", "CEM", "PEM", "ZEM", "AVA", "FC", "UE", "CN", "CB", "BCN", "SPSP")

    private class Fila(val id: Int, val pos: Int, val pts: Int)

    private fun request(url: String, token: String?, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", UA)
        if (body != null) {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.setRequestProperty("Origin", "https://resultadosvoleibol.isquad.es")
            c.setRequestProperty("Referer", BASE)
            if (token != null) c.setRequestProperty("X-Client-Token", token)
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        try {
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun fetchRaw(): Pair<String, String> {
        val html = request(BASE, null, null)
        val token = Regex("<meta name=\"client-token\" content=\"([^\"]+)\"").find(html)?.groupValues?.get(1)
            ?: throw IllegalStateException("sin token")
        val api = BASE + "json/beta.php"
        val torneo = request(api, token, "tipo=torneo&id=$TORNEO")
        val actual = JSONObject(torneo).getInt("actual")
        val clas = request(api, token, "tipo=clasificacion&se=0&id=$TORNEO&j=$actual")
        return Pair(torneo, clas)
    }

    private fun nombre(s: String): String =
        s.trim().split(" ").filter { it.isNotEmpty() }.joinToString(" ") { w ->
            when {
                w in MINUS -> w.lowercase()
                w in SIGLAS -> w
                else -> w.substring(0, 1) + w.substring(1).lowercase()
            }
        }

    // La tabla solo se acepta si las posiciones son 1..n seguidas
    private fun tabla(c: String): Map<Int, Fila>? {
        val filas = JSONObject(c).getJSONArray("filas")
        val lista = ArrayList<Fila>()
        for (i in 0 until filas.length()) {
            val f = filas.getJSONObject(i)
            lista.add(Fila(f.getString("id_equipo").toInt(), f.getString("posicion").toInt(), f.getString("puntos").toInt()))
        }
        lista.sortBy { it.pos }
        if (lista.size < 4) return null
        for (i in lista.indices) if (lista[i].pos != i + 1) return null
        return lista.associateBy { it.id }
    }

    private fun build(t: String, c: String?, hoy: LocalDate): List<Ev> {
        val partidos = JSONObject(t).getJSONArray("partidos")
        val tab = if (c != null) tabla(c) else null
        val out = ArrayList<Ev>()
        for (i in 0 until partidos.length()) {
            val p = partidos.getJSONObject(i)
            val l = p.getJSONObject("l")
            val v = p.getJSONObject("v")
            val lid = l.getInt("id")
            val vid = v.getInt("id")
            if (lid != TEAM && vid != TEAM) continue
            if (p.optString("estado") == "Finalizado") continue
            val f = LocalDateTime.parse(p.getString("fecha"), FMT)
            val tbc = f.hour == 0 && f.minute == 0
            val nl = nombre(l.getString("n"))
            val nv = nombre(v.getString("n"))
            val campo = p.optString("campo", "")
            val partes = campo.split(" - ")
            val venue = when {
                campo.isBlank() -> ""
                partes.size >= 2 -> nombre(partes[0]) + " (" + partes[1].trim().lowercase() + ")"
                else -> nombre(campo)
            }
            var standing = ""
            var asof = ""
            val fl = tab?.get(lid)
            val fv = tab?.get(vid)
            if (fl != null && fv != null) {
                standing = "📊 Clasificación (" + hoy.dayOfMonth + " " + MESES[hoy.monthValue - 1] + ")\n" +
                    nl + ": " + fl.pos + "º · " + fl.pts + " pts\n" +
                    nv + ": " + fv.pos + "º · " + fv.pts + " pts"
                asof = hoy.toString()
            }
            val lat = p.optString("lat", "")
            val lon = p.optString("lon", "")
            val maps = if (lat.isNotBlank() && lon.isNotBlank())
                "https://www.google.com/maps/search/?api=1&query=$lat,$lon" else ""
            out.add(
                Ev(
                    "hija", "$nl – $nv", f.atZone(MAD).toOffsetDateTime(),
                    "3a Div. Cadet Fem · " + nombre(p.optString("grupo", "")) + " · J" + p.optInt("j"),
                    venue, "", tbc, VISTA, standing, asof, maps
                )
            )
        }
        return out
    }

    // Debe llamarse fuera del hilo principal
    fun load(ctx: Context): List<Ev> {
        val p = ctx.getSharedPreferences("cache", 0)
        val hoy = LocalDate.now(MAD)
        try {
            val (t, c) = fetchRaw()
            JSONObject(t)
            JSONObject(c)
            p.edit().putString("fed_t", t).putString("fed_c", c).putString("fed_d", hoy.toString()).apply()
        } catch (e: Exception) { }
        val t = p.getString("fed_t", null) ?: return emptyList()
        val c = p.getString("fed_c", null)
        val dia = p.getString("fed_d", "") ?: ""
        // Una clasificación guardada de hace más de un día NO se usa nunca
        val fresca = try { !LocalDate.parse(dia).isBefore(hoy.minusDays(1)) } catch (e: Exception) { false }
        return try {
            build(t, if (fresca) c else null, if (fresca) LocalDate.parse(dia) else hoy)
        } catch (e: Exception) {
            emptyList()
        }
    }
}
