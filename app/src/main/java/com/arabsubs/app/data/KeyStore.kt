package com.arabsubs.app.data

import android.content.Context
import com.arabsubs.core.source.KeyProvider

/** API keys live only on the device (private SharedPreferences). They are never part of the repository. */
class KeyStore(context: Context) : KeyProvider {
    private val prefs = context.getSharedPreferences("keys", Context.MODE_PRIVATE)
    private val defaults = mapOf("subdl_api_key" to com.arabsubs.app.BuildConfig.DEF_SUBDL, "opensubtitles_api_key" to com.arabsubs.app.BuildConfig.DEF_OPENSUBTITLES,
        "subsource_api_key" to com.arabsubs.app.BuildConfig.DEF_SUBSOURCE, "wyzie_api_key" to com.arabsubs.app.BuildConfig.DEF_WYZIE, "gemini_api_key" to com.arabsubs.app.BuildConfig.DEF_GEMINI)
    override fun get(name: String): String? = prefs.getString(name, null)?.takeIf { it.isNotBlank() } ?: defaults[name]?.takeIf { it.isNotBlank() }
    fun scanFolder(): String? = prefs.getString("scan_uri", null)
    fun setScanFolder(v: String?) = prefs.edit().putString("scan_uri", v).apply()
    fun folder(): String? = prefs.getString("folder_uri", null)
    fun setFolder(v: String?) = prefs.edit().putString("folder_uri", v).apply()
    /** The language subtitles are searched in and translated into. Defaults to the phone's language, else English. */
    fun targetLang(): com.arabsubs.core.model.Lang = com.arabsubs.core.model.Lang.find(prefs.getString("target_lang", null))
        ?: com.arabsubs.core.model.Lang.find(java.util.Locale.getDefault().toLanguageTag())
        ?: com.arabsubs.core.model.Lang.ENGLISH
    fun setTargetLang(l: com.arabsubs.core.model.Lang) = prefs.edit().putString("target_lang", l.code).apply()
    fun egyptian(): Boolean = prefs.getBoolean("egyptian", false)
    fun setEgyptian(v: Boolean) = prefs.edit().putBoolean("egyptian", v).apply()
    fun flag(name: String, def: Boolean = false) = prefs.getBoolean(name, def)
    fun setFlag(name: String, v: Boolean) = prefs.edit().putBoolean(name, v).apply()
    fun glossary(series: String): String = prefs.getString("gl:" + series.lowercase(), "") ?: ""
    fun setGlossary(series: String, g: String) = prefs.edit().putString("gl:" + series.lowercase(), g).apply()
    fun set(name: String, value: String) = prefs.edit().putString(name, value.trim()).apply()
}
