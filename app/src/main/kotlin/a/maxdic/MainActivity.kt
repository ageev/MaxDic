package a.maxdic

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/** Search. Everything else is behind the menu button. */
class MainActivity : Activity() {

    private lateinit var search: EditText
    private lateinit var content: LinearLayout

    /** The word whose full article is open. Typing anything else goes back to the list. */
    private var opened: String? = null

    /** What was typed before a result was tapped. */
    private var typed: String? = null
    private val backToList = OnBackInvokedCallback { typed?.let(search::setText) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        search = EditText(this).apply {
            // A fixed id lets the system keep the text when the activity restarts.
            id = android.R.id.edit
            hint = getString(R.string.search_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) = refresh()
            })
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleBar())
            addView(search.topDp(8))
            addView(content)
        }
        val scroll = ScrollView(this).apply {
            addView(column)
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
                )
                column.setPadding(dp(20) + bars.left, dp(20) + bars.top, dp(20) + bars.right, dp(20) + bars.bottom)
                insets
            }
        }
        setContentView(scroll)
        if (savedInstanceState == null) openFrom(intent) else opened = savedInstanceState.getString(WORD)
    }

    private fun titleBar() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        val title = label(getString(R.string.app_name), 26f, bold = true)
        addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val menu = ImageButton(context).apply {
            setImageResource(R.drawable.settings)
            contentDescription = getString(R.string.settings_title)
            background = RippleDrawable(ColorStateList.valueOf(getColor(R.color.line)), null, null)
            setOnClickListener { openSettings() }
        }
        addView(menu, LinearLayout.LayoutParams(dp(48), dp(48)))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(WORD, opened)
    }

    private fun openFrom(intent: Intent) {
        val word = intent.getStringExtra(WORD)
        if (word != null) {
            open(word)
        } else if (search.text.isEmpty() && Dictionaries.all(this).isNotEmpty()) {
            search.requestFocus()
            window.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            )
        }
    }

    private fun open(word: String) {
        opened = word
        search.setText(word)
        search.setSelection(search.length())
        search.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        content.removeAllViews()
        val text = search.text.toString().trim()
        if (text != opened) {
            opened = null
            typed = null
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backToList)
        }
        val found = opened?.let { Dictionaries.find(this, it) }
        when {
            text.isEmpty() -> showEmpty()
            found != null -> content.addArticles(found)
            else -> showResults(text)
        }
    }

    private fun showResults(text: String) {
        val dictionaries = Dictionaries.all(this).size
        val hits = Dictionaries.search(this, text)
        if (hits.isEmpty()) {
            val message = if (dictionaries == 0) R.string.no_dictionaries else R.string.not_found
            content.addView(label(getString(message), 17f, R.color.muted).topDp(16))
        }
        for (hit in hits) {
            if (dictionaries > 1) content.addView(label(pairName(hit.dictionary.source, hit.dictionary.target), 14f, R.color.muted).topDp(16))
            for (entry in hit.entries) content.addView(result(entry))
        }
    }

    private fun result(entry: Entry) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        padDp(0, 10)
        addView(label(headword(entry.lemma, entry.gender), 19f, bold = true))
        addView(
            label(entry.senses.joinToString("; "), 15f, R.color.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        setOnClickListener {
            val before = search.text.toString()
            open(entry.lemma)
            typed = before
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backToList)
        }
    }

    private fun showEmpty() {
        if (Dictionaries.all(this).isNotEmpty()) return
        content.addView(label(getString(R.string.no_dictionaries), 17f, R.color.muted).topDp(16))
        content.addView(button(getString(R.string.button_get)) { openSettings() }.topDp(8))
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    internal companion object {
        private const val WORD = "word"

        /** Opens the app, with the full article of [word] if there is one. */
        fun intent(context: Context, word: String? = null): Intent =
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(WORD, word)
    }
}
