package a.maxdic

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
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
import android.widget.LinearLayout
import java.util.concurrent.Executors

/** Recent selection events, for the report. Lives in memory only. */
internal object SelectionLog {
    @Volatile
    var running = false
    private val recent = ArrayDeque<String>()

    @Synchronized
    fun add(line: String) {
        if (recent.size == LIMIT) recent.removeFirst()
        recent.addLast(line)
    }

    @Synchronized
    fun lines(): List<String> = recent.toList()

    private const val LIMIT = 20
}

/** Shows the popup as soon as a word is selected, without going through the selection menu. */
class SelectionService : AccessibilityService() {

    private class Found(val text: String, val how: String)

    private val main = Handler(Looper.getMainLooper())

    // Reading another app's nodes blocks on that app, so it stays off the main thread.
    private val reader = Executors.newSingleThreadExecutor()
    private var generation = 0
    private var popup: View? = null

    override fun onServiceConnected() {
        SelectionLog.running = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        SelectionLog.running = false
        generation++
        main.removeCallbacksAndMessages(null)
        hide()
        return false
    }

    override fun onDestroy() {
        reader.shutdownNow()
        super.onDestroy()
    }

    override fun onInterrupt() = hide()

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.isPassword) return
        val selected = event.selectedText()
        val source = event.source
        val app = event.packageName?.toString() ?: "?"
        val kind = if (event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) "длинный тап" else "выделение"
        val range = "${event.fromIndex}..${event.toIndex}"
        val at = event.eventTime

        // Dragging a handle sends a stream of events: only the last one matters.
        val current = ++generation
        main.removeCallbacksAndMessages(null)
        main.postDelayed({
            reader.execute {
                if (source?.isEditable == true || source?.isPassword == true) return@execute
                val found = selected?.let { Found(it, "событие") } ?: source?.let(::fromNode) ?: fromScreen()
                SelectionLog.add("$app, $kind $range: ${found?.let { "${it.text.take(40)} (${it.how})" } ?: "слова нет"}")
                if (found != null) main.post { if (current == generation) show(found, app, at) }
            }
        }, SETTLE_MS)
    }

    private fun AccessibilityEvent.selectedText(): String? {
        if (eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return null
        return text.firstNotNullOfOrNull { it?.slice(fromIndex, toIndex) }
    }

    private fun fromNode(node: AccessibilityNodeInfo): Found? {
        if (node.isPassword || node.isEditable) return null
        node.text?.slice(node.textSelectionStart, node.textSelectionEnd)?.let { return Found(it, "узел") }
        // Browsers may report a selection only on the page root, as positions inside other nodes.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return null
        val selection = node.selection ?: return null
        val start = selection.start?.node ?: return null
        if (start != selection.end?.node) return null
        return start.text?.slice(selection.start.offset, selection.end.offset)?.let { Found(it, "страница") }
    }

    private fun fromScreen(): Found? {
        val queue = ArrayDeque(listOfNotNull(rootInActiveWindow))
        val deadline = SystemClock.uptimeMillis() + SCAN_MS
        while (queue.isNotEmpty() && SystemClock.uptimeMillis() < deadline) {
            val node = queue.removeFirst()
            fromNode(node)?.let { return Found(it.text, "${it.how}, обход экрана") }
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
        return null
    }

    private fun CharSequence.slice(a: Int, b: Int): String? {
        val from = minOf(a, b)
        val to = maxOf(a, b)
        if (from < 0 || to > length || to - from > MAX_SELECTION) return null
        return substring(from, to).trim().ifEmpty { null }
    }

    private fun show(found: Found, app: String, eventTime: Long) {
        hide()
        val timing = label("", 14f, R.color.muted)
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBackground()
            padDp(20, 20)
            addView(label(found.text, 28f, bold = true))
            addView(label("Вход: сразу по выделению (${found.how})", 16f))
            addView(label("Откуда: $app", 16f))
            addView(timing)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(dp(20), dp(20), dp(20), dp(20) + bars.bottom)
                insets
            }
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
        getSystemService(WindowManager::class.java).addView(sheet, params)
        popup = sheet
        sheet.viewTreeObserver.registerFrameCommitCallback {
            val ms = SystemClock.uptimeMillis() - eventTime
            sheet.post { timing.text = "от выделения до карточки: $ms мс" }
        }
    }

    private fun hide() {
        popup?.let { getSystemService(WindowManager::class.java).removeViewImmediate(it) }
        popup = null
    }

    private companion object {
        const val SETTLE_MS = 120L
        const val SCAN_MS = 400L
        const val MAX_SELECTION = 200
    }
}
