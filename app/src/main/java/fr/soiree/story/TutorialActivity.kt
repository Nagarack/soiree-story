package fr.soiree.story

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Réglages : un résumé en haut, puis des sections repliables.
 * Les explications détaillées sont cachées derrière « Comment faire ? ».
 * Tout s'enregistre automatiquement.
 */
class TutorialActivity : Activity() {

    companion object {
        const val APK_URL = "https://github.com/Nagarack/soiree-story/releases/download/latest/SoireeStory.apk"
        private const val INK = 0xFFF5F0FA.toInt()
        private const val MUTED = 0xFFA99BBC.toInt()
        private const val ACCENT = 0xFFFF3D7F.toInt()
        private const val OK = 0xFF4ADE80.toInt()
        private const val WARN = 0xFFFFC93D.toInt()
        private const val CARD = 0xFF211A2E.toInt()
        private const val LINE = 0xFF3A2F4D.toInt()
    }

    private val prefs by lazy { getSharedPreferences("soiree", MODE_PRIVATE) }
    private var density = 1f
    private fun dp(v: Int) = (v * density).toInt()
    private var skipSave = false

    private lateinit var etFb: EditText
    private lateinit var etAcc: EditText
    private lateinit var etTok: EditText
    private lateinit var etPol: EditText
    private lateinit var etModel: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        density = resources.displayMetrics.density
        prefs.edit().putBoolean("settings_seen_v2", true).apply()
        build()
    }

    override fun onPause() {
        super.onPause()
        saveAll()
    }

    private fun saveAll() {
        if (skipSave || !::etFb.isInitialized) return
        prefs.edit()
            .putString("fb_app_id", etFb.text.toString().filter { it.isDigit() })
            .putString("cf_account", etAcc.text.toString().trim())
            .putString("cf_token", etTok.text.toString().trim())
            .putString("pol_key", etPol.text.toString().trim())
            .putString("pol_model", etModel.text.toString().trim().ifBlank { "flux" })
            .apply()
    }

    private fun fbOk() = prefs.getString("fb_app_id", "").orEmpty().isNotBlank()
    private fun imagesOk() = Keys.builtInCf ||
        (prefs.getString("cf_account", "").orEmpty().length == 32 && prefs.getString("cf_token", "").orEmpty().isNotBlank())

    // ==================================================================
    //  Construction de l'écran
    // ==================================================================

    private fun build() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(40))
        }
        setContentView(ScrollView(this).apply { addView(root) })
        applySystemInsets()

        // ---- En-tête
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Button(this).apply {
            text = "‹"; textSize = 24f; setTextColor(INK)
            setBackgroundResource(R.drawable.btn_secondary); stateListAnimator = null
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
        head.addView(TextView(this).apply {
            text = "Réglages"; textSize = 28f; setTextColor(INK)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        })
        root.addView(head)

        // ---- Résumé
        val summary = box(root, top = 18)
        summaryRow(summary, "🎨", "Images IA", if (imagesOk()) "Prêtes" else "À configurer", imagesOk())
        divider(summary)
        summaryRow(summary, "📲", "Stories directes", if (fbOk()) "Prêtes" else "À configurer", fbOk())
        divider(summary)
        summaryRow(summary, "🔄", "Version ${UpdateChecker.currentName(this)}", "Vérifier", true, link = true) {
            UpdateChecker.check(this, manual = true)
        }

        // ---- Stories directes (Facebook App ID)
        val fb = section(root, "📲", "Stories directes",
            if (fbOk()) "App ID Facebook enregistré ✔" else "Ajoute ton App ID Facebook",
            fbOk(), expanded = !fbOk())
        fb.addView(text("Meta demande un « App ID » gratuit pour ouvrir directement l'écran Story d'Instagram et de Facebook. Sans lui, tu choisis « Story » toi-même au moment de publier."))
        etFb = fieldRow(fb, "App ID (chiffres)", prefs.getString("fb_app_id", "").orEmpty(), number = true) { v ->
            v.filter { it.isDigit() }.also { if (it.isEmpty()) toast("Un App ID ne contient que des chiffres") }
        }
        howTo(fb, listOf(
            "Inscris-toi sur Meta for Developers avec ton compte Facebook (gratuit)." to ("S'inscrire" to "https://developers.facebook.com/async/registration/"),
            "Crée une app : nom « Soirée Story », ton e-mail, cas d'utilisation « Autre ». Passe l'étape du portfolio business si elle est proposée." to ("Créer une app" to "https://developers.facebook.com/apps/creation/"),
            "Copie le numéro « ID de l'app » en haut du tableau de bord (ou Paramètres → Général), puis appuie sur « Coller » ci-dessus." to ("Mes apps" to "https://developers.facebook.com/apps/"),
        ))
        fb.addView(smallLink("Envoyer mon App ID à un ami") {
            saveAll()
            val id = prefs.getString("fb_app_id", "").orEmpty()
            if (id.isEmpty()) toast("Enregistre d'abord ton App ID") else shareText("App ID pour Soirée Story (Réglages → Stories directes) : $id")
        })

        // ---- Images IA
        val img = section(root, "🎨", "Images IA",
            when {
                Keys.builtInCf -> "Déjà configurées ✔ Rien à faire"
                imagesOk() -> "Cloudflare configuré ✔"
                else -> "Configure Cloudflare (gratuit)"
            }, imagesOk(), expanded = !imagesOk())
        val advanced: LinearLayout
        if (Keys.builtInCf) {
            img.addView(text("Les images sont générées avec les clés intégrées à l'appli. Tu n'as rien à saisir."))
            advanced = collapsible(img, "Utiliser mon propre compte (avancé)")
        } else {
            img.addView(text("Cloudflare Workers AI est gratuit, sans carte bancaire : environ 230 images par jour."))
            advanced = img
        }
        label(advanced, "Cloudflare · Account ID")
        etAcc = fieldRow(advanced, if (Keys.builtInCf) "Clé intégrée utilisée" else "32 caractères", prefs.getString("cf_account", "").orEmpty()) { v ->
            (Regex("[0-9a-f]{32}").find(v.lowercase())?.value ?: v).also { if (it.length != 32) toast("Un Account ID fait 32 caractères, vérifie") }
        }
        label(advanced, "Cloudflare · Jeton d'API")
        etTok = fieldRow(advanced, if (Keys.builtInCf) "Clé intégrée utilisée" else "cfut_…", prefs.getString("cf_token", "").orEmpty()) { it }
        howTo(advanced, listOf(
            "Crée un compte Cloudflare gratuit et confirme ton e-mail." to ("Créer un compte" to "https://dash.cloudflare.com/sign-up"),
            "Ouvre Workers AI : l'Account ID y est affiché. Tu peux aussi copier l'adresse de la page, l'appli y trouvera l'ID." to ("Workers AI" to "https://dash.cloudflare.com/?to=/:account/ai/workers-ai"),
            "Jetons d'API → « Create Token » → modèle « Workers AI » → « Use template » → « Continue to summary » → « Create Token ». Copie le jeton (affiché une seule fois)." to ("Jetons d'API" to "https://dash.cloudflare.com/profile/api-tokens"),
        ))
        label(advanced, "Pollinations · Clé (secours, optionnel)", top = 16)
        etPol = fieldRow(advanced, if (Keys.builtInPol) "Clé intégrée utilisée" else "sk_…", prefs.getString("pol_key", "").orEmpty()) { it }
        advanced.addView(smallLink("Ouvrir enter.pollinations.ai/keys") { open("https://enter.pollinations.ai/keys") })
        label(advanced, "Modèle Pollinations", top = 12)
        etModel = fieldRow(advanced, "flux", prefs.getString("pol_model", "flux").orEmpty(), paste = false) { it }
        advanced.addView(text("Laisse « flux ». « gptimage » ou « seedream » sont plus fidèles mais consomment du crédit Pollinations.", size = 13f))

        // ---- Partager l'appli
        val share = section(root, "👥", "Partager l'appli", "Envoie le lien à tes amis (Android)", true)
        share.addView(text("Les images IA marchent dès l'installation. Tes amis n'auront qu'à ajouter leur propre App ID Facebook pour les stories directes."))
        share.addView(button("📤  Envoyer le lien de l'appli", primary = true) {
            shareText("Je t'envoie Soirée Story, l'appli qui crée les annonces de soirées en story Insta/Facebook 🎉\nTélécharge-la ici (Android) : $APK_URL\nÀ l'ouverture du fichier, accepte « Autoriser les applis de cette source ».")
        })

        // ---- Sauvegarde
        val bak = section(root, "💾", "Sauvegarde", "Clés, réglages et agenda dans un fichier", true)
        bak.addView(text("Les mises à jour gardent déjà tout. Ce fichier sert si tu désinstalles l'appli ou changes de téléphone. Il contient tes clés : garde-le pour toi."))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Sauvegarder") { exportBackup() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8); topMargin = dp(12) })
        row.addView(button("Restaurer") { importBackup() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { topMargin = dp(12) })
        bak.addView(row)

        // ---- Mises à jour
        val upd = section(root, "🔄", "Mises à jour", "Version ${UpdateChecker.currentName(this)} · automatiques", true)
        upd.addView(text("L'appli vérifie les nouvelles versions au démarrage et te les propose. La première fois, Android demande d'autoriser « installer des applis inconnues »."))
        upd.addView(button("Rechercher une mise à jour") { UpdateChecker.check(this, manual = true) })
    }

    // ==================================================================
    //  Composants
    // ==================================================================

    private fun rounded(color: Int, radius: Int = 18, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun box(parent: LinearLayout, top: Int = 12): LinearLayout {
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, stroke = LINE)
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }
        parent.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
        return b
    }

    private fun divider(parent: LinearLayout) {
        parent.addView(View(this).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
    }

    private fun summaryRow(parent: LinearLayout, emoji: String, title: String, state: String, ok: Boolean, link: Boolean = false, onClick: (() -> Unit)? = null) {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            if (onClick != null) { isClickable = true; setOnClickListener { onClick() } }
        }
        r.addView(TextView(this).apply { text = emoji; textSize = 18f }, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT))
        r.addView(TextView(this).apply { text = title; textSize = 16f; setTextColor(INK) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(TextView(this).apply {
            text = if (link) "$state ›" else if (ok) "✔ $state" else "● $state"
            textSize = 14f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (link) ACCENT else if (ok) OK else WARN)
        })
        parent.addView(r)
    }

    /** Section repliable : renvoie le conteneur du contenu. */
    private fun section(parent: LinearLayout, emoji: String, title: String, subtitle: String, ok: Boolean, expanded: Boolean = false): LinearLayout {
        val card = box(parent, top = 12)
        card.setPadding(dp(14), dp(4), dp(14), dp(4))
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64); isClickable = true
        }
        header.addView(TextView(this).apply {
            text = emoji; textSize = 20f; gravity = Gravity.CENTER
            background = rounded(0xFF2E2440.toInt(), radius = 12)
        }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(12) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = title; textSize = 17f; setTextColor(INK); setTypeface(typeface, Typeface.BOLD) })
        texts.addView(TextView(this).apply { text = subtitle; textSize = 13.5f; setTextColor(if (ok) MUTED else WARN) })
        header.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val chevron = TextView(this).apply { text = if (expanded) "▴" else "▾"; textSize = 18f; setTextColor(MUTED); gravity = Gravity.CENTER }
        header.addView(chevron, LinearLayout.LayoutParams(dp(32), dp(32)))
        card.addView(header)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(14))
            visibility = if (expanded) View.VISIBLE else View.GONE
        }
        card.addView(body)
        header.setOnClickListener {
            val show = body.visibility != View.VISIBLE
            body.visibility = if (show) View.VISIBLE else View.GONE
            chevron.text = if (show) "▴" else "▾"
        }
        return body
    }

    /** Lien qui déplie un contenu (ex. « Comment faire ? »). */
    private fun collapsible(parent: LinearLayout, title: String): LinearLayout {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val t = TextView(this).apply {
            text = "▸  $title"; textSize = 14.5f; setTextColor(ACCENT); setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(14), 0, dp(6)); isClickable = true
        }
        t.setOnClickListener {
            val show = body.visibility != View.VISIBLE
            body.visibility = if (show) View.VISIBLE else View.GONE
            t.text = (if (show) "▾  " else "▸  ") + title
        }
        parent.addView(t); parent.addView(body)
        return body
    }

    /** Étapes numérotées, chacune avec un lien qui ouvre la bonne page. */
    private fun howTo(parent: LinearLayout, steps: List<Pair<String, Pair<String, String>>>) {
        val body = collapsible(parent, "Comment faire ?")
        steps.forEachIndexed { i, (txt, link) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
            row.addView(TextView(this).apply {
                text = (i + 1).toString(); gravity = Gravity.CENTER; textSize = 13f
                setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD)
                background = rounded(ACCENT, radius = 12)
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply { text = txt; textSize = 14.5f; setTextColor(INK); setLineSpacing(0f, 1.15f) })
            col.addView(smallLink("🌐  ${link.first}") { open(link.second) })
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            body.addView(row)
        }
    }

    private fun text(t: String, size: Float = 14.5f) = TextView(this).apply {
        text = t; textSize = size; setTextColor(MUTED); setLineSpacing(0f, 1.15f)
        setPadding(0, dp(2), 0, dp(4))
    }

    private fun label(parent: LinearLayout, t: String, top: Int = 12) {
        parent.addView(TextView(this).apply {
            text = t; textSize = 13f; setTextColor(MUTED); setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(top), 0, 0)
        })
    }

    private fun smallLink(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 14f; setTextColor(ACCENT)
        setPadding(0, dp(8), 0, dp(4)); isClickable = true
        setOnClickListener { onClick() }
    }

    private fun button(t: String, primary: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        text = t; textSize = 15f; isAllCaps = false
        setTextColor(if (primary) 0xFFFFFFFF.toInt() else INK)
        if (primary) setTypeface(typeface, Typeface.BOLD)
        setBackgroundResource(if (primary) R.drawable.btn_primary else R.drawable.btn_secondary)
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(12) }
    }

    /** Champ + bouton « Coller » qui colle le presse-papiers, nettoie la valeur et l'enregistre. */
    private fun fieldRow(parent: LinearLayout, hint: String, value: String, number: Boolean = false, paste: Boolean = true, clean: (String) -> String): EditText {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val e = EditText(this).apply {
            this.hint = hint; setText(value); textSize = 15f; isSingleLine = true
            setTextColor(INK); setHintTextColor(MUTED)
            background = rounded(0xFF181221.toInt(), radius = 12, stroke = LINE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = if (number) InputType.TYPE_CLASS_NUMBER
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        row.addView(e, LinearLayout.LayoutParams(0, dp(48), 1f))
        if (paste) {
            row.addView(Button(this).apply {
                text = "Coller"; textSize = 14f; isAllCaps = false
                setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.btn_primary); stateListAnimator = null
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val txt = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                        ?.coerceToText(this@TutorialActivity)?.toString()?.trim().orEmpty()
                    if (txt.isEmpty()) { toast("Le presse-papiers est vide : copie d'abord la valeur"); return@setOnClickListener }
                    e.setText(clean(txt))
                    saveAll()
                    toast("Collé et enregistré ✔")
                }
            }, LinearLayout.LayoutParams(dp(88), dp(48)).apply { marginStart = dp(8) })
        }
        e.setOnFocusChangeListener { _, has -> if (!has) saveAll() }
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        return e
    }

    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (e: Exception) { toast("Impossible d'ouvrir : $url") }
    }

    private fun shareText(t: String) {
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, t) }
        startActivity(Intent.createChooser(i, "Envoyer avec…"))
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    // ==================================================================
    //  Sauvegarde / restauration (fichier choisi par l'utilisateur)
    // ==================================================================

    private val reqExport = 51
    private val reqImport = 52

    private fun exportBackup() {
        saveAll()
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "soiree-story-sauvegarde.json")
        }
        try { @Suppress("DEPRECATION") startActivityForResult(i, reqExport) } catch (e: Exception) { toast("Impossible d'ouvrir le sélecteur de fichiers") }
    }

    private fun importBackup() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try { @Suppress("DEPRECATION") startActivityForResult(i, reqImport) } catch (e: Exception) { toast("Impossible d'ouvrir le sélecteur de fichiers") }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        try {
            if (requestCode == reqExport) {
                val o = org.json.JSONObject().put("app", "soiree-story").put("version", 1)
                val values = org.json.JSONObject()
                for ((k, v) in prefs.all) {
                    if (k.startsWith("upd_")) continue
                    val entry = org.json.JSONObject()
                    when (v) {
                        is String -> entry.put("t", "s").put("v", v)
                        is Boolean -> entry.put("t", "b").put("v", v)
                        is Int -> entry.put("t", "i").put("v", v)
                        is Long -> entry.put("t", "l").put("v", v)
                        is Float -> entry.put("t", "f").put("v", v.toDouble())
                        else -> continue
                    }
                    values.put(k, entry)
                }
                o.put("values", values)
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(o.toString(2).toByteArray()) }
                toast("Sauvegarde enregistrée ✔")
            } else if (requestCode == reqImport) {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return
                val o = org.json.JSONObject(text)
                if (o.optString("app") != "soiree-story") { toast("Ce fichier n'est pas une sauvegarde Soirée Story"); return }
                val values = o.getJSONObject("values")
                val ed = prefs.edit()
                for (k in values.keys()) {
                    val e = values.getJSONObject(k)
                    when (e.optString("t")) {
                        "s" -> ed.putString(k, e.getString("v"))
                        "b" -> ed.putBoolean(k, e.getBoolean("v"))
                        "i" -> ed.putInt(k, e.getInt("v"))
                        "l" -> ed.putLong(k, e.getLong("v"))
                        "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                    }
                }
                ed.commit()
                skipSave = true // ne pas écraser la restauration avec les anciens champs
                toast("Réglages et agenda restaurés ✔")
                recreate()
            }
        } catch (e: Exception) {
            toast("Échec : fichier illisible")
        }
    }
}
