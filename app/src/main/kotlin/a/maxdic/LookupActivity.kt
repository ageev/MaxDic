package a.maxdic

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Popup sheet over the reading app. Never returns a result, so the source text stays untouched. */
class LookupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val start = SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)

        // The first popup in a process also pays for starting that process.
        val cold = firstLookup && start - Process.getStartElapsedRealtime() < COLD_WINDOW_MS
        firstLookup = false
        val from = if (cold) Process.getStartElapsedRealtime() else start

        val timing = label("", 14f, R.color.muted)
        val sheet = sheet(intent, timing)
        val root = FrameLayout(this).apply {
            setOnClickListener { finish() }
            addView(
                sheet,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                ),
            )
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                sheet.setPadding(dp(20), dp(20), dp(20), dp(20) + bars.bottom)
                insets
            }
        }
        setContentView(root)

        root.viewTreeObserver.registerFrameCommitCallback {
            val ms = SystemClock.elapsedRealtime() - from
            root.post { timing.text = "${if (cold) "холодный старт" else "тёплый старт"}: $ms мс" }
        }
    }

    private fun sheet(intent: Intent, timing: View): LinearLayout {
        val (text, entry) = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) to "пункт MaxDic в меню"
            Intent.ACTION_TRANSLATE ->
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT) to "системное «Перевести»"
            else ->
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT) to "«Поделиться»"
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable().apply {
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(getColor(R.color.bg))
            }
            addView(label(text?.trim()?.take(MAX_SHOWN) ?: "(пусто)", 28f, bold = true))
            addView(label("Вход: $entry", 16f))
            addView(label("Откуда: ${referrer?.host ?: "неизвестно"}", 16f))
            addView(timing)
        }
    }

    private companion object {
        const val COLD_WINDOW_MS = 2_000L
        const val MAX_SHOWN = 200
        var firstLookup = true
    }
}
