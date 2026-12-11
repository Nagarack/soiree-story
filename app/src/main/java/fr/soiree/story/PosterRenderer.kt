package fr.soiree.story

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/** Les infos de la soirée telles que saisies. */
data class Party(
    val theme: String,
    val title: String,
    val date: String,
    val time: String,
    val place: String,
    val details: String,
)

object PosterRenderer {
    const val W = 1080
    const val H = 1920

    // ---------------------------------------------------------------
    //  1. Fond généré par IA (Pollinations.ai : gratuit, sans clé)
    // ---------------------------------------------------------------

    /** Télécharge une illustration générée selon le thème. Renvoie null si échec (hors ligne…). */
    fun fetchAiBackground(theme: String, seed: Int): Bitmap? {
        val prompt = "Vertical party poster background illustration, theme: $theme. " +
            "Festive night atmosphere, vibrant colors, dramatic lighting, rich details, " +
            "high quality digital art, centered composition with empty dark space at top and bottom, " +
            "absolutely no text, no letters, no words, no watermark"
        val encoded = URLEncoder.encode(prompt, "UTF-8").replace("+", "%20")
        val url = "https://image.pollinations.ai/prompt/$encoded" +
            "?width=$W&height=$H&seed=$seed&nologo=true&enhance=true"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 90_000
                setRequestProperty("User-Agent", "SoireeStory/1.0 (Android)")
            }
            if (conn.responseCode != 200) return null
            val type = conn.contentType ?: ""
            if (!type.startsWith("image")) return null
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    // ---------------------------------------------------------------
    //  2. Palette de secours selon les mots du thème
    // ---------------------------------------------------------------

    private data class Palette(val a: Int, val b: Int, val c: Int, val accent: Int)

    private val keywordPalettes = listOf(
        listOf("noel", "noël", "christmas", "hiver", "neige") to Palette(0xFF0B3D2E.toInt(), 0xFF8E1B2B.toInt(), 0xFFF2E6C9.toInt(), 0xFFFFD166.toInt()),
        listOf("halloween", "horreur", "zombie", "sorci", "citrouille") to Palette(0xFF120A1E.toInt(), 0xFF4B1D6B.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF7A1A.toInt()),
        listOf("disco", "80", "funk", "paillette", "neon", "néon") to Palette(0xFF1A0633.toInt(), 0xFFFF2E93.toInt(), 0xFF2EE6FF.toInt(), 0xFFFFE14D.toInt()),
        listOf("tropi", "plage", "beach", "hawa", "summer", "été", "ete", "cocktail") to Palette(0xFF00796B.toInt(), 0xFFFF8A65.toInt(), 0xFFFFE082.toInt(), 0xFFFFE082.toInt()),
        listOf("blanc", "white", "chic", "gatsby", "or", "gold", "gala") to Palette(0xFF0E0E10.toInt(), 0xFF3A2F1E.toInt(), 0xFFD4AF37.toInt(), 0xFFE8C766.toInt()),
        listOf("techno", "electro", "rave", "house") to Palette(0xFF050505.toInt(), 0xFF0F2A1D.toInt(), 0xFF39FF88.toInt(), 0xFF39FF88.toInt()),
        listOf("espace", "galax", "cosmo", "étoile", "etoile") to Palette(0xFF050A24.toInt(), 0xFF3B1E6E.toInt(), 0xFF7FD3FF.toInt(), 0xFFB794FF.toInt()),
        listOf("nouvel an", "réveillon", "reveillon", "new year") to Palette(0xFF0A0A1A.toInt(), 0xFF1E2B5C.toInt(), 0xFFFFD700.toInt(), 0xFFFFD700.toInt()),
        listOf("mexi", "fiesta", "latino", "salsa") to Palette(0xFFB3261E.toInt(), 0xFFFFB300.toInt(), 0xFF2E7D32.toInt(), 0xFFFFD54F.toInt()),
    )

    private fun paletteFor(theme: String, seed: Int): Palette {
        val t = theme.lowercase(Locale.FRENCH)
        keywordPalettes.firstOrNull { (keys, _) -> keys.any { t.contains(it) } }?.let { return it.second }
        val hue = (abs(theme.hashCode() + seed) % 360).toFloat()
        fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf((h + 360) % 360, s, v))
        return Palette(hsv(hue, 0.85f, 0.18f), hsv(hue + 40, 0.8f, 0.55f), hsv(hue - 60, 0.7f, 0.9f), hsv(hue + 180, 0.65f, 1f))
    }

    private fun drawFallbackBackground(c: Canvas, p: Palette, seed: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, W * 0.3f, H.toFloat(), intArrayOf(p.a, p.b, p.a), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), paint)

        // Halos lumineux façon bokeh
        val rnd = Random(seed)
        repeat(26) {
            val x = rnd.nextFloat() * W
            val y = rnd.nextFloat() * H
            val r = 60f + rnd.nextFloat() * 260f
            val col = if (rnd.nextBoolean()) p.c else p.accent
            val alpha = 40 + rnd.nextInt(90)
            paint.shader = RadialGradient(x, y, r, Color.argb(alpha, Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, paint)
        }
        // Petites étincelles
        paint.shader = null
        paint.color = Color.WHITE
        repeat(70) {
            paint.alpha = 80 + rnd.nextInt(170)
            c.drawCircle(rnd.nextFloat() * W, rnd.nextFloat() * H, 1.5f + rnd.nextFloat() * 4f, paint)
        }
    }

    // ---------------------------------------------------------------
    //  3. Couleur d'accent extraite de l'image IA
    // ---------------------------------------------------------------

    private fun accentFrom(bmp: Bitmap, fallback: Int): Int {
        val small = Bitmap.createScaledBitmap(bmp, 24, 42, true)
        var best = fallback
        var bestScore = 0f
        val hsv = FloatArray(3)
        for (y in 0 until small.height) for (x in 0 until small.width) {
            Color.colorToHSV(small.getPixel(x, y), hsv)
            val score = hsv[1] * hsv[2]
            if (score > bestScore) { bestScore = score; best = small.getPixel(x, y) }
        }
        if (small != bmp) small.recycle()
        Color.colorToHSV(best, hsv)
        hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
        hsv[2] = 1f // toujours lumineux pour être lisible sur fond sombre
        return Color.HSVToColor(hsv)
    }

    // ---------------------------------------------------------------
    //  4. Composition finale 1080×1920
    // ---------------------------------------------------------------

    fun render(party: Party, background: Bitmap?, seed: Int): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val pal = paletteFor(party.theme, seed)

        if (background != null) {
            // Recadrage "cover" centré
            val scale = maxOf(W.toFloat() / background.width, H.toFloat() / background.height)
            val sw = (W / scale).toInt()
            val sh = (H / scale).toInt()
            val sx = (background.width - sw) / 2
            val sy = (background.height - sh) / 2
            c.drawBitmap(background, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            drawFallbackBackground(c, pal, seed)
        }
        val accent = if (background != null) accentFrom(background, pal.accent) else pal.accent

        // Voiles sombres en haut et en bas pour que le texte reste lisible
        val veil = Paint()
        veil.shader = LinearGradient(0f, 0f, 0f, 900f, intArrayOf(0xCC000000.toInt(), 0x66000000, 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), 900f, veil)
        veil.shader = LinearGradient(0f, 1050f, 0f, H.toFloat(), intArrayOf(0x00000000, 0xB3000000.toInt(), 0xF0000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 1050f, W.toFloat(), H.toFloat(), veil)

        val marginX = 80f
        val textW = (W - 2 * marginX).toInt()

        // ---- Haut : surtitre + titre ----
        val kicker = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 40f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.25f
            setShadowLayer(12f, 0f, 2f, 0xAA000000.toInt())
        }
        val kickerText = "ON FAIT LA FÊTE"
        var y = 250f // sous la barre de progression Instagram
        c.drawText(kickerText, marginX, y, kicker)
        y += 30f

        val title = party.title.ifBlank { party.theme }.uppercase(Locale.FRENCH)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setShadowLayer(24f, 0f, 6f, 0xCC000000.toInt())
        }
        val titleLayout = fitText(title, titlePaint, textW, maxSize = 210f, minSize = 70f, maxHeight = 560, maxLines = 4)
        c.save()
        c.translate(marginX, y)
        titleLayout.draw(c)
        c.restore()
        y += titleLayout.height + 24f

        // Trait d'accent sous le titre
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        c.drawRoundRect(RectF(marginX, y, marginX + 170f, y + 14f), 7f, 7f, bar)

        // ---- Bas : infos pratiques (construit de bas en haut) ----
        val bottomLimit = 1660f // au-dessus de la zone "Envoyer un message"

        val detailsPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8E2F0.toInt()
            textSize = 44f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val detailsLayout = if (party.details.isNotBlank())
            StaticLayout.Builder.obtain(party.details.trim(), 0, party.details.trim().length, detailsPaint, textW)
                .setLineSpacing(8f, 1f)
                .setMaxLines(4)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        else null

        val placePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 54f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val placeText = "📍 " + party.place.trim()
        val placeLayout = StaticLayout.Builder.obtain(placeText, 0, placeText.length, placePaint, textW)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 92f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val dateText = party.date.uppercase(Locale.FRENCH)
        val dateLayout = fitText(dateText, datePaint, textW, maxSize = 92f, minSize = 56f, maxHeight = 220, maxLines = 2)

        val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 120f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val timeText = "DÈS " + party.time

        val gapAfterDate = 6f
        val gapAfterTime = 40f
        val gapAfterPlace = 26f
        val timeH = 130f
        var total = dateLayout.height + gapAfterDate + timeH + gapAfterTime + placeLayout.height
        if (detailsLayout != null) total += gapAfterPlace + detailsLayout.height

        var by = bottomLimit - total

        c.save(); c.translate(marginX, by); dateLayout.draw(c); c.restore()
        by += dateLayout.height + gapAfterDate
        c.drawText(timeText, marginX, by + 110f, timePaint)
        by += timeH + gapAfterTime

        // Fine ligne de séparation
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
        c.drawRect(marginX, by - 22f, W - marginX, by - 20f, line)

        c.save(); c.translate(marginX, by); placeLayout.draw(c); c.restore()
        by += placeLayout.height
        if (detailsLayout != null) {
            by += gapAfterPlace
            c.save(); c.translate(marginX, by); detailsLayout.draw(c); c.restore()
        }

        return out
    }

    /** Réduit la taille du texte jusqu'à ce qu'il tienne, sans couper les mots. */
    private fun fitText(text: String, paint: TextPaint, width: Int, maxSize: Float, minSize: Float, maxHeight: Int, maxLines: Int): StaticLayout {
        var size = maxSize
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        while (true) {
            paint.textSize = size
            val widest = words.maxOfOrNull { paint.measureText(it) } ?: 0f
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 0.92f)
                .setIncludePad(false)
                .build()
            val fits = widest <= width && layout.height <= maxHeight && layout.lineCount <= maxLines
            if (fits || size <= minSize) {
                if (fits) return layout
                return StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                    .setLineSpacing(0f, 0.92f)
                    .setIncludePad(false)
                    .setMaxLines(maxLines)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
            size -= 6f
        }
    }
}
