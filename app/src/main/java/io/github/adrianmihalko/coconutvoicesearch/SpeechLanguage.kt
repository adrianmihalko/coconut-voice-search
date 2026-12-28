package io.github.adrianmihalko.coconutvoicesearch

import android.content.Context
import java.util.Locale

/**
 * The language people speak to the TV, as a two-letter code. [AUTOMATIC] lets ElevenLabs decide, but
 * it guesses wildly wrong on short titles, so that is only for TVs set to a language not in [codes].
 */
object SpeechLanguage {
    const val AUTOMATIC = "auto"
    private const val PREF = "speech_language"
    private const val PREF_OTHERS = "other_speech_languages"

    /** Offered on the setup screen; ElevenLabs accepts every one of these codes. */
    val codes = ("ar bg cs da de el en es et fi fr he hi hr hu id it ja ko lt lv nl no pl pt ro ru sk sl " +
        "sr sv tr uk vi zh").split(' ')

    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** The user's choice, or null to follow the TV's language. */
    fun chosen(context: Context): String? = prefs(context).getString(PREF, null)?.takeIf { it in codes }

    fun choose(context: Context, code: String?) = prefs(context).edit().putString(PREF, code).apply()

    /** The TV's own language if it is one we know, otherwise [AUTOMATIC]. */
    fun ofDevice(): String {
        // toLanguageTag, because Locale.language still gives some languages their old codes.
        val code = Locale.getDefault().toLanguageTag().substringBefore('-').let { if (it == "nb") "no" else it }
        return if (code in codes) code else AUTOMATIC
    }

    fun current(context: Context) = chosen(context) ?: ofDevice()

    /** Languages to expect besides [current]; English unless the user changed the list. */
    fun others(context: Context): List<String> {
        val saved = prefs(context).getString(PREF_OTHERS, null) ?: "en"
        val main = current(context)
        return saved.split(' ').filter { it in codes && it != main }
    }

    fun chooseOthers(context: Context, others: Collection<String>) =
        prefs(context).edit().putString(PREF_OTHERS, others.joinToString(" ")).apply()

    fun name(context: Context, code: String): String =
        if (code == AUTOMATIC) context.getString(R.string.language_auto)
        else Locale.forLanguageTag(code).displayLanguage.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}
