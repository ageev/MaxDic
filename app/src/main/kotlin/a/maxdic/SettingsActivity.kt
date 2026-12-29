package a.maxdic

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** Dictionaries, the popup on selection and the language, in groups of rows. */
class SettingsActivity : Activity() {

    private lateinit var content: LinearLayout
    private var offers: List<Offer> = emptyList()

    /** What is being loaded now: a file of the catalog, or an empty string for the list itself. */
    private var loading: String? = null
    private var progress: TextView? = null

    private lateinit var serviceSwitch: Switch
    private lateinit var serviceState: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.back, R.string.button_back) { finish() }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(label(getString(R.string.settings_title), 24f, bold = true).apply { padDp(4, 0) })
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            addView(content)
        }
        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                header.setPadding(dp(8) + bars.left, dp(12) + bars.top, dp(16) + bars.right, dp(4))
                scroll.setPadding(dp(16) + bars.left, 0, dp(16) + bars.right, dp(24) + bars.bottom)
                insets
            }
        }
        setContentView(screen)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        // A shortcut turns the service on or off while this screen stays open.
        SelectionService.onStateChanged = ::showServiceState
    }

    override fun onPause() {
        super.onPause()
        SelectionService.onStateChanged = null
    }

    private fun showServiceState() {
        serviceSwitch.isChecked = SelectionService.running
        serviceState.setText(if (SelectionService.running) R.string.service_on else R.string.service_off)
    }

    private fun refresh() {
        content.removeAllViews()
        progress = null
        showDictionaries()

        group(R.string.group_reading, R.string.service_hint) {
            // Only the system can turn the service on or off, so the switch just shows its state.
            serviceSwitch = Switch(context).apply {
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            serviceState = label("", 14f, R.color.muted)
            row(getString(R.string.service_title), serviceState, serviceSwitch) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            showServiceState()
        }

        group(R.string.group_app) {
            row(getString(R.string.language_title), languageNames()[chosenLanguage()]) { chooseLanguage() }
            val version = packageManager.getPackageInfo(packageName, 0).versionName
            row(getString(R.string.version, version), getString(R.string.source_code)) { openSourceCode() }
        }
    }

    private fun openSourceCode() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_CODE)))
        } catch (_: ActivityNotFoundException) {
            // No browser: there is nothing to show.
        }
    }

    private fun showDictionaries() {
        val installed = Dictionaries.all(this)
        val updates = installed.associateWith { old -> offers.find { old.samePair(it) && it.built > old.built } }
        group(R.string.dictionaries_title) {
            for ((dictionary, update) in updates) {
                val name = pairName(dictionary.source, dictionary.target)
                row(name, entryCount(dictionary.entries), update?.let { pill(it, R.string.button_update) }) { showDetails(dictionary) }
            }
            if (installed.isEmpty()) row(getString(R.string.none_installed))
        }

        val fresh = offers.filter { offer -> installed.none { it.samePair(offer) } }
        group(R.string.catalog_title, R.string.catalog_hint) {
            for (offer in fresh) {
                val size = Formatter.formatShortFileSize(context, offer.size)
                val line = getString(R.string.offer_line, entryCount(offer.entries), size)
                row(pairName(offer.source, offer.target), line, pill(offer, R.string.button_download))
            }
            when {
                loading == "" -> row(getString(R.string.catalog_loading))
                offers.isEmpty() -> row(getString(R.string.button_catalog), getString(R.string.catalog_source)) { loadCatalog() }
                fresh.isEmpty() -> row(getString(if (updates.values.any { it != null }) R.string.catalog_updates else R.string.catalog_empty))
            }
            row(getString(R.string.button_add), getString(R.string.file_kind)) { chooseFile() }
        }
    }

    private fun Dictionary.samePair(offer: Offer) = source == offer.source && target == offer.target

    private fun entryCount(entries: Int) = resources.getQuantityString(R.plurals.entries, entries, entries)

    /** The button at the end of a row. While the file loads, it shows how much is done. */
    private fun pill(offer: Offer, title: Int): View {
        val busy = loading == offer.file
        val text = if (busy) getString(R.string.download_progress, 0) else getString(title)
        return label(text, 15f, R.color.der, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(40)
            padDp(16, 0)
            background = RippleDrawable(ColorStateList.valueOf(getColor(R.color.line)), roundedBackground(R.color.bg, 20), null)
            if (busy) {
                progress = this
            } else {
                isEnabled = loading == null
                alpha = if (isEnabled) 1f else 0.5f
                setOnClickListener { download(offer) }
            }
        }
    }

    /** A title, rows on a common background and an optional explanation under them. */
    private fun group(title: Int, hint: Int? = null, rows: LinearLayout.() -> Unit) {
        content.addView(label(getString(title), 14f, R.color.muted, bold = true).apply { padDp(16, 0) }.topDp(20))
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(R.color.chip, 24)
            clipToOutline = true
            rows()
        }
        content.addView(card.topDp(8))
        if (hint != null) content.addView(label(getString(hint), 13f, R.color.muted).apply { padDp(16, 0) }.topDp(8))
    }

    private fun LinearLayout.row(title: String, detail: String? = null, end: View? = null, action: (() -> Unit)? = null): Unit =
        row(title, detail?.let { label(it, 14f, R.color.muted) }, end, action)

    private fun LinearLayout.row(title: String, detail: TextView?, end: View?, action: (() -> Unit)?) {
        if (childCount > 0) {
            val line = View(context).apply { setBackgroundColor(getColor(R.color.divider)) }
            val size = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1))
            addView(line, size.apply { setMargins(dp(16), 0, dp(16), 0) })
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 17f))
            if (detail != null) addView(detail.topDp(2))
        }
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            padDp(16, 10)
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (end != null) {
                val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
                addView(end, LinearLayout.LayoutParams(wrap, wrap).apply { marginStart = dp(12) })
            }
            if (action != null) {
                background = RippleDrawable(ColorStateList.valueOf(getColor(R.color.line)), null, ColorDrawable(Color.WHITE))
                setOnClickListener { action() }
            }
        }
        addView(row)
    }

    /** Removal is here and not in the list, where it would be easy to hit by accident. */
    private fun showDetails(dictionary: Dictionary) {
        AlertDialog.Builder(this)
            .setTitle(pairName(dictionary.source, dictionary.target))
            .setMessage(getString(R.string.data_license, dictionary.attribution, dictionary.license))
            .setPositiveButton(R.string.button_close, null)
            .setNeutralButton(R.string.button_remove) { _, _ -> confirmRemoval(dictionary) }
            .show()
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
        const val SOURCE_CODE = "https://github.com/ageev/MaxDic"
        val LANGUAGE_TAGS = listOf("", "en", "ru")
    }
}
