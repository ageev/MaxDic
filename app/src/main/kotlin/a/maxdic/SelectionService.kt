package a.maxdic

import android.accessibilityservice.AccessibilityService
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.util.concurrent.Executors

/** Text built when it is shown, so that it follows the current interface language. */
internal typealias Message = (Context) -> String

/** Recent selection events, for the report. Lives in memory only. */
internal object SelectionLog {
    @Volatile
    var running = false
    private val recent = ArrayDeque<Message>()

    @Synchronized
    fun add(line: Message) {
        if (recent.size == LIMIT) recent.removeFirst()
        recent.addLast(line)
    }

    @Synchronized
    fun lines(): List<Message> = recent.toList()

    private const val LIMIT = 20
}

/** Shows the popup as soon as a word is selected, without going through the selection menu. */
class SelectionService : AccessibilityService() {

    private class Found(val text: String, val how: Message)

    private val main = Handler(Looper.getMainLooper())

    // Reading another app's nodes blocks on that app, so it stays off the main thread.
    private val reader = Executors.newSingleThreadExecutor()
    private var generation = 0
    private var shown = 0
    private var popup: View? = null
    private lateinit var toolbar: SelectionToolbar
    private val checkToolbar = Runnable { reader.execute { toolbar.check() } }
    private var pending: Runnable? = null

    // A selection across several nodes arrives as one event per node. Main thread only, emptied after every pause.
    private val parts = LinkedHashMap<AccessibilityNodeInfo, String>()
    private var partsWindow = -1

    override fun onServiceConnected() {
        toolbar = SelectionToolbar(this)
        SelectionLog.running = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        SelectionLog.running = false
        shown = ++generation
        main.removeCallbacksAndMessages(null)
        parts.clear()
        hide()
        return false
    }

    override fun onDestroy() {
        reader.shutdownNow()
        super.onDestroy()
    }

    override fun onInterrupt() = hide()

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            // The selection menu is a window of its own. Wait until it stops moving.
            main.removeCallbacks(checkToolbar)
            main.postDelayed(checkToolbar, TOOLBAR_MS)
            return
        }
        if (event.isPassword) return
        val selected = event.selectedText()
        val source = event.source
        val app = event.packageName?.toString() ?: "?"
        val longPress = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        val range = "${event.fromIndex}..${event.toIndex}"
        val at = event.eventTime

        if (event.windowId != partsWindow) parts.clear()
        partsWindow = event.windowId
        if (source != null && event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) {
            if (selected != null) parts[source] = selected else parts.remove(source)
        }

        // Dragging a handle sends a stream of events: only the last one of each node matters.
        val current = ++generation
        pending?.let(main::removeCallbacks)
        val read = Runnable {
            val burst = parts.toList()
            parts.clear()
            reader.execute {
                if (source?.isEditable == true || source?.isPassword == true) return@execute
                // An event may carry only the part that was just added, so the longest answer wins.
                val answers = firstPart(burst)?.let(::listOf)
                    ?: listOfNotNull((selected ?: onlyPart(burst))?.let { Found(it) { ui -> ui.getString(R.string.how_event) } }, source?.let(::fromNode))
                        .ifEmpty { listOfNotNull(fromScreen()) }
                val found = answers.maxByOrNull { it.text.length }
                if (found != null) Cards.wordFound()
                SelectionLog.add { ui ->
                    val seen = answers.joinToString { ui.getString(R.string.log_answer, it.text.take(40), it.how(ui)) }
                        .ifEmpty { ui.getString(R.string.log_no_word) }
                    ui.getString(if (longPress) R.string.log_long_press else R.string.log_selection, app, range, seen)
                }
                // Only a newer word may replace this one: a later event without any text must not cancel it.
                if (found != null) main.post {
                    if (current > shown) {
                        shown = current
                        show(found, app, at)
                    }
                }
            }
        }
        pending = read
        main.postDelayed(read, SETTLE_MS)
    }

    /** The part that comes first in reading order. Null unless the selection spans several nodes. */
    private fun firstPart(burst: List<Pair<AccessibilityNodeInfo, String>>): Found? {
        val usable = burst.filter { (node, text) ->
            !node.isEditable && !node.isPassword && text.any(Char::isLetterOrDigit)
        }
        if (usable.size < 2) return null
        val first = usable.minWith(compareBy({ it.first.bounds().top }, { it.first.bounds().left }))
        return Found(first.second, { it.getString(R.string.how_event_parts, usable.size) })
    }

    /** The selected word when the last event of the burst came from another node and carried no text. */
    private fun onlyPart(burst: List<Pair<AccessibilityNodeInfo, String>>): String? =
        burst.singleOrNull()?.takeIf { (node, _) -> !node.isEditable && !node.isPassword }?.second

    private fun AccessibilityNodeInfo.bounds() = Rect().also { getBoundsInScreen(it) }

    private fun AccessibilityEvent.selectedText(): String? {
        if (eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return null
        return text.firstNotNullOfOrNull { it?.slice(fromIndex, toIndex) }
    }

    private fun fromNode(node: AccessibilityNodeInfo): Found? {
        if (node.isPassword || node.isEditable) return null
        node.text?.slice(node.textSelectionStart, node.textSelectionEnd)?.let { return Found(it) { ui -> ui.getString(R.string.how_node) } }
        // Browsers may report a selection only on the page root, as positions inside other nodes.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return null
        val selection = node.selection ?: return null
        val start = selection.start?.node ?: return null
        val text = start.text ?: return null
        // A selection across several nodes is cut at the end of the first one: only its first word is needed.
        val sameNode = start == selection.end?.node
        val end = if (sameNode) selection.end.offset else minOf(text.length, selection.start.offset + MAX_SELECTION)
        return text.slice(selection.start.offset, end)?.let {
            Found(it) { ui -> ui.getString(if (sameNode) R.string.how_page else R.string.how_page_start) }
        }
    }

    private fun fromScreen(): Found? {
        val queue = ArrayDeque(listOfNotNull(rootInActiveWindow))
        val deadline = SystemClock.uptimeMillis() + SCAN_MS
        while (queue.isNotEmpty() && SystemClock.uptimeMillis() < deadline) {
            val node = queue.removeFirst()
            fromNode(node)?.let { return Found(it.text) { ui -> ui.getString(R.string.how_scan, it.how(ui)) } }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
        return null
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

    private fun show(found: Found, app: String, eventTime: Long) {
        hide()
        val ui = localized()
        val timing = ui.label("", 14f, R.color.muted)
        val sheet = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            background = ui.sheetBackground()
            elevation = dp(SHEET_ELEVATION_DP).toFloat()
            padDp(20, 20)
            val word = firstWord(found.text)
            addView(ui.label(word, 28f, bold = true))
            if (word != found.text) addView(ui.label(ui.getString(R.string.popup_selected, found.text), 16f))
            addView(ui.label(ui.getString(R.string.popup_entry_selection, found.how(ui)), 16f))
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
        Cards.opened()
        root.viewTreeObserver.registerFrameCommitCallback {
            val ms = SystemClock.uptimeMillis() - eventTime
            root.post { timing.text = ui.getString(R.string.popup_since_selection, ms) }
        }
    }

    private fun hide() {
        popup?.let {
            getSystemService(WindowManager::class.java).removeViewImmediate(it)
            Cards.closed()
        }
        popup = null
    }

    private companion object {
        const val SETTLE_MS = 120L
        const val TOOLBAR_MS = 350L
        const val SCAN_MS = 400L
        const val MAX_SELECTION = 200
        const val SHADOW_DP = 24
    }
}
