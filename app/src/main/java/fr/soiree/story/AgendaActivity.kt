package fr.soiree.story

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Calendar
import java.util.Locale

/** Écran "Agenda du mois" : liste des soirées enregistrées + story récapitulative. */
class AgendaActivity : ShareActivity() {

    private lateinit var tvMonth: TextView
    private lateinit var llEvents: LinearLayout
    private lateinit var tvEmpty: TextView
    private lateinit var etTheme: EditText

    /** Début de la période affichée (1er du mois, ou lundi de la semaine). */
    private val month: Calendar = Calendar.getInstance()
    private var weekly = false
    @Volatile private var snapKicker = ""

    private fun alignPeriod() {
        month.set(Calendar.HOUR_OF_DAY, 0); month.set(Calendar.MINUTE, 0)
        month.set(Calendar.SECOND, 0); month.set(Calendar.MILLISECOND, 0)
        if (weekly) {
            month.firstDayOfWeek = Calendar.MONDAY
            val dow = (month.get(Calendar.DAY_OF_WEEK) + 5) % 7 // lundi = 0
            month.add(Calendar.DAY_OF_MONTH, -dow)
        } else month.set(Calendar.DAY_OF_MONTH, 1)
    }

    private fun periodEnd(): Long = (month.clone() as Calendar).apply {
        if (weekly) add(Calendar.DAY_OF_MONTH, 7) else add(Calendar.MONTH, 1)
    }.timeInMillis

    /** « 14 – 20 déc. » ou « 28 déc. – 3 janv. » */
    private fun weekLabel(): String {
        val end = (month.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 6) }
        val fr = Locale.FRENCH
        val sameMonth = end.get(Calendar.MONTH) == month.get(Calendar.MONTH)
        val a = if (sameMonth) java.text.SimpleDateFormat("d", fr).format(month.time)
                else java.text.SimpleDateFormat("d MMM", fr).format(month.time)
        val b = java.text.SimpleDateFormat("d MMM", fr).format(end.time)
        return "$a – $b"
    }

    private fun setMode(w: Boolean) {
        weekly = w
        prefs.edit().putBoolean("agenda_weekly", w).apply()
        month.timeInMillis = System.currentTimeMillis()
        alignPeriod()
        val on = 0xFFFFFFFF.toInt(); val off = 0xFFA99BBC.toInt()
        findViewById<Button>(R.id.btnModeWeek).apply { setTextColor(if (w) on else off); setBackgroundResource(if (w) R.drawable.btn_primary else android.R.color.transparent) }
        findViewById<Button>(R.id.btnModeMonth).apply { setTextColor(if (!w) on else off); setBackgroundResource(if (!w) R.drawable.btn_primary else android.R.color.transparent) }
        findViewById<TextView>(R.id.tvStoryTitle).text = if (w) "🗓  Story « Agenda de la semaine »" else "🗓  Story « Agenda du mois »"
        refresh()
    }

    @Volatile private var snapshot: List<AgendaItem> = emptyList()
    @Volatile private var snapTheme = ""
    @Volatile private var snapMonth = ""
    @Volatile private var snapYear = 0
    @Volatile private var snapVenue = ""

    override val screenKey = "agenda"
    override val agendaMode = true

    @Volatile private var look = AgendaLook.AI
    @Volatile private var snapMonthIndex = 0
    @Volatile private var snapIds: List<Long> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_agenda)
        applySystemInsets()
        bindCommon()

        tvMonth = findViewById(R.id.tvMonth)
        llEvents = findViewById(R.id.llEvents)
        tvEmpty = findViewById(R.id.tvEmpty)
        etTheme = findViewById(R.id.etTheme)
        etTheme.setText(prefs.getString("agenda_theme", ""))

        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettings() }
        findViewById<Button>(R.id.btnPrev).setOnClickListener { if (weekly) month.add(Calendar.DAY_OF_MONTH, -7) else month.add(Calendar.MONTH, -1); refresh() }
        findViewById<Button>(R.id.btnNext).setOnClickListener { if (weekly) month.add(Calendar.DAY_OF_MONTH, 7) else month.add(Calendar.MONTH, 1); refresh() }
        findViewById<Button>(R.id.btnModeWeek).setOnClickListener { if (!weekly) setMode(true) }
        findViewById<Button>(R.id.btnModeMonth).setOnClickListener { if (weekly) setMode(false) }
        setMode(prefs.getBoolean("agenda_weekly", false))
        findViewById<Button>(R.id.btnGenerate).text = "✨  Générer l'agenda"
        setupLook()
        findViewById<Button>(R.id.btnAddEvent).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_NEW, true))
        }
    }

    private fun setupLook() {
        val sp = findViewById<android.widget.Spinner>(R.id.spLook)
        val looks = AgendaLook.values()
        sp.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_item, looks.map { it.label }).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        look = AgendaLook.from(prefs.getString("agenda_look", null))
        sp.setSelection(looks.indexOf(look))
        val aiBox = findViewById<android.view.View>(R.id.aiOptions)
        aiBox.visibility = if (look.ai) android.view.View.VISIBLE else android.view.View.GONE
        sp.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                look = looks[pos]
                prefs.edit().putString("agenda_look", look.name).apply()
                aiBox.visibility = if (look.ai) android.view.View.VISIBLE else android.view.View.GONE
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
    }

    override fun wantsAiImage(): Boolean = look.ai

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun events() = EventStore.ofRange(this, month.timeInMillis, periodEnd())

    private fun refresh() {
        tvMonth.text = if (weekly) "Semaine du " + weekLabel() else Fmt.month(month) + " " + month.get(Calendar.YEAR)
        llEvents.removeAllViews()
        val list = events()
        findViewById<TextView>(R.id.tvCount).text = when (list.size) {
            0 -> "Aucune soirée"
            1 -> "1 soirée"
            else -> "${list.size} soirées"
        }
        tvEmpty.visibility = if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        for (ev in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.card_bg)
                setPadding(dp(10), dp(10), dp(12), dp(10))
                isClickable = true
            }
            // Vignette de l'affiche (ou la date si pas encore d'image)
            val thumbBox = android.widget.FrameLayout(this)
            val chip = TextView(this).apply {
                text = Fmt.dayAbbr(ev.time) + "\n" + Fmt.dayNum(ev.time)
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt()); textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.btn_primary)
            }
            val thumb = android.widget.ImageView(this).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: android.view.View, o: android.graphics.Outline) {
                        o.setRoundRect(0, 0, v.width, v.height, 10 * d)
                    }
                }
                visibility = android.view.View.GONE
            }
            thumbBox.addView(chip, android.widget.FrameLayout.LayoutParams(-1, -1))
            thumbBox.addView(thumb, android.widget.FrameLayout.LayoutParams(-1, -1))
            row.addView(thumbBox, LinearLayout.LayoutParams(dp(54), dp(96)))
            if (EventStore.hasPoster(this, ev.id)) {
                val ctx = applicationContext
                kotlin.concurrent.thread {
                    val bmp = EventStore.loadPoster(ctx, ev.id, maxWidth = 160)
                    if (bmp != null) main.post { thumb.setImageBitmap(bmp); thumb.visibility = android.view.View.VISIBLE }
                }
            }

            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), 0, dp(6), 0)
            }
            texts.addView(TextView(this).apply {
                text = Fmt.longDate(ev.time) + " · " + Fmt.hour(ev.time)
                setTextColor(0xFFFF8FB3.toInt()); textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            texts.addView(TextView(this).apply {
                text = ev.displayTitle()
                setTextColor(0xFFF5F0FA.toInt()); textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            texts.addView(TextView(this).apply {
                text = "📍 " + ev.place
                setTextColor(0xFFA99BBC.toInt()); textSize = 14f
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (ev.cancelled) {
                texts.addView(TextView(this).apply {
                    text = "ANNULÉE"; textSize = 11f; setTextColor(0xFFFFFFFF.toInt())
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                    background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFFE5243B.toInt()); cornerRadius = 8 * d }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
                (texts.getChildAt(1) as TextView).paintFlags = (texts.getChildAt(1) as TextView).paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
                thumbBox.alpha = 0.45f
                texts.alpha = 0.8f
            }
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val menuBtn = TextView(this).apply {
                text = "⋮"; textSize = 24f; gravity = Gravity.CENTER
                setTextColor(0xFFA99BBC.toInt()); isClickable = true
                contentDescription = "Options de la soirée"
            }
            row.addView(menuBtn, LinearLayout.LayoutParams(dp(40), dp(56)))
            menuBtn.setOnClickListener { showEventMenu(it, ev) }
            row.setOnLongClickListener { showEventMenu(menuBtn, ev); true }

            row.setOnClickListener { openEvent(ev) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(10)
            llEvents.addView(row, lp)
        }
    }

    private fun showEventMenu(anchor: android.view.View, ev: SavedEvent) {
        val pm = android.widget.PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "✏  Modifier")
        pm.menu.add(0, 2, 1, if (ev.cancelled) "↩  Rétablir la soirée" else "🚫  Marquer comme annulée")
        pm.menu.add(0, 3, 2, "🗑  Supprimer")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_EVENT_ID, ev.id))
                2 -> {
                    EventStore.setCancelled(this, ev.id, !ev.cancelled)
                    refresh()
                    toast(if (ev.cancelled) "Soirée rétablie ✔" else "Soirée marquée annulée. Ouvre-la pour repartager l'affiche barrée.")
                }
                3 -> confirmDelete(ev)
            }
            true
        }
        pm.show()
    }

    private fun confirmDelete(ev: SavedEvent) {
        AlertDialog.Builder(this)
            .setTitle("Supprimer cette soirée ?")
            .setMessage(ev.displayTitle() + " — " + Fmt.longDate(ev.time) + "\nElle sera retirée de l'agenda avec son image.")
            .setPositiveButton("Supprimer") { _, _ -> EventStore.delete(this, ev.id); refresh(); toast("Soirée supprimée") }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Aperçu plein écran de l'image de la soirée, avec Repartager / Modifier / Supprimer. */
    private fun openEvent(ev: SavedEvent) {
        val edit = { startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_EVENT_ID, ev.id)) }
        val ctx = applicationContext
        kotlin.concurrent.thread {
            val raw = EventStore.loadPoster(ctx, ev.id)
            val poster = if (raw != null && ev.cancelled) PosterRenderer.stampCancelled(raw) else raw
            main.post {
                if (poster == null) {
                    toast("Pas encore d'image pour cette soirée : génère-la")
                    edit()
                    return@post
                }
                StoryPreview.show(
                    this, poster,
                    backLabel = "✏  Modifier",
                    onBack = edit,
                    title = ev.displayTitle() + " · " + Fmt.longDate(ev.time),
                    onDelete = { EventStore.delete(this, ev.id); refresh(); toast("Soirée supprimée") },
                    publishLabel = if (ev.cancelled) "📢  Annoncer l'annulation" else "🔁  Repartager",
                ) { publishPoster(poster) }
            }
        }
    }

    // ------------------------------------------------------------------
    //  Image de l'agenda
    // ------------------------------------------------------------------

    override fun prepare(): Boolean {
        val list = events()
        if (list.isEmpty()) {
            toast(if (weekly) "Aucune soirée cette semaine : ajoute d'abord des soirées" else "Aucune soirée en ${Fmt.month(month).lowercase(Locale.FRENCH)} : ajoute d'abord des soirées")
            return false
        }
        val monthName = if (weekly) weekLabel() else Fmt.month(month)
        val typed = etTheme.text.toString().trim()
        prefs.edit().putString("agenda_theme", typed).apply()
        // Sans thème saisi, on s'inspire des thèmes des soirées du mois
        snapTheme = typed.ifBlank {
            (if (weekly) "programme des soirées de la semaine : " else "programme des soirées de ${monthName.lowercase(Locale.FRENCH)} : ") +
                list.map { it.theme }.distinct().take(4).joinToString(", ")
        }
        snapVenue = list.groupingBy { it.place.trim() }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        snapMonth = monthName
        snapMonthIndex = month.get(Calendar.MONTH)
        snapIds = list.map { it.id }
        snapYear = month.get(Calendar.YEAR)
        snapKicker = if (weekly) "AGENDA DE LA SEMAINE · $snapYear" else "AGENDA DES SOIRÉES · $snapYear"
        snapshot = list.map {
            AgendaItem(
                dayAbbr = Fmt.dayAbbr(it.time),
                dayNum = Fmt.dayNum(it.time),
                title = it.displayTitle(),
                info = Fmt.hour(it.time) + " · " + it.place,
                cancelled = it.cancelled,
            )
        }
        return true
    }

    override fun imageTheme(): String = snapTheme

    override fun imageVenue(): Pair<String, String> =
        snapVenue to prefs.getString(placeTypeKey(snapVenue), "").orEmpty()

    override fun renderPoster(bg: Bitmap?, seed: Int): Bitmap {
        val posters = if (look == AgendaLook.MOSAIC) snapIds.mapNotNull { EventStore.loadPoster(this, it, maxWidth = 270) } else emptyList()
        return PosterRenderer.renderAgenda(snapTheme, snapMonth, snapYear, snapshot, bg, seed, look, snapMonthIndex, posters, snapKicker)
    }
}
