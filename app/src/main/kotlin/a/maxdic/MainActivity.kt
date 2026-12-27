package a.maxdic

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.provider.Settings
import android.view.WindowInsets
import android.view.textclassifier.TextClassification
import android.view.textclassifier.TextClassificationManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

/** Shows what this phone does with the selection menu, as text that can be copied and sent. */
class MainActivity : Activity() {

    private lateinit var report: TextView
    private lateinit var language: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        language = button("") { chooseLanguage() }
        report = label("", 14f).apply { setTextIsSelectable(true) }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(getString(R.string.main_title), 26f, bold = true))
            addView(label(getString(R.string.main_hint), 16f, R.color.muted))
            addView(
                label(getString(R.string.sample), 21f).apply {
                    setTextIsSelectable(true)
                    textLocales = LocaleList.forLanguageTags("de")
                    setBackgroundColor(getColor(R.color.chip))
                    padDp(16, 16)
                },
            )
            addView(language)
            addView(button(getString(R.string.button_service)) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(button(getString(R.string.button_refresh)) { refresh() })
            addView(button(getString(R.string.button_copy)) { copyReport() })
            addView(button(getString(R.string.button_translator)) { openTranslatorSettings() })
            addView(report)
        }
        val scroll = ScrollView(this).apply {
            addView(column)
            setOnApplyWindowInsetsListener { _, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                column.setPadding(dp(20), dp(20) + bars.top, dp(20), dp(20) + bars.bottom)
                insets
            }
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        showLanguage()
        refresh()
    }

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

    private fun showLanguage() {
        language.text = getString(R.string.button_language, languageNames()[chosenLanguage()])
    }

    private fun chooseLanguage() {
        AlertDialog.Builder(this)
            .setTitle(R.string.language_title)
            .setSingleChoiceItems(languageNames(), chosenLanguage()) { dialog, which ->
                dialog.dismiss()
                getSystemService(LocaleManager::class.java).applicationLocales =
                    LocaleList.forLanguageTags(LANGUAGE_TAGS[which])
                // The activity restarts only if the language on screen changes.
                showLanguage()
            }
            .show()
    }

    private fun refresh() {
        // Text classification must not run on the main thread.
        thread {
            val text = buildReport()
            runOnUiThread { report.text = text }
        }
    }

    private fun buildReport(): String = buildString {
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.DISPLAY})")
        appendLine(getString(R.string.report_languages, resources.configuration.locales.toLanguageTags()))
        appendLine()
        appendLine(getString(if (SelectionLog.running) R.string.report_service_on else R.string.report_service_off))
        SelectionLog.lines().forEach { appendLine("- ${it(this@MainActivity)}") }
        appendLine()
        appendLine(getString(R.string.report_menu))
        handlers(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")).forEachIndexed { i, app ->
            appendLine("${i + 1}. ${describe(app)}")
        }
        appendLine()
        appendLine(getString(R.string.report_translators))
        val translate = Intent(Intent.ACTION_TRANSLATE)
        handlers(translate).forEach { appendLine("- ${describe(it)}") }
        appendLine(defaultTranslator()?.let { getString(R.string.report_default, it) } ?: getString(R.string.report_default_none))
        appendLine()
        appendLine(getString(R.string.report_suggestions))
        for (sample in listOf("Träumen", "hob", getString(R.string.sample))) {
            appendLine("- ${sample.take(24)}: ${systemActions(sample)}")
        }
    }

    private fun handlers(intent: Intent): List<ResolveInfo> =
        packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))

    private fun describe(app: ResolveInfo): String {
        val info = app.activityInfo
        val system = info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
        return getString(
            if (system) R.string.report_app_system else R.string.report_app,
            app.loadLabel(packageManager),
            info.packageName,
        )
    }

    /** Null when nothing is chosen: then the system would show its own chooser, which is not among the handlers. */
    private fun defaultTranslator(): String? {
        val intent = Intent(Intent.ACTION_TRANSLATE)
        val chosen = packageManager.resolveActivity(
            intent,
            PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
        )?.activityInfo?.packageName
        return chosen?.takeIf { name -> handlers(intent).any { it.activityInfo.packageName == name } }
    }

    private fun systemActions(text: String): String = runCatching {
        val classifier = getSystemService(TextClassificationManager::class.java).textClassifier
        val request = TextClassification.Request.Builder(text, 0, text.length)
            .setDefaultLocales(resources.configuration.locales)
            .build()
        classifier.classifyText(request).actions
            .joinToString { "${it.title} [${it.actionIntent.creatorPackage}]" }
            .ifEmpty { getString(R.string.report_nothing) }
    }.getOrElse { getString(R.string.report_error, it) }

    private fun copyReport() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("MaxDic", report.text))
    }

    private fun openTranslatorSettings() {
        val name = defaultTranslator() ?: packageName
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", name, null)))
    }

    private fun button(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        setOnClickListener { action() }
    }

    private companion object {
        val LANGUAGE_TAGS = listOf("", "en", "ru")
    }
}
