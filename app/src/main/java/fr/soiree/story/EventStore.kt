package fr.soiree.story

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Une soirée enregistrée dans l'agenda. */
data class SavedEvent(
    val id: Long,
    val time: Long, // date + heure en millisecondes
    val theme: String,
    val title: String,
    val place: String,
    val details: String,
) {
    fun displayTitle(): String = title.ifBlank { theme }

    fun toParty(): Party = Party(
        theme = theme,
        title = title,
        date = Fmt.longDate(time),
        time = Fmt.hour(time),
        place = place,
        details = details,
    )
}

object Fmt {
    private val fr = Locale.FRENCH
    fun longDate(t: Long): String =
        SimpleDateFormat("EEEE d MMMM", fr).format(Date(t)).replaceFirstChar { it.titlecase(fr) }
    fun hour(t: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return String.format(fr, "%02dh%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }
    fun dayAbbr(t: Long): String =
        SimpleDateFormat("EEE", fr).format(Date(t)).trimEnd('.').uppercase(fr)
    fun dayNum(t: Long): String = SimpleDateFormat("d", fr).format(Date(t))
    fun month(c: Calendar): String =
        SimpleDateFormat("MMMM", fr).format(c.time).replaceFirstChar { it.titlecase(fr) }
}

object EventStore {
    private const val KEY = "events"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("soiree", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<SavedEvent> {
        val raw = prefs(ctx).getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        val out = ArrayList<SavedEvent>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += SavedEvent(
                id = o.optLong("id"),
                time = o.optLong("time"),
                theme = o.optString("theme"),
                title = o.optString("title"),
                place = o.optString("place"),
                details = o.optString("details"),
            )
        }
        return out.sortedBy { it.time }
    }

    fun get(ctx: Context, id: Long): SavedEvent? = all(ctx).firstOrNull { it.id == id }

    /** Les soirées du mois (year, month 0-11). */
    fun ofMonth(ctx: Context, year: Int, month: Int): List<SavedEvent> {
        val c = Calendar.getInstance()
        return all(ctx).filter {
            c.timeInMillis = it.time
            c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == month
        }
    }

    /** Ajoute ou remplace (même id). */
    fun save(ctx: Context, e: SavedEvent) {
        val list = all(ctx).filter { it.id != e.id } + e
        write(ctx, list)
    }

    fun delete(ctx: Context, id: Long) = write(ctx, all(ctx).filter { it.id != id })

    private fun write(ctx: Context, list: List<SavedEvent>) {
        val arr = JSONArray()
        list.sortedBy { it.time }.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("time", it.time); put("theme", it.theme)
                put("title", it.title); put("place", it.place); put("details", it.details)
            })
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }
}
