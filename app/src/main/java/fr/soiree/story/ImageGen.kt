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

    data class Result(val bitmap: Bitmap?, val prompt: String, val error: String?, val style: String = "")

    /** Identifiants Cloudflare Workers AI (gratuit : ~230 images/jour). */
    data class Cf(val accountId: String, val token: String) {
        val ok get() = accountId.isNotBlank() && token.isNotBlank()
        fun url(model: String) = "https://api.cloudflare.com/client/v4/accounts/${accountId.trim()}/ai/run/$model"
    }

    const val AUTO = "✨ Automatique (l'IA choisit)"

    /** Styles proposés à l'utilisateur -> description pour le générateur. */
    val STYLES: LinkedHashMap<String, String> = linkedMapOf(
        AUTO to "",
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

    /** Styles réels (sans l'option automatique). */
    private val realStyles get() = STYLES.filterKeys { it != AUTO }

    /** Choix du style sans IA, d'après des mots-clés (secours). */
    private fun guessStyle(theme: String): String {
        val t = theme.lowercase()
        return when {
            listOf("disco", "80", "techno", "electro", "rave", "neon", "néon", "fluo", "cyber", "house").any { it in t } -> "Néon"
            listOf("rétro", "retro", "vintage", "années", "50", "60", "70", "rock", "guinguette", "western", "gatsby").any { it in t } -> "Affiche rétro"
            listOf("enfant", "kids", "anniversaire", "dessin animé", "cartoon", "jeu", "licorne", "bonbon").any { it in t } -> "3D"
            listOf("chic", "gala", "blanc", "cocktail", "vin", "dîner", "diner", "mariage", "luxe").any { it in t } -> "Photo réaliste"
            listOf("jardin", "printemps", "fleur", "bohème", "boheme", "pastel", "champêtre", "champetre").any { it in t } -> "Aquarelle"
            else -> "Illustration"
        }
    }

    /** Renvoie (prompt anglais détaillé, nom du style utilisé). */
    fun buildPrompt(theme: String, styleName: String, key: String, agenda: Boolean, cf: Cf? = null, venue: String = "", venueType: String = ""): Pair<String, String> {
        val auto = styleName == AUTO || styleName !in realStyles
        val square = cf != null && cf.ok
        val subject = if (agenda)
            "an Instagram story showing a monthly calendar of parties. A list will cover the middle of the image, so put the richest details around the edges and keep the center a bit darker"
        else
            "an Instagram story announcing a party"
        val composition = if (square)
            "Square image: fill the whole frame with the scene, it can be busy everywhere."
        else
            "Vertical 9:16 image: put the main subject in the middle, keep only the very top 20% and bottom 25% a little darker and simpler because text will be placed there."
        val styleRule = if (auto)
            "First choose the visual style that best fits this theme among: " +
                realStyles.entries.joinToString("; ") { "${it.key} = ${it.value}" } +
                ". Answer on two lines exactly: 'STYLE: <style name exactly as written before the = sign>' then 'PROMPT: <the prompt, which must include that style's description>'."
        else
            "Visual style: ${realStyles[styleName]}. Answer with the prompt only."
        val system = "You are an expert art director. The user gives a party theme in French. " +
            "Write ONE English prompt for an AI image generator, for the illustration of $subject. " +
            "It must be a complex, richly detailed SCENE, never a plain or abstract background: " +
            "a clear main subject plus several secondary elements, characters or silhouettes in action, " +
            "foreground, midground and background layers, props, decor and costumes typical of the theme, " +
            "dramatic lighting and many small details that reward a close look. " +
            "Include every element the user mentions. Be concrete and specific to the theme, never generic. " +
            (if (venue.isNotBlank()) "The party takes place at this venue: \"$venue\"" +
                (if (venueType.isNotBlank()) " (OpenStreetMap category: $venueType)" else "") +
                ". Set the scene in a setting coherent with this kind of venue (for example the interior of a bar or pub with its counter, bottles and tables, a nightclub dance floor, a restaurant dining room, a wine and beer shop with a tasting bar, a beach, a garden, a village hall...), deduced from the category or from the venue's name, and blend the party theme into that setting. Never write the venue's name in the image. " else "") +
            "$composition " +
            "Absolutely no text, letters, numbers, logos or signs with writing. Maximum 110 words for the prompt. " + styleRule
        val user = "Thème de la soirée : $theme" + (if (venue.isNotBlank()) "\nLieu : $venue" + (if (venueType.isNotBlank()) " ($venueType)" else "") else "")
        val viaCf = if (cf != null && cf.ok) (try { askCloudflare(system, user, cf) } catch (e: Exception) { null }) else null
        val llm = (viaCf ?: (try { askLlm(system, user, key) } catch (e: Exception) { null })
            ?: if (key.isNotBlank()) (try { askLlm(system, user, "") } catch (e: Exception) { null }) else null)?.trim()

        var chosen = if (auto) guessStyle(theme) else styleName
        var prompt: String? = null
        if (!llm.isNullOrBlank()) {
            if (auto) {
                val styleLine = Regex("STYLE\\s*:\\s*(.+)", RegexOption.IGNORE_CASE).find(llm)?.groupValues?.get(1)?.trim()
                realStyles.keys.firstOrNull { k -> styleLine != null && styleLine.contains(k, ignoreCase = true) }?.let { chosen = it }
                prompt = Regex("PROMPT\\s*:\\s*([\\s\\S]+)", RegexOption.IGNORE_CASE).find(llm)?.groupValues?.get(1)
                    ?: llm.lines().filterNot { it.trim().startsWith("STYLE", ignoreCase = true) }.joinToString(" ")
            } else {
                prompt = llm
            }
        }
        val cleaned = prompt?.trim()?.trim('"')?.replace(Regex("\\s+"), " ")
        if (!cleaned.isNullOrBlank() && cleaned.length > 30) {
            // On s'assure que la description du style est bien présente
            val desc = realStyles[chosen].orEmpty()
            val withStyle = if (auto && !cleaned.contains(desc.take(20), ignoreCase = true)) "$cleaned, $desc" else cleaned
            return withStyle.take(1000) to chosen
        }

        // Repli si l'IA texte ne répond pas
        return ("Complex richly detailed party scene, theme: $theme" + (if (venue.isNotBlank()) ", set in a venue like $venue ${venueType.substringAfter(':')}" else "") + ". " +
            "Main subject in the center, many secondary elements, characters in costume, props and decor typical of $theme, " +
            "foreground and background layers, dramatic festive lighting, intricate details, no text, no letters. ${realStyles[chosen]}") to chosen
    }

    private fun cfPost(url: String, token: String, body: JSONObject, timeout: Int): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = timeout
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${token.trim()}")
            setRequestProperty("User-Agent", UA)
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun cfErrorDetail(body: String): String = try {
        val m = JSONObject(body).optJSONArray("errors")?.optJSONObject(0)?.optString("message").orEmpty()
        if (m.isBlank()) "" else " : " + m.take(120)
    } catch (e: Exception) { "" }

    private fun askCloudflare(system: String, user: String, cf: Cf): String? {
        val body = JSONObject().put("messages", JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", system))
            put(JSONObject().put("role", "user").put("content", user))
        }).put("max_tokens", 400)
        val (code, text) = cfPost(cf.url("@cf/meta/llama-3.1-8b-instruct"), cf.token, body, 40_000)
        if (code != 200) return null
        return JSONObject(text).optJSONObject("result")?.optString("response")?.takeIf { it.isNotBlank() }
    }

    /** Image carrée 1024×1024 via FLUX.1 schnell sur Cloudflare. */
    private fun fetchCloudflare(prompt: String, seed: Int, cf: Cf): Result {
        return try {
            val body = JSONObject().put("prompt", prompt.take(2000)).put("steps", 8)
            val (code, text) = cfPost(cf.url("@cf/black-forest-labs/flux-1-schnell"), cf.token, body, 120_000)
            if (code != 200) {
                val msg = when (code) {
                    401, 403 -> "[auth] identifiants Cloudflare refusés (vérifie l'Account ID et le jeton)"
                    429 -> "[credit] quota gratuit Cloudflare du jour atteint"
                    else -> "[cf] Cloudflare a répondu $code" + cfErrorDetail(text)
                }
                return Result(null, prompt, msg)
            }
            val b64 = JSONObject(text).optJSONObject("result")?.optString("image").orEmpty()
            if (b64.isEmpty()) return Result(null, prompt, "[cf] réponse Cloudflare vide")
            val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp == null) Result(null, prompt, "[cf] image illisible") else Result(bmp, prompt, null)
        } catch (e: java.net.SocketTimeoutException) {
            Result(null, prompt, "[cf] Cloudflare met trop de temps")
        } catch (e: Exception) {
            Result(null, prompt, "pas de connexion internet")
        }
    }

    /** Pose une question à l'IA texte : Cloudflare, puis Pollinations (avec clé), puis Pollinations gratuit. */
    fun askText(system: String, user: String, key: String, cf: Cf?): String? {
        if (cf != null && cf.ok) try { askCloudflare(system, user, cf)?.let { return it } } catch (e: Exception) {}
        if (key.isNotBlank()) try { askLlm(system, user, key)?.let { return it } } catch (e: Exception) {}
        return try { askLlm(system, user, "") } catch (e: Exception) { null }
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

    fun generate(theme: String, styleName: String, seed: Int, key: String, model: String, agenda: Boolean = false, cf: Cf? = null, venue: String = "", venueType: String = ""): Result {
        val (prompt, chosen) = buildPrompt(theme, styleName, key, agenda, cf, venue, venueType)
        var cfError: String? = null
        if (cf != null && cf.ok) {
            val c = fetchCloudflare(prompt, seed, cf)
            if (c.bitmap != null) return c.copy(style = chosen)
            cfError = c.error?.substringAfter("] ")
        }
        val r0 = fetchImage(prompt, seed, key, model)
        // Cloudflare a échoué mais Pollinations a marché : on le signale
        if (cfError != null && r0.bitmap != null) return r0.copy(style = chosen, error = "FREE:Cloudflare indisponible ($cfError), image Pollinations utilisée")
        val r = if (cfError != null && r0.bitmap == null) r0.copy(error = "[cf] Cloudflare : $cfError ; Pollinations : " + (r0.error ?: "").substringAfter("] ")) else r0
        // Crédit épuisé ou clé refusée : on retente avec le service gratuit sans clé (basse définition)
        if (r.bitmap == null && key.isNotBlank() && r.error != null && r.error.startsWith("[")) {
            val free = fetchImage(prompt, seed, "", model)
            if (free.bitmap != null) return free.copy(style = chosen, error = "FREE:" + r.error.substringAfter("] "))
        }
        return r.copy(style = chosen)
    }

    /** Réessaie quand le service est surchargé (503, 502, 429…). */
    private fun fetchImage(prompt: String, seed: Int, key: String, model: String): Result {
        var r = fetchOnce(prompt, seed, key, model)
        for (wait in listOf(4_000L, 9_000L)) {
            val busy = r.error?.let { e -> listOf("503", "502", "500", "504", "trop de demandes", "trop de temps").any { it in e } } == true
            if (r.bitmap != null || !busy) break
            Thread.sleep(wait)
            r = fetchOnce(prompt, seed, key, model)
        }
        return r
    }

    private fun fetchOnce(prompt: String, seed: Int, key: String, model: String): Result {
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
                    401, 403 -> "[auth] clé Pollinations refusée (vérifie-la dans ⚙)"
                    402 -> "[credit] crédit Pollinations épuisé (recharge sur enter.pollinations.ai ou fais des Quests)"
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
