package a.maxdic

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

internal fun Context.label(
    content: CharSequence,
    size: Float,
    color: Int = R.color.ink,
    bold: Boolean = false,
): TextView = TextView(this).apply {
    text = content
    textSize = size
    setTextColor(context.getColor(color))
    if (bold) setTypeface(typeface, Typeface.BOLD)
}

internal fun Context.button(title: String, action: () -> Unit): Button = Button(this).apply {
    text = title
    isAllCaps = false
    setOnClickListener { action() }
}

internal fun View.padDp(horizontal: Int, vertical: Int) {
    val h = context.dp(horizontal)
    val v = context.dp(vertical)
    setPadding(h, v, h, v)
}

/** Space above a view in a vertical column. */
internal fun <T : View> T.topDp(top: Int): T = apply {
    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = context.dp(top) }
}

private val WORD = Regex("""[\p{L}\p{M}\p{N}]+(?:['\u2019-][\p{L}\p{M}\p{N}]+)*""")

/** The first word of a selection, without the punctuation around it. */
internal fun firstWord(selection: String): String = WORD.find(selection)?.value ?: selection

internal const val SHEET_ELEVATION_DP = 16

internal fun Context.sheetBackground() = GradientDrawable().apply {
    val r = dp(28).toFloat()
    cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
    setColor(getColor(R.color.bg))
    setStroke(dp(1), getColor(R.color.line))
}
