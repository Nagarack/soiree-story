package fr.soiree.story

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Transforme une phrase dictée en champs de soirée, grâce à l'IA (avec un repli simple sans IA). */
object VoiceParser {

    data class Fields(
        val theme: String? = null,
        val title: String? = null,
        val dateMillis: Long? = null, // jour (minuit) choisi
        val hour: Int? = null,
        val minute: Int? = null,
        val place: String? = null,
        val details: String? = null,
        val viaAi: Boolean = false,
    )

    private val FR = Locale.FRENCH

    fun parse(text: String, key: String, cf: ImageGen.Cf?): Fields {
        val today = SimpleDateFormat("EEEE d MMMM yyyy", FR).format(Date())
        val system = "Tu extrais les informations d'une annonce de soirée dictée à voix haute en français. " +
            "Nous sommes le $today. Réponds UNIQUEMENT avec un objet JSON, sans texte autour, avec ces clés : " +
            "\"theme\" (le thème ou l'ambiance de la soirée, enrichi des éléments visuels cités : décor, costumes, objets), " +
            "\"title\" (un titre court et accrocheur de 1 à 4 mots ; reprends celui dicté s'il y en a un, sinon invente-le d'après le thème), " +
            "\"date\" (format AAAA-MM-JJ ; calcule les dates relatives comme « samedi prochain » ou « le 18 » à partir d'aujourd'hui, toujours dans le futur), " +
            "\"time\" (format HH:MM sur 24 h ; « 9 heures du soir » = 21:00), " +
            "\"place\" (le lieu tel que dit, avec la ville si elle est citée), " +
            "\"details\" (infos pratiques : prix, dress code, DJ, réservation…, en une ou deux phrases courtes, bien écrites). " +
            "Mets null pour toute information non dite. Corrige les fautes de la dictée."
        val raw = ImageGen.askText(system, "Dictée : $text", key, cf)
        val json = raw?.let { r ->
            val a = r.indexOf('{'); val b = r.lastIndexOf('}')
            if (a >= 0 && b > a) try { JSONObject(r.substring(a, b + 1)) } catch (e: Exception) { null } else null
        } ?: return fallback(text)

        fun str(k: String) = json.optString(k, "").trim().takeIf { it.isNotEmpty() && it != "null" }
        var dateMillis: Long? = null
        str("date")?.let { d ->
            try {
                val dt = SimpleDateFormat("yyyy-MM-dd", FR).parse(d)
                if (dt != null) dateMillis = dt.time
            } catch (e: Exception) {}
        }
        var h: Int? = null; var m: Int? = null
        str("time")?.let { t ->
            Regex("(\\d{1,2})\\s*[:hH]\\s*(\\d{2})?").find(t)?.let {
                h = it.groupValues[1].toIntOrNull()?.takeIf { v -> v in 0..23 }
                m = it.groupValues[2].toIntOrNull() ?: 0
            }
        }
        return Fields(str("theme"), str("title"), dateMillis, h, m, str("place"), str("details"), viaAi = true)
    }

    /** Sans IA : on repère au moins l'heure et la date, le reste va dans le thème. */
    private fun fallback(text: String): Fields {
        val t = text.lowercase(FR)
        var h: Int? = null; var m: Int? = null
        Regex("(\\d{1,2})\\s*(?:h|heures?)\\s*(\\d{2})?").find(t)?.let {
            h = it.groupValues[1].toIntOrNull()?.takeIf { v -> v in 0..23 }
            m = it.groupValues[2].toIntOrNull() ?: 0
            if (h != null && h!! < 12 && (t.contains("soir") || t.contains("nuit"))) h = h!! + 12
        }
        val months = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
        var date: Long? = null
        Regex("(\\d{1,2})\\s+(${months.joinToString("|")})").find(t)?.let {
            val c = Calendar.getInstance()
            val now = c.timeInMillis
            c.set(Calendar.MONTH, months.indexOf(it.groupValues[2]))
            c.set(Calendar.DAY_OF_MONTH, it.groupValues[1].toInt())
            if (c.timeInMillis < now - 86_400_000L) c.add(Calendar.YEAR, 1)
            date = c.timeInMillis
        }
        return Fields(theme = text.trim(), dateMillis = date, hour = h, minute = m)
    }
}
