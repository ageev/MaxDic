package a.maxdic

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import kotlin.concurrent.thread

/** Search, and with an empty search field the dictionaries and settings. */
class MainActivity : Activity() {

    private lateinit var search: EditText
    private lateinit var content: LinearLayout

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
            addView(label(getString(R.string.app_name), 26f, bold = true))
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
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        content.removeAllViews()
        val text = search.text.toString().trim()
        if (text.isEmpty()) showHome() else showResults(text)
    }

    private fun showResults(text: String) {
        val dictionaries = Dictionaries.all(this).size
        val hits = Dictionaries.search(this, text)
        if (hits.isEmpty()) {
            val message = if (dictionaries == 0) R.string.no_dictionaries else R.string.not_found
            content.addView(label(getString(message), 17f, R.color.muted).topDp(16))
        }
        for (hit in hits) {
            if (dictionaries > 1) content.addView(label(pairName(hit.dictionary), 14f, R.color.muted).topDp(16))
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
            startActivity(
                Intent(context, LookupActivity::class.java)
                    .setAction(Intent.ACTION_PROCESS_TEXT)
                    .putExtra(Intent.EXTRA_PROCESS_TEXT, entry.lemma),
            )
        }
    }

    private fun showHome() {
        val dictionaries = Dictionaries.all(this)
        section(R.string.dictionaries_title)
        if (dictionaries.isEmpty()) content.addView(label(getString(R.string.no_dictionaries), 16f).topDp(6))
        for (dictionary in dictionaries) showDictionary(dictionary)
        content.addView(button(getString(R.string.button_add)) { chooseFile() }.topDp(8))

        section(R.string.service_title)
        val state = if (SelectionService.running) R.string.service_on else R.string.service_off
        content.addView(label(getString(state), 16f).topDp(6))
        content.addView(label(getString(R.string.service_hint), 14f, R.color.muted).topDp(4))
        content.addView(
            button(getString(R.string.button_service)) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.topDp(8),
        )

        section(R.string.language_title)
        content.addView(button(languageNames()[chosenLanguage()]) { chooseLanguage() }.topDp(8))
    }

    private fun section(title: Int) = content.addView(label(getString(title), 19f, bold = true).topDp(28))

    private fun showDictionary(dictionary: Dictionary) {
        val count = resources.getQuantityString(R.plurals.entries, dictionary.entries, dictionary.entries)
        content.addView(label(pairName(dictionary), 17f).topDp(10))
        content.addView(label(count, 14f, R.color.muted))
        content.addView(
            label(getString(R.string.data_license, dictionary.attribution, dictionary.license), 12f, R.color.muted).topDp(4),
        )
        content.addView(button(getString(R.string.button_remove)) { confirmRemoval(dictionary) }.topDp(4))
    }

    private fun confirmRemoval(dictionary: Dictionary) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.remove_title, pairName(dictionary)))
            .setMessage(R.string.remove_message)
            .setPositiveButton(R.string.button_remove) { _, _ ->
                Dictionaries.remove(this, dictionary)
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(intent, REQUEST_FILE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == REQUEST_FILE && resultCode == RESULT_OK && uri != null) install(uri)
    }

    private fun install(uri: Uri) {
        toast(R.string.install_started)
        thread {
            val installed = Dictionaries.install(applicationContext, uri)
            runOnUiThread {
                toast(if (installed) R.string.install_done else R.string.install_failed)
                if (!isDestroyed) refresh()
            }
        }
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun languageNames() = arrayOf(
        getString(R.string.language_system),
        getString(R.string.language_english),
        getString(R.string.language_russian),
    )

    /** Position in [LANGUAGE_TAGS]. The system page for app languages may have set the choice too. */
    private fun chosenLanguage(): Int {
        val locales = getSystemService(LocaleManager::class.java).applicationLocales
        return if (locales.isEmpty) 0 else LANGUAGE_TAGS.indexOf(locales[0].language).coerceAtLeast(0)
    }

    private fun chooseLanguage() {
        AlertDialog.Builder(this)
            .setTitle(R.string.language_title)
            .setSingleChoiceItems(languageNames(), chosenLanguage()) { dialog, which ->
                dialog.dismiss()
                getSystemService(LocaleManager::class.java).applicationLocales =
                    LocaleList.forLanguageTags(LANGUAGE_TAGS[which])
                // The activity restarts only if the language on screen changes.
                refresh()
            }
            .show()
    }

    private companion object {
        const val REQUEST_FILE = 1
        val LANGUAGE_TAGS = listOf("", "en", "ru")
    }
}
