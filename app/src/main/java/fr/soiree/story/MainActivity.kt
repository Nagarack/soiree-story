package fr.soiree.story

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.random.Random

class MainActivity : Activity() {

    private lateinit var etTheme: EditText
    private lateinit var etTitle: EditText
    private lateinit var tvDate: TextView
    private lateinit var tvTime: TextView
    private lateinit var etPlace: EditText
    private lateinit var etDetails: EditText
    private lateinit var btnGenerate: Button
    private lateinit var previewBox: FrameLayout
    private lateinit var ivPreview: ImageView
    private lateinit var progress: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var actions: LinearLayout
    private lateinit var cbInsta: CheckBox
    private lateinit var cbFacebook: CheckBox
    private lateinit var prefs: SharedPreferences

    private val main = Handler(Looper.getMainLooper())
    private val cal: Calendar = Calendar.getInstance()
    private var dateSet = false
    private var timeSet = false

    private var background: Bitmap? = null
    private var bgTheme: String = ""
    private var seed = Random.nextInt(1, 1_000_000)
    private var busy = false

    // Enchaînement Instagram -> Facebook
    private var pendingFacebook: Uri? = null
    private var leftForInstagram = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = getSharedPreferences("soiree", MODE_PRIVATE)

        etTheme = findViewById(R.id.etTheme)
        etTitle = findViewById(R.id.etTitle)
        tvDate = findViewById(R.id.tvDate)
        tvTime = findViewById(R.id.tvTime)
        etPlace = findViewById(R.id.etPlace)
        etDetails = findViewById(R.id.etDetails)
        btnGenerate = findViewById(R.id.btnGenerate)
        previewBox = findViewById(R.id.previewBox)
        ivPreview = findViewById(R.id.ivPreview)
        progress = findViewById(R.id.progress)
        tvStatus = findViewById(R.id.tvStatus)
        actions = findViewById(R.id.actions)
        cbInsta = findViewById(R.id.cbInsta)
        cbFacebook = findViewById(R.id.cbFacebook)

        // On retrouve les derniers champs utilisés (pratique pour le lieu habituel)
        etPlace.setText(prefs.getString("place", ""))
        etTheme.setText(prefs.getString("theme", ""))

        tvDate.setOnClickListener { pickDate() }
        tvTime.setOnClickListener { pickTime() }
        btnGenerate.setOnClickListener { generate(newImage = true) }
        findViewById<Button>(R.id.btnAgain).setOnClickListener {
            seed = Random.nextInt(1, 1_000_000)
            generate(newImage = true, force = true)
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener { saveToGallery() }
        findViewById<Button>(R.id.btnPublish).setOnClickListener { publish() }
        findViewById<Button>(R.id.btnPreview).setOnClickListener { openPreview() }
        ivPreview.setOnClickListener { openPreview() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettings() }

        if (prefs.getString("fb_app_id", "").isNullOrBlank() && !prefs.getBoolean("settings_seen", false)) {
            main.postDelayed({ openSettings(firstTime = true) }, 600)
        }
    }

    // ------------------------------------------------------------------
    //  Saisie date / heure
    // ------------------------------------------------------------------

    private fun pickDate() {
        DatePickerDialog(this, { _, y, m, d ->
            cal.set(Calendar.YEAR, y); cal.set(Calendar.MONTH, m); cal.set(Calendar.DAY_OF_MONTH, d)
            dateSet = true
            tvDate.text = formatDate()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun pickTime() {
        val h = if (timeSet) cal.get(Calendar.HOUR_OF_DAY) else 21
        val m = if (timeSet) cal.get(Calendar.MINUTE) else 0
        TimePickerDialog(this, { _, hh, mm ->
            cal.set(Calendar.HOUR_OF_DAY, hh); cal.set(Calendar.MINUTE, mm)
            timeSet = true
            tvTime.text = formatTime()
        }, h, m, true).show()
    }

    private fun formatDate(): String {
        val s = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH).format(cal.time)
        return s.replaceFirstChar { it.titlecase(Locale.FRENCH) }
    }

    private fun formatTime(): String =
        String.format(Locale.FRENCH, "%02dh%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))

    private fun readParty(): Party? {
        val theme = etTheme.text.toString().trim()
        val place = etPlace.text.toString().trim()
        val missing = mutableListOf<String>()
        if (theme.isEmpty()) missing += "le thème"
        if (!dateSet) missing += "la date"
        if (!timeSet) missing += "l'heure"
        if (place.isEmpty()) missing += "le lieu"
        if (missing.isNotEmpty()) {
            toast("Il manque " + missing.joinToString(", "))
            return null
        }
        prefs.edit().putString("place", place).putString("theme", theme).apply()
        return Party(
            theme = theme,
            title = etTitle.text.toString().trim(),
            date = formatDate(),
            time = formatTime(),
            place = place,
            details = etDetails.text.toString().trim(),
        )
    }

    // ------------------------------------------------------------------
    //  Génération de l'image
    // ------------------------------------------------------------------

    private fun generate(newImage: Boolean, force: Boolean = false, then: ((Bitmap) -> Unit)? = null) {
        if (busy) return
        val party = readParty() ?: return
        // On ne régénère le fond que si le thème a changé (ou si on le demande)
        val fetch = force || background == null || bgTheme != party.theme

        busy = true
        previewBox.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        btnGenerate.isEnabled = false
        tvStatus.text = if (fetch) "Création de l'illustration « ${party.theme} »… (10 à 30 s)" else "Mise en page…"

        thread {
            if (fetch) {
                val bmp = PosterRenderer.fetchAiBackground(party.theme, seed)
                background = bmp
                bgTheme = party.theme
            }
            val poster = PosterRenderer.render(party, background, seed)
            main.post {
                busy = false
                progress.visibility = View.GONE
                btnGenerate.isEnabled = true
                ivPreview.setImageBitmap(poster)
                actions.visibility = View.VISIBLE
                tvStatus.text = if (background == null)
                    "Pas de connexion au générateur IA : fond graphique utilisé à la place."
                else
                    "Modifie un champ puis « Générer » pour mettre à jour le texte."
                then?.invoke(poster)
            }
        }
    }

    /** Re-compose l'affiche avec les champs actuels (sans retélécharger le fond). */
    private fun withFreshPoster(action: (Bitmap) -> Unit) {
        val party = readParty() ?: return
        if (background == null || bgTheme != party.theme) {
            generate(newImage = true, then = action)
            return
        }
        val poster = PosterRenderer.render(party, background, seed)
        ivPreview.setImageBitmap(poster)
        action(poster)
    }

    // ------------------------------------------------------------------
    //  Publication en story
    // ------------------------------------------------------------------

    /** Aperçu plein écran avec l'interface Instagram simulée. */
    private fun openPreview() {
        if (busy) return
        withFreshPoster { poster ->
            StoryPreview.show(this, poster) { publishPoster(poster) }
        }
    }

    private fun publish() {
        withFreshPoster { poster -> publishPoster(poster) }
    }

    private fun publishPoster(poster: Bitmap) {
        val insta = cbInsta.isChecked
        val fb = cbFacebook.isChecked
        if (!insta && !fb) { toast("Coche au moins Instagram ou Facebook"); return }
        val uri = writeShareFile(poster)
        if (uri == null) { toast("Impossible de préparer l'image"); return }
        if (insta) {
            pendingFacebook = if (fb) uri else null
            leftForInstagram = false
            shareInstagram(uri)
        } else {
            shareFacebook(uri)
        }
    }

    private fun appId(): String = prefs.getString("fb_app_id", "")?.trim().orEmpty()

    private fun shareInstagram(uri: Uri) {
        val intent = Intent("com.instagram.share.ADD_TO_STORY").apply {
            setDataAndType(uri, "image/png")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (appId().isNotEmpty()) putExtra("source_application", appId())
        }
        grantUriPermission("com.instagram.android", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (intent.resolveActivity(packageManager) != null) {
            startActivity(intent)
        } else if (isInstalled("com.instagram.android")) {
            sendTo("com.instagram.android", uri)
        } else {
            toast("Instagram n'est pas installé")
            pendingFacebook?.let { pendingFacebook = null; shareFacebook(it) }
        }
    }

    private fun shareFacebook(uri: Uri) {
        val id = appId()
        val intent = Intent("com.facebook.stories.ADD_TO_STORY").apply {
            setDataAndType(uri, "image/png")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("com.facebook.platform.extra.APPLICATION_ID", id)
        }
        grantUriPermission("com.facebook.katana", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (id.isNotEmpty() && intent.resolveActivity(packageManager) != null) {
            startActivity(intent)
        } else if (isInstalled("com.facebook.katana")) {
            if (id.isEmpty()) toast("Astuce : ajoute ton Facebook App ID dans ⚙ pour ouvrir directement la story")
            sendTo("com.facebook.katana", uri)
        } else {
            toast("Facebook n'est pas installé")
        }
    }

    /** Solution de repli : partage classique vers l'appli (elle propose story / publication). */
    private fun sendTo(pkg: String, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivity(send) } catch (e: Exception) { toast("Partage impossible vers cette appli") }
    }

    private fun isInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0); true
    } catch (e: Exception) { false }

    override fun onPause() {
        super.onPause()
        if (pendingFacebook != null) leftForInstagram = true
    }

    override fun onResume() {
        super.onResume()
        val uri = pendingFacebook
        if (uri != null && leftForInstagram) {
            pendingFacebook = null
            leftForInstagram = false
            toast("Et maintenant Facebook…")
            main.postDelayed({ shareFacebook(uri) }, 700)
        }
    }

    private fun writeShareFile(bmp: Bitmap): Uri? = try {
        val dir = File(cacheDir, "stories").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "story_${System.currentTimeMillis()}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
    } catch (e: Exception) { null }

    // ------------------------------------------------------------------
    //  Enregistrement dans la galerie
    // ------------------------------------------------------------------

    private fun saveToGallery() {
        withFreshPoster { bmp ->
            val name = "soiree_${System.currentTimeMillis()}.png"
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Soiree Story")
                    }
                    val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException()
                    contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Soiree Story")
                    if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 7)
                        toast("Autorise l'accès puis réessaie")
                        return@withFreshPoster
                    }
                    dir.mkdirs()
                    val f = File(dir, name)
                    FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    MediaScannerConnection.scanFile(this, arrayOf(f.absolutePath), arrayOf("image/png"), null)
                }
                toast("Image enregistrée dans la galerie ✔")
            } catch (e: Exception) {
                toast("Échec de l'enregistrement")
            }
        }
    }

    // ------------------------------------------------------------------
    //  Réglages
    // ------------------------------------------------------------------

    private fun openSettings(firstTime: Boolean = false) {
        prefs.edit().putBoolean("settings_seen", true).apply()
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val info = TextView(this).apply {
            text = (if (firstTime) "Bienvenue !\n\n" else "") +
                "Facebook (et désormais Instagram) demandent un identifiant d'appli Meta « App ID » " +
                "pour ouvrir directement l'écran story.\n\n" +
                "Crée-le gratuitement sur developers.facebook.com → Mes applications → Créer, puis colle l'App ID ici.\n\n" +
                "Sans App ID, l'appli utilise le partage classique (tu choisis « Story » dans Instagram / Facebook)."
            textSize = 14f
        }
        val input = EditText(this).apply {
            hint = "Facebook App ID (chiffres)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(appId())
        }
        box.addView(info)
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Réglages")
            .setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                prefs.edit().putString("fb_app_id", input.text.toString().trim()).apply()
                toast("Réglages enregistrés")
            }
            .setNegativeButton(if (firstTime) "Plus tard" else "Annuler", null)
            .show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
