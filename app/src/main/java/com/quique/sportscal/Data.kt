package com.quique.sportscal

import android.content.Context
import org.json.JSONArray
import java.net.URL
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val EVENTS_URL =
    "https://raw.githubusercontent.com/Radquique/SportsCal/main/app/src/main/assets/events.json"

const val WINDOW_DAYS = 14L

data class Ev(
    val sport: String, val title: String, val start: OffsetDateTime,
    val comp: String, val venue: String, val tv: String, val tbc: Boolean,
    val url: String, val standing: String, val asof: String, val maps: String = ""
) {
    // Enlace a Google Maps: coordenadas si las hay; si no, el nombre del lugar
    fun mapsLink(): String {
        if (sport != "hija") return ""   // solo los partidos de la hija llevan ubicación
        if (maps.isNotBlank()) return maps
        if (venue.isBlank()) return ""
        return "https://www.google.com/maps/search/?api=1&query=" + java.net.URLEncoder.encode(venue, "UTF-8")
    }
    fun isDaughter() = sport == "hija"
    // La clasificación solo se muestra si es de hoy o de ayer; nunca una antigua
    fun standingText(): String {
        if (standing.isBlank() || asof.isBlank()) return ""
        return try {
            val d = java.time.LocalDate.parse(asof)
            val hoy = java.time.LocalDate.now(ZoneId.of("Europe/Madrid"))
            if (d.isBefore(hoy.minusDays(1))) "" else standing
        } catch (e: Exception) { "" }
    }
    // Color de fondo de cada partido: rosa Barça F, azul Barça M, amarillo la hija
    fun rowColor(): Int = android.graphics.Color.parseColor(
        when (sport) {
            "barca_f" -> "#F9C4DA"
            "barca_m" -> "#BFD9FF"
            "hija" -> "#FFE27A"
            else -> "#00000000"
        }
    )
    fun whenText(): String {
        val z = start.atZoneSameInstant(ZoneId.of("Europe/Madrid"))
        val loc = Locale("es", "ES")
        return if (tbc) z.format(DateTimeFormatter.ofPattern("EEE d MMM", loc)) + " · hora por confirmar"
        else z.format(DateTimeFormatter.ofPattern("EEE d MMM · HH:mm", loc))
    }
}

object Repo {
    private fun parse(json: String): List<Ev> {
        val a = JSONArray(json)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Ev(
                o.getString("sport"), o.getString("title"),
                OffsetDateTime.parse(o.getString("start")),
                o.optString("comp"), o.optString("venue"),
                o.optString("tv", ""), o.optBoolean("tbc", false),
                o.optString("url", ""),
                o.optString("standing", ""), o.optString("asof", "")
            )
        }
    }

    // Debe llamarse fuera del hilo principal
    fun load(ctx: Context): List<Ev> {
        val p = ctx.getSharedPreferences("cache", 0)
        try {
            val c = URL(EVENTS_URL).openConnection()
            c.connectTimeout = 8000
            c.readTimeout = 8000
            val t = c.getInputStream().bufferedReader().readText()
            parse(t) // valida antes de guardar
            p.edit().putString("json", t).apply()
        } catch (e: Exception) { }
        val j = p.getString("json", null)
            ?: ctx.assets.open("events.json").bufferedReader().readText()
        val now = OffsetDateTime.now()
        val limit = now.plusDays(WINDOW_DAYS)
        return (parse(j).filter { it.sport != "hija" } + Fed.load(ctx))
            .filter { it.start.plusHours(if (it.tbc) 24 else 2).isAfter(now) && it.start.isBefore(limit) }
            .sortedBy { it.start }
    }
}
