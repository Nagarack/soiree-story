package fr.soiree.story

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import java.util.Calendar

/** Écran "Soirée" : créer l'annonce d'une soirée. */
class MainActivity : ShareActivity() {

    companion object {
        const val EXTRA_EVENT_ID = "event_id"
        const val EXTRA_NEW = "new_event"
    }

    private lateinit var etTheme: EditText
    private lateinit var etTitle: EditText
    private lateinit var tvDate: TextView
    private lateinit var tvTime: TextView
    private lateinit var etPlace: EditText
    private lateinit var etDetails: EditText
    private lateinit var btnAddAgenda: Button

    private val cal: Calendar = Calendar.getInstance()
    private var dateSet = false
    private var timeSet = false
    private var editingId: Long? = null

    /** Copie des champs prise au moment de générer (lue depuis un autre fil). */
    @Volatile private var party: Party? = null

    override val screenKey = "party"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindCommon()

        etTheme = findViewById(R.id.etTheme)
        etTitle = findViewById(R.id.etTitle)
        tvDate = findViewById(R.id.tvDate)
        tvTime = findViewById(R.id.tvTime)
        etPlace = findViewById(R.id.etPlace)
        etDetails = findViewById(R.id.etDetails)
        btnAddAgenda = findViewById(R.id.btnAddAgenda)

        (etPlace as android.widget.AutoCompleteTextView).apply {
            setAdapter(PlaceAdapter(this@MainActivity))
            threshold = 3
        }
        findViewById<Button>(R.id.btnMap).setOnClickListener {
            val q = etPlace.text.toString().trim()
            if (q.isEmpty()) { toast("Tape d'abord un lieu"); return@setOnClickListener }
            val uri = android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + java.net.URLEncoder.encode(q, "UTF-8"))
            try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e: Exception) { toast("Impossible d'ouvrir Maps") }
        }
        tvDate.setOnClickListener { pickDate() }
        tvTime.setOnClickListener { pickTime() }
        btnAddAgenda.setOnClickListener { saveToAgenda() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettings() }
        findViewById<Button>(R.id.btnAgenda).setOnClickListener {
            startActivity(Intent(this, AgendaActivity::class.java))
        }

        val id = intent.getLongExtra(EXTRA_EVENT_ID, -1L)
        val ev = if (id > 0) EventStore.get(this, id) else null
        if (ev != null) {
            loadEvent(ev)
        } else if (!intent.getBooleanExtra(EXTRA_NEW, false)) {
            // On retrouve les derniers champs utilisés (pratique pour le lieu habituel)
            etPlace.setText(prefs.getString("place", ""))
            etTheme.setText(prefs.getString("theme", ""))
        } else {
            etPlace.setText(prefs.getString("place", ""))
        }

        if (!prefs.getBoolean("settings_seen_v2", false)) {
            main.postDelayed({ openSettings() }, 600)
        }
    }

    private fun loadEvent(ev: SavedEvent) {
        editingId = ev.id
        etTheme.setText(ev.theme)
        etTitle.setText(ev.title)
        etPlace.setText(ev.place)
        etDetails.setText(ev.details)
        cal.timeInMillis = ev.time
        dateSet = true; timeSet = true
        tvDate.text = Fmt.longDate(ev.time)
        tvTime.text = Fmt.hour(ev.time)
        findViewById<TextView>(R.id.tvHeader).text = "Modifier la soirée"
        findViewById<TextView>(R.id.tvSub).text = "Enregistrée dans ton agenda"
        btnAddAgenda.text = "📌  Mettre à jour dans l'agenda"
    }

    // ------------------------------------------------------------------
    //  Date / heure
    // ------------------------------------------------------------------

    private fun pickDate() {
        DatePickerDialog(this, { _, y, m, d ->
            cal.set(Calendar.YEAR, y); cal.set(Calendar.MONTH, m); cal.set(Calendar.DAY_OF_MONTH, d)
            dateSet = true
            tvDate.text = Fmt.longDate(cal.timeInMillis)
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun pickTime() {
        val h = if (timeSet) cal.get(Calendar.HOUR_OF_DAY) else 21
        val m = if (timeSet) cal.get(Calendar.MINUTE) else 0
        TimePickerDialog(this, { _, hh, mm ->
            cal.set(Calendar.HOUR_OF_DAY, hh); cal.set(Calendar.MINUTE, mm)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            timeSet = true
            tvTime.text = Fmt.hour(cal.timeInMillis)
        }, h, m, true).show()
    }

    // ------------------------------------------------------------------
    //  Champs
    // ------------------------------------------------------------------

    private fun validate(): Boolean {
        val missing = mutableListOf<String>()
        if (etTheme.text.isBlank()) missing += "le thème"
        if (!dateSet) missing += "la date"
        if (!timeSet) missing += "l'heure"
        if (etPlace.text.isBlank()) missing += "le lieu"
        if (missing.isNotEmpty()) {
            toast("Il manque " + missing.joinToString(", "))
            return false
        }
        return true
    }

    override fun prepare(): Boolean {
        if (!validate()) return false
        val theme = etTheme.text.toString().trim()
        val place = etPlace.text.toString().trim()
        prefs.edit().putString("place", place).putString("theme", theme).apply()
        party = Party(
            theme = theme,
            title = etTitle.text.toString().trim(),
            date = Fmt.longDate(cal.timeInMillis),
            time = Fmt.hour(cal.timeInMillis),
            place = place,
            details = etDetails.text.toString().trim(),
        )
        return true
    }

    override fun imageTheme(): String = party?.theme ?: etTheme.text.toString().trim()

    override fun renderPoster(bg: Bitmap?, seed: Int): Bitmap =
        PosterRenderer.render(party!!, bg, seed)

    private fun saveToAgenda() {
        if (!validate()) return
        val id = editingId ?: System.currentTimeMillis()
        EventStore.save(this, SavedEvent(
            id = id,
            time = cal.timeInMillis,
            theme = etTheme.text.toString().trim(),
            title = etTitle.text.toString().trim(),
            place = etPlace.text.toString().trim(),
            details = etDetails.text.toString().trim(),
        ))
        val wasEditing = editingId != null
        editingId = id
        btnAddAgenda.text = "📌  Mettre à jour dans l'agenda"
        toast(if (wasEditing) "Soirée mise à jour dans l'agenda ✔" else "Soirée ajoutée à l'agenda de ${Fmt.month(cal)} ✔")
    }
}
