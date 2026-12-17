package fr.soiree.story

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.EditText
import android.widget.TextView
import java.util.Calendar

/** Écran "Soirée" : créer l'annonce d'une soirée. */
/** Clé de préférence où l'on garde le type d'un lieu choisi dans les suggestions. */
fun placeTypeKey(place: String) = "ptype_" + place.trim().lowercase()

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

    private val cal: Calendar = Calendar.getInstance()
    private var dateSet = false
    private var timeSet = false
    private var editingId: Long? = null

    // Photo de départ (optionnelle)
    @Volatile private var photo: Bitmap? = null
    private var photoId = ""
    private var photoMode = ImageGen.PhotoMode.TRANSFORM
    private val reqPick = 61
    private val reqCamera = 62
    private var cancelled = false

    /** Copie des champs prise au moment de générer (lue depuis un autre fil). */
    @Volatile private var party: Party? = null

    override val screenKey = "party"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemInsets()
        bindCommon()

        etTheme = findViewById(R.id.etTheme)
        etTitle = findViewById(R.id.etTitle)
        tvDate = findViewById(R.id.tvDate)
        tvTime = findViewById(R.id.tvTime)
        etPlace = findViewById(R.id.etPlace)
        etDetails = findViewById(R.id.etDetails)

        val placeAdapter = PlaceAdapter(this@MainActivity) { biasLocation() }
        (etPlace as android.widget.AutoCompleteTextView).apply {
            setAdapter(placeAdapter)
            setOnItemClickListener { _, _, pos, _ ->
                val label = placeAdapter.getItem(pos)
                val t = placeAdapter.typeOf(label)
                if (t.isNotBlank()) prefs.edit().putString(placeTypeKey(label), t).apply()
            }
            threshold = 3
            setOnFocusChangeListener { _, has -> if (has) askLocationOnce() }
        }
        findViewById<Button>(R.id.btnMap).setOnClickListener {
            val q = etPlace.text.toString().trim()
            if (q.isEmpty()) { toast("Tape d'abord un lieu"); return@setOnClickListener }
            val uri = android.net.Uri.parse("https://www.google.com/maps/search/?api=1&query=" + java.net.URLEncoder.encode(q, "UTF-8"))
            try { startActivity(Intent(Intent.ACTION_VIEW, uri)) } catch (e: Exception) { toast("Impossible d'ouvrir Maps") }
        }
        setupPhoto()
        findViewById<Button>(R.id.btnVoice).setOnClickListener { startVoice() }
        tvDate.setOnClickListener { pickDate() }
        tvTime.setOnClickListener { pickTime() }
        val newParty = View.OnClickListener {
            startActivity(Intent(this, MainActivity::class.java).putExtra(EXTRA_NEW, true))
            finish()
        }
        findViewById<Button>(R.id.btnNew).setOnClickListener(newParty)
        findViewById<Button>(R.id.btnNewParty).apply { visibility = View.VISIBLE; setOnClickListener(newParty) }
        findViewById<android.widget.CheckBox>(R.id.cbCancelled).setOnCheckedChangeListener { _, checked ->
            if (checked == cancelled) return@setOnCheckedChangeListener
            cancelled = checked
            editingId?.let { EventStore.setCancelled(this, it, checked) }
            refreshPreview()
            toast(if (checked) "Soirée marquée annulée : publie l'affiche pour prévenir" else "Soirée rétablie ✔")
        }
        findViewById<Button>(R.id.btnDelete).setOnClickListener {
            val id = editingId ?: return@setOnClickListener
            android.app.AlertDialog.Builder(this)
                .setTitle("Supprimer cette soirée ?")
                .setMessage("Elle sera retirée de l'agenda avec son image.")
                .setPositiveButton("Supprimer") { _, _ ->
                    EventStore.delete(this, id)
                    toast("Soirée supprimée")
                    newParty.onClick(findViewById(R.id.btnNew))
                }
                .setNegativeButton("Annuler", null)
                .show()
        }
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

    override fun onResume() {
        super.onResume()
        UpdateChecker.check(this)
    }

    private fun loadEvent(ev: SavedEvent) {
        editingId = ev.id
        etTheme.setText(ev.theme)
        etTitle.setText(ev.title)
        (etPlace as? android.widget.AutoCompleteTextView)?.setText(ev.place, false) ?: etPlace.setText(ev.place)
        etDetails.setText(ev.details)
        cal.timeInMillis = ev.time
        dateSet = true; timeSet = true
        tvDate.text = Fmt.longDate(ev.time)
        tvTime.text = Fmt.hour(ev.time)
        findViewById<TextView>(R.id.tvHeader).text = ev.displayTitle()
        findViewById<TextView>(R.id.tvSub).text = "Dans ton agenda · " + Fmt.longDate(ev.time)
        cancelled = ev.cancelled
        findViewById<android.widget.CheckBox>(R.id.cbCancelled).isChecked = ev.cancelled
        findViewById<View>(R.id.cardStatus).visibility = View.VISIBLE
        EventStore.loadPhoto(this, ev.id)?.let { (b, m) ->
            setPhoto(b, ImageGen.PhotoMode.from(m))
            photoId = prefs.getString("photoid_${ev.id}", photoId).orEmpty()
        }
        val bg = EventStore.loadBackground(this, ev.id)
        restoreImages(EventStore.loadPoster(this, ev.id), bg?.first, bg?.second)
    }

    // ------------------------------------------------------------------
    //  Position approximative : pour proposer d'abord les lieux proches
    // ------------------------------------------------------------------

    private fun askLocationOnce() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        if (prefs.getBoolean("loc_asked", false)) return
        prefs.edit().putBoolean("loc_asked", true).apply()
        toast("Autorise la position approximative pour trouver les lieux près de chez toi")
        requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), 8)
    }

    /** Dernière position connue (approximative), ou la dernière enregistrée. Appelée hors du fil principal. */
    private fun biasLocation(): Pair<Double, Double>? {
        try {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val lm = getSystemService(LOCATION_SERVICE) as android.location.LocationManager
                val loc = listOf(android.location.LocationManager.NETWORK_PROVIDER, android.location.LocationManager.PASSIVE_PROVIDER, android.location.LocationManager.GPS_PROVIDER)
                    .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { null } catch (e: Exception) { null } }
                    .maxByOrNull { it.time }
                if (loc != null) {
                    prefs.edit().putFloat("bias_lat", loc.latitude.toFloat()).putFloat("bias_lon", loc.longitude.toFloat()).apply()
                    return loc.latitude to loc.longitude
                }
            }
        } catch (e: Exception) {}
        val lat = prefs.getFloat("bias_lat", 999f)
        val lon = prefs.getFloat("bias_lon", 999f)
        return if (lat < 900f) lat.toDouble() to lon.toDouble() else null
    }

    // ------------------------------------------------------------------
    //  Photo : galerie ou appareil photo, puis l'IA la retravaille
    // ------------------------------------------------------------------

    private fun setupPhoto() {
        val sp = findViewById<android.widget.Spinner>(R.id.spPhotoMode)
        val modes = ImageGen.PhotoMode.values()
        sp.adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_item, modes.map { it.label }).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        photoMode = ImageGen.PhotoMode.from(prefs.getString("photo_mode", null))
        sp.setSelection(modes.indexOf(photoMode))
        sp.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                photoMode = modes[pos]; prefs.edit().putString("photo_mode", photoMode.name).apply()
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        val pick = View.OnClickListener { pickPhoto() }
        findViewById<Button>(R.id.btnPhotoPick).setOnClickListener(pick)
        findViewById<Button>(R.id.btnPhotoChange).setOnClickListener(pick)
        findViewById<Button>(R.id.btnPhotoCamera).setOnClickListener { takePhoto() }
        findViewById<Button>(R.id.btnPhotoRemove).setOnClickListener { setPhoto(null) }
    }

    private fun setPhoto(b: Bitmap?, mode: ImageGen.PhotoMode? = null) {
        photo = b
        photoId = if (b == null) "" else System.currentTimeMillis().toString()
        if (mode != null) {
            photoMode = mode
            findViewById<android.widget.Spinner>(R.id.spPhotoMode).setSelection(ImageGen.PhotoMode.values().indexOf(mode))
        }
        findViewById<ImageView>(R.id.ivPhoto).setImageBitmap(b)
        findViewById<View>(R.id.photoBox).visibility = if (b == null) View.GONE else View.VISIBLE
        findViewById<View>(R.id.photoButtons).visibility = if (b == null) View.VISIBLE else View.GONE
    }

    private fun pickPhoto() {
        val i = if (android.os.Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
                else Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }
        try { @Suppress("DEPRECATION") startActivityForResult(i, reqPick) } catch (e: Exception) { toast("Impossible d'ouvrir la galerie") }
    }

    private fun cameraFile() = java.io.File(java.io.File(cacheDir, "camera").apply { mkdirs() }, "photo.jpg")

    private fun takePhoto() {
        val f = cameraFile(); f.delete()
        val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
        val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { @Suppress("DEPRECATION") startActivityForResult(i, reqCamera) } catch (e: Exception) { toast("Aucune appli appareil photo trouvée") }
    }

    /** Lit une image (réduite, et remise à l'endroit selon l'orientation EXIF). */
    private fun readPhoto(open: () -> java.io.InputStream?): Bitmap? = try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
        val bmp = open()?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }
        val rot = try {
            open()?.use {
                when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) { 0f }
        if (bmp != null && rot != 0f) {
            val m = android.graphics.Matrix().apply { postRotate(rot) }
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } else bmp
    } catch (e: Exception) { null }

    // ------------------------------------------------------------------
    //  Dictée vocale -> l'IA remplit les champs
    // ------------------------------------------------------------------

    private val reqVoice = 42

    private fun startVoice() {
        val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Décris ta soirée : thème, date, heure, lieu, détails…")
            putExtra(android.speech.RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, reqVoice)
        } catch (e: Exception) {
            toast("Dictée indisponible : installe ou mets à jour l'appli Google")
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && (requestCode == reqPick || requestCode == reqCamera)) {
            val uri = if (requestCode == reqPick) data?.data else null
            kotlin.concurrent.thread {
                val b = if (uri != null) readPhoto { contentResolver.openInputStream(uri) }
                        else readPhoto { cameraFile().takeIf { it.exists() }?.inputStream() }
                main.post {
                    if (b == null) toast("Impossible de lire cette photo") else {
                        setPhoto(b)
                        toast("Photo ajoutée ✔ Appuie sur « Générer »")
                    }
                }
            }
            return
        }
        if (requestCode != reqVoice || resultCode != RESULT_OK) return
        val text = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (text.isNullOrEmpty()) { toast("Je n'ai rien entendu, réessaie"); return }
        val tv = findViewById<TextView>(R.id.tvVoice)
        val btn = findViewById<Button>(R.id.btnVoice)
        tv.text = "« $text »\nL'IA remplit les champs…"
        btn.isEnabled = false
        val key = polKey(); val cfg = cf()
        kotlin.concurrent.thread {
            val f = VoiceParser.parse(text, key, cfg)
            main.post {
                btn.isEnabled = true
                applyVoice(f)
                tv.text = "« $text »\n" + if (f.viaAi) "Champs remplis ✔ Vérifie-les, puis « Générer l'image »." else "IA indisponible : j'ai rempli ce que j'ai pu, complète le reste."
            }
        }
    }

    private fun applyVoice(f: VoiceParser.Fields) {
        f.theme?.let { etTheme.setText(it) }
        f.title?.let { etTitle.setText(it) }
        f.place?.let { p -> (etPlace as? android.widget.AutoCompleteTextView)?.setText(p, false) ?: etPlace.setText(p) }
        f.details?.let { etDetails.setText(it) }
        f.dateMillis?.let {
            val d = Calendar.getInstance().apply { timeInMillis = it }
            cal.set(Calendar.YEAR, d.get(Calendar.YEAR)); cal.set(Calendar.MONTH, d.get(Calendar.MONTH)); cal.set(Calendar.DAY_OF_MONTH, d.get(Calendar.DAY_OF_MONTH))
            dateSet = true
            tvDate.text = Fmt.longDate(cal.timeInMillis)
        }
        f.hour?.let { h ->
            cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, f.minute ?: 0)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            timeSet = true
            tvTime.text = Fmt.hour(cal.timeInMillis)
        }
        val missing = mutableListOf<String>()
        if (!dateSet) missing += "la date"
        if (!timeSet) missing += "l'heure"
        if (etPlace.text.isBlank()) missing += "le lieu"
        if (missing.isNotEmpty()) toast("Il manque encore " + missing.joinToString(", "))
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

    override fun imageVenue(): Pair<String, String> {
        val place = party?.place ?: etPlace.text.toString().trim()
        return place to prefs.getString(placeTypeKey(place), "").orEmpty()
    }

    override fun renderPoster(bg: Bitmap?, seed: Int): Bitmap =
        PosterRenderer.render(party!!, bg, seed)

    /**
     * Chaque image générée ajoute (ou met à jour) la soirée dans l'agenda,
     * avec son affiche et son illustration.
     */
    override fun photoInput(): Pair<Bitmap, ImageGen.PhotoMode>? = photo?.let { it to photoMode }
    override fun photoKey(): String = if (photo == null) "" else photoId + photoMode.name

    override fun decorate(poster: Bitmap): Bitmap =
        if (cancelled) PosterRenderer.stampCancelled(poster) else poster

    override fun onPosterReady(poster: Bitmap) {
        val p = party ?: return
        val isNew = editingId == null
        val id = editingId ?: System.currentTimeMillis()
        editingId = id
        EventStore.save(this, SavedEvent(
            id = id,
            time = cal.timeInMillis,
            theme = p.theme,
            title = p.title,
            place = p.place,
            details = p.details,
            cancelled = cancelled,
        ))
        findViewById<View>(R.id.cardStatus).visibility = View.VISIBLE
        val (bg, key) = currentBackground()
        val ctx = applicationContext
        val ph = photo; val pm = photoMode.name
        prefs.edit().putString("photoid_$id", photoId).apply()
        kotlin.concurrent.thread {
            EventStore.saveImages(ctx, id, poster, bg, key)
            EventStore.savePhoto(ctx, id, ph, pm)
        }
        findViewById<TextView>(R.id.tvSub).text = "Dans ton agenda · " + Fmt.longDate(cal.timeInMillis)
        if (isNew) toast("Ajoutée à l'agenda ✔")
    }
}
