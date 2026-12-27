package a.maxdic

import android.accessibilityservice.AccessibilityService
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * Shows the popup as soon as a word is selected, without going through the selection menu.
 * It has only the selection event to work with: it cannot read the screen or act in other apps.
 */
class SelectionService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var popup: View? = null

    // Selected text by text block, in order of arrival. A selection across several blocks sends one event for each.
    // Emptied after every pause.
    private val parts = LinkedHashMap<String, String>()

    override fun onServiceConnected() {
        running = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = false
        main.removeCallbacksAndMessages(null)
        parts.clear()
        hide()
        return false
    }

    override fun onInterrupt() = hide()

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return
        if (event.isPassword || event.isInput()) return
        val block = event.text.firstOrNull { !it.isNullOrEmpty() } ?: return
        val selected = block.slice(event.fromIndex, event.toIndex)
        if (selected != null) parts[block.toString()] = selected else parts.remove(block.toString())
        val app = event.packageName?.toString() ?: "?"
        val at = event.eventTime

        // Dragging a handle sends a stream of events: wait for a pause.
        pending?.let(main::removeCallbacks)
        val read = Runnable {
            val first = parts.values.firstOrNull { it.any(Char::isLetterOrDigit) }
            parts.clear()
            if (first != null) show(first, app, at)
        }
        pending = read
        main.postDelayed(read, SETTLE_MS)
    }

    /** The event does not say whether the text is editable, so input fields are recognised by their class name. */
    private fun AccessibilityEvent.isInput(): Boolean {
        val name = className ?: return false
        return name.contains("Edit") || name.contains("AutoComplete")
    }

    private fun CharSequence.slice(a: Int, b: Int): String? {
        val from = minOf(a, b)
        val to = maxOf(a, b)
        if (from < 0 || to > length) return null
        return substring(from, minOf(to, from + MAX_SELECTION)).trim().ifEmpty { null }
    }

    /** A running service may keep the resources of the old language, so the current choice is applied on every popup. */
    private fun localized(): Context {
        val manager = getSystemService(LocaleManager::class.java)
        val locales = manager.applicationLocales.takeUnless { it.isEmpty } ?: manager.systemLocales
        return createConfigurationContext(Configuration().apply { setLocales(locales) })
    }

    private fun show(text: String, app: String, eventTime: Long) {
        hide()
        val ui = localized()
        val timing = ui.label("", 14f, R.color.muted)
        val sheet = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.sheetBackground()
            elevation = dp(SHEET_ELEVATION_DP).toFloat()
            padDp(20, 20)
            val word = firstWord(text)
            addView(ui.label(word, 28f, bold = true))
            if (word != text) addView(ui.label(ui.getString(R.string.popup_selected, text), 16f))
            addView(ui.label(ui.getString(R.string.popup_entry_selection), 16f))
            addView(ui.label(ui.getString(R.string.popup_app, app), 16f))
            addView(timing)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(dp(20), dp(20), dp(20), dp(20) + bars.bottom)
                insets
            }
        }
        // The strip above the sheet leaves room for its shadow, which a window would otherwise cut off.
        val root = FrameLayout(ui).apply {
            setPadding(0, dp(SHADOW_DP), 0, 0)
            clipToPadding = false
            addView(sheet)
            setOnTouchListener { view, touch ->
                if (touch.actionMasked == MotionEvent.ACTION_OUTSIDE) hide()
                if (touch.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                true
            }
            setOnClickListener { hide() }
        }
        // Not focusable: the reading app keeps its selection and its own menu.
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            fitInsetsTypes = 0
        }
        getSystemService(WindowManager::class.java).addView(root, params)
        popup = root
        root.viewTreeObserver.registerFrameCommitCallback {
            val ms = SystemClock.uptimeMillis() - eventTime
            root.post { timing.text = ui.getString(R.string.popup_since_selection, ms) }
        }
    }

    private fun hide() {
        popup?.let { getSystemService(WindowManager::class.java).removeViewImmediate(it) }
        popup = null
    }

    internal companion object {
        @Volatile
        var running = false
            private set

        private const val SETTLE_MS = 120L
        private const val MAX_SELECTION = 200
        private const val SHADOW_DP = 24
    }
}
