package io.github.adrianmihalko.coconutvoicesearch

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Types recognized speech into the text field of whatever app is on screen.
 *
 * Being an enabled accessibility service also gives this app the "in use" process status
 * Android requires before a background service (LocalRecognitionService) may open the mic.
 */
class TextInjectionService : AccessibilityService() {

    private var listener: Listener? = null
    private var listenStarted = 0L
    private var learning: (() -> Unit)? = null

    override fun onServiceConnected() {
        instance = this
    }

    /** Treats the next non-navigation key from the remote as its mic button and remembers it. */
    fun learnMicButton(onLearned: () -> Unit) {
        learning = onLearned
    }

    fun stopLearning() {
        learning = null
    }

    /**
     * The mic button arrived as Android's voice search request instead of as a key, which
     * is how it comes on boxes where Android handles the button itself.
     */
    fun onVoiceSearchRequest() {
        val onLearned = learning ?: return listenAndType()
        learning = null
        forgetKey(this)
        onLearned()
    }

    override fun onDestroy() {
        listener?.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Listens once (from this always-on service, which may use the mic) and types the result.
     * Called again while recording, it ends the recording and types what was said so far.
     */
    fun listenAndType() {
        val now = SystemClock.elapsedRealtime()
        if (listener?.isRecording == true) {
            // Some remotes report one press twice; that must not stop what it just started.
            if (now - listenStarted > DOUBLE_PRESS_MS) listener?.finish()
            return
        }
        listenStarted = now
        jumpToField()
        listener?.cancel()
        listener = Listener(
            context = this,
            onReady = {},
            onFinal = { text ->
                main.post {
                    if (text.isEmpty()) toast(getString(R.string.not_caught)) else insertWhenReady(text)
                }
            },
            onError = { message, _ -> main.post { toast(message) } },
        ).also { it.start() }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    /**
     * Takes over the remote's mic button so it works even while Google's voice search is still
     * installed. Both the press and the release are consumed so nothing else reacts to it.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        learning?.let { onLearned ->
            if (event.keyCode in NAVIGATION_KEYS) return false
            if (event.action == KeyEvent.ACTION_DOWN) {
                learning = null
                // Standard mic buttons work anyway; learning one just drops an earlier choice.
                if (event.keyCode in MIC_KEYS) forgetKey(this)
                else prefs(this).edit().putInt(PREF_LEARNED_KEY, event.keyCode).apply()
                main.post { onLearned() }
            }
            return true
        }
        if (event.keyCode !in MIC_KEYS && event.keyCode != learnedKey(this)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) listenAndType()
        return true
    }

    override fun onInterrupt() = Unit

    /**
     * Types [text] into the app on screen, retrying briefly until that app's window is active
     * (it is hidden from accessibility while any window of ours covers it).
     * Shows what was heard if there is nowhere to type it.
     */
    fun insertWhenReady(text: String, attempt: Int = 0) {
        main.postDelayed({
            when {
                insert(text) || searchYouTube(text) || openApp(text) -> Unit
                attempt < MAX_ATTEMPTS -> insertWhenReady(text, attempt + 1)
                else -> toast(getString(R.string.heard, text))
            }
        }, RETRY_DELAY_MS)
    }

    /**
     * Selects the field the text will go into, so it can be seen while speaking. Apps drop a search
     * box from the page once it is scrolled away, so without one this first scrolls to the top.
     * Tries again for a moment, as the app's window may not be ready yet.
     */
    private fun jumpToField(attempt: Int = 0) {
        val target = findField()
        if (target != null) return goTo(target)
        if (attempt == MAX_ATTEMPTS) return
        val page = rootInActiveWindow?.let(::findPage)
        if (page != null) scrollToTop(page) { jumpToField(attempt + 1) }
        else main.postDelayed({ jumpToField(attempt + 1) }, RETRY_DELAY_MS)
    }

    /** Looking for the field after every step would take longer than the scrolling itself. */
    private fun scrollToTop(page: AccessibilityNodeInfo, step: Int = 0, then: () -> Unit) {
        if (step < MAX_SCROLLS && SCROLLS_UP.any(page::performAction)) {
            main.postDelayed({ scrollToTop(page, step + 1, then) }, SCROLL_DELAY_MS)
        } else {
            then()
        }
    }

    /** The outermost thing that can scroll up; the rows inside it only go sideways. */
    private fun findPage(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val actions = node.actionList.map { it.id }
        if (SCROLLS_UP.any { it in actions } && SCROLLS_SIDEWAYS.none { it in actions }) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let(::findPage)
            if (found != null) return found
        }
        return null
    }

    private fun goTo(field: AccessibilityNodeInfo) {
        if (!field.isFocused) field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
    }

    /** The selected text field, or else the first one on screen. */
    private fun findField(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf(::canTypeInto) ?: firstField(root)
    }

    /** Any text field but a password, or the API key on our own setup screen. */
    private fun canTypeInto(node: AccessibilityNodeInfo) = node.isEditable && !node.isPassword &&
        !(node.packageName == packageName && node.inputType == SetupActivity.KEY_INPUT_TYPE)

    /** YouTube draws its own search box, which nothing can be typed into, but it opens search links. */
    private fun searchYouTube(text: String): Boolean {
        val app = rootInActiveWindow?.packageName?.toString()
        if (app !in YOUTUBE_APPS) return false
        val link = Uri.parse("https://www.youtube.com/results").buildUpon()
            .appendQueryParameter("search_query", text).build()
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, link).setPackage(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /** On the home screen, [text] is the name of an app to open. */
    private fun openApp(text: String): Boolean {
        val front = rootInActiveWindow?.packageName?.toString() ?: return false
        if (!AppFinder.isHomeScreen(this, front)) return false
        startActivity(AppFinder.find(this, text) ?: return false)
        return true
    }

    private fun insert(text: String): Boolean {
        val target = findField() ?: return false
        goTo(target)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (!target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        // Submit, as if Enter/Search were pressed on the keyboard.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            main.postDelayed({
                target.refresh()
                target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }, SUBMIT_DELAY_MS)
        }
        return true
    }

    private fun firstField(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (canTypeInto(node)) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let(::firstField)
            if (found != null) return found
        }
        return null
    }

    private val main = Handler(Looper.getMainLooper())

    companion object {
        private const val DOUBLE_PRESS_MS = 500L
        private const val MAX_ATTEMPTS = 8
        private const val RETRY_DELAY_MS = 250L
        private const val SUBMIT_DELAY_MS = 150L
        private const val MAX_SCROLLS = 30
        private const val SCROLL_DELAY_MS = 100L

        private val SCROLLS_UP = listOf(
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id,
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
        )
        private val SCROLLS_SIDEWAYS = listOf(
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id,
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id,
        )

        private val YOUTUBE_APPS = setOf("io.gh.reisxd.tizentube.cobalt", "com.google.android.youtube.tv")

        private const val PREF_LEARNED_KEY = "learned_mic_key"

        // Android TV remotes send SEARCH for the mic button; some send VOICE_ASSIST or ASSIST.
        // Other remotes are handled by learning their key on the setup screen.
        private val MIC_KEYS =
            setOf(KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_ASSIST)

        // Never learned as the mic button, so the setup screen stays usable while learning.
        private val NAVIGATION_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER,
        )

        private fun prefs(context: Context) =
            context.getSharedPreferences("settings", Context.MODE_PRIVATE)

        /** The mic key learned on the setup screen, or KEYCODE_UNKNOWN. */
        fun learnedKey(context: Context) =
            prefs(context).getInt(PREF_LEARNED_KEY, KeyEvent.KEYCODE_UNKNOWN)

        fun forgetKey(context: Context) = prefs(context).edit().remove(PREF_LEARNED_KEY).apply()

        @Volatile
        var instance: TextInjectionService? = null
            private set
    }
}
