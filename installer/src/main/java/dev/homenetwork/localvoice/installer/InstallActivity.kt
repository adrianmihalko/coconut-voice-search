package dev.homenetwork.localvoice.installer

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Installs the bundled Coconut Voice Search APK through a PackageInstaller session. Apps that Android
 * installs from a downloaded file get "restricted settings" (no accessibility service) on
 * Android 13+, and Android TV has no way to lift that; session installs don't get it.
 */
class InstallActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var action: Button
    private lateinit var open: Button
    private var installing = false

    private val result = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        ?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    installing = false
                    refresh()
                }
                else -> {
                    installing = false
                    refresh()
                    status.text = getString(R.string.failed, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = body()
        action = button("", ::onAction)
        open = button(getString(R.string.open)) {
            val pm = packageManager
            (pm.getLeanbackLaunchIntentForPackage(TARGET) ?: pm.getLaunchIntentForPackage(TARGET))
                ?.let(::startActivity)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(48)
            setPadding(pad, dp(32), pad, dp(32))
            addView(label("Coconut Voice Search Setup", 34f))
            addView(body().apply {
                text = getString(R.string.intro)
            })
            addView(status.apply { setPadding(0, dp(24), 0, dp(8)); setTextColor(Color.WHITE) })
            addView(action)
            addView(open)
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#101418"))
            addView(column)
        })
        val filter = IntentFilter(ACTION_RESULT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(result, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(result, filter)
    }

    override fun onDestroy() {
        unregisterReceiver(result)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (!installing) refresh()
    }

    private fun refresh() {
        open.visibility = android.view.View.GONE
        action.isEnabled = true
        when {
            Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls() -> {
                status.text = getString(R.string.step_allow)
                action.text = getString(R.string.allow)
            }
            !isInstalled() -> {
                status.text = getString(R.string.step_install)
                action.text = getString(R.string.install)
            }
            needsReinstall() -> {
                status.text = getString(R.string.step_remove)
                action.text = getString(R.string.remove)
            }
            else -> {
                status.text = getString(R.string.installed)
                action.text = getString(R.string.reinstall)
                open.visibility = android.view.View.VISIBLE
                open.requestFocus()
            }
        }
    }

    private fun onAction() {
        when {
            Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls() -> try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: ActivityNotFoundException) {
                status.text = getString(R.string.allow_manually)
            }
            isInstalled() && needsReinstall() ->
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$TARGET")))
            else -> install()
        }
    }

    private fun install() {
        installing = true
        action.isEnabled = false
        status.text = getString(R.string.installing)
        Thread {
            try {
                val installer = packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                    .apply { setAppPackageName(TARGET) }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    assets.open(BUNDLED_APK).use { input ->
                        session.openWrite("local-voice.apk", 0, -1).use { output ->
                            input.copyTo(output)
                            session.fsync(output)
                        }
                    }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val callback = PendingIntent.getBroadcast(
                        this, id, Intent(ACTION_RESULT).setPackage(packageName), flags)
                    session.commit(callback.intentSender)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    installing = false
                    refresh()
                    status.text = getString(R.string.failed, e.message)
                }
            }
        }.start()
    }

    private fun isInstalled() = try {
        packageManager.getPackageInfo(TARGET, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** Restricted settings exist from Android 13; anything we didn't install may carry them. */
    private fun needsReinstall(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        return packageManager.getInstallSourceInfo(TARGET).installingPackageName != packageName
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        // Seen from across the room: the selected button is white, all others dark.
        val focused = intArrayOf(android.R.attr.state_focused)
        setTextColor(ColorStateList(arrayOf(focused, intArrayOf()), intArrayOf(Color.BLACK, Color.WHITE)))
        background = StateListDrawable().apply {
            addState(focused, box(Color.WHITE))
            addState(intArrayOf(), box(Color.parseColor("#1B2229")))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { onClick() }
    }

    private fun box(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(10).toFloat()
    }

    private fun label(text: String, sizeSp: Float) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(Color.WHITE)
    }

    private fun body() = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(Color.LTGRAY)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val TARGET = "dev.homenetwork.localvoice"
        private const val BUNDLED_APK = "local-voice.apk"
        private const val ACTION_RESULT = "dev.homenetwork.localvoice.installer.RESULT"
    }
}
