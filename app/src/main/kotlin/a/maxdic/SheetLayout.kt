package a.maxdic

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/** What the gestures of a card do. Without [open] a tap and a swipe up do nothing. */
internal class SheetActions(val open: (() -> Unit)? = null, val close: () -> Unit)

/** The card itself: a tap or a swipe up opens the dictionary, a swipe down closes the card. */
@SuppressLint("ViewConstructor")
internal class SheetLayout(context: Context, private val actions: SheetActions) : LinearLayout(context) {

    /** The part that scrolls. A finger moves the card only where this has nothing left to scroll. */
    var scroller: View? = null

    private val config = ViewConfiguration.get(context)
    private var velocity: VelocityTracker? = null
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var done = false

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> begin(event)
            MotionEvent.ACTION_MOVE -> return startsDrag(event)
            // The text inside takes the touch, so a tap on it ends up here and not in onTouchEvent.
            MotionEvent.ACTION_UP -> if (isTap(event)) performClick()
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Moving the card must not change the measured speed, hence the raw coordinates.
        val raw = MotionEvent.obtain(event).apply { setLocation(event.rawX, event.rawY) }
        velocity?.addMovement(raw)
        raw.recycle()
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging || startsDrag(event)) {
                translationY = (event.rawY - startY).coerceAtLeast(0f)
            }
            MotionEvent.ACTION_UP -> if (dragging) release(event.rawY - startY) else if (isTap(event)) performClick()
            MotionEvent.ACTION_CANCEL -> settle()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        open()
        return true
    }

    override fun onDetachedFromWindow() {
        velocity?.recycle()
        velocity = null
        super.onDetachedFromWindow()
    }

    private fun begin(event: MotionEvent) {
        startX = event.rawX
        startY = event.rawY
        dragging = false
        velocity?.clear()
        if (velocity == null) velocity = VelocityTracker.obtain()
    }

    private fun startsDrag(event: MotionEvent): Boolean {
        val dy = event.rawY - startY
        if (abs(dy) <= config.scaledTouchSlop || abs(dy) <= abs(event.rawX - startX)) return false
        // A finger moving down scrolls the text up, and the other way round.
        dragging = scroller?.canScrollVertically(if (dy > 0) -1 else 1) != true
        return dragging
    }

    private fun isTap(event: MotionEvent) = !dragging &&
        abs(event.rawX - startX) <= config.scaledTouchSlop &&
        abs(event.rawY - startY) <= config.scaledTouchSlop &&
        event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()

    private fun release(dy: Float) {
        val speed = velocity?.run {
            computeCurrentVelocity(1000)
            yVelocity
        } ?: 0f
        val far = context.dp(DISTANCE_DP)
        val fast = config.scaledMinimumFlingVelocity * FLING_FACTOR
        when {
            dy > 0 && (dy > far && speed > -fast || speed > fast) -> close()
            dy < 0 && (-dy > far && speed < fast || speed < -fast) -> open()
            else -> settle()
        }
    }

    private fun settle() {
        dragging = false
        animate().translationY(0f).setDuration(SETTLE_MS)
    }

    private fun open() {
        val open = actions.open
        if (open == null) return settle()
        if (done) return
        done = true
        open()
    }

    private fun close() {
        if (done) return
        done = true
        animate().translationY(height.toFloat()).setDuration(SETTLE_MS).withEndAction(actions.close)
    }

    private companion object {
        const val DISTANCE_DP = 56
        const val FLING_FACTOR = 6
        const val SETTLE_MS = 160L
    }
}
