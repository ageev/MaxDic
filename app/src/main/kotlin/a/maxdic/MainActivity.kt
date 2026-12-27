package a.maxdic

import android.app.Activity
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        report = label("", 14f).apply { setTextIsSelectable(true) }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("MaxDic: проверка меню", 26f, bold = true))
            addView(label("Включи карточку по выделению, потом выдели слово длинным тапом здесь, в браузере и в читалке.", 16f, R.color.muted))
            addView(
                label(SAMPLE, 21f).apply {
                    setTextIsSelectable(true)
                    textLocales = LocaleList.forLanguageTags("de")
                    setBackgroundColor(getColor(R.color.chip))
                    padDp(16, 16)
                },
            )
            addView(button("Включить карточку по выделению") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(button("Обновить отчёт") { refresh() })
            addView(button("Скопировать отчёт") { copyReport() })
            addView(button("Настройки переводчика по умолчанию") { openTranslatorSettings() })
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
        refresh()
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
        appendLine("Языки: ${resources.configuration.locales.toLanguageTags()}")
        appendLine()
        appendLine("Карточка по выделению: ${if (SelectionLog.running) "включена" else "выключена"}")
        SelectionLog.lines().forEach { appendLine("- $it") }
        appendLine()
        appendLine("Пункты меню в порядке системы:")
        handlers(Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")).forEachIndexed { i, app ->
            appendLine("${i + 1}. ${describe(app)}")
        }
        appendLine()
        appendLine("Кто умеет «Перевести»:")
        val translate = Intent(Intent.ACTION_TRANSLATE)
        handlers(translate).forEach { appendLine("- ${describe(it)}") }
        appendLine("По умолчанию: ${defaultTranslator() ?: "не выбран"}")
        appendLine()
        appendLine("Что система предлагает первым:")
        for (sample in listOf("Träumen", "hob", SAMPLE)) {
            appendLine("- ${sample.take(24)}: ${systemActions(sample)}")
        }
    }

    private fun handlers(intent: Intent): List<ResolveInfo> =
        packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))

    private fun describe(app: ResolveInfo): String {
        val info = app.activityInfo
        val system = info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
        return "${app.loadLabel(packageManager)} (${info.packageName}${if (system) ", системное" else ""})"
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
            .ifEmpty { "ничего" }
    }.getOrElse { "ошибка: $it" }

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
        const val SAMPLE = "Als Gregor Samsa eines Morgens aus unruhigen Träumen erwachte, " +
            "fand er sich in seinem Bett zu einem ungeheueren Ungeziefer verwandelt."
    }
}
