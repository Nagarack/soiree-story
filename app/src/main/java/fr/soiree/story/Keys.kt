package fr.soiree.story

import android.content.Context

/**
 * Clés d'API : celles saisies dans l'appli ont la priorité,
 * sinon on utilise celles intégrées à la compilation (secrets GitHub).
 */
object Keys {
    private fun p(c: Context) = c.getSharedPreferences("soiree", Context.MODE_PRIVATE)
    private fun get(c: Context, k: String) = p(c).getString(k, "")?.trim().orEmpty()

    val builtInCf: Boolean get() = BuildConfig.DEF_CF_ACCOUNT.isNotBlank() && BuildConfig.DEF_CF_TOKEN.isNotBlank()
    val builtInPol: Boolean get() = BuildConfig.DEF_POL_KEY.isNotBlank()

    fun cfAccount(c: Context) = get(c, "cf_account").ifBlank { BuildConfig.DEF_CF_ACCOUNT }
    fun cfToken(c: Context) = get(c, "cf_token").ifBlank { BuildConfig.DEF_CF_TOKEN }
    fun polKey(c: Context) = get(c, "pol_key").ifBlank { BuildConfig.DEF_POL_KEY }
}
