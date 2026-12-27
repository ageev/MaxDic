package a.maxdic

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.concurrent.Executors

/** Search: the list on top, the article of the best word below. Everything else is behind the menu button. */
class MainActivity : Activity() {

    private lateinit var search: EditText
    private lateinit var list: LinearLayout
    private lateinit var listScroll: ScrollView
    private lateinit var article: LinearLayout
    private lateinit var articleScroll: ScrollView

    /** The word from the popup: its article takes the whole screen until something else is typed. */
    private var opened: String? = null

    /** The row whose article is shown. */
    private var current: View? = null

    /** The dictionaries behind what is on the screen. */
    private var shown: List<Dictionary>? = null

    private val worker = Executors.newSingleThreadExecutor()

    /** Grows with every change of the text, so late results of an older search are dropped. */
    @Volatile
    private var turn = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listScroll = ScrollView(this).apply { addView(list) }
        article = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        articleScroll = ScrollView(this).apply {
            clipToPadding = false
            addView(article)
        }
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
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleBar())
            addView(search.topDp(8))
        }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(listScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(articleScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
                val left = dp(20) + bars.left
                val right = dp(20) + bars.right
                header.setPadding(left, dp(20) + bars.top, right, 0)
                listScroll.setPadding(left, 0, right, 0)
                articleScroll.setPadding(left, dp(10), right, dp(16) + if (keyboard > 0) 0 else bars.bottom)
                setPadding(0, 0, 0, keyboard)
                insets
            }
        }
        setContentView(screen)
        if (savedInstanceState == null) openFrom(intent) else opened = savedInstanceState.getString(WORD)
    }

    override fun onDestroy() {
        turn++
        worker.shutdown()
        super.onDestroy()
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        onShown?.invoke()
        onShown = null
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
        hideKeyboard()
    }

    private fun hideKeyboard() {
        search.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
    }

    override fun onResume() {
        super.onResume()
        // A dictionary may have been added, updated or removed in the settings.
        if (shown != Dictionaries.all(this)) refresh()
    }

    private fun refresh() {
        val now = ++turn
        val dictionaries = Dictionaries.all(this)
        shown = dictionaries
        val text = search.text.toString().trim()
        if (text != opened) opened = null
        val found = opened?.let { Dictionaries.find(this, it) }
        when {
            dictionaries.isEmpty() -> showMissing()
            text.isEmpty() -> clear()
            found != null -> {
                clear()
                showArticle(found)
            }
            else -> worker.execute {
                if (now != turn) return@execute
                val results = Dictionaries.search(this, text)
                runOnUiThread { if (now == turn) show(results, dictionaries.size) }
            }
        }
    }

    private fun clear() {
        current = null
        list.removeAllViews()
        listScroll.visibility = View.GONE
        articleScroll.visibility = View.GONE
    }

    private fun showList() {
        listScroll.visibility = View.VISIBLE
        listScroll.scrollTo(0, 0)
    }

    private fun showArticle(found: Found) {
        article.removeAllViews()
        article.addArticles(found)
        // Below the list the article looks like the popup. Alone it needs no frame.
        articleScroll.background = if (listScroll.visibility == View.VISIBLE) sheetBackground() else null
        articleScroll.visibility = View.VISIBLE
        articleScroll.scrollTo(0, 0)
    }

    private fun show(results: Results, dictionaries: Int) {
        clear()
        showList()
        if (results.outdated) addNote(R.string.dictionary_outdated)
        if (results.hits.isEmpty() && !results.outdated) addNote(R.string.not_found)
        if (results.similar && results.hits.isNotEmpty()) addNote(R.string.similar_words)
        for (hit in results.hits) {
            if (dictionaries > 1) {
                list.addView(label(pairName(hit.dictionary.source, hit.dictionary.target), 14f, R.color.muted).topDp(12))
            }
            for (entry in hit.entries) {
                val row = result(hit.dictionary, entry)
                list.addView(row)
                if (current == null) mark(row)
            }
        }
        results.best?.let(::showArticle)
    }

    private fun addNote(text: Int) = list.addView(label(getString(text), 17f, R.color.muted).topDp(16))

    private fun result(dictionary: Dictionary, entry: Entry): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        padDp(10, 8)
        addView(label(headword(entry.lemma, entry.gender), 19f, bold = true))
        addView(
            label(entry.senses.joinToString("; "), 15f, R.color.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        setOnClickListener {
            hideKeyboard()
            mark(this)
            Dictionaries.article(context, dictionary, entry.lemma)?.let(::showArticle)
        }
    }

    private fun mark(row: View) {
        current?.background = null
        current = row
        row.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(getColor(R.color.chip))
        }
    }

    private fun showMissing() {
        clear()
        showList()
        addNote(R.string.no_dictionaries)
        list.addView(button(getString(R.string.button_get)) { openSettings() }.topDp(8))
    }

    private fun openSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    internal companion object {
        private const val WORD = "word"

        /** Called once, when the app has replaced the card that opened it. */
        var onShown: (() -> Unit)? = null

        /** Opens the app, with the full article of [word] if there is one. A card that fills the screen needs no animation. */
        fun intent(context: Context, word: String? = null, animated: Boolean = true): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if (animated) 0 else Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(WORD, word)
    }
}
