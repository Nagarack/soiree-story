package fr.soiree.story

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Filter
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Suggestions d'adresses pendant la saisie du lieu.
 * Données OpenStreetMap via Photon (komoot) : gratuit, sans clé.
 */
class PlaceAdapter(
    context: Context,
    /** Position approximative de l'utilisateur (lat, lon) pour privilégier les lieux proches. */
    private val bias: () -> Pair<Double, Double>?,
) : ArrayAdapter<String>(context, android.R.layout.simple_dropdown_item_1line) {

    private val items = ArrayList<String>()
    private val types = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Type du lieu suggéré (ex. "amenity:bar", "shop:alcohol"), si connu. */
    fun typeOf(label: String): String = types[label].orEmpty()

    override fun getCount() = items.size
    override fun getItem(position: Int): String = items[position]

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = super.getView(position, convertView, parent) as TextView
        v.text = items[position]
        v.setTextColor(0xFFF5F0FA.toInt())
        v.setBackgroundColor(0xFF211A2E.toInt())
        v.maxLines = 2
        v.setPadding(v.paddingLeft, 24, v.paddingRight, 24)
        return v
    }

    override fun getFilter(): Filter = object : Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val res = FilterResults()
            val q = constraint?.toString()?.trim().orEmpty()
            if (q.length < 3) return res
            try {
                Thread.sleep(250) // petite pause : évite une requête par lettre tapée
                val list = search(q)
                res.values = list
                res.count = list.size
            } catch (e: Exception) { /* hors ligne : pas de suggestions */ }
            return res
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            val list = results?.values as? List<String>
            if (list == null) return
            items.clear()
            items.addAll(list)
            if (items.isEmpty()) notifyDataSetInvalidated() else notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?): CharSequence = resultValue?.toString().orEmpty()
    }

    /** Plusieurs essais : la phrase entière, puis sans le dernier mot (souvent une ville mal orthographiée). */
    private fun search(raw: String): List<String> {
        val q = raw.replace("&", " and ").replace(Regex("\\s+"), " ").trim()
        val out = LinkedHashSet<String>()
        out += query(q)
        val words = q.split(" ")
        if (out.size < 4 && words.size >= 2) {
            Thread.sleep(150)
            out += query(words.dropLast(1).joinToString(" "))
        }
        return out.take(7)
    }

    private fun query(q: String): List<String> {
        if (q.length < 2) return emptyList()
        val (lat, lon) = bias() ?: (46.6 to 2.4) // par défaut : centre de la France
        val url = "https://photon.komoot.io/api/?q=" + URLEncoder.encode(q, "UTF-8") +
            "&limit=7&lang=fr&lat=$lat&lon=$lon"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "SoireeStory/2.7 (Android; github.com/Nagarack/soiree-story)")
        }
        try {
            if (conn.responseCode != 200) return emptyList()
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val feats = json.optJSONArray("features") ?: return emptyList()
            val fr = ArrayList<String>(); val other = ArrayList<String>()
            for (i in 0 until feats.length()) {
                val p = feats.optJSONObject(i)?.optJSONObject("properties") ?: continue
                val name = p.optString("name")
                val street = listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotBlank() }.joinToString(" ")
                val city = p.optString("city").ifBlank { p.optString("county") }
                val parts = listOf(name, street, city).filter { it.isNotBlank() }.distinct()
                if (parts.isEmpty()) continue
                val label = parts.joinToString(", ")
                val k = p.optString("osm_key"); val v = p.optString("osm_value")
                if (v.isNotBlank()) types[label] = "$k:$v"
                if (p.optString("countrycode").equals("FR", true)) fr += label else other += label
            }
            return fr + other // les lieux en France d'abord
        } finally {
            conn.disconnect()
        }
    }
}
