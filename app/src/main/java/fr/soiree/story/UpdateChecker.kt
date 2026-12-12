package fr.soiree.story

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Mises à jour automatiques depuis GitHub :
 * vérifie version.json, propose la mise à jour, télécharge l'APK et lance l'installation.
 */
object UpdateChecker {

    private const val BASE = "https://github.com/Nagarack/soiree-story/releases/download/latest/"
    private const val VERSION_URL = BASE + "version.json"
    private const val APK_URL = BASE + "SoireeStory.apk"
    private const val CHECK_EVERY = 6 * 3600_000L      // au plus toutes les 6 h
    private const val REMIND_AFTER = 24 * 3600_000L    // "Plus tard" = on redemande le lendemain

    private data class Remote(val code: Long, val name: String, val notes: String)

    private val main = Handler(Looper.getMainLooper())

    private fun currentCode(a: Activity): Long =
        PackageInfoCompat.getLongVersionCode(a.packageManager.getPackageInfo(a.packageName, 0))

    fun currentName(a: Activity): String =
        a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: "?"

    /** manual = l'utilisateur a appuyé sur « Rechercher une mise à jour ». */
    fun check(a: Activity, manual: Boolean = false) {
        val prefs = a.getSharedPreferences("soiree", Activity.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.getLong("upd_last_check", 0) < CHECK_EVERY) return
        prefs.edit().putLong("upd_last_check", now).apply()
        if (manual) Toast.makeText(a, "Recherche d'une mise à jour…", Toast.LENGTH_SHORT).show()

        thread {
            val remote = fetchRemote()
            main.post {
                if (a.isFinishing) return@post
                val cur = currentCode(a)
                when {
                    remote == null -> if (manual) toast(a, "Impossible de vérifier (pas de connexion ?)")
                    remote.code <= cur -> if (manual) toast(a, "Tu as déjà la dernière version (${currentName(a)}) ✔")
                    !manual && prefs.getLong("upd_skip_code", -1) == remote.code &&
                        now - prefs.getLong("upd_skip_time", 0) < REMIND_AFTER -> Unit
                    else -> propose(a, remote)
                }
            }
        }
    }

    private fun fetchRemote(): Remote? {
        var conn: HttpURLConnection? = null
        return try {
            // le paramètre évite une version en cache
            conn = (URL(VERSION_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "SoireeStory-updater")
            }
            if (conn.responseCode != 200) return null
            val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            Remote(j.optLong("versionCode"), j.optString("versionName"), j.optString("notes"))
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun propose(a: Activity, r: Remote) {
        val prefs = a.getSharedPreferences("soiree", Activity.MODE_PRIVATE)
        val msg = "Version ${r.name} disponible (tu as la ${currentName(a)})." +
            (if (r.notes.isNotBlank()) "\n\nNouveautés : ${r.notes}" else "") +
            "\n\nTon agenda et tes réglages sont conservés."
        AlertDialog.Builder(a)
            .setTitle("🎉 Mise à jour disponible")
            .setMessage(msg)
            .setPositiveButton("Mettre à jour") { _, _ -> startUpdate(a) }
            .setNegativeButton("Plus tard") { _, _ ->
                prefs.edit().putLong("upd_skip_code", r.code).putLong("upd_skip_time", System.currentTimeMillis()).apply()
            }
            .show()
    }

    private fun startUpdate(a: Activity) {
        // Android 8+ : il faut autoriser l'appli à installer des mises à jour (une seule fois)
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(a)
                .setTitle("Une autorisation à donner (une seule fois)")
                .setMessage("Pour installer ses mises à jour, Soirée Story a besoin de l'autorisation « Installer des applis inconnues ».\n\nActive-la sur l'écran suivant, reviens ici, puis appuie à nouveau sur « Mettre à jour ».")
                .setPositiveButton("Ouvrir le réglage") { _, _ ->
                    try {
                        a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
                    } catch (e: Exception) {
                        toast(a, "Ouvre Réglages → Applis → Soirée Story → Installer des applis inconnues")
                    }
                    a.getSharedPreferences("soiree", Activity.MODE_PRIVATE).edit().putLong("upd_last_check", 0).apply()
                }
                .setNegativeButton("Annuler", null)
                .show()
            return
        }

        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = true }
        val label = TextView(a).apply { text = "Téléchargement…"; setPadding(0, pad / 2, 0, 0) }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, 0)
            addView(bar); addView(label)
        }
        val dialog = AlertDialog.Builder(a).setTitle("Mise à jour").setView(box).setCancelable(false).show()

        thread {
            val file = download(a) { pct ->
                main.post {
                    bar.isIndeterminate = false
                    bar.progress = pct
                    label.text = "Téléchargement… $pct %"
                }
            }
            main.post {
                dialog.dismiss()
                if (file == null) { toast(a, "Échec du téléchargement, réessaie plus tard"); return@post }
                install(a, file)
            }
        }
    }

    private fun download(a: Activity, progress: (Int) -> Unit): File? {
        var conn: HttpURLConnection? = null
        return try {
            val dir = File(a.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = File(dir, "SoireeStory.apk")
            conn = (URL(APK_URL + "?t=" + System.currentTimeMillis()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "SoireeStory-updater")
            }
            if (conn.responseCode != 200) return null
            val total = conn.contentLengthLong
            var done = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; progress(pct) }
                        }
                    }
                }
            }
            if (out.length() < 100_000) null else out
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun install(a: Activity, file: File) {
        val uri = FileProvider.getUriForFile(a, a.packageName + ".fileprovider", file)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            a.startActivity(i)
        } catch (e: Exception) {
            toast(a, "Impossible de lancer l'installation")
        }
    }

    private fun toast(a: Activity, m: String) = Toast.makeText(a, m, Toast.LENGTH_LONG).show()
}
