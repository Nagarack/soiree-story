package fr.soiree.story

import android.app.Activity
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
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Base commune aux écrans "Soirée" et "Agenda" :
 * génération de l'image, aperçu, enregistrement, publication en story, réglages.
 */
abstract class ShareActivity : Activity() {

    protected lateinit var prefs: SharedPreferences
    protected val main = Handler(Looper.getMainLooper())

    private lateinit var previewBox: FrameLayout
    private lateinit var ivPreview: ImageView
    private lateinit var progress: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var actions: LinearLayout
    private lateinit var cbInsta: CheckBox
    private lateinit var cbFacebook: CheckBox
    private lateinit var spStyle: Spinner
    private lateinit var btnGenerate: Button
    private lateinit var btnPublish: Button

    private var background: Bitmap? = null
    private var bgKey: String = ""
    private var lastError: String? = null
    private var lastStyle: String = ""
    private var seed = Random.nextInt(1, 1_000_000)
    private var busy = false

    private var pendingFacebook: Uri? = null
    private var leftForInstagram = false

    // ---- À fournir par chaque écran ----
    /** Vérifie les champs (affiche un message si besoin). */
    protected abstract fun prepare(): Boolean
    /** Thème utilisé pour créer l'illustration. */
    protected abstract fun imageTheme(): String
    /** Compose l'image finale à partir du fond (null = fond de secours). */
    protected abstract fun renderPoster(bg: Bitmap?, seed: Int): Bitmap
    protected open val agendaMode = false
    /** Lieu de la soirée et son type, pour adapter le décor de l'image. */
    protected open fun imageVenue(): Pair<String, String> = "" to ""
    /** false = fond dessiné par l'appli, sans image IA (looks classiques de l'agenda). */
    protected open fun wantsAiImage(): Boolean = true
    /** Photo fournie par l'utilisateur (et ce que l'IA doit en faire), ou null. */
    protected open fun photoInput(): Pair<Bitmap, ImageGen.PhotoMode>? = null
    /** Identifiant de la photo + mode, pour savoir quand refaire l'illustration. */
    protected open fun photoKey(): String = ""
    /** Retouche l'affiche avant affichage/partage (ex. bandeau « Soirée annulée »). L'original enregistré n'est pas modifié. */
    protected open fun decorate(poster: Bitmap): Bitmap = poster
    private var lastRaw: Bitmap? = null

    /** Réaffiche l'aperçu (après un changement de décoration, ex. soirée annulée). */
    protected fun refreshPreview() {
        lastRaw?.let { ivPreview.setImageBitmap(decorate(it)) }
    }
    protected abstract val screenKey: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("soiree", MODE_PRIVATE)
    }

    /** À appeler après setContentView. */
    protected fun bindCommon() {
        previewBox = findViewById(R.id.previewBox)
        ivPreview = findViewById(R.id.ivPreview)
        progress = findViewById(R.id.progress)
        tvStatus = findViewById(R.id.tvStatus)
        actions = findViewById(R.id.actions)
        cbInsta = findViewById(R.id.cbInsta)
        cbFacebook = findViewById(R.id.cbFacebook)
        spStyle = findViewById(R.id.spStyle)
        btnGenerate = findViewById(R.id.btnGenerate)
        btnPublish = findViewById(R.id.btnPublish)
        btnPublish.visibility = View.GONE

        val styles = ImageGen.STYLES.keys.toList()
        spStyle.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, styles).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spStyle.setSelection(styles.indexOf(prefs.getString("style_$screenKey", null) ?: styles[0]).coerceAtLeast(0))
        spStyle.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.edit().putString("style_$screenKey", styles[pos]).apply()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        btnGenerate.setOnClickListener { generate(force = false, explicit = true) }
        findViewById<Button>(R.id.btnAgain).setOnClickListener {
            seed = Random.nextInt(1, 1_000_000)
            generate(force = true, explicit = true)
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener { freshPoster { saveToGallery(it) } }
        btnPublish.setOnClickListener { freshPoster { publishPoster(it) } }
        findViewById<Button>(R.id.btnPreview).setOnClickListener { openPreview() }
        ivPreview.setOnClickListener { openPreview() }
    }

    private fun style(): String = spStyle.selectedItem?.toString() ?: ImageGen.STYLES.keys.first()
    private fun currentKey(): String = imageTheme() + "|" + imageVenue().first + "|" + style() + "|" + photoKey() + "|" + polKey().hashCode() + "|" + model() + "|" + cf().hashCode()
    protected fun polKey(): String = Keys.polKey(this)
    private fun model(): String = prefs.getString("pol_model", "flux")?.trim().orEmpty().ifBlank { "flux" }
    protected fun cf() = ImageGen.Cf(Keys.cfAccount(this), Keys.cfToken(this))
    protected fun appId(): String = prefs.getString("fb_app_id", "")?.trim().orEmpty()

    // ------------------------------------------------------------------
    //  Génération
    // ------------------------------------------------------------------

    /**
     * explicit = l'utilisateur a appuyé sur Générer : on retente l'IA si le dernier essai a échoué.
     * force = nouvelle image même si le thème n'a pas changé.
     */
    protected fun generate(force: Boolean, explicit: Boolean, then: ((Bitmap) -> Unit)? = null) {
        if (busy) return
        if (!prepare()) return
        val key = currentKey()
        val ai = wantsAiImage()
        val fetch = ai && (force || bgKey != key || (explicit && background == null))
        val theme = imageTheme()
        val st = style()
        val (venue, venueType) = imageVenue()
        val ph = photoInput()

        busy = true
        previewBox.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        btnGenerate.isEnabled = false
        tvStatus.text = when {
            !fetch -> "Mise en page…"
            ph != null && ph.second == ImageGen.PhotoMode.RAW -> "Mise en page de ta photo…"
            ph != null -> "L'IA retravaille ta photo pour « $theme »… (20 à 60 s)"
            else -> "L'IA imagine « $theme »… (20 à 60 s)"
        }
        if (!ai) progress.visibility = View.GONE

        val s = seed
        thread {
            if (fetch) {
                val r = if (ph != null) ImageGen.generateFromPhoto(ph.first, ph.second, theme, st, polKey(), cf(), venue, venueType)
                        else ImageGen.generate(theme, st, s, polKey(), model(), agendaMode, cf(), venue, venueType)
                background = r.bitmap
                lastError = r.error
                lastStyle = r.style
                bgKey = key
            }
            val poster = try { renderPoster(background, s) } catch (e: Exception) { null }
            main.post {
                busy = false
                progress.visibility = View.GONE
                btnGenerate.isEnabled = true
                if (poster == null) { tvStatus.text = "Erreur de mise en page"; return@post }
                lastRaw = poster
                val shown = decorate(poster)
                ivPreview.setImageBitmap(shown)
                actions.visibility = View.VISIBLE
                showReadyState()
                scrollToPreview()
                onPosterReady(poster)
                val err = lastError
                tvStatus.text = when {
                    !ai -> "Agenda prêt ✔ Touche l'image pour l'aperçu plein écran."
                    err != null && err.startsWith("NOTE:") -> err.removePrefix("NOTE:")
                    ph != null && ph.second == ImageGen.PhotoMode.RAW -> "Affiche prête avec ta photo ✔ Touche-la pour l'aperçu plein écran."
                    ph != null -> "Photo retravaillée par l'IA ✔ Style : $lastStyle. Pas convaincu ? « Autre image »."
                    err != null && err.startsWith("FREE:") -> "Style : $lastStyle. Image en basse définition : ${err.removePrefix("FREE:")}."
                    background == null -> "Image IA indisponible : ${(err ?: "erreur").substringAfter("] ")}. Fond graphique utilisé. " + (if (cf().ok) "Réessaie avec « Générer »." else "Configure Cloudflare (gratuit) dans ⚙ pour des images fiables.")
                    polKey().isEmpty() && !cf().ok -> "Style : $lastStyle. Image en basse définition (mode gratuit sans clé). Ajoute Cloudflare (gratuit) dans ⚙ pour de meilleures images."
                    else -> "Image HD prête ✔ Style : $lastStyle. Touche-la pour l'aperçu plein écran."
                }
                then?.invoke(shown)
            }
        }
    }

    /** Recompose l'image avec les champs actuels (l'illustration n'est refaite que si le thème/style a changé). */
    protected fun freshPoster(action: (Bitmap) -> Unit) {
        if (busy) return
        if (!prepare()) return
        if (wantsAiImage() && bgKey != currentKey()) { generate(force = false, explicit = false, then = action); return }
        val poster = renderPoster(background, seed)
        lastRaw = poster
        val shown = decorate(poster)
        ivPreview.setImageBitmap(shown)
        onPosterReady(poster)
        action(shown)
    }

    /** Illustration actuelle et sa clé (pour l'enregistrer avec la soirée). */
    protected fun currentBackground(): Pair<Bitmap?, String> = background to bgKey

    /** Reprend une illustration déjà créée (soirée rouverte depuis l'agenda) et affiche son affiche. */
    protected fun restoreImages(poster: Bitmap?, bg: Bitmap?, key: String?) {
        if (bg != null && key != null) { background = bg; bgKey = key }
        if (poster != null) {
            previewBox.visibility = View.VISIBLE
            lastRaw = poster
            ivPreview.setImageBitmap(decorate(poster))
            actions.visibility = View.VISIBLE
            tvStatus.text = "Image enregistrée de cette soirée. Modifie un champ puis « Mettre à jour », ou publie-la telle quelle."
            showReadyState()
        }
    }

    /** Appelé à chaque nouvelle image composée (pour l'enregistrer dans l'agenda, par ex.). */
    protected open fun onPosterReady(poster: Bitmap) {}

    /** Une image existe : on affiche « Publier » et « Générer » passe au second plan. */
    private fun showReadyState() {
        btnPublish.visibility = View.VISIBLE
        btnGenerate.setBackgroundResource(R.drawable.btn_secondary)
        btnGenerate.setTextColor(0xFFF5F0FA.toInt())
        btnGenerate.text = "✨  Mettre à jour"
    }

    private fun scrollToPreview() {
        val scroll = findViewById<android.widget.ScrollView>(R.id.scroll) ?: return
        scroll.post {
            val r = android.graphics.Rect()
            previewBox.getDrawingRect(r)
            try { scroll.offsetDescendantRectToMyCoords(previewBox, r) } catch (e: Exception) { return@post }
            scroll.smoothScrollTo(0, (r.top - 16 * resources.displayMetrics.density).toInt().coerceAtLeast(0))
        }
    }

    private fun openPreview() {
        freshPoster { poster -> StoryPreview.show(this, poster) { publishPoster(poster) } }
    }

    // ------------------------------------------------------------------
    //  Publication en story
    // ------------------------------------------------------------------

    protected fun publishPoster(poster: Bitmap) {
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
        findViewById<View>(R.id.bannerSetup)?.apply {
            visibility = if (cf().ok) View.GONE else View.VISIBLE
            setOnClickListener { openSettings() }
        }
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
    //  Galerie
    // ------------------------------------------------------------------

    private fun saveToGallery(bmp: Bitmap) {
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
                if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 7)
                    toast("Autorise l'accès puis réessaie")
                    return
                }
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Soiree Story")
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

    // ------------------------------------------------------------------
    //  Réglages
    // ------------------------------------------------------------------

    /** Ouvre l'écran Tutoriel & réglages. */
    protected fun openSettings() {
        startActivity(android.content.Intent(this, TutorialActivity::class.java))
    }

    protected fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
