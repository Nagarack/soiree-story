package fr.soiree.story

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Tutoriel + réglages : clé Pollinations, Facebook App ID, partage de l'appli. */
class TutorialActivity : Activity() {

    companion object {
        const val APK_URL = "https://github.com/Nagarack/soiree-story/releases/download/latest/SoireeStory.apk"
        private const val INK = 0xFFF5F0FA.toInt()
        private const val MUTED = 0xFFA99BBC.toInt()
        private const val ACCENT = 0xFFFF3D7F.toInt()
        private const val OK = 0xFF4ADE80.toInt()
    }

    private val prefs by lazy { getSharedPreferences("soiree", MODE_PRIVATE) }
    private var density = 1f
    private fun dp(v: Int) = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        density = resources.displayMetrics.density
        prefs.edit().putBoolean("settings_seen_v2", true).apply()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        // En-tête
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Button(this).apply {
            text = "‹"; textSize = 24f; setTextColor(INK)
            setBackgroundResource(R.drawable.btn_secondary); stateListAnimator = null
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
        head.addView(TextView(this).apply {
            text = "Tutoriel & réglages"; textSize = 28f; setTextColor(INK)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        })
        root.addView(head)
        root.addView(para("Quelques codes gratuits rendent l'appli bien meilleure. Suis les étapes : les boutons ouvrent directement les bonnes pages, et « Coller » enregistre tout seul.", top = 10))

        // ------------------------------------------------------------
        //  Partage des codes entre amis
        // ------------------------------------------------------------
        val friends = card(root, "🤝  Codes d'un ami", "Pas envie de créer tes clés ? Un ami qui a déjà tout configuré peut t'envoyer ses codes en un message.")
        step(friends, 1, "Ton ami appuie sur « Envoyer mes codes à un ami » (en bas de cette carte) et te les envoie par WhatsApp, SMS…")
        step(friends, 2, "Copie son message en entier (appui long → Copier).")
        step(friends, 3, "Reviens ici et appuie sur « Importer les codes d'un ami ». C'est prêt.")
        friends.addView(actionButton("📥  Importer les codes d'un ami") { importFriendCodes() })
        friends.addView(actionButton("📤  Envoyer mes codes à un ami") { sendFriendCodes() })

        // ------------------------------------------------------------
        //  ① Cloudflare (recommandé, gratuit)
        // ------------------------------------------------------------
        val cf = card(root, "①  Cloudflare Workers AI (recommandé)", "100 % gratuit, sans carte bancaire : environ 230 images IA par jour, de bonne qualité et fidèles au thème. Il faut deux codes : ton Account ID et un jeton.")
        step(cf, 1, "Crée un compte gratuit Cloudflare (e-mail + mot de passe), puis confirme ton adresse e-mail.")
        cf.addView(linkButton("🌐  Créer un compte Cloudflare", "https://dash.cloudflare.com/sign-up"))
        step(cf, 2, "Ouvre la page Workers AI du tableau de bord. Ton « Account ID » (32 caractères) y est affiché avec un bouton pour le copier. Il apparaît aussi dans l'adresse de la page : dash.cloudflare.com/<Account ID>/… Tu peux copier l'adresse entière, l'appli trouvera l'ID.")
        cf.addView(linkButton("🌐  Ouvrir Workers AI", "https://dash.cloudflare.com/?to=/:account/ai/workers-ai"))
        val cfAccStatus = status(cf)
        val etAcc = field(cf, "Account ID (32 caractères)", prefs.getString("cf_account", "").orEmpty())
        fun refreshAcc() = setStatus(cfAccStatus, etAcc.text.length == 32, "Account ID enregistré ✔", "Pas encore d'Account ID")
        pasteRow(cf, etAcc, "📋  Coller l'Account ID") { v ->
            val id = Regex("[0-9a-f]{32}").find(v.lowercase())?.value ?: v
            if (id != v) etAcc.setText(id)
            if (id.length != 32) toast("Un Account ID fait 32 caractères (chiffres et lettres a à f), vérifie")
            prefs.edit().putString("cf_account", id).apply(); refreshAcc()
        }
        refreshAcc()
        step(cf, 3, "Crée un jeton d'API : « Create Token » → modèle « Workers AI » → « Use template » → « Continue to summary » → « Create Token ».")
        cf.addView(linkButton("🌐  Ouvrir les jetons d'API", "https://dash.cloudflare.com/profile/api-tokens"))
        step(cf, 4, "Copie le jeton (il n'est affiché qu'une seule fois) et colle-le ici.")
        val cfTokStatus = status(cf)
        val etTok = field(cf, "Jeton Cloudflare", prefs.getString("cf_token", "").orEmpty())
        fun refreshTok() = setStatus(cfTokStatus, etTok.text.length >= 30, "Jeton enregistré ✔ Cloudflare sera utilisé en priorité.", "Pas encore de jeton")
        pasteRow(cf, etTok, "📋  Coller le jeton") { v ->
            prefs.edit().putString("cf_token", v).apply(); refreshTok()
        }
        refreshTok()
        cf.addView(para("Ton jeton est personnel : partage-le seulement avec des proches, via la carte « Codes d’un ami ».", top = 10, color = ACCENT))

        // ------------------------------------------------------------
        //  ② Pollinations (optionnel)
        // ------------------------------------------------------------
        val pol = card(root, "②  Clé Pollinations (optionnel)", "Moteur de secours. Les images HD (1080×1920) demandent du crédit Pollinations : gratuit via les « Quests » du site, ou payant (1 € ≈ des milliers d'images). Sans clé ni Cloudflare : petites images, une par minute.")
        step(pol, 1, "Ouvre la page des clés Pollinations.")
        pol.addView(linkButton("🌐  Ouvrir enter.pollinations.ai/keys", "https://enter.pollinations.ai/keys"))
        step(pol, 2, "Connecte-toi avec « Sign in with GitHub » ou « Sign in with Google ». C'est gratuit, sans carte bancaire.")
        step(pol, 3, "Crée une nouvelle clé de type « Secret Key » (elle commence par sk_). Nomme-la « Soirée Story ». Si on te demande des permissions, autorise les images et le texte.")
        step(pol, 4, "Copie la clé (bouton copier à côté). Elle n'est souvent affichée en entier qu'une seule fois.")
        step(pol, 5, "Reviens ici et appuie sur « Coller ma clé ».")
        val polStatus = status(pol)
        val etPol = field(pol, "sk_…", prefs.getString("pol_key", "").orEmpty())
        fun refreshPol() = setStatus(polStatus, etPol.text.isNotBlank(), "Clé enregistrée ✔ Les images seront en HD.", "Pas encore de clé")
        pasteRow(pol, etPol) { v ->
            if (!v.startsWith("sk_") && !v.startsWith("pk_")) toast("Ça ne ressemble pas à une clé Pollinations (sk_… ou pk_…), vérifie")
            prefs.edit().putString("pol_key", v).apply(); refreshPol()
        }
        refreshPol()
        pol.addView(para("Option : modèle d'image. Laisse « flux » (gratuit). « gptimage » ou « seedream » sont plus fidèles mais consomment des crédits Pollinations.", top = 14))
        val etModel = field(pol, "flux", prefs.getString("pol_model", "flux").orEmpty())
        pol.addView(para("Ta clé est personnelle : ne la donne pas à tes amis, ils utiliseraient ton crédit. Chacun crée la sienne.", top = 10, color = ACCENT))

        // ------------------------------------------------------------
        //  ② Facebook App ID
        // ------------------------------------------------------------
        val fb = card(root, "③  Facebook App ID", "Meta exige un « App ID » pour ouvrir directement l'écran Story d'Instagram et de Facebook. Sans lui, tu passes par le partage classique et tu choisis « Story » toi-même.")
        step(fb, 1, "Si tu n'as jamais utilisé Meta for Developers, inscris-toi d'abord comme développeur avec ton compte Facebook (gratuit, il faut confirmer ton téléphone ou ton e-mail).")
        fb.addView(linkButton("🌐  S'inscrire sur Meta for Developers", "https://developers.facebook.com/async/registration/"))
        step(fb, 2, "Ouvre la création d'application.")
        fb.addView(linkButton("🌐  Créer une app Meta", "https://developers.facebook.com/apps/creation/"))
        step(fb, 3, "Nom de l'app : « Soirée Story », puis ton e-mail de contact. Appuie sur « Suivant ».")
        step(fb, 4, "Cas d'utilisation : choisis « Autre » (Other), ou crée l'app sans cas d'utilisation. Pas besoin de permissions particulières. Si on te propose de relier un portfolio business, tu peux généralement passer cette étape.")
        step(fb, 5, "Valide la création. Le numéro « ID de l'app » (App ID) s'affiche en haut du tableau de bord, ou dans Paramètres de l'app → Général.")
        fb.addView(linkButton("🌐  Voir mes apps Meta", "https://developers.facebook.com/apps/"))
        step(fb, 6, "Copie ce numéro (que des chiffres) et appuie sur « Coller ma clé ».")
        val fbStatus = status(fb)
        val etFb = field(fb, "App ID (ex : 1234567890123456)", prefs.getString("fb_app_id", "").orEmpty(), number = true)
        fun refreshFb() = setStatus(fbStatus, etFb.text.isNotBlank(), "App ID enregistré ✔ Les stories s'ouvriront directement.", "Pas encore d'App ID")
        pasteRow(fb, etFb) { v ->
            val digits = v.filter { it.isDigit() }
            if (digits != v) etFb.setText(digits)
            prefs.edit().putString("fb_app_id", digits).apply(); refreshFb()
        }
        refreshFb()
        fb.addView(para("Bon à savoir : l'App ID n'est pas secret. Tes amis peuvent utiliser le même que toi, il suffit de le leur envoyer.", top = 10))
        fb.addView(actionButton("📤  Envoyer mon App ID à un ami") {
            val id = etFb.text.toString().trim()
            if (id.isEmpty()) toast("Enregistre d'abord ton App ID") else
                shareText("App ID pour Soirée Story (à coller dans Tutoriel & réglages → ③) : $id")
        })

        // ------------------------------------------------------------
        //  ③ Partager l'appli
        // ------------------------------------------------------------
        val share = card(root, "④  Partager l'appli à tes amis", "Soirée Story fonctionne sur Android (pas sur iPhone).")
        step(share, 1, "Envoie-leur le lien de téléchargement avec le bouton ci-dessous (WhatsApp, SMS, Messenger…).")
        step(share, 2, "Sur leur téléphone, ils ouvrent le fichier téléchargé et acceptent « Autoriser les applis de cette source ».")
        step(share, 3, "Envoie-leur aussi tes codes (carte « Codes d'un ami » en haut), ou ils créent leur propre compte Cloudflare gratuit avec ce tutoriel.")
        step(share, 4, "Mises à jour : ouvrir le même lien et installer par-dessus. Leur agenda est conservé.")
        share.addView(actionButton("📤  Envoyer le lien de l'appli") {
            shareText("Je t'envoie Soirée Story, l'appli qui crée les annonces de soirées en story Insta/Facebook 🎉\nTélécharge-la ici (Android) : $APK_URL")
        })

        // ------------------------------------------------------------
        //  ⑤ Mises à jour
        // ------------------------------------------------------------
        val upd = card(root, "⑤  Mises à jour", "Version installée : ${UpdateChecker.currentName(this)}. L'appli vérifie toute seule les nouvelles versions au démarrage et te propose de les installer. Ton agenda et tes réglages sont conservés.")
        step(upd, 1, "La première fois, Android demande d'autoriser Soirée Story à « installer des applis inconnues » : c'est ce qui lui permet d'installer ses propres mises à jour.")
        step(upd, 2, "Ensuite, il suffit d'appuyer sur « Mettre à jour » puis sur « Installer ».")
        upd.addView(actionButton("🔄  Rechercher une mise à jour maintenant") { UpdateChecker.check(this, manual = true) })

        // ------------------------------------------------------------
        //  ⑥ Sauvegarde
        // ------------------------------------------------------------
        val bak = card(root, "⑥  Sauvegarde de mes réglages", "Les mises à jour conservent automatiquement tes clés, ton App ID et ton agenda. Cette sauvegarde sert seulement si tu désinstalles l'appli ou changes de téléphone.")
        step(bak, 1, "« Sauvegarder » crée un fichier (par exemple dans Téléchargements ou sur Google Drive) avec tes clés, réglages et soirées.")
        step(bak, 2, "Sur le nouveau téléphone, installe l'appli puis appuie sur « Restaurer » et choisis ce fichier.")
        bak.addView(para("Ce fichier contient tes clés personnelles : garde-le pour toi, ne l'envoie à personne.", top = 10, color = ACCENT))
        bak.addView(actionButton("💾  Sauvegarder mes réglages") { exportBackup() })
        bak.addView(actionButton("📂  Restaurer une sauvegarde") { importBackup() })

        // Enregistrer
        root.addView(Button(this).apply {
            text = "Enregistrer et revenir"; textSize = 17f; isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.btn_primary); stateListAnimator = null
            setOnClickListener {
                prefs.edit()
                    .putString("cf_account", etAcc.text.toString().trim())
                    .putString("cf_token", etTok.text.toString().trim())
                    .putString("pol_key", etPol.text.toString().trim())
                    .putString("pol_model", etModel.text.toString().trim().ifBlank { "flux" })
                    .putString("fb_app_id", etFb.text.toString().filter { c -> c.isDigit() })
                    .apply()
                toast("Réglages enregistrés")
                finish()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(24) })
    }

    // ------------------------------------------------------------------
    //  Codes partagés entre amis (Cloudflare + App ID Facebook)
    // ------------------------------------------------------------------

    private val CODE_PREFIX = "SOIREE-CODES:"

    private fun sendFriendCodes() {
        val acc = prefs.getString("cf_account", "").orEmpty()
        val tok = prefs.getString("cf_token", "").orEmpty()
        val fb = prefs.getString("fb_app_id", "").orEmpty()
        if ((acc.isBlank() || tok.isBlank()) && fb.isBlank()) {
            toast("Configure d'abord Cloudflare (①) ou ton App ID (③)"); return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Partager tes codes ?")
            .setMessage("Tes amis utiliseront ton compte Cloudflare gratuit : le quota d'environ 230 images par jour sera partagé entre vous tous. Ça ne peut rien te coûter avec un compte gratuit : une fois le quota atteint, les images passent simplement en mode basse définition jusqu'au lendemain.\n\nEnvoie-les seulement à des personnes de confiance. Tu peux couper l'accès à tout moment en supprimant le jeton sur Cloudflare.")
            .setPositiveButton("Envoyer") { _, _ ->
                val json = org.json.JSONObject().put("a", acc).put("t", tok).put("f", fb).toString()
                val code = CODE_PREFIX + android.util.Base64.encodeToString(json.toByteArray(), android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE)
                shareText("Voici mes codes pour Soirée Story 🎉\nCopie tout ce message, puis dans l'appli : ⚙ → « Importer les codes d'un ami ».\nPas encore l'appli ? $APK_URL\n\n$code")
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun importFriendCodes() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val txt = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val m = Regex(Regex.escape(CODE_PREFIX) + "([A-Za-z0-9_=-]+)").find(txt)
        if (m == null) { toast("Copie d'abord le message de ton ami en entier, puis réessaie"); return }
        try {
            val json = org.json.JSONObject(String(android.util.Base64.decode(m.groupValues[1], android.util.Base64.URL_SAFE)))
            val ed = prefs.edit()
            json.optString("a").takeIf { it.isNotBlank() }?.let { ed.putString("cf_account", it) }
            json.optString("t").takeIf { it.isNotBlank() }?.let { ed.putString("cf_token", it) }
            json.optString("f").takeIf { it.isNotBlank() }?.let { ed.putString("fb_app_id", it) }
            ed.apply()
            toast("Codes importés ✔ Tout est prêt !")
            recreate()
        } catch (e: Exception) {
            toast("Code illisible : demande à ton ami de le renvoyer")
        }
    }

    // ------------------------------------------------------------------
    //  Sauvegarde / restauration (fichier choisi par l'utilisateur)
    // ------------------------------------------------------------------

    private val reqExport = 51
    private val reqImport = 52

    private fun exportBackup() {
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
                    // l'état technique (vérifs de mise à jour, etc.) n'est pas sauvegardé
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
                ed.apply()
                toast("Réglages et agenda restaurés ✔")
                recreate()
            }
        } catch (e: Exception) {
            toast("Échec : fichier illisible")
        }
    }

    // ------------------------------------------------------------------
    //  Petits composants
    // ------------------------------------------------------------------

    private fun card(parent: LinearLayout, title: String, intro: String): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.field)
            setPadding(dp(16), dp(16), dp(16), dp(18))
        }
        c.addView(TextView(this).apply {
            text = title; textSize = 21f; setTextColor(INK)
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        })
        c.addView(para(intro, top = 6))
        parent.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        return c
    }

    private fun para(t: String, top: Int = 0, color: Int = MUTED) = TextView(this).apply {
        text = t; textSize = 14.5f; setTextColor(color)
        setLineSpacing(0f, 1.15f)
        setPadding(0, dp(top), 0, 0)
    }

    private fun step(parent: LinearLayout, n: Int, t: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        row.addView(TextView(this).apply {
            text = n.toString(); gravity = Gravity.CENTER; textSize = 14f
            setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.btn_primary)
        }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(10) })
        row.addView(TextView(this).apply {
            text = t; textSize = 15f; setTextColor(INK); setLineSpacing(0f, 1.15f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        parent.addView(row)
    }

    private fun linkButton(label: String, url: String) = actionButton(label) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (e: Exception) { toast("Impossible d'ouvrir le navigateur : $url") }
    }

    private fun actionButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; textSize = 15f; isAllCaps = false; setTextColor(INK)
        setBackgroundResource(R.drawable.btn_secondary); stateListAnimator = null
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(10) }
    }

    private fun status(parent: LinearLayout) = TextView(this).apply {
        textSize = 14f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(14), 0, dp(6))
        parent.addView(this)
    }

    private fun setStatus(tv: TextView, ok: Boolean, yes: String, no: String) {
        tv.text = if (ok) yes else no
        tv.setTextColor(if (ok) OK else MUTED)
    }

    private fun field(parent: LinearLayout, hint: String, value: String, number: Boolean = false): EditText {
        val e = EditText(this).apply {
            this.hint = hint; setText(value); textSize = 15f
            setTextColor(INK); setHintTextColor(MUTED)
            setBackgroundResource(R.drawable.field)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = if (number) InputType.TYPE_CLASS_NUMBER
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
        }
        parent.addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        return e
    }

    /** Bouton « Coller ma clé » : colle le presse-papiers dans le champ et enregistre. */
    private fun pasteRow(parent: LinearLayout, target: EditText, label: String = "📋  Coller ma clé", onSaved: (String) -> Unit) {
        val b = Button(this).apply {
            text = label; textSize = 15f; isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt()); setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.btn_primary); stateListAnimator = null
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val txt = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@TutorialActivity)?.toString()?.trim().orEmpty()
                if (txt.isEmpty()) { toast("Le presse-papiers est vide : copie d'abord la clé"); return@setOnClickListener }
                target.setText(txt)
                onSaved(txt)
                toast("Collé et enregistré ✔")
            }
        }
        parent.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(10) })
        target.setOnFocusChangeListener { _, has -> if (!has) onSaved(target.text.toString().trim()) }
    }

    private fun shareText(t: String) {
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, t) }
        startActivity(Intent.createChooser(i, "Envoyer avec…"))
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

}
