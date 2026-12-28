package dev.homenetwork.localvoice

import android.content.Context
import java.util.Locale

/** The language people speak to the TV: a two-letter code, or [AUTOMATIC] to let ElevenLabs decide. */
object SpeechLanguage {
    const val AUTOMATIC = "auto"
    private const val PREF = "speech_language"

    /** Offered on the setup screen; ElevenLabs accepts every one of these codes. */
    val codes = ("ar bg cs da de el en es et fi fr he hi hr hu id it ja ko lt lv nl no pl pt ro ru sk sl " +
        "sr sv tr uk vi zh").split(' ')

    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** The user's choice, or null to follow the TV's language. */
    fun chosen(context: Context): String? = prefs(context).getString(PREF, null)

    fun choose(context: Context, code: String?) = prefs(context).edit().putString(PREF, code).apply()

    /** The TV's own language if it is one we know, otherwise [AUTOMATIC]. */
    fun ofDevice(): String {
        // toLanguageTag, because Locale.language still gives some languages their old codes.
        val code = Locale.getDefault().toLanguageTag().substringBefore('-').let { if (it == "nb") "no" else it }
        return if (code in codes) code else AUTOMATIC
    }

    fun current(context: Context) = chosen(context) ?: ofDevice()

    fun name(context: Context, code: String): String =
        if (code == AUTOMATIC) context.getString(R.string.language_auto)
        else Locale.forLanguageTag(code).displayLanguage.replaceFirstChar { it.titlecase(Locale.getDefault()) }
}
