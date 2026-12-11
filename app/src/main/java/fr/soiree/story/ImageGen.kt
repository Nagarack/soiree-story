package fr.soiree.story

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Génération d'images via Pollinations.ai.
 *  - Avec une clé (gratuite sur enter.pollinations.ai) : images HD 1080×1920, sans logo.
 *  - Sans clé : service anonyme limité (petite résolution, 1 image / 45 s).
 * Avant de dessiner, une IA texte transforme le thème en description détaillée.
 */
object ImageGen {

    data class Result(val bitmap: Bitmap?, val prompt: String, val error: String?)

    /** Styles proposés à l'utilisateur -> description pour le générateur. */
    val STYLES: LinkedHashMap<String, String> = linkedMapOf(
        "Illustration" to "highly detailed digital illustration, rich vibrant colors, cinematic lighting, depth, intricate details",
        "Photo réaliste" to "photorealistic professional event photography, 35mm lens, shallow depth of field, dramatic cinematic lighting, ultra detailed",
        "Néon" to "neon glow aesthetic, synthwave, glowing neon tubes and lights, dark night background, vivid magenta, cyan and purple",
        "Affiche rétro" to "vintage retro party poster artwork, screen-print texture, bold graphic shapes, warm limited color palette",
        "Aquarelle" to "elegant watercolor painting, soft color washes, ink details, textured paper",
        "3D" to "3D render in a playful animated movie style, glossy materials, soft global illumination, highly detailed",
    )

    private const val UA = "SoireeStory/2.0 (Android)"

    // ---------------------------------------------------------------
    //  1. Le thème (en français) -> description riche en anglais
    // ---------------------------------------------------------------

    fun buildPrompt(theme: String, styleName: String, key: String, agenda: Boolean): String {
        val style = STYLES[styleName] ?: STYLES.values.first()
        val subject = if (agenda)
            "the background of a vertical 9:16 Instagram story showing a monthly calendar of parties. The middle of the image will be covered by a list, so make the scene work as an atmospheric backdrop"
        else
            "the background of a vertical 9:16 Instagram story announcing a party"
        val system = "You are an expert art director. The user gives a party theme in French. " +
            "Write ONE English prompt for an AI image generator, for $subject. " +
            "Describe a rich, detailed, eye-catching scene that makes the theme instantly recognizable: " +
            "the iconic objects, decor, setting, costumed people or silhouettes, atmosphere, color palette and lighting typical of this theme. " +
            "Be concrete and specific to the theme, never generic. " +
            "The top 30% and bottom 35% of the frame must stay calmer (sky, bokeh, floor, soft gradient) because text will be placed there. " +
            "Absolutely no text, letters, numbers, logos or signs with writing. " +
            "Visual style: $style. Answer with the prompt only, maximum 90 words."
        val llm = try { askLlm(system, "Thème de la soirée : $theme", key) } catch (e: Exception) { null }
        val cleaned = llm?.trim()?.trim('"')?.replace(Regex("\\s+"), " ")
        if (!cleaned.isNullOrBlank() && cleaned.length > 30) return cleaned.take(700)

        // Repli si l'IA texte ne répond pas
        return "Vertical 9:16 party poster background, theme: $theme. " +
            "Iconic objects, decor and costumed silhouettes typical of $theme, festive night party atmosphere, " +
            "calm areas at top and bottom, no text, no letters. $style"
    }

    private fun askLlm(system: String, user: String, key: String): String? {
        val endpoint = if (key.isNotBlank()) "https://gen.pollinations.ai/v1/chat/completions"
        else "https://text.pollinations.ai/openai"
        val body = JSONObject().apply {
            put("model", "openai")
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                put(JSONObject().put("role", "user").put("content", user))
            })
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 45_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", UA)
            if (key.isNotBlank()) setRequestProperty("Authorization", "Bearer $key")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(text).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        } finally {
            conn.disconnect()
        }
    }

    // ---------------------------------------------------------------
    //  2. Génération de l'image
    // ---------------------------------------------------------------

    fun generate(theme: String, styleName: String, seed: Int, key: String, model: String, agenda: Boolean = false): Result {
        val prompt = buildPrompt(theme, styleName, key, agenda)
        val enc = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20")
        val hasKey = key.isNotBlank()
        val url = if (hasKey)
            "https://gen.pollinations.ai/image/$enc?model=${URLEncoder.encode(model.ifBlank { "flux" }, "UTF-8")}" +
                "&width=1080&height=1920&seed=$seed&nologo=true&enhance=true&safe=true"
        else
            "https://image.pollinations.ai/prompt/$enc?width=576&height=1024&seed=$seed&nologo=true&enhance=true&safe=true"

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 150_000
                setRequestProperty("User-Agent", UA)
                if (hasKey) setRequestProperty("Authorization", "Bearer $key")
            }
            val code = conn.responseCode
            if (code != 200) {
                val msg = when (code) {
                    401, 403 -> "clé Pollinations refusée (vérifie-la dans ⚙)"
                    402 -> "crédit Pollinations épuisé, ou modèle payant"
                    429 -> "trop de demandes, attends une minute"
                    else -> "le générateur a répondu $code"
                }
                return Result(null, prompt, msg)
            }
            if (conn.contentType?.startsWith("image") != true) return Result(null, prompt, "réponse inattendue du générateur")
            val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
            if (bmp == null) Result(null, prompt, "image illisible") else Result(bmp, prompt, null)
        } catch (e: java.net.SocketTimeoutException) {
            Result(null, prompt, "le générateur met trop de temps, réessaie")
        } catch (e: Exception) {
            Result(null, prompt, "pas de connexion internet")
        } finally {
            conn?.disconnect()
        }
    }
}
