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
    // ===============================================================
    //  Photo de l'utilisateur modifiée par l'IA
    // ===============================================================

    enum class PhotoMode(val label: String) {
        TRANSFORM("✨ L'IA transforme ma photo"),
        RETOUCH("🎨 L'IA la retouche légèrement"),
        RAW("📷 Ma photo telle quelle");
        companion object { fun from(n: String?) = values().firstOrNull { it.name == n } ?: TRANSFORM }
    }

    fun scaleMax(b: Bitmap, max: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= max) return b
        val f = max.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    }

    private fun jpeg(b: Bitmap, q: Int = 90): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, q, out)
        return out.toByteArray()
    }

    /** Consigne de retouche écrite par l'IA texte (elle ne voit pas la photo, elle décrit la transformation). */
    private fun buildEditPrompt(theme: String, styleName: String, key: String, cf: Cf?, venue: String, venueType: String, mode: PhotoMode): Pair<String, String> {
        val chosen = when {
            mode == PhotoMode.RETOUCH -> "Photo réaliste"
            styleName == AUTO || styleName !in realStyles -> guessStyle(theme)
            else -> styleName
        }
        val style = realStyles[chosen].orEmpty()
        val how = if (mode == PhotoMode.TRANSFORM)
            "Transform the reference photo into a party scene for this theme: keep the same people (faces, poses, number of people) and the overall composition recognizable, but restyle the whole image, give everyone costumes and accessories typical of the theme, and add themed decor, props, lighting and atmosphere all around. Visual style: $style."
        else
            "Keep the reference photo realistic and almost identical (same people, faces, framing and place). Only enhance it for a festive night: warmer party lighting and colors, and a few subtle themed decorations (lights, garlands, confetti, props typical of the theme) blended naturally into the scene."
        val system = "You are an expert photo editor. The user will give a photo (you cannot see it) to an image-editing AI, to make the illustration of an Instagram story announcing a party. " +
            "Write ONE English editing instruction for that AI, starting with a verb. $how " +
            (if (venue.isNotBlank()) "The party takes place at \"$venue\"" + (if (venueType.isNotBlank()) " ($venueType)" else "") + ": keep the setting coherent with this kind of venue. " else "") +
            "Never add text, letters, numbers, logos or signs with writing. Maximum 90 words. Answer with the instruction only."
        val llm = askText(system, "Thème de la soirée : $theme", key, cf)?.trim()?.trim('"')?.replace(Regex("\\s+"), " ")
        val fallback = (if (mode == PhotoMode.TRANSFORM) "Transform this photo into a $theme themed party scene, keep the same people and composition recognizable, add costumes, decor, props and festive lighting typical of $theme. $style"
            else "Keep this photo realistic and almost identical, only add warm festive party lighting and a few subtle $theme decorations. $style") + ", no text, no letters"
        return (if (!llm.isNullOrBlank() && llm.length > 30) llm.take(900) else fallback) to chosen
    }

    /** FLUX.2 [klein] : retouche guidée par la photo (envoyée en pièce jointe, multipart). */
    private fun fetchKlein(prompt: String, photo: Bitmap, cf: Cf, w: Int, h: Int): Bitmap? {
        val boundary = "----soiree" + System.currentTimeMillis()
        val conn = (URL(cf.url("@cf/black-forest-labs/flux-2-klein-4b")).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true
            connectTimeout = 15_000; readTimeout = 150_000
            setRequestProperty("Authorization", "Bearer ${cf.token.trim()}")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("User-Agent", UA)
        }
        try {
            conn.outputStream.use { o ->
                fun field(name: String, value: String) {
                    o.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                }
                field("prompt", prompt.take(2000))
                field("width", w.toString())
                field("height", h.toString())
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"input_image_0\"; filename=\"photo.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
                o.write(jpeg(scaleMax(photo, 512)))
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val b64 = JSONObject(text).optJSONObject("result")?.optString("image").orEmpty()
            if (b64.isEmpty()) return null
            val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } finally {
            conn.disconnect()
        }
    }

    /** Secours : Stable Diffusion img2img (plus ancien, mais gratuit aussi). */
    private fun fetchImg2Img(prompt: String, photo: Bitmap, cf: Cf, strength: Double): Bitmap? {
        val body = JSONObject()
            .put("prompt", prompt.take(1500))
            .put("image_b64", android.util.Base64.encodeToString(jpeg(scaleMax(photo, 512)), android.util.Base64.NO_WRAP))
            .put("strength", strength)
            .put("num_steps", 20)
        val conn = (URL(cf.url("@cf/runwayml/stable-diffusion-v1-5-img2img")).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true
            connectTimeout = 15_000; readTimeout = 120_000
            setRequestProperty("Authorization", "Bearer ${cf.token.trim()}")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", UA)
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) return null
            if (conn.contentType?.startsWith("image") != true) return null
            return conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            conn.disconnect()
        }
    }

    /** Illustration à partir de la photo de l'utilisateur. En cas d'échec, la photo elle-même est utilisée. */
    fun generateFromPhoto(photo: Bitmap, mode: PhotoMode, theme: String, styleName: String, key: String, cf: Cf?, venue: String, venueType: String): Result {
        if (mode == PhotoMode.RAW) return Result(photo, "", null, "Ma photo")
        if (cf == null || !cf.ok) return Result(photo, "", "NOTE:La retouche IA de photo demande Cloudflare (Réglages) : ta photo est utilisée telle quelle.", "Ma photo")
        val (prompt, chosen) = buildEditPrompt(theme, styleName, key, cf, venue, venueType, mode)
        val attempts = listOf<() -> Bitmap?>(
            { fetchKlein(prompt, photo, cf, 768, 1344) },
            { fetchKlein(prompt, photo, cf, 1024, 1024) },
            { fetchImg2Img(prompt, photo, cf, if (mode == PhotoMode.TRANSFORM) 0.75 else 0.42) },
        )
        for (a in attempts) {
            val b = try { a() } catch (e: Exception) { null }
            if (b != null) return Result(b, prompt, null, chosen)
        }
        return Result(photo, prompt, "NOTE:Retouche IA indisponible pour le moment : ta photo est utilisée telle quelle. Réessaie avec « Autre image ».", "Ma photo")
    }
}
