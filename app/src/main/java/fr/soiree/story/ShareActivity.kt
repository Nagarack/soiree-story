package fr.soiree.story

import android.app.Activity
import android.app.AlertDialog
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
import android.text.util.Linkify
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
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

    private var background: Bitmap? = null
    private var bgKey: String = ""
    private var lastError: String? = null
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
        findViewById<Button>(R.id.btnPublish).setOnClickListener { freshPoster { publishPoster(it) } }
        findViewById<Button>(R.id.btnPreview).setOnClickListener { openPreview() }
        ivPreview.setOnClickListener { openPreview() }
    }

    private fun style(): String = spStyle.selectedItem?.toString() ?: ImageGen.STYLES.keys.first()
    private fun currentKey(): String = imageTheme() + "|" + style()
    protected fun polKey(): String = prefs.getString("pol_key", "")?.trim().orEmpty()
    private fun model(): String = prefs.getString("pol_model", "flux")?.trim().orEmpty().ifBlank { "flux" }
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
        val fetch = force || bgKey != key || (explicit && background == null)
        val theme = imageTheme()
        val st = style()

        busy = true
        previewBox.visibility = View.VISIBLE
        progress.visibility = View.VISIBLE
        btnGenerate.isEnabled = false
        tvStatus.text = if (fetch) "L'IA imagine « $theme »… (20 à 60 s)" else "Mise en page…"

        val s = seed
        thread {
            if (fetch) {
                val r = ImageGen.generate(theme, st, s, polKey(), model(), agendaMode)
                background = r.bitmap
                lastError = r.error
                bgKey = key
            }
            val poster = try { renderPoster(background, s) } catch (e: Exception) { null }
            main.post {
                busy = false
                progress.visibility = View.GONE
                btnGenerate.isEnabled = true
                if (poster == null) { tvStatus.text = "Erreur de mise en page"; return@post }
                ivPreview.setImageBitmap(poster)
                actions.visibility = View.VISIBLE
                tvStatus.text = when {
                    background == null -> "Image IA indisponible : ${lastError ?: "erreur"}. Fond graphique utilisé. Réessaie avec « Générer »."
                    polKey().isEmpty() -> "Image en basse définition (mode gratuit sans clé). Ajoute ta clé Pollinations dans ⚙ pour la HD."
                    else -> "Image HD prête ✔ Touche-la pour l'aperçu plein écran."
                }
                then?.invoke(poster)
            }
        }
    }

    /** Recompose l'image avec les champs actuels (l'illustration n'est refaite que si le thème/style a changé). */
    protected fun freshPoster(action: (Bitmap) -> Unit) {
        if (busy) return
        if (!prepare()) return
        if (bgKey != currentKey()) { generate(force = false, explicit = false, then = action); return }
        val poster = renderPoster(background, seed)
        ivPreview.setImageBitmap(poster)
        action(poster)
    }

    private fun openPreview() {
        freshPoster { poster -> StoryPreview.show(this, poster) { publishPoster(poster) } }
    }

    // ------------------------------------------------------------------
    //  Publication en story
    // ------------------------------------------------------------------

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

    protected fun openSettings(firstTime: Boolean = false) {
        prefs.edit().putBoolean("settings_seen_v2", true).apply()
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        fun info(t: String) = TextView(this).apply {
            text = t; textSize = 14f; setPadding(0, pad / 2, 0, pad / 4)
            Linkify.addLinks(this, Linkify.WEB_URLS)
        }
        fun field(hint: String, value: String, number: Boolean = false) = EditText(this).apply {
            this.hint = hint
            inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setText(value)
        }

        val intro = if (firstTime) "Bienvenue ! Deux réglages gratuits rendent l'appli bien meilleure.\n\n" else ""
        box.addView(info(intro + "① Images HD : crée une clé gratuite sur https://enter.pollinations.ai " +
            "(connexion possible avec ton compte GitHub), puis colle-la ici."))
        val etKey = field("Clé Pollinations (sk_… ou pk_…)", polKey())
        box.addView(etKey)
        box.addView(info("Modèle d'image (laisse « flux » si tu ne sais pas ; « gptimage » ou « seedream » sont plus fidèles mais utilisent des crédits)."))
        val etModel = field("flux", model())
        box.addView(etModel)
        box.addView(info("② Story directe : Facebook (et Instagram) demandent un « App ID » gratuit, à créer sur https://developers.facebook.com → Mes applications → Créer."))
        val etFb = field("Facebook App ID (chiffres)", appId(), number = true)
        box.addView(etFb)

        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle("Réglages")
            .setView(scroll)
            .setPositiveButton("Enregistrer") { _, _ ->
                prefs.edit()
                    .putString("pol_key", etKey.text.toString().trim())
                    .putString("pol_model", etModel.text.toString().trim().ifBlank { "flux" })
                    .putString("fb_app_id", etFb.text.toString().trim())
                    .apply()
                bgKey = "" // la prochaine génération utilisera les nouveaux réglages
                toast("Réglages enregistrés")
            }
            .setNegativeButton(if (firstTime) "Plus tard" else "Annuler", null)
            .show()
    }

    protected fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
