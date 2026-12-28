package dev.homenetwork.localvoice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Launcher screen: a checklist of what Local Voice needs, plus a box to try it in. */
class SetupActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var micStatus: TextView
    private lateinit var a11yStatus: TextView
    private lateinit var buttonStatus: TextView
    private lateinit var onlineStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        micStatus = body()
        a11yStatus = body()
        buttonStatus = body()
        onlineStatus = body()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(48)
            setPadding(pad, dp(32), pad, dp(32))
            addView(label("Local Voice", 34f, Color.WHITE))
            addView(body().apply {
                text = "Hungarian voice search for the remote's mic button. What you say after pressing it " +
                    "is sent to ElevenLabs to be recognized."
            })
            addView(section("1. Microphone", micStatus, button("Allow microphone") {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            }))
            addView(section("2. Accessibility (mic button + typing)", a11yStatus, button("Open accessibility settings") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }))
            addView(body().apply {
                text = "Scroll all the way to the bottom of the list and turn on \"Local Voice\". If Android says \"Restricted setting\", this copy was " +
                    "installed straight from the download, which Android blocks. Fix: open \"Local " +
                    "Voice Setup\" (the download from the project page) — it removes this copy and " +
                    "installs one you can turn on. On phones you can instead use app info below: " +
                    "⋮ > Allow restricted settings."
                setTextColor(Color.GRAY)
            })
            addView(button("Open app info") {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            })
            addView(onlineSection())
            addView(section("4. Mic button (only if pressing it does nothing)", buttonStatus,
                button("Learn my mic button", ::learnMicButton)))
            addView(label("Try it", 22f, Color.WHITE).apply { setPadding(0, dp(24), 0, dp(8)) })
            addView(body().apply { text = "Select the box below, press the remote's mic button and say something. It stops when you do, or when you press the button again." })
            addView(input("Your words appear here").apply {
                inputType = InputType.TYPE_CLASS_TEXT
            })
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#101418"))
            addView(column)
        })
    }

    override fun onResume() {
        super.onResume()
        showLearnedKey()
        showOnline()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        TextInjectionService.instance?.stopLearning()
        main.removeCallbacksAndMessages(null)
    }

    private fun onlineSection(): View {
        val key = input("ElevenLabs API key").apply {
            // Readable on purpose: a long key is hard to type unseen. Still not learned by keyboards.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setText(RemoteEngine.key(context))
        }
        return section("3. ElevenLabs API key", onlineStatus, null).apply {
            addView(body().apply {
                text = "Use your own key. It is stored only on this device."
            })
            addView(key)
            addView(button("Save key") {
                val value = key.text.toString().trim()
                // Anything else can't be sent as a header; the usual cause is a stray character.
                if (value.isEmpty() || value.any { it !in '!'..'~' }) {
                    Toast.makeText(context, "Enter a valid API key first", Toast.LENGTH_LONG).show()
                } else {
                    RemoteEngine.saveKey(context, value)
                    showOnline()
                }
            })
            addView(button("Remove key") {
                RemoteEngine.removeKey(context)
                key.text.clear()
                showOnline()
            })
        }
    }

    private fun showOnline() {
        onlineStatus.text = if (RemoteEngine.hasKey(this)) "✓ Key saved" else "✗ No key yet"
    }

    private fun learnMicButton() {
        val service = TextInjectionService.instance
        if (service == null) {
            buttonStatus.text = "Turn on accessibility (step 2) first."
            return
        }
        buttonStatus.text = "Press your remote's mic button now…"
        val timeout = Runnable {
            service.stopLearning()
            buttonStatus.text = "No button detected. On this device the mic button may not reach apps."
        }
        main.postDelayed(timeout, LEARN_TIMEOUT_MS)
        service.learnMicButton { keyCode ->
            main.removeCallbacks(timeout)
            buttonStatus.text = "✓ Learned ${KeyEvent.keyCodeToString(keyCode)}. Try it below."
        }
    }

    private fun showLearnedKey() {
        val key = TextInjectionService.learnedKey(this)
        buttonStatus.text = if (key == KeyEvent.KEYCODE_UNKNOWN) {
            "Standard mic buttons work automatically."
        } else {
            "✓ Using ${KeyEvent.keyCodeToString(key)} as the mic button"
        }
    }

    private fun refresh() {
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        micStatus.text = if (mic) "✓ Allowed" else "✗ Not allowed yet"
        a11yStatus.text = if (TextInjectionService.instance != null) "✓ On" else "✗ Off"
        main.postDelayed(::refresh, 1000)
    }

    private fun section(title: String, status: TextView, action: View?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(24), 0, 0)
        addView(label(title, 22f, Color.WHITE))
        addView(status)
        action?.let(::addView)
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        // Seen from across the room: the selected button is white, all others dark.
        setTextColor(ColorStateList(
            arrayOf(FOCUSED, PRESSED, intArrayOf()),
            intArrayOf(Color.BLACK, Color.BLACK, Color.WHITE),
        ))
        background = StateListDrawable().apply {
            addState(FOCUSED, box(Color.WHITE, Color.WHITE))
            addState(PRESSED, box(Color.WHITE, Color.WHITE))
            addState(intArrayOf(), box(DARK, DARK))
        }
        stateListAnimator = null
        layoutParams = spaced()
        setOnClickListener { onClick() }
    }

    private fun input(hint: String) = EditText(this).apply {
        this.hint = hint
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        background = StateListDrawable().apply {
            addState(FOCUSED, box(Color.BLACK, Color.WHITE))
            addState(intArrayOf(), box(Color.BLACK, Color.DKGRAY))
        }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = spaced()
    }

    private fun box(fill: Int, border: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(3), border)
        cornerRadius = dp(8).toFloat()
    }

    private fun spaced() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(0, dp(6), 0, dp(6)) }

    private fun label(text: String, sizeSp: Float, color: Int) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
    }

    private fun body() = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(Color.LTGRAY)
        gravity = Gravity.START
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private val FOCUSED = intArrayOf(android.R.attr.state_focused)
        private val PRESSED = intArrayOf(android.R.attr.state_pressed)
        private val DARK = Color.parseColor("#2A333B")
        private const val REQUEST_MIC = 1
        private const val LEARN_TIMEOUT_MS = 10_000L
    }
}
