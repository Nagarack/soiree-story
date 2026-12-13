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

    private val month: Calendar = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }

    @Volatile private var snapshot: List<AgendaItem> = emptyList()
    @Volatile private var snapTheme = ""
    @Volatile private var snapMonth = ""
    @Volatile private var snapYear = 0
    @Volatile private var snapVenue = ""

    override val screenKey = "agenda"
    override val agendaMode = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_agenda)
        bindCommon()

        tvMonth = findViewById(R.id.tvMonth)
        llEvents = findViewById(R.id.llEvents)
        tvEmpty = findViewById(R.id.tvEmpty)
        etTheme = findViewById(R.id.etTheme)
        etTheme.setText(prefs.getString("agenda_theme", ""))

        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettings() }
        findViewById<Button>(R.id.btnPrev).setOnClickListener { month.add(Calendar.MONTH, -1); refresh() }
        findViewById<Button>(R.id.btnNext).setOnClickListener { month.add(Calendar.MONTH, 1); refresh() }
        findViewById<Button>(R.id.btnAddEvent).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_NEW, true))
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun events() = EventStore.ofMonth(this, month.get(Calendar.YEAR), month.get(Calendar.MONTH))

    private fun refresh() {
        tvMonth.text = Fmt.month(month) + " " + month.get(Calendar.YEAR)
        llEvents.removeAllViews()
        val list = events()
        tvEmpty.visibility = if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        val d = resources.displayMetrics.density
        for (ev in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.field)
                setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                isClickable = true
            }
            val chip = TextView(this).apply {
                text = Fmt.dayAbbr(ev.time) + "\n" + Fmt.dayNum(ev.time)
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.btn_primary)
            }
            row.addView(chip, LinearLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt()))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((14 * d).toInt(), 0, 0, 0)
            }
            texts.addView(TextView(this).apply {
                text = ev.displayTitle()
                setTextColor(0xFFF5F0FA.toInt()); textSize = 17f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            texts.addView(TextView(this).apply {
                text = Fmt.hour(ev.time) + " · " + ev.place
                setTextColor(0xFFA99BBC.toInt()); textSize = 14f
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "›"; textSize = 24f; setTextColor(0xFFFF3D7F.toInt())
            })

            row.setOnClickListener {
                startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_EVENT_ID, ev.id))
            }
            row.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("Supprimer cette soirée ?")
                    .setMessage(ev.displayTitle() + " — " + Fmt.longDate(ev.time))
                    .setPositiveButton("Supprimer") { _, _ -> EventStore.delete(this, ev.id); refresh() }
                    .setNegativeButton("Annuler", null)
                    .show()
                true
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = (8 * d).toInt()
            llEvents.addView(row, lp)
        }
        if (list.isNotEmpty()) {
            llEvents.addView(TextView(this).apply {
                text = "Touche une soirée pour la modifier ou créer sa story. Appui long pour la supprimer."
                setTextColor(0xFFA99BBC.toInt()); textSize = 13f
                gravity = Gravity.CENTER
            })
        }
    }

    // ------------------------------------------------------------------
    //  Image de l'agenda
    // ------------------------------------------------------------------

    override fun prepare(): Boolean {
        val list = events()
        if (list.isEmpty()) {
            toast("Aucune soirée en ${Fmt.month(month).lowercase(Locale.FRENCH)} : ajoute d'abord des soirées")
            return false
        }
        val monthName = Fmt.month(month)
        val typed = etTheme.text.toString().trim()
        prefs.edit().putString("agenda_theme", typed).apply()
        // Sans thème saisi, on s'inspire des thèmes des soirées du mois
        snapTheme = typed.ifBlank {
            "programme des soirées de ${monthName.lowercase(Locale.FRENCH)} : " +
                list.map { it.theme }.distinct().take(4).joinToString(", ")
        }
        snapVenue = list.groupingBy { it.place.trim() }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        snapMonth = monthName
        snapYear = month.get(Calendar.YEAR)
        snapshot = list.map {
            AgendaItem(
                dayAbbr = Fmt.dayAbbr(it.time),
                dayNum = Fmt.dayNum(it.time),
                title = it.displayTitle(),
                info = Fmt.hour(it.time) + " · " + it.place,
            )
        }
        return true
    }

    override fun imageTheme(): String = snapTheme

    override fun imageVenue(): Pair<String, String> =
        snapVenue to prefs.getString(placeTypeKey(snapVenue), "").orEmpty()

    override fun renderPoster(bg: Bitmap?, seed: Int): Bitmap =
        PosterRenderer.renderAgenda(snapTheme, snapMonth, snapYear, snapshot, bg, seed)
}
