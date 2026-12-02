package com.arabsubs.core.model

/**
 * A language the app can search subtitles for and translate into.
 * [code] is the BCP-47 style code used by translation engines; [iso3] are the ISO 639-2 codes used in file/track tags (several, because MKV uses the B form, e.g. "fre").
 */
data class Lang(
    val code: String,
    val name: String,
    val native: String,
    val iso3: List<String>,
    val rtl: Boolean = false,
    /** Name used in the URL of subf2m.co, when it differs from the lower-case English name. */
    val subf2mSlug: String? = null,
) {
    /** Two-letter (or base) code, e.g. "pt" for "pt-BR". Used in file names: video.fr.srt */
    val base: String get() = code.substringBefore('-')
    val fileTag: String get() = code.lowercase()
    val label: String get() = if (native == name) name else "$name ($native)"
    /** Code OpenSubtitles.com expects in its `languages` filter. */
    val openSubtitlesCode: String get() = code.lowercase().let { if (it == "zh-cn") "zh-cn" else it }
    /** Code SubDL expects (upper case, region variants differ). */
    val subdlCode: String get() = when (code) { "pt-BR" -> "BR_PT"; "zh-TW" -> "ZH_BG"; "zh-CN" -> "ZH"; else -> base.uppercase() }
    /** Name SubSource expects in the `language` parameter. */
    val subsourceName: String get() = when (code) { "pt-BR" -> "brazilian_portuguese"; "zh-CN" -> "chinese_bg_code"; "zh-TW" -> "big_5_code"; "fa" -> "farsi_persian"; else -> name.lowercase().replace(' ', '_') }
    val subf2mPath: String get() = subf2mSlug ?: name.lowercase().replace(Regex("[^a-z]+"), "-").trim('-')
    /** Names the websites print for this language (compared case-insensitively). */
    val siteNames: Set<String> get() = setOfNotNull(name, subf2mSlug?.replace('_', '/'), when (code) {
        "fa" -> "Farsi/Persian"; "pt-BR" -> "Brazilian Portuguese"; "zh-CN" -> "Chinese BG code"; "zh-TW" -> "Big 5 code"; "he" -> "Hebrew"; else -> null
    }, name.substringBefore(" (")).map { it.lowercase() }.toSet()

    companion object {
        val ARABIC = Lang("ar", "Arabic", "العربية", listOf("ara", "arb", "ar"), rtl = true)
        val ENGLISH = Lang("en", "English", "English", listOf("eng", "en"))

        private fun l(code: String, name: String, native: String, iso3: String, rtl: Boolean = false, slug: String? = null) =
            Lang(code, name, native, iso3.split(' ') + code.substringBefore('-'), rtl, slug)

        /** Every language Google Translate and Gemini can translate into (about 110). Alphabetical by English name. */
        val ALL: List<Lang> = listOf(
            l("af", "Afrikaans", "Afrikaans", "afr"), l("sq", "Albanian", "Shqip", "sqi alb"), l("am", "Amharic", "አማርኛ", "amh"),
            ARABIC, l("hy", "Armenian", "Հայերեն", "hye arm"), l("az", "Azerbaijani", "Azərbaycan", "aze"),
            l("eu", "Basque", "Euskara", "eus baq"), l("be", "Belarusian", "Беларуская", "bel"), l("bn", "Bengali", "বাংলা", "ben"),
            l("bs", "Bosnian", "Bosanski", "bos"), l("pt-BR", "Brazilian Portuguese", "Português (Brasil)", "por pob", slug = "brazillian-portuguese"),
            l("bg", "Bulgarian", "Български", "bul"), l("my", "Burmese", "မြန်မာ", "mya bur"), l("ca", "Catalan", "Català", "cat"),
            l("ceb", "Cebuano", "Cebuano", "ceb"), l("ny", "Chichewa", "Chichewa", "nya"),
            l("zh-CN", "Chinese (Simplified)", "简体中文", "zho chi", slug = "chinese-bg-code"), l("zh-TW", "Chinese (Traditional)", "繁體中文", "zho chi", slug = "chinese-bg-code"),
            l("co", "Corsican", "Corsu", "cos"), l("hr", "Croatian", "Hrvatski", "hrv"), l("cs", "Czech", "Čeština", "ces cze"),
            l("da", "Danish", "Dansk", "dan"), l("nl", "Dutch", "Nederlands", "nld dut"), ENGLISH,
            l("eo", "Esperanto", "Esperanto", "epo"), l("et", "Estonian", "Eesti", "est"), l("tl", "Filipino", "Filipino", "fil tgl"),
            l("fi", "Finnish", "Suomi", "fin"), l("fr", "French", "Français", "fra fre"), l("fy", "Frisian", "Frysk", "fry"),
            l("gl", "Galician", "Galego", "glg"), l("ka", "Georgian", "ქართული", "kat geo"), l("de", "German", "Deutsch", "deu ger"),
            l("el", "Greek", "Ελληνικά", "ell gre"), l("gu", "Gujarati", "ગુજરાતી", "guj"), l("ht", "Haitian Creole", "Kreyòl ayisyen", "hat"),
            l("ha", "Hausa", "Hausa", "hau"), l("haw", "Hawaiian", "ʻŌlelo Hawaiʻi", "haw"), l("he", "Hebrew", "עברית", "heb", rtl = true),
            l("hi", "Hindi", "हिन्दी", "hin"), l("hmn", "Hmong", "Hmoob", "hmn"), l("hu", "Hungarian", "Magyar", "hun"),
            l("is", "Icelandic", "Íslenska", "isl ice"), l("ig", "Igbo", "Igbo", "ibo"), l("id", "Indonesian", "Bahasa Indonesia", "ind"),
            l("ga", "Irish", "Gaeilge", "gle"), l("it", "Italian", "Italiano", "ita"), l("ja", "Japanese", "日本語", "jpn"),
            l("jv", "Javanese", "Basa Jawa", "jav"), l("kn", "Kannada", "ಕನ್ನಡ", "kan"), l("kk", "Kazakh", "Қазақша", "kaz"),
            l("km", "Khmer", "ខ្មែរ", "khm"), l("rw", "Kinyarwanda", "Kinyarwanda", "kin"), l("ko", "Korean", "한국어", "kor"),
            l("ku", "Kurdish", "Kurdî", "kur"), l("ky", "Kyrgyz", "Кыргызча", "kir"), l("lo", "Lao", "ລາວ", "lao"),
            l("la", "Latin", "Latina", "lat"), l("lv", "Latvian", "Latviešu", "lav"), l("lt", "Lithuanian", "Lietuvių", "lit"),
            l("lb", "Luxembourgish", "Lëtzebuergesch", "ltz"), l("mk", "Macedonian", "Македонски", "mkd mac"), l("mg", "Malagasy", "Malagasy", "mlg"),
            l("ms", "Malay", "Bahasa Melayu", "msa may"), l("ml", "Malayalam", "മലയാളം", "mal"), l("mt", "Maltese", "Malti", "mlt"),
            l("mi", "Maori", "Māori", "mri mao"), l("mr", "Marathi", "मराठी", "mar"), l("mn", "Mongolian", "Монгол", "mon"),
            l("ne", "Nepali", "नेपाली", "nep"), l("no", "Norwegian", "Norsk", "nor nob"), l("or", "Odia", "ଓଡ଼ିଆ", "ori"),
            l("ps", "Pashto", "پښتو", "pus", rtl = true), l("fa", "Persian", "فارسی", "fas per", rtl = true, slug = "farsi_persian"),
            l("pl", "Polish", "Polski", "pol"), l("pt", "Portuguese", "Português", "por"), l("pa", "Punjabi", "ਪੰਜਾਬੀ", "pan"),
            l("ro", "Romanian", "Română", "ron rum"), l("ru", "Russian", "Русский", "rus"), l("sm", "Samoan", "Gagana Samoa", "smo"),
            l("gd", "Scots Gaelic", "Gàidhlig", "gla"), l("sr", "Serbian", "Српски", "srp"), l("st", "Sesotho", "Sesotho", "sot"),
            l("sn", "Shona", "Shona", "sna"), l("sd", "Sindhi", "سنڌي", "snd", rtl = true), l("si", "Sinhala", "සිංහල", "sin"),
            l("sk", "Slovak", "Slovenčina", "slk slo"), l("sl", "Slovenian", "Slovenščina", "slv"), l("so", "Somali", "Soomaali", "som"),
            l("es", "Spanish", "Español", "spa"), l("su", "Sundanese", "Basa Sunda", "sun"), l("sw", "Swahili", "Kiswahili", "swa"),
            l("sv", "Swedish", "Svenska", "swe"), l("tg", "Tajik", "Тоҷикӣ", "tgk"), l("ta", "Tamil", "தமிழ்", "tam"),
            l("tt", "Tatar", "Татар", "tat"), l("te", "Telugu", "తెలుగు", "tel"), l("th", "Thai", "ไทย", "tha"),
            l("tr", "Turkish", "Türkçe", "tur"), l("tk", "Turkmen", "Türkmen", "tuk"), l("uk", "Ukrainian", "Українська", "ukr"),
            l("ur", "Urdu", "اردو", "urd", rtl = true), l("ug", "Uyghur", "ئۇيغۇرچە", "uig", rtl = true), l("uz", "Uzbek", "Oʻzbek", "uzb"),
            l("vi", "Vietnamese", "Tiếng Việt", "vie"), l("cy", "Welsh", "Cymraeg", "cym wel"), l("xh", "Xhosa", "isiXhosa", "xho"),
            l("yi", "Yiddish", "ייִדיש", "yid", rtl = true), l("yo", "Yoruba", "Yorùbá", "yor"), l("zu", "Zulu", "isiZulu", "zul"),
        )

        private val byCode = ALL.associateBy { it.code.lowercase() }
        /** Finds a language by code ("fr", "pt-BR"), ISO 639-2 tag ("fre", "ger") or English name. */
        fun find(tag: String?): Lang? {
            val t = tag?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            byCode[t]?.let { return it }
            ALL.firstOrNull { t in it.iso3 && it.code != "zh-TW" && it.code != "pt-BR" }?.let { return it }
            return ALL.firstOrNull { it.name.equals(tag.trim(), true) } ?: byCode[t.substringBefore('-')]
        }
        fun get(code: String): Lang = find(code) ?: ARABIC
    }
}
