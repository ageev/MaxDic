package a.maxdic

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Card over the reading app. Never returns a result, so the source text stays untouched. */
class LookupActivity : Activity() {

    private var opening = false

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
        val found = Dictionaries.find(this, text) ?: return expandable(firstWord(text).take(MAX_SHOWN)) {
            addView(label(firstWord(text).take(MAX_SHOWN), 30f, bold = true).topDp(6))
            addView(label(getString(R.string.not_found), 17f, R.color.muted).topDp(6))
        }
        return expandable(found.word) { addArticles(found) }
    }

    /** A card that grows to the full screen and turns into the app with [word] in the search field. */
    private fun expandable(word: String, content: LinearLayout.() -> Unit): View {
        lateinit var sheet: SheetLayout
        val open = {
            sheet.expand {
                opening = true
                startActivity(MainActivity.intent(this, word, animated = false))
            }
        }
        sheet = sheet(SheetActions(open, ::finish), content)
        return sheet
    }

    /** The full card stays until the app covers it. */
    override fun onStop() {
        super.onStop()
        if (opening) finish()
    }

    private companion object {
        const val MAX_SHOWN = 60
    }
}
