package a.maxdic

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.text.format.Formatter
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** Dictionaries, the popup on selection and the language. */
class SettingsActivity : Activity() {

    private lateinit var content: LinearLayout
    private var offers: List<Offer> = emptyList()

    /** What is being loaded now: a file of the catalog, or an empty string for the list itself. */
    private var loading: String? = null
    private var progress: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            addView(content)
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                content.setPadding(dp(20) + bars.left, dp(20) + bars.top, dp(20) + bars.right, dp(20) + bars.bottom)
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
        progress = null
        content.addView(label(getString(R.string.settings_title), 26f, bold = true))
        showDictionaries()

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

    private fun showDictionaries() {
        section(R.string.dictionaries_title)
        val installed = Dictionaries.all(this)
        for (dictionary in installed) showInstalled(dictionary)

        val newer = offers.filter { offer ->
            installed.none { it.source == offer.source && it.target == offer.target && it.built >= offer.built }
        }
        for (offer in newer) showOffer(offer, update = installed.any { it.source == offer.source && it.target == offer.target })

        when {
            loading == "" -> content.addView(label(getString(R.string.catalog_loading), 16f, R.color.muted).topDp(12))
            offers.isEmpty() -> {
                content.addView(button(getString(R.string.button_catalog)) { loadCatalog() }.topDp(12))
                content.addView(label(getString(R.string.catalog_hint), 14f, R.color.muted).topDp(4))
            }
            newer.isEmpty() -> content.addView(label(getString(R.string.catalog_empty), 14f, R.color.muted).topDp(12))
        }
        content.addView(button(getString(R.string.button_add)) { chooseFile() }.topDp(8))
    }

    private fun showInstalled(dictionary: Dictionary) {
        val count = resources.getQuantityString(R.plurals.entries, dictionary.entries, dictionary.entries)
        content.addView(label(pairName(dictionary.source, dictionary.target), 17f).topDp(12))
        content.addView(label(count, 14f, R.color.muted))
        content.addView(
            label(getString(R.string.data_license, dictionary.attribution, dictionary.license), 12f, R.color.muted).topDp(4),
        )
        content.addView(button(getString(R.string.button_remove)) { confirmRemoval(dictionary) }.topDp(4))
    }

    private fun showOffer(offer: Offer, update: Boolean) {
        val count = resources.getQuantityString(R.plurals.entries, offer.entries, offer.entries)
        val size = Formatter.formatShortFileSize(this, offer.size)
        content.addView(label(pairName(offer.source, offer.target), 17f).topDp(12))
        val line = label(getString(R.string.offer_line, count, size), 14f, R.color.muted)
        content.addView(line)
        if (loading == offer.file) {
            progress = line
            line.text = getString(R.string.download_progress, 0)
        } else {
            val title = if (update) R.string.button_update else R.string.button_download
            content.addView(button(getString(title)) { download(offer) }.apply { isEnabled = loading == null }.topDp(4))
        }
    }

    private fun loadCatalog() {
        loading = ""
        refresh()
        thread {
            val loaded = Catalog.load()
            finishLoading(if (loaded == null) R.string.catalog_failed else null) { offers = loaded.orEmpty() }
        }
    }

    private fun download(offer: Offer) {
        loading = offer.file
        refresh()
        thread {
            val installed = Catalog.install(applicationContext, offer) { percent ->
                runOnUiThread { progress?.text = getString(R.string.download_progress, percent) }
            }
            finishLoading(if (installed) R.string.install_done else R.string.download_failed)
        }
    }

    private fun finishLoading(message: Int?, update: () -> Unit = {}) = runOnUiThread {
        loading = null
        update()
        message?.let(::toast)
        if (!isDestroyed) refresh()
    }

    private fun confirmRemoval(dictionary: Dictionary) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.remove_title, pairName(dictionary.source, dictionary.target)))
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
