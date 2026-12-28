package io.github.adrianmihalko.coconutvoicesearch

import android.content.Context
import android.content.Intent
import java.text.Normalizer
import java.util.Locale

/** Finds the installed app someone asked for by name, allowing for how speech gets written down. */
object AppFinder {
    private val LAUNCHER_CATEGORIES = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)

    fun isHomeScreen(context: Context, app: String): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.queryIntentActivities(home, 0).any { it.activityInfo.packageName == app }
    }

    /** An installed app that can be opened; [id] is its package name. */
    class App(val id: String, val label: String)

    fun installed(context: Context): List<App> {
        val packages = context.packageManager
        return LAUNCHER_CATEGORIES
            .flatMap { packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
            .map { App(it.activityInfo.packageName, it.loadLabel(packages).toString()) }
            .distinctBy { it.id to it.label }
    }

    /** What opens the app called [spoken] or its replacement, or null if no app has a name like that. */
    fun find(context: Context, spoken: String): Intent? {
        val app = installed(context)
            .mapNotNull { app -> difference(spoken, app.label)?.let { app to it } }
            .minWithOrNull(compareBy({ it.second }, { it.first.label.length }))
            ?.first?.id ?: return null
        return replacement(context, app)?.let { opener(context, it) } ?: opener(context, app)
    }

    private fun opener(context: Context, app: String) = context.packageManager.run {
        getLeanbackLaunchIntentForPackage(app) ?: getLaunchIntentForPackage(app)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("app_replacements", Context.MODE_PRIVATE)

    /** The app the user wants opened when they say the name of [app], or null for [app] itself. */
    fun replacement(context: Context, app: String): String? = prefs(context).getString(app, null)

    fun replace(context: Context, app: String, with: String?) = prefs(context).edit().putString(app, with).apply()

    /** 0 for the same name, more the less alike they are, null for different names. */
    fun difference(spoken: String, label: String): Int? {
        val said = simplify(spoken)
        val name = simplify(label)
        if (said.isEmpty() || name.isEmpty()) return null
        if (said == name) return 0
        // Part of a longer name ("Disney"), or the name inside a sentence ("open Kodi").
        if (said.length >= 3 && name.startsWith(said) || name.length >= 4 && name in said) return 1
        // The same for short names, but only as a whole word ("open VLC", or "Max" for HBO Max).
        if (name in words(spoken) || said.length >= 3 && said in words(label)) return 1
        val edits = edits(said, name)
        return if (edits <= maxOf(said.length, name.length) / 4) 1 + edits else null
    }

    private fun words(text: String) = text.split(' ', '-', '.', ',').map(::simplify)

    /** Lower case letters and digits only, without accents: "TizenTube" and "Tizen tube" are the same. */
    private fun simplify(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD)
        .lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    /** How many letters have to be added, removed or replaced to turn [a] into [b]. */
    private fun edits(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            for (j in b.indices) {
                next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
            }
            row = next
        }
        return row[b.length]
    }
}
