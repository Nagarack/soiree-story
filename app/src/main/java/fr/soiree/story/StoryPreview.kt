package fr.soiree.story

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/** Conteneur qui garde toujours le format story 9:16. */
class AspectFrame(context: Context) : FrameLayout(context) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val maxW = MeasureSpec.getSize(widthSpec)
        val maxH = MeasureSpec.getSize(heightSpec)
        var w = maxW
        var h = w * 16 / 9
        if (maxH in 1 until h) { h = maxH; w = h * 9 / 16 }
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }
}

/** Simule l'interface d'une story Instagram par-dessus l'image. */
class StoryChrome(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val u = w / 1080f // échelle : 1 unité = 1 px de l'image finale

        // Ombre légère en haut, comme dans Instagram
        p.color = 0x33000000
        c.drawRect(0f, 0f, w, 200 * u, p)

        // Barre de progression
        p.color = 0x66FFFFFF
        c.drawRoundRect(RectF(24 * u, 30 * u, w - 24 * u, 38 * u), 4 * u, 4 * u, p)
        p.color = Color.WHITE
        c.drawRoundRect(RectF(24 * u, 30 * u, w * 0.38f, 38 * u), 4 * u, 4 * u, p)

        // Avatar + nom du compte + heure
        p.color = Color.WHITE
        c.drawCircle(80 * u, 110 * u, 42 * u, p)
        p.color = 0xFFFF3D7F.toInt()
        c.drawCircle(80 * u, 110 * u, 36 * u, p)
        p.color = Color.WHITE
        p.textSize = 38 * u
        p.typeface = Typeface.DEFAULT_BOLD
        c.drawText("ton_compte", 140 * u, 124 * u, p)
        p.typeface = Typeface.DEFAULT
        p.color = 0xCCFFFFFF.toInt()
        c.drawText("1 min", 140 * u + p.measureText("ton_compte  ") + 10 * u, 124 * u, p)
        p.color = Color.WHITE
        p.textSize = 60 * u
        c.drawText("✕", w - 90 * u, 130 * u, p)

        // Barre "Envoyer un message"
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3 * u
        p.color = 0xCCFFFFFF.toInt()
        c.drawRoundRect(RectF(40 * u, h - 170 * u, w - 220 * u, h - 70 * u), 50 * u, 50 * u, p)
        p.style = Paint.Style.FILL
        p.textSize = 38 * u
        c.drawText("Envoyer un message", 90 * u, h - 106 * u, p)
        p.textSize = 64 * u
        c.drawText("♡", w - 190 * u, h - 96 * u, p)
        c.drawText("➤", w - 100 * u, h - 96 * u, p)
    }
}

object StoryPreview {

    /** Ouvre l'aperçu plein écran. onPublish est appelé si l'utilisateur appuie sur Publier. */
    fun show(
        activity: Activity,
        poster: Bitmap,
        backLabel: String = "✏  Modifier",
        publishLabel: String = "🚀  Publier",
        onBack: (() -> Unit)? = null,
        title: String? = null,
        onDelete: (() -> Unit)? = null,
        onPublish: () -> Unit,
    ) {
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val holder = FrameLayout(activity)
        val frame = AspectFrame(activity)
        val image = ImageView(activity).apply {
            setImageBitmap(poster)
            scaleType = ImageView.ScaleType.FIT_XY
        }
        val chrome = StoryChrome(activity)
        frame.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        frame.addView(chrome, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        holder.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        if (title != null || onDelete != null) {
            val top = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(10), dp(8), dp(6))
            }
            top.addView(android.widget.TextView(activity).apply {
                text = title.orEmpty(); textSize = 16f; setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (onDelete != null) top.addView(Button(activity).apply {
                text = "🗑"; textSize = 18f; setTextColor(Color.WHITE)
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener {
                    android.app.AlertDialog.Builder(activity)
                        .setTitle("Supprimer cette soirée ?")
                        .setMessage("Elle sera retirée de l'agenda avec son image.")
                        .setPositiveButton("Supprimer") { _, _ -> dialog.dismiss(); onDelete() }
                        .setNegativeButton("Annuler", null)
                        .show()
                }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            top.addView(Button(activity).apply {
                text = "✕"; textSize = 18f; setTextColor(Color.WHITE)
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener { dialog.dismiss() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            root.addView(top)
        }
        root.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Toucher l'image = afficher / masquer l'interface Instagram
        frame.setOnClickListener {
            chrome.visibility = if (chrome.visibility == View.VISIBLE) View.INVISIBLE else View.VISIBLE
        }

        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val back = Button(activity).apply {
            text = backLabel
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.btn_secondary)
            setOnClickListener { dialog.dismiss(); onBack?.invoke() }
        }
        val publish = Button(activity).apply {
            text = publishLabel
            isAllCaps = false
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setBackgroundResource(R.drawable.btn_primary)
            setOnClickListener { dialog.dismiss(); onPublish() }
        }
        bar.addView(back, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) })
        bar.addView(publish, LinearLayout.LayoutParams(0, dp(52), 1.3f))

        val hint = android.widget.TextView(activity).apply {
            text = "Touche l'image pour afficher ou masquer l'interface Instagram"
            setTextColor(0xFFA99BBC.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        root.addView(hint)
        root.addView(bar)

        dialog.setContentView(root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            androidx.core.view.WindowInsetsCompat.CONSUMED
        }
        dialog.show()
    }
}
