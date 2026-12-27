package a.maxdic

import android.content.Context
import android.graphics.Typeface
import android.view.View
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

internal fun View.padDp(horizontal: Int, vertical: Int) {
    val h = context.dp(horizontal)
    val v = context.dp(vertical)
    setPadding(h, v, h, v)
}
