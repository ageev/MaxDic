package a.maxdic

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout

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

        // Dragging a handle sends a stream of events: wait for a pause.
        pending?.let(main::removeCallbacks)
        val read = Runnable {
            val first = parts.values.firstOrNull { it.any(Char::isLetterOrDigit) }
            parts.clear()
            if (first != null) show(first)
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

    // Outside touches are only watched here, and they are never clicks.
    @SuppressLint("ClickableViewAccessibility")
    private fun show(text: String) {
        hide()
        // Without an answer nothing appears: the reader may have selected the text for something else.
        val found = Dictionaries.find(this, text) ?: return
        val ui = localized()
        // The strip above the sheet leaves room for its shadow, which a window would otherwise cut off.
        val root = FrameLayout(ui).apply {
            setPadding(0, dp(SHADOW_DP), 0, 0)
            clipToPadding = false
            val actions = SheetActions(
                open = {
                    hide()
                    startActivity(MainActivity.intent(context, found.word))
                },
                close = ::hide,
            )
            addView(ui.sheet(actions) { addArticles(found) })
            setOnTouchListener { _, touch ->
                if (touch.actionMasked == MotionEvent.ACTION_OUTSIDE) hide()
                false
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
