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
    val cancelled: Boolean = false,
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
                cancelled = o.optBoolean("cancelled", false),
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

    /** Les soirées entre start (inclus) et end (exclu), en millisecondes. */
    fun ofRange(ctx: Context, start: Long, end: Long): List<SavedEvent> =
        all(ctx).filter { it.time in start until end }

    /** Ajoute ou remplace (même id). */
    fun save(ctx: Context, e: SavedEvent) {
        val list = all(ctx).filter { it.id != e.id } + e
        write(ctx, list)
    }

    fun setCancelled(ctx: Context, id: Long, cancelled: Boolean) {
        val e = get(ctx, id) ?: return
        save(ctx, e.copy(cancelled = cancelled))
    }

    fun delete(ctx: Context, id: Long) {
        write(ctx, all(ctx).filter { it.id != id })
        posterFile(ctx, id).delete()
        photoFile(ctx, id).delete()
        bgFile(ctx, id).delete()
        prefs(ctx).edit().remove("bgkey_$id").apply()
    }

    // ---- Images enregistrées de chaque soirée ----

    private fun dir(ctx: Context) = java.io.File(ctx.filesDir, "posters").apply { mkdirs() }
    fun posterFile(ctx: Context, id: Long) = java.io.File(dir(ctx), "$id.jpg")
    private fun bgFile(ctx: Context, id: Long) = java.io.File(dir(ctx), "${id}_bg.jpg")

    /** Enregistre l'affiche finale et l'illustration seule (pour pouvoir modifier le texte plus tard). */
    fun saveImages(ctx: Context, id: Long, poster: android.graphics.Bitmap, background: android.graphics.Bitmap?, bgKey: String) {
        try {
            java.io.FileOutputStream(posterFile(ctx, id)).use { poster.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
            if (background != null) {
                java.io.FileOutputStream(bgFile(ctx, id)).use { background.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
                prefs(ctx).edit().putString("bgkey_$id", bgKey).apply()
            }
        } catch (e: Exception) { }
    }

    fun hasPoster(ctx: Context, id: Long) = posterFile(ctx, id).exists()

    // ---- Photo de départ de la soirée (si l'utilisateur en a fourni une) ----
    private fun photoFile(ctx: Context, id: Long) = java.io.File(dir(ctx), "${id}_photo.jpg")

    fun savePhoto(ctx: Context, id: Long, photo: android.graphics.Bitmap?, mode: String) {
        val f = photoFile(ctx, id)
        if (photo == null) { f.delete(); prefs(ctx).edit().remove("photomode_$id").apply(); return }
        try {
            java.io.FileOutputStream(f).use { photo.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
            prefs(ctx).edit().putString("photomode_$id", mode).apply()
        } catch (e: Exception) { }
    }

    fun loadPhoto(ctx: Context, id: Long): Pair<android.graphics.Bitmap, String>? {
        val f = photoFile(ctx, id)
        if (!f.exists()) return null
        val b = try { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } catch (e: Exception) { null } ?: return null
        return b to prefs(ctx).getString("photomode_$id", "TRANSFORM").orEmpty()
    }

    /** Charge l'affiche (réduite si maxWidth est donné, pour les vignettes). */
    fun loadPoster(ctx: Context, id: Long, maxWidth: Int = 0): android.graphics.Bitmap? {
        val f = posterFile(ctx, id)
        if (!f.exists()) return null
        val opts = android.graphics.BitmapFactory.Options()
        if (maxWidth > 0) {
            opts.inJustDecodeBounds = true
            android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts)
            var sample = 1
            while (opts.outWidth / (sample * 2) >= maxWidth) sample *= 2
            opts.inJustDecodeBounds = false
            opts.inSampleSize = sample
        }
        return try { android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts) } catch (e: Exception) { null }
    }

    fun loadBackground(ctx: Context, id: Long): Pair<android.graphics.Bitmap, String>? {
        val f = bgFile(ctx, id)
        val key = prefs(ctx).getString("bgkey_$id", null) ?: return null
        if (!f.exists()) return null
        val b = try { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } catch (e: Exception) { null } ?: return null
        return b to key
    }

    private fun write(ctx: Context, list: List<SavedEvent>) {
        val arr = JSONArray()
        list.sortedBy { it.time }.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("time", it.time); put("theme", it.theme)
                put("title", it.title); put("place", it.place); put("details", it.details)
                put("cancelled", it.cancelled)
            })
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }
}
