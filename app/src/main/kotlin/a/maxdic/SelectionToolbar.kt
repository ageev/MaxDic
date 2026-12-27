package a.maxdic

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.LocaleManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.LocaleList
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import java.util.Locale

/** What the service and the popup activity know about each other. They share one process. */
internal object Cards {
    @Volatile
    private var open = 0

    @Volatile
    private var quietSince = Long.MIN_VALUE / 2

    @Volatile
    private var pressedAt = Long.MIN_VALUE / 2

    @Synchronized
    fun opened() {
        open++
    }

    @Synchronized
    fun closed() {
        open--
        quietSince = SystemClock.uptimeMillis()
    }

    fun wordFound() {
        quietSince = SystemClock.uptimeMillis()
    }

    /** The menu comes back when a card closes. Pressing it again right then would loop. */
    fun quiet(): Boolean = open == 0 && SystemClock.uptimeMillis() - quietSince > QUIET_MS

    fun pressing() {
        pressedAt = SystemClock.uptimeMillis()
    }

    fun notPressed() {
        pressedAt = Long.MIN_VALUE / 2
    }

    /** True once after the service pressed the menu item. */
    fun takePressed(): Boolean {
        val pressed = SystemClock.uptimeMillis() - pressedAt < PRESS_MS
        notPressed()
        return pressed
    }

    private const val QUIET_MS = 2_000L
    private const val PRESS_MS = 3_000L
}

/**
 * Some apps never report what is selected, but still show the system selection menu.
 * Pressing the MaxDic item there makes the app hand over the exact text.
 * Everything here reads other apps' nodes, so it runs on the reader thread only.
 */
internal class SelectionToolbar(private val service: AccessibilityService) {

    private var handledWindow = -1

    // The menu is in the language of its app, which may be any of the languages of the phone.
    private val copy = systemStrings("copy")
    private val editing = systemStrings("cut") + systemStrings("paste")
    private val openOverflow = systemStrings("floating_toolbar_open_overflow_description")
    private val closeOverflow = systemStrings("floating_toolbar_close_overflow_description")
    private val ownItem = setOf(service.getString(R.string.app_name))

    fun check() {
        service.clearCache()
        val (id, root) = find() ?: return
        // One attempt for each time the menu appears, also when it is skipped.
        if (id == handledWindow) return
        handledWindow = id
        if (!Cards.quiet()) return

        val app = root.packageName?.toString() ?: "?"
        if (isEditing(root)) return log(app, R.string.toolbar_editing)
        if (press(root)) return log(app, R.string.toolbar_pressed)
        val overflow = root.first { it.isNamed(openOverflow) } ?: return log(app, R.string.toolbar_absent)
        if (!overflow.click()) return log(app, R.string.toolbar_absent)

        var scrolls = 0
        repeat(LOOKS) {
            SystemClock.sleep(PANEL_MS)
            val panel = reload(id) ?: return log(app, R.string.toolbar_absent)
            if (panel.first { it.isNamed(editing) } != null) {
                close(panel)
                return log(app, R.string.toolbar_editing)
            }
            if (press(panel)) return log(app, R.string.toolbar_pressed)
            if (scrolls < MAX_SCROLLS) {
                val list = panel.first { AccessibilityAction.ACTION_SCROLL_FORWARD in it.actionList }
                if (list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) == true) scrolls++
            }
        }
        reload(id)?.let(::close)
        log(app, R.string.toolbar_absent)
    }

    private fun find(): Pair<Int, AccessibilityNodeInfo>? {
        val screen = service.resources.displayMetrics.heightPixels
        val bounds = Rect()
        for (window in service.windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION && window.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            window.getBoundsInScreen(bounds)
            if (window.isActive || window.isFocused || bounds.height() > screen * MAX_HEIGHT) continue
            val root = window.root ?: continue
            if (root.packageName == service.packageName) continue
            // Other small windows may have a Copy button too, so the menu must also hold our item or an overflow button.
            if (root.first { it.isNamed(copy) } == null) continue
            if (root.first { it.isNamed(ownItem) || it.isNamed(openOverflow) } != null) return window.id to root
        }
        return null
    }

    private fun reload(id: Int): AccessibilityNodeInfo? {
        service.clearCache()
        return service.windows.firstOrNull { it.id == id }?.root
    }

    private fun isEditing(toolbar: AccessibilityNodeInfo): Boolean {
        if (toolbar.first { it.isNamed(editing) } != null) return true
        val focused = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return focused.isEditable || focused.isPassword
    }

    private fun press(toolbar: AccessibilityNodeInfo): Boolean {
        val item = toolbar.first { it.isNamed(ownItem) } ?: return false
        Cards.pressing()
        return item.click().also { if (!it) Cards.notPressed() }
    }

    private fun close(toolbar: AccessibilityNodeInfo) {
        toolbar.first { it.isNamed(closeOverflow) }?.click()
    }

    private fun log(app: String, outcome: Int) =
        SelectionLog.add { ui -> ui.getString(R.string.log_toolbar, app, ui.getString(outcome)) }

    private fun AccessibilityNodeInfo.click(): Boolean {
        val target = generateSequence(this) { it.parent }.take(MAX_DEPTH).firstOrNull { it.isClickable }
        return target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun AccessibilityNodeInfo.isNamed(names: Set<String>) =
        isVisibleToUser && (text?.toString() in names || contentDescription?.toString() in names)

    private fun AccessibilityNodeInfo.first(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val queue = ArrayDeque(listOf(this))
        var seen = 0
        while (queue.isNotEmpty() && seen++ < MAX_NODES) {
            val node = queue.removeFirst()
            if (matches(node)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
        }
        return null
    }

    // The overflow descriptions have no public constants.
    @SuppressLint("DiscouragedApi")
    private fun systemStrings(name: String): Set<String> {
        val id = service.resources.getIdentifier(name, "string", "android")
        if (id == 0) return emptySet()
        val phone = service.getSystemService(LocaleManager::class.java).systemLocales
        val locales = (0 until phone.size()).map { phone[it] } + Locale.ENGLISH
        return locales.map { locale ->
            val config = Configuration().apply { setLocales(LocaleList(locale)) }
            service.createConfigurationContext(config).getString(id)
        }.toSet()
    }

    private companion object {
        const val MAX_HEIGHT = 0.4f
        const val MAX_NODES = 200
        const val MAX_DEPTH = 6
        const val MAX_SCROLLS = 2
        const val LOOKS = 4
        const val PANEL_MS = 150L
    }
}
