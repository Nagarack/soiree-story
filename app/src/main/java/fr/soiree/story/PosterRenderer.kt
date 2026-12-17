package fr.soiree.story

import android.graphics.Bitmap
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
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

/** Fonds proposés pour la story « Agenda du mois ». */
enum class AgendaLook(val label: String, val ai: Boolean) {
    AI("✨ Image IA (selon un thème)", true),
    DARK("🖤 Élégant sombre", false),
    LIGHT("🤍 Clair minimaliste", false),
    MONTH("🎨 Couleurs du mois", false),
    MOSAIC("🧩 Mosaïque de mes affiches", false);

    companion object {
        fun from(name: String?) = values().firstOrNull { it.name == name } ?: AI
    }
}

/** Une ligne de l'agenda. */
data class AgendaItem(val dayAbbr: String, val dayNum: String, val title: String, val info: String, val cancelled: Boolean = false)

object PosterRenderer {
    const val W = 1080
    const val H = 1920
    private const val MARGIN = 80f
    private val FR = Locale.FRENCH

    // ---------------------------------------------------------------
    //  Palette de secours selon les mots du thème (si pas d'image IA)
    // ---------------------------------------------------------------

    private data class Palette(val a: Int, val b: Int, val c: Int, val accent: Int)

    private val keywordPalettes = listOf(
        listOf("noel", "noël", "christmas", "hiver", "neige") to Palette(0xFF0B3D2E.toInt(), 0xFF8E1B2B.toInt(), 0xFFF2E6C9.toInt(), 0xFFFFD166.toInt()),
        listOf("halloween", "horreur", "zombie", "sorci", "citrouille") to Palette(0xFF120A1E.toInt(), 0xFF4B1D6B.toInt(), 0xFFFF7A1A.toInt(), 0xFFFF7A1A.toInt()),
        listOf("disco", "80", "funk", "paillette", "neon", "néon") to Palette(0xFF1A0633.toInt(), 0xFFFF2E93.toInt(), 0xFF2EE6FF.toInt(), 0xFFFFE14D.toInt()),
        listOf("tropi", "plage", "beach", "hawa", "summer", "été", "ete", "cocktail") to Palette(0xFF00796B.toInt(), 0xFFFF8A65.toInt(), 0xFFFFE082.toInt(), 0xFFFFE082.toInt()),
        listOf("blanc", "white", "chic", "gatsby", "gold", "gala") to Palette(0xFF0E0E10.toInt(), 0xFF3A2F1E.toInt(), 0xFFD4AF37.toInt(), 0xFFE8C766.toInt()),
        listOf("techno", "electro", "rave", "house") to Palette(0xFF050505.toInt(), 0xFF0F2A1D.toInt(), 0xFF39FF88.toInt(), 0xFF39FF88.toInt()),
        listOf("espace", "galax", "cosmo", "étoile", "etoile") to Palette(0xFF050A24.toInt(), 0xFF3B1E6E.toInt(), 0xFF7FD3FF.toInt(), 0xFFB794FF.toInt()),
        listOf("nouvel an", "réveillon", "reveillon", "new year") to Palette(0xFF0A0A1A.toInt(), 0xFF1E2B5C.toInt(), 0xFFFFD700.toInt(), 0xFFFFD700.toInt()),
        listOf("mexi", "fiesta", "latino", "salsa") to Palette(0xFFB3261E.toInt(), 0xFFFFB300.toInt(), 0xFF2E7D32.toInt(), 0xFFFFD54F.toInt()),
    )

    private fun paletteFor(theme: String, seed: Int): Palette {
        val t = theme.lowercase(FR)
        keywordPalettes.firstOrNull { (keys, _) -> keys.any { t.contains(it) } }?.let { return it.second }
        val hue = (abs(theme.hashCode() + seed) % 360).toFloat()
        fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf((h + 360) % 360, s, v))
        return Palette(hsv(hue, 0.85f, 0.18f), hsv(hue + 40, 0.8f, 0.55f), hsv(hue - 60, 0.7f, 0.9f), hsv(hue + 180, 0.65f, 1f))
    }

    private fun drawFallbackBackground(c: Canvas, p: Palette, seed: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, W * 0.3f, H.toFloat(), intArrayOf(p.a, p.b, p.a), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), paint)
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
        paint.shader = null
        paint.color = Color.WHITE
        repeat(70) {
            paint.alpha = 80 + rnd.nextInt(170)
            c.drawCircle(rnd.nextFloat() * W, rnd.nextFloat() * H, 1.5f + rnd.nextFloat() * 4f, paint)
        }
    }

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
        hsv[2] = 1f
        return Color.HSVToColor(hsv)
    }

    /** Dessine le fond (image IA recadrée ou fond de secours) et renvoie la couleur d'accent. */
    private fun drawBackground(c: Canvas, background: Bitmap?, theme: String, seed: Int): Int {
        val pal = paletteFor(theme, seed)
        if (background == null) {
            drawFallbackBackground(c, pal, seed)
            return pal.accent
        }
        val ratio = background.width.toFloat() / background.height
        val fitH = W / ratio // hauteur de l'image si on la cale sur la largeur
        if (ratio < 0.62f || fitH >= H) {
            // Image déjà verticale : recadrage "cover"
            drawCover(c, background)
        } else {
            // Image carrée ou photo : fond flouté + image nette au centre, bords fondus
            val tiny = Bitmap.createScaledBitmap(background, 18, (18 / ratio).toInt().coerceAtLeast(1), true)
            drawCover(c, tiny)
            if (tiny != background) tiny.recycle()
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { color = 0x33000000 })
            val top = (H - fitH) / 2f
            val layer = c.saveLayer(0f, top, W.toFloat(), top + fitH, null)
            c.drawBitmap(background, Rect(0, 0, background.width, background.height),
                RectF(0f, top, W.toFloat(), top + fitH), Paint(Paint.FILTER_BITMAP_FLAG))
            val mask = Paint().apply {
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
                shader = LinearGradient(0f, top, 0f, top + fitH,
                    intArrayOf(0x00000000, 0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
                    floatArrayOf(0f, 0.15f, 0.85f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, top, W.toFloat(), top + fitH, mask)
            c.restoreToCount(layer)
        }
        return accentFrom(background, pal.accent)
    }

    private fun drawCover(c: Canvas, bmp: Bitmap) {
        val scale = maxOf(W.toFloat() / bmp.width, H.toFloat() / bmp.height)
        val sw = (W / scale).toInt().coerceIn(1, bmp.width)
        val sh = (H / scale).toInt().coerceIn(1, bmp.height)
        val sx = (bmp.width - sw) / 2
        val sy = (bmp.height - sh) / 2
        c.drawBitmap(bmp, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun veils(c: Canvas, topEnd: Float, bottomStart: Float, middle: Int = 0) {
        val veil = Paint()
        if (middle != 0) { veil.color = middle; c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), veil) }
        veil.shader = LinearGradient(0f, 0f, 0f, topEnd, intArrayOf(0xCC000000.toInt(), 0x66000000, 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), topEnd, veil)
        veil.shader = LinearGradient(0f, bottomStart, 0f, H.toFloat(), intArrayOf(0x00000000, 0xB3000000.toInt(), 0xF0000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, bottomStart, W.toFloat(), H.toFloat(), veil)
    }

    private fun kickerPaint(accent: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent
        textSize = 40f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.25f
        setShadowLayer(12f, 0f, 2f, 0xAA000000.toInt())
    }

    private fun titlePaint() = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        setShadowLayer(24f, 0f, 6f, 0xCC000000.toInt())
    }

    // ---------------------------------------------------------------
    //  Affiche d'une soirée
    // ---------------------------------------------------------------

    fun render(party: Party, background: Bitmap?, seed: Int): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val accent = drawBackground(c, background, party.theme, seed)
        veils(c, 760f, 1180f)

        val textW = (W - 2 * MARGIN).toInt()
        var y = 250f
        c.drawText("ON FAIT LA FÊTE", MARGIN, y, kickerPaint(accent))
        y += 30f

        val title = party.title.ifBlank { party.theme }.uppercase(FR)
        val titleLayout = fitText(title, titlePaint(), textW, maxSize = 210f, minSize = 70f, maxHeight = 560, maxLines = 4)
        c.save(); c.translate(MARGIN, y); titleLayout.draw(c); c.restore()
        y += titleLayout.height + 24f
        c.drawRoundRect(RectF(MARGIN, y, MARGIN + 170f, y + 14f), 7f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })

        val bottomLimit = 1660f

        val detailsPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            setShadowLayer(16f, 0f, 3f, 0xE6000000.toInt())
            color = 0xFFE8E2F0.toInt(); textSize = 44f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val details = party.details.trim()
        val detailsLayout = if (details.isNotEmpty())
            StaticLayout.Builder.obtain(details, 0, details.length, detailsPaint, textW)
                .setLineSpacing(8f, 1f).setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build()
        else null

        val placePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            setShadowLayer(16f, 0f, 3f, 0xE6000000.toInt())
            color = Color.WHITE; textSize = 54f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val placeText = "📍 " + party.place.trim()
        val placeLayout = StaticLayout.Builder.obtain(placeText, 0, placeText.length, placePaint, textW)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()

        val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            setShadowLayer(16f, 0f, 3f, 0xE6000000.toInt())
            color = accent
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val dateLayout = fitText(party.date.uppercase(FR), datePaint, textW, maxSize = 92f, minSize = 56f, maxHeight = 220, maxLines = 2)

        val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            setShadowLayer(16f, 0f, 3f, 0xE6000000.toInt())
            color = Color.WHITE; textSize = 120f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }

        val timeH = 130f
        var total = dateLayout.height + 6f + timeH + 40f + placeLayout.height
        if (detailsLayout != null) total += 26f + detailsLayout.height
        var by = bottomLimit - total

        c.save(); c.translate(MARGIN, by); dateLayout.draw(c); c.restore()
        by += dateLayout.height + 6f
        c.drawText("DÈS " + party.time, MARGIN, by + 110f, timePaint)
        by += timeH + 40f
        c.drawRect(MARGIN, by - 22f, W - MARGIN, by - 20f, Paint().apply { color = 0x55FFFFFF })
        c.save(); c.translate(MARGIN, by); placeLayout.draw(c); c.restore()
        by += placeLayout.height
        if (detailsLayout != null) {
            by += 26f
            c.save(); c.translate(MARGIN, by); detailsLayout.draw(c); c.restore()
        }
        return out
    }

    // ---------------------------------------------------------------
    //  Agenda du mois
    // ---------------------------------------------------------------

    private val monthPalettes = listOf( // janvier → décembre : (haut, bas, accent)
        Triple(0xFF0E2A47, 0xFF06111F, 0xFF8FD3FF), Triple(0xFF4A1238, 0xFF1A0714, 0xFFFF8FC0),
        Triple(0xFF123D2B, 0xFF071A12, 0xFF9BE58C), Triple(0xFF3B2A5C, 0xFF140E22, 0xFFF6B7FF),
        Triple(0xFF0F4C47, 0xFF052220, 0xFFFFE07A), Triple(0xFF7A3A10, 0xFF2A1205, 0xFFFFD166),
        Triple(0xFF8A2C14, 0xFF2C0C06, 0xFFFFC14D), Triple(0xFF064A6B, 0xFF021B29, 0xFFFFE9A8),
        Triple(0xFF5A3A12, 0xFF1F1306, 0xFFFFB347), Triple(0xFF4B1D6B, 0xFF120A1E, 0xFFFF8A2A),
        Triple(0xFF5C1426, 0xFF1C060C, 0xFFF2C46D), Triple(0xFF0B3D2E, 0xFF2A0710, 0xFFFFD166),
    )

    private fun gradient(c: Canvas, top: Int, bottom: Int) {
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, W * 0.25f, H.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
    }

    private fun softGlows(c: Canvas, color: Int, seed: Int, count: Int = 8, alphaMax: Int = 70) {
        val rnd = Random(seed); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(count) {
            val x = rnd.nextFloat() * W; val y = rnd.nextFloat() * H; val r = 180f + rnd.nextFloat() * 380f
            p.shader = RadialGradient(x, y, r, Color.argb(20 + rnd.nextInt(alphaMax), Color.red(color), Color.green(color), Color.blue(color)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r, p)
        }
    }

    /** Mosaïque floutée des affiches du mois. */
    private fun drawMosaic(c: Canvas, posters: List<Bitmap>) {
        val small = Bitmap.createBitmap(W / 6, H / 6, Bitmap.Config.ARGB_8888)
        val sc = Canvas(small)
        val cols = 3
        val rows = ((maxOf(posters.size, 1) + cols - 1) / cols).coerceAtLeast(2)
        val cw = small.width / cols.toFloat(); val ch = small.height / rows.toFloat()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (i in 0 until cols * rows) {
            val b = posters[i % posters.size]
            val col = i % cols; val row = i / cols
            sc.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(col * cw, row * ch, (col + 1) * cw, (row + 1) * ch), paint)
        }
        // flou : on réduit encore puis on agrandit avec filtrage
        val tiny = Bitmap.createScaledBitmap(small, small.width / 4, small.height / 4, true)
        c.drawBitmap(tiny, Rect(0, 0, tiny.width, tiny.height), Rect(0, 0, W, H), paint)
        small.recycle(); tiny.recycle()
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), Paint().apply { color = 0x8C000000.toInt() })
    }

    fun renderAgenda(
        theme: String, month: String, year: Int, items: List<AgendaItem>, background: Bitmap?, seed: Int,
        look: AgendaLook = AgendaLook.AI, monthIndex: Int = 0, posters: List<Bitmap> = emptyList(),
        kicker: String = "AGENDA DES SOIRÉES · $year",
    ): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        var ink = Color.WHITE
        var sub = 0xFFE0DAEA.toInt()
        var panelColor = 0x8C000000.toInt()
        var shadow = true
        val accent: Int = when (look) {
            AgendaLook.AI -> drawBackground(c, background, theme, seed).also { veils(c, 800f, 1300f, middle = 0x40000000) }
            AgendaLook.DARK -> {
                gradient(c, 0xFF221B30.toInt(), 0xFF0B0910.toInt())
                softGlows(c, 0xFFE8C766.toInt(), seed, count = 5, alphaMax = 40)
                panelColor = 0x14FFFFFF; 0xFFE8C766.toInt()
            }
            AgendaLook.LIGHT -> {
                c.drawColor(0xFFF7F3EC.toInt())
                softGlows(c, 0xFFFFB199.toInt(), seed, count = 4, alphaMax = 50)
                ink = 0xFF1A1424.toInt(); sub = 0xFF5E5470.toInt(); panelColor = 0xFFFFFFFF.toInt(); shadow = false
                0xFFE2366B.toInt()
            }
            AgendaLook.MONTH -> {
                val (t, b, a) = monthPalettes[monthIndex.coerceIn(0, 11)]
                gradient(c, t.toInt(), b.toInt())
                softGlows(c, a.toInt(), seed, count = 9, alphaMax = 80)
                panelColor = 0x66000000; a.toInt()
            }
            AgendaLook.MOSAIC -> {
                if (posters.isEmpty()) { gradient(c, 0xFF221B30.toInt(), 0xFF0B0910.toInt()); 0xFFFF3D7F.toInt() }
                else { drawMosaic(c, posters); accentFrom(posters[0], 0xFFFF3D7F.toInt()) }
            }
        }

        val textW = (W - 2 * MARGIN).toInt()
        var y = 250f
        c.drawText(kicker, MARGIN, y, kickerPaint(accent).apply { if (!shadow) clearShadowLayer() })
        y += 24f
        val monthLayout = fitText(month.uppercase(FR), titlePaint().apply { color = ink; if (!shadow) clearShadowLayer() }, textW, maxSize = 220f, minSize = 90f, maxHeight = 250, maxLines = 1)
        c.save(); c.translate(MARGIN, y); monthLayout.draw(c); c.restore()
        y += monthLayout.height + 50f

        val shown = items.take(8)
        val extra = items.size - shown.size
        val bottom = if (extra > 0) 1600f else 1670f
        val gap = 18f
        val rowH = if (shown.isEmpty()) 0f else min(220f, (bottom - y - gap * (shown.size - 1)) / shown.size)

        val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = panelColor
            if (!shadow) setShadowLayer(18f, 0f, 4f, 0x22000000)
        }
        val chip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        val chipInk = if (Color.luminance(accent) > 0.5f) 0xFF111111.toInt() else Color.WHITE
        val dayAbbrP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = chipInk; textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val dayNumP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = chipInk; textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val rowTitleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val rowInfoP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sub
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }

        for (item in shown) {
            val r = RectF(MARGIN - 20f, y, W - MARGIN + 20f, y + rowH)
            c.drawRoundRect(r, 28f, 28f, panel)
            // Pastille date
            val chipW = rowH * 0.95f
            val cr = RectF(r.left + 14f, y + 14f, r.left + 14f + chipW - 28f, y + rowH - 14f)
            c.drawRoundRect(cr, 20f, 20f, chip)
            dayAbbrP.textSize = rowH * 0.17f
            dayNumP.textSize = rowH * 0.42f
            val cx = cr.centerX()
            c.drawText(item.dayAbbr, cx, cr.top + cr.height() * 0.36f, dayAbbrP)
            c.drawText(item.dayNum, cx, cr.top + cr.height() * 0.86f, dayNumP)
            // Texte
            val tx = cr.right + 30f
            val tw = r.right - 24f - tx
            rowTitleP.textSize = min(64f, rowH * 0.3f)
            rowInfoP.textSize = min(42f, rowH * 0.2f)
            rowTitleP.isStrikeThruText = item.cancelled
            rowTitleP.alpha = if (item.cancelled) 150 else 255
            val t = TextUtils.ellipsize(item.title.uppercase(FR), rowTitleP, tw, TextUtils.TruncateAt.END).toString()
            rowInfoP.color = if (item.cancelled) 0xFFFF5A6E.toInt() else sub
            val inf = TextUtils.ellipsize(if (item.cancelled) "ANNULÉE · " + item.info else item.info, rowInfoP, tw, TextUtils.TruncateAt.END).toString()
            val blockH = rowTitleP.textSize + 12f + rowInfoP.textSize
            val top = y + (rowH - blockH) / 2f
            c.drawText(t, tx, top + rowTitleP.textSize * 0.85f, rowTitleP)
            c.drawText(inf, tx, top + rowTitleP.textSize + 12f + rowInfoP.textSize * 0.85f, rowInfoP)
            y += rowH + gap
        }
        if (extra > 0) {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent; textSize = 46f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            c.drawText("+ $extra autre" + (if (extra > 1) "s soirées" else " soirée"), MARGIN, y + 46f, p)
        }
        return out
    }

    /** Ajoute un grand bandeau rouge « SOIRÉE ANNULÉE » sur une affiche (sans modifier l'originale). */
    fun stampCancelled(src: Bitmap): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val w = out.width.toFloat(); val h = out.height.toFloat()
        c.drawRect(0f, 0f, w, h, Paint().apply { color = 0x66000000 })
        c.save()
        c.rotate(-14f, w / 2, h / 2)
        val bandH = w * 0.2f
        c.drawRect(-w, h / 2 - bandH / 2, 2 * w, h / 2 + bandH / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF2E5243B.toInt() })
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); strokeWidth = w * 0.006f }
        c.drawLine(-w, h / 2 - bandH * 0.38f, 2 * w, h / 2 - bandH * 0.38f, line)
        c.drawLine(-w, h / 2 + bandH * 0.38f, 2 * w, h / 2 + bandH * 0.38f, line)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            textSize = w * 0.105f; letterSpacing = 0.06f
        }
        c.drawText("SOIRÉE ANNULÉE", w / 2, h / 2 + tp.textSize * 0.36f, tp)
        c.restore()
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
            if (fits) return layout
            if (size <= minSize) {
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
