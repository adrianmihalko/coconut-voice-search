package io.github.adrianmihalko.coconutvoicesearch.installer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.adrianmihalko.coconutvoicesearch.shared.ApkInstaller
import kotlin.concurrent.thread

/**
 * Installs the Coconut Voice Search APK it carries and opens it, by itself as far as Android
 * allows. See [ApkInstaller] for why this app exists; the app then offers to delete it.
 */
class InstallActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var action: Button
    private lateinit var installer: ApkInstaller
    private var installing = false
    private var tried = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installer = ApkInstaller(this, TARGET)
        status = text(20f, Color.LTGRAY).apply { gravity = Gravity.CENTER }
        action = button()
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0E1216"))
            setPadding(dp(120), dp(32), dp(120), dp(32))
            addView(ImageView(context).apply { setImageResource(R.drawable.icon) }, LinearLayout.LayoutParams(dp(120), dp(120)))
            addView(text(34f, Color.WHITE).apply { text = "Coconut Installer"; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(12)) })
            addView(status)
            addView(action, LinearLayout.LayoutParams(dp(420), dp(56)).apply { topMargin = dp(28) })
        })
    }

    override fun onDestroy() {
        installer.close()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (!installing) next()
    }

    /** Goes on by itself where it can, and otherwise shows the one thing to do now. */
    private fun next() {
        val installed = versionOf(TARGET)
        when {
            Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls() ->
                show(getString(R.string.allow_help), R.string.allow, ::openInstallPermission)
            installed != null && isBlocked() -> show(getString(R.string.remove_help), R.string.remove) {
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$TARGET")))
            }
            installed != null && installed >= (versionOf(packageName) ?: 0) ->
                show(getString(R.string.installed), R.string.open, ::openApp)
            tried -> show(getString(R.string.not_installed), R.string.install, ::install)
            else -> install()
        }
    }

    private fun openInstallPermission() = try {
        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
    } catch (e: ActivityNotFoundException) {
        status.text = getString(R.string.allow_manually)
    }

    private fun install() {
        installing = true
        tried = true
        action.visibility = View.INVISIBLE
        status.text = getString(R.string.installing)
        thread {
            runCatching {
                assets.open(BUNDLED_APK).use { apk -> installer.install(apk) { error -> runOnUiThread { finished(error) } } }
            }.onFailure { runOnUiThread { finished(it.message.orEmpty()) } }
        }
    }

    private fun finished(error: String?) {
        installing = false
        if (error == null) return openApp()
        next()
        if (error.isNotEmpty()) status.append("\n($error)")
    }

    private fun openApp() {
        val app = packageManager.getLeanbackLaunchIntentForPackage(TARGET) ?: packageManager.getLaunchIntentForPackage(TARGET)
        if (app == null) return next()
        startActivity(app)
        finish()
    }

    @Suppress("DEPRECATION")
    private fun versionOf(app: String): Int? = try {
        val info: PackageInfo = packageManager.getPackageInfo(app, 0)
        info.versionCode
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** Whether Android keeps it from having an accessibility service; only removing it lifts that. */
    private fun isBlocked() = Build.VERSION.SDK_INT >= 33 &&
        packageManager.getInstallSourceInfo(TARGET).packageSource in
        setOf(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE, PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)

    private fun show(message: String, label: Int, onClick: () -> Unit) {
        status.text = message
        action.setText(label)
        action.setOnClickListener { onClick() }
        action.visibility = View.VISIBLE
        action.requestFocus()
    }

    private fun button() = Button(this).apply {
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        // Seen from across the room: white when selected, dark otherwise.
        val focused = intArrayOf(android.R.attr.state_focused)
        setTextColor(ColorStateList(arrayOf(focused, intArrayOf()), intArrayOf(Color.BLACK, Color.WHITE)))
        background = StateListDrawable().apply {
            addState(focused, box(Color.WHITE))
            addState(intArrayOf(), box(Color.parseColor("#1B2229")))
        }
    }

    private fun box(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(10).toFloat()
    }

    private fun text(sizeSp: Float, color: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val TARGET = "io.github.adrianmihalko.coconutvoicesearch"
        private const val BUNDLED_APK = "app.apk"
    }
}
