package io.github.adrianmihalko.coconutvoicesearch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.adrianmihalko.coconutvoicesearch.shared.ApkInstaller
import java.text.Collator
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlin.concurrent.thread

/** The one screen: setup steps on the left, the API key and a box to try it in on the right. */
class SetupActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var summary: TextView
    private lateinit var version: TextView
    private lateinit var installer: ApkInstaller
    private lateinit var help: TextView
    private lateinit var micRow: Row
    private lateinit var a11yRow: Row
    private lateinit var buttonRow: Row
    private lateinit var forgetRow: Row
    private lateinit var languageRow: Row
    private lateinit var othersRow: Row
    private lateinit var appsRow: Row
    private lateinit var creditsRow: Row
    private lateinit var keyBox: EditText
    private lateinit var tryBox: EditText
    private lateinit var qrImage: ImageView
    private lateinit var address: TextView
    private var keyServer: KeyServer? = null
    private var learning = false
    private val refresher = Runnable { refresh() }
    private val creditsLoader = Runnable { loadCredits() }
    private val learnTimeout = Runnable {
        stopLearning()
        buttonRow.show(getString(R.string.button_nothing), WARN)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installer = ApkInstaller(this, packageName)
        summary = text(18f, OK)
        version = text(15f, MUTED).apply {
            isFocusable = true
            isClickable = true
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = focusable(box(BACKGROUND, BACKGROUND), box(Color.WHITE, Color.WHITE))
            setTextColor(ColorStateList(arrayOf(FOCUSED, intArrayOf()), intArrayOf(Color.BLACK, MUTED)))
            text = getString(R.string.update_check, installedVersion())
            setOnClickListener { update() }
            setOnFocusChangeListener { _, focused -> help.text = if (focused) getString(R.string.update_help) else "" }
        }
        help = text(15f, MUTED)
        micRow = Row(getString(R.string.mic), getString(R.string.mic_help)) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        }
        a11yRow = Row(getString(R.string.a11y), getString(R.string.a11y_help)) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        buttonRow = Row(getString(R.string.button), getString(R.string.button_help), ::learnMicButton)
        forgetRow = Row(getString(R.string.forget), getString(R.string.forget_help)) {
            TextInjectionService.forgetKey(this)
            buttonRow.view.requestFocus()
            showLearnedKey()
        }
        languageRow = Row(getString(R.string.language), getString(R.string.language_help), ::chooseLanguage)
        othersRow = Row(getString(R.string.others), getString(R.string.others_help), ::chooseOthers)
        appsRow = Row(getString(R.string.apps), getString(R.string.apps_help), ::chooseSpokenApp)
        creditsRow = Row(getString(R.string.credits), getString(R.string.credits_help), ::loadCredits)
        keyBox = input(getString(R.string.key_hint)).apply {
            // Readable on purpose: a long key is hard to type unseen. Still not learned by keyboards.
            inputType = KEY_INPUT_TYPE
            // Small enough to show a whole key.
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setText(RemoteEngine.key(context))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) = keyEdited(s.toString().trim())
            })
        }
        tryBox = input(getString(R.string.try_hint)).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            minimumHeight = dp(68)
            setPadding(dp(22), dp(12), dp(22), dp(12))
        }
        qrImage = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_XY }
        address = text(15f, Color.WHITE)

        val header = row().apply {
            addView(ImageView(context).apply { setImageResource(R.drawable.icon) },
                LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(14) })
            addView(text(30f, Color.WHITE).apply { text = "Coconut Voice Search"; typeface = Typeface.DEFAULT_BOLD })
            addView(version, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(14) })
            addView(summary.apply { gravity = Gravity.END }, wide())
        }
        val left = column().apply {
            for (row in listOf(micRow, a11yRow, buttonRow, forgetRow, languageRow, othersRow, appsRow, creditsRow)) addView(row.view, spaced())
        }
        val keyPanel = column().apply {
            background = box(PANEL, PANEL)
            setPadding(dp(20), dp(16), dp(20), dp(16))
            addView(heading(getString(R.string.key_title)))
            addView(row().apply {
                setPadding(0, dp(10), 0, dp(8))
                addView(qrImage, LinearLayout.LayoutParams(dp(QR_DP), dp(QR_DP)))
                addView(column().apply {
                    setPadding(dp(18), 0, 0, 0)
                    addView(text(15f, MUTED).apply {
                        text = getString(R.string.key_free) + "\n\n" + getString(R.string.key_scan)
                    })
                    addView(address)
                }, wide())
            })
            addView(keyBox, spaced())
        }
        val right = column().apply {
            addView(keyPanel, spaced())
            addView(help.apply { setPadding(dp(20), dp(8), dp(20), 0) })
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(BACKGROUND)
            isFillViewport = true
            addView(column().apply {
                setPadding(dp(48), dp(20), dp(48), dp(20))
                addView(header)
                addView(row().apply {
                    gravity = Gravity.TOP
                    setPadding(0, dp(12), 0, 0)
                    addView(left, wide())
                    addView(right, wide().apply { marginStart = dp(28) })
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(tryBox, spaced().apply { topMargin = dp(12) })
            })
        })
    }

    override fun onDestroy() {
        installer.close()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        showReplacements()
        keyServer = KeyServer(
            context = this,
            onAddress = { url -> runOnUiThread { showAddress(url) } },
            onKey = { key -> runOnUiThread { keyBox.setText(key) } },
        ).also { it.start() }
        loadCredits()
    }

    override fun onResume() {
        super.onResume()
        if (!learning) showLearnedKey()
        showLanguage()
        refresh()
        offerToDeleteInstaller()
        if (currentFocus == null) (if (isReady()) tryBox else firstToDo()).requestFocus()
    }

    override fun onPause() {
        super.onPause()
        // Learning goes on: the mic button itself can pause this screen for a moment.
        main.removeCallbacks(refresher)
    }

    override fun onStop() {
        super.onStop()
        stopLearning()
        main.removeCallbacks(creditsLoader)
        keyServer?.stop()
        keyServer = null
    }

    /** The installer has nothing left to do once this app runs, so offer to delete it, once. */
    private fun offerToDeleteInstaller() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val app = "$packageName.installer"
        val present = runCatching { packageManager.getPackageInfo(app, 0) }.isSuccess
        if (!present || prefs.getBoolean(PREF_INSTALLER_OFFERED, false)) return
        prefs.edit().putBoolean(PREF_INSTALLER_OFFERED, true).apply()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.installer_title)
            .setMessage(R.string.installer_message)
            .setPositiveButton(R.string.installer_delete) { _, _ ->
                startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$app")))
            }
            .setNegativeButton(R.string.installer_keep, null)
            .show()
    }

    private fun installedVersion() = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()

    /** Looks for a newer version and installs it. Android restarts the app when it is done. */
    private fun update() {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, R.string.update_allow, Toast.LENGTH_LONG).show()
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) }
            return
        }
        version.isEnabled = false
        version.setText(R.string.update_checking)
        fun done(message: String) = runOnUiThread {
            version.text = message
            version.isEnabled = true
        }
        thread {
            runCatching {
                val tag = Updater.newerThan(installedVersion())
                if (tag == null) {
                    done(getString(R.string.update_none, installedVersion()))
                } else {
                    runOnUiThread { version.text = getString(R.string.update_installing, tag) }
                    Updater.download(tag) { apk ->
                        installer.install(apk) { error -> if (error != null) done(getString(R.string.update_failed)) }
                    }
                }
            }.onFailure { done(getString(R.string.update_failed)) }
        }
    }

    private fun micAllowed() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun a11yOn() = TextInjectionService.instance != null

    private fun isReady() = micAllowed() && a11yOn() && RemoteEngine.hasKey(this)

    private fun firstToDo() = if (!micAllowed()) micRow.view else if (!a11yOn()) a11yRow.view else keyBox

    private fun refresh() {
        micRow.show(getString(if (micAllowed()) R.string.mic_allowed else R.string.mic_allow), if (micAllowed()) OK else WARN)
        a11yRow.show(getString(if (a11yOn()) R.string.a11y_on else R.string.a11y_turn_on), if (a11yOn()) OK else WARN)
        val ready = isReady()
        summary.setText(
            when {
                ready -> R.string.ready
                !micAllowed() -> R.string.next_mic
                !a11yOn() -> R.string.next_a11y
                else -> R.string.next_key
            }
        )
        summary.setTextColor(if (ready) OK else WARN)
        main.removeCallbacks(refresher)
        main.postDelayed(refresher, 1000)
    }

    /** Whatever is in the box is the key: typing saves it, emptying the box removes it. */
    private fun keyEdited(key: String) {
        main.removeCallbacks(creditsLoader)
        if (key.isEmpty()) RemoteEngine.removeKey(this)
        else if (RemoteEngine.isValidKey(key)) RemoteEngine.saveKey(this, key)
        else {
            creditsRow.show(getString(R.string.key_odd), WARN)
            return
        }
        refresh()
        creditsRow.show("…", MUTED)
        main.postDelayed(creditsLoader, 1000) // once typing pauses
    }

    /** Also tells whether the key works at all. */
    private fun loadCredits() {
        val key = RemoteEngine.key(this)
        if (key.isEmpty()) {
            creditsRow.show(getString(R.string.key_none), WARN)
            return
        }
        creditsRow.show(getString(R.string.credits_checking), MUTED)
        thread {
            val result = runCatching { RemoteEngine.credits(this, key) }
            runOnUiThread {
                if (key != RemoteEngine.key(this)) return@runOnUiThread // edited meanwhile
                result.onSuccess { credits ->
                    val number = NumberFormat.getIntegerInstance()
                    val renews = credits.renewsAt?.let {
                        "\n" + getString(R.string.credits_renew, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)))
                    }.orEmpty()
                    creditsRow.show(
                        getString(R.string.credits_left, number.format(credits.left), number.format(credits.limit)) + renews,
                        if (credits.left > 0) OK else WARN,
                    )
                }.onFailure { creditsRow.show(it.message.orEmpty(), WARN) }
            }
        }
    }

    private fun showLanguage() {
        languageRow.show(SpeechLanguage.name(this, SpeechLanguage.current(this)), OK)
        val others = SpeechLanguage.others(this).map { SpeechLanguage.name(this, it) }
        othersRow.show(others.joinToString().ifEmpty { getString(R.string.others_none) }, OK)
        othersRow.view.visibility =
            if (SpeechLanguage.current(this) == SpeechLanguage.AUTOMATIC) View.GONE else View.VISIBLE
    }

    private fun chooseLanguage() {
        val device = SpeechLanguage.ofDevice()
        val choices = buildList<Pair<String?, String>> {
            val name = SpeechLanguage.name(this@SetupActivity, device)
            add(null to if (device == SpeechLanguage.AUTOMATIC) name else getString(R.string.language_device, name))
            addAll(languagesByName())
        }
        val chosen = SpeechLanguage.chosen(this)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.language)
            .setSingleChoiceItems(
                choices.map { it.second }.toTypedArray(),
                choices.indexOfFirst { it.first == chosen }.coerceAtLeast(0),
            ) { dialog, index ->
                SpeechLanguage.choose(this, choices[index].first)
                showLanguage()
                dialog.dismiss()
            }
            .show()
            .listView.selector = ColorDrawable(SELECTED)
    }

    private fun chooseOthers() {
        val picked = SpeechLanguage.others(this).toMutableSet()
        // Those already picked come first, so they are easy to find and remove.
        val choices = languagesByName().filter { it.first != SpeechLanguage.current(this) }
            .sortedBy { it.first !in picked }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.others)
            .setMultiChoiceItems(
                choices.map { it.second }.toTypedArray(),
                BooleanArray(choices.size) { choices[it].first in picked },
            ) { _, index, checked ->
                if (checked) picked += choices[index].first else picked -= choices[index].first
                SpeechLanguage.chooseOthers(this, picked)
                showLanguage()
            }
            .show()
            .listView.selector = ColorDrawable(SELECTED)
    }

    private fun showReplacements() {
        val apps = AppFinder.installed(this)
        val names = apps.associate { it.id to it.label }
        val replaced = apps.mapNotNull { app ->
            names[AppFinder.replacement(this, app.id)]?.let { "${app.label} → $it" }
        }
        appsRow.show(replaced.joinToString().ifEmpty { getString(R.string.apps_none) }, OK)
    }

    /** First whose name is said, then what that opens. */
    private fun chooseSpokenApp() {
        val apps = appsByName()
        val names = apps.associate { it.id to it.label }
        chooseApp(getString(R.string.apps_say), apps.map { app ->
            names[AppFinder.replacement(this, app.id)]?.let { "${app.label} → $it" } ?: app.label
        }, -1) { chooseReplacement(apps[it]) }
    }

    private fun chooseReplacement(spoken: AppFinder.App) {
        val apps = listOf(spoken) + appsByName().filter { it.id != spoken.id }
        val now = AppFinder.replacement(this, spoken.id)
        chooseApp(
            getString(R.string.apps_open, spoken.label), apps.map { it.label },
            apps.indexOfFirst { it.id == now }.coerceAtLeast(0),
        ) {
            AppFinder.replace(this, spoken.id, apps[it].id.takeIf { id -> id != spoken.id })
            showReplacements()
        }
    }

    private fun appsByName() =
        AppFinder.installed(this).sortedWith(compareBy(Collator.getInstance()) { it.label })

    private fun chooseApp(title: String, labels: List<String>, checked: Int, onChosen: (Int) -> Unit) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
        val choose = { dialog: DialogInterface, index: Int ->
            dialog.dismiss()
            onChosen(index)
        }
        if (checked < 0) dialog.setItems(labels.toTypedArray(), choose)
        else dialog.setSingleChoiceItems(labels.toTypedArray(), checked, choose)
        dialog.show().listView.selector = ColorDrawable(SELECTED)
    }

    private fun languagesByName() = SpeechLanguage.codes.map { it to SpeechLanguage.name(this, it) }
        .sortedWith(compareBy(Collator.getInstance()) { it.second })

    private fun showAddress(url: String?) {
        qrImage.visibility = if (url == null) View.GONE else View.VISIBLE
        address.text = url?.removePrefix("http://") ?: getString(R.string.no_network)
        if (url == null) return
        val modules = QrCode.encode(url)
        val side = QrCode.SIZE + 2 * QR_MARGIN
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.RGB_565)
        bitmap.eraseColor(Color.WHITE)
        for (y in modules.indices) for (x in modules.indices) {
            if (modules[y][x]) bitmap.setPixel(x + QR_MARGIN, y + QR_MARGIN, Color.BLACK)
        }
        qrImage.setImageDrawable(BitmapDrawable(resources, bitmap).apply { isFilterBitmap = false })
    }

    private fun learnMicButton() {
        val service = TextInjectionService.instance
        if (service == null) {
            buttonRow.show(getString(R.string.button_a11y_first), WARN)
            return
        }
        stopLearning()
        buttonRow.show(getString(R.string.button_press), WARN)
        learning = true
        main.postDelayed(learnTimeout, LEARN_TIMEOUT_MS)
        service.learnMicButton {
            stopLearning()
            showLearnedKey()
        }
    }

    private fun stopLearning() {
        learning = false
        main.removeCallbacks(learnTimeout)
        TextInjectionService.instance?.stopLearning()
    }

    private fun showLearnedKey() {
        val key = TextInjectionService.learnedKey(this)
        val learned = key != KeyEvent.KEYCODE_UNKNOWN
        val name = KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_").replace('_', ' ').lowercase()
        buttonRow.show(if (learned) getString(R.string.button_extra, name) else getString(R.string.button_standard), OK)
        forgetRow.view.visibility = if (learned) View.VISIBLE else View.GONE
    }

    /** A selectable line with its state on the right; explains itself in [help] while selected. */
    private inner class Row(title: String, explanation: String, onClick: () -> Unit) {
        private val state = text(15f, MUTED).apply { gravity = Gravity.END }
        val view: LinearLayout = row().apply {
            isFocusable = true
            isClickable = true
            minimumHeight = dp(44)
            setPadding(dp(16), dp(3), dp(16), dp(3))
            background = focusable(box(PANEL, PANEL), box(Color.WHITE, Color.WHITE))
            addView(text(18f, Color.WHITE).apply { text = title; followFocus(Color.WHITE) })
            addView(state, wide().apply { marginStart = dp(12) })
            setOnClickListener { onClick() }
            setOnFocusChangeListener { _, focused -> help.text = if (focused) explanation else "" }
        }

        fun show(value: String, color: Int) {
            state.text = value
            state.followFocus(color)
        }
    }

    /** Black while the row around it is selected (white), [color] otherwise. */
    private fun TextView.followFocus(color: Int) {
        isDuplicateParentStateEnabled = true
        setTextColor(ColorStateList(arrayOf(FOCUSED, intArrayOf()), intArrayOf(Color.BLACK, color)))
    }

    private fun input(hint: String) = EditText(this).apply {
        this.hint = hint
        isSingleLine = true
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(Color.WHITE)
        setHintTextColor(MUTED)
        background = focusable(box(BACKGROUND, BORDER), box(BACKGROUND, Color.WHITE))
        setPadding(dp(14), dp(10), dp(14), dp(10))
    }

    private fun heading(value: String) = text(18f, Color.WHITE).apply { text = value }

    private fun text(sizeSp: Float, color: Int) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

    private fun wide() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

    private fun spaced() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(0, dp(4), 0, dp(4)) }

    private fun focusable(normal: GradientDrawable, focused: GradientDrawable) = StateListDrawable().apply {
        addState(FOCUSED, focused)
        addState(intArrayOf(), normal)
    }

    private fun box(fill: Int, border: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(2), border)
        cornerRadius = dp(10).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** Plain text without suggestions; also how TextInjectionService knows the key box. */
        const val KEY_INPUT_TYPE =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD

        private const val PREF_INSTALLER_OFFERED = "installer_offered"
        private val FOCUSED = intArrayOf(android.R.attr.state_focused)
        private val BACKGROUND = Color.parseColor("#0E1216")
        private val PANEL = Color.parseColor("#1B2229")
        private val BORDER = Color.parseColor("#46525D")
        private val MUTED = Color.parseColor("#A9B4BE")
        private val OK = Color.parseColor("#7FDB9A")
        private val WARN = Color.parseColor("#FFC462")
        private val SELECTED = Color.parseColor("#2F6FED")
        private const val QR_DP = 148
        private const val QR_MARGIN = 4 // modules of white the standard asks for
        private const val REQUEST_MIC = 1
        private const val LEARN_TIMEOUT_MS = 10_000L
    }
}
