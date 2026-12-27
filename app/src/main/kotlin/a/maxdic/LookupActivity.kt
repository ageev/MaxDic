package a.maxdic

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout

/** Card over the reading app. Never returns a result, so the source text stays untouched. */
class LookupActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply {
            setOnClickListener { finish() }
            addView(
                card(selectedText()),
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                ),
            )
        }
        setContentView(root)
    }

    private fun selectedText(): String {
        val extra = if (intent.action == Intent.ACTION_PROCESS_TEXT) Intent.EXTRA_PROCESS_TEXT else Intent.EXTRA_TEXT
        return intent.getCharSequenceExtra(extra)?.toString().orEmpty().trim()
    }

    private fun card(text: String): View {
        if (Dictionaries.all(this).isEmpty()) {
            return sheet(SheetActions(close = ::finish)) {
                addView(label(getString(R.string.no_dictionaries), 17f).topDp(6))
                addView(
                    button(getString(R.string.button_add)) {
                        startActivity(MainActivity.intent(context))
                        finish()
                    }.topDp(10),
                )
            }
        }
        val found = Dictionaries.find(this, text) ?: return sheet(SheetActions(close = ::finish)) {
            addView(label(firstWord(text).take(MAX_SHOWN), 30f, bold = true).topDp(6))
            addView(label(getString(R.string.not_found), 17f, R.color.muted).topDp(6))
        }
        val open = {
            startActivity(MainActivity.intent(this, found.word))
            finish()
        }
        return sheet(SheetActions(open, ::finish)) { addArticles(found) }
    }

    private companion object {
        const val MAX_SHOWN = 60
    }
}
