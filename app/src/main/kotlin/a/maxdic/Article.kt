package a.maxdic

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Locale

/** The card at the bottom of the screen, the same for every way to look a word up. */
internal fun Context.sheet(actions: SheetActions, content: LinearLayout.() -> Unit): SheetLayout {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        content()
    }
    val handle = View(this).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(2).toFloat()
            setColor(getColor(R.color.line))
        }
    }
    val scroll = LimitedScroll(this).apply { addView(column) }
    return SheetLayout(this, actions).apply {
        scroller = scroll
        orientation = LinearLayout.VERTICAL
        background = sheetBackground()
        elevation = dp(SHEET_ELEVATION_DP).toFloat()
        padDp(20, 10)
        addView(
            handle,
            LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            },
        )
        addView(scroll)
        setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(dp(20) + bars.left, dp(10), dp(20) + bars.right, dp(16) + bars.bottom)
            insets
        }
    }
}

internal fun LinearLayout.addArticles(found: Found) {
    for (hit in found.hits) {
        for ((lemma, entries) in hit.entries.groupBy(Entry::lemma)) addArticle(lemma, entries)
        addText(context.pairName(hit.dictionary.source, hit.dictionary.target), 13f, R.color.muted, top = 14)
    }
}

private fun LinearLayout.addArticle(lemma: String, entries: List<Entry>) {
    val single = entries.size == 1
    addView(context.label(context.headword(lemma, entries.firstNotNullOfOrNull(Entry::gender)), 30f, bold = true).topDp(6))
    val ipa = entries.firstNotNullOfOrNull(Entry::ipa)
    val line = listOfNotNull(ipa, if (single) context.grammar(entries[0]) else null).joinToString(" · ")
    if (line.isNotEmpty()) addText(line, 14f, R.color.muted, top = 2)
    for (entry in entries) {
        if (!single) {
            val label = listOfNotNull(context.partOfSpeech(entry.pos), context.grammar(entry)).joinToString(" · ")
            addText(label, 14f, R.color.muted, top = 12)
        }
        addView(
            context.label(entry.senses.first(), 21f).apply {
                typeface = Typeface.create(Typeface.DEFAULT, SEMIBOLD, false)
            }.topDp(if (single) 10 else 2),
        )
        if (entry.senses.size > 1) addText(entry.senses.drop(1).joinToString("; "), 17f, R.color.ink, top = 4)
        entry.note?.let { addText(it, 14f, R.color.muted, top = 6) }
    }
}

private fun LinearLayout.addText(text: CharSequence, size: Float, color: Int, top: Int) =
    addView(context.label(text, size, color).topDp(top))

/** The word with its article, which is coloured by gender. */
internal fun Context.headword(lemma: String, gender: String?): CharSequence {
    // Other languages have a mark such as "m" instead of an article. It goes to the grammar line.
    if (gender == null || !gender.isArticle()) return lemma
    val text = SpannableStringBuilder("$gender $lemma")
    val color = when (gender) {
        "der" -> R.color.der
        "die" -> R.color.die
        "das" -> R.color.das
        else -> return text
    }
    text.setSpan(ForegroundColorSpan(getColor(color)), 0, gender.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return text
}

private fun String.isArticle() = startsWith("d")

private fun Context.grammar(entry: Entry): String? =
    listOfNotNull(entry.gender?.takeUnless { it.isArticle() }, entry.plural?.let { getString(R.string.plural, it) }, entry.verbForms)
        .joinToString(" · ")
        .ifEmpty { null }

/** For example "German - Russian", in the interface language. */
internal fun Context.pairName(source: String, target: String): String {
    val ui = resources.configuration.locales[0]
    return getString(R.string.pair, languageName(source), Locale.forLanguageTag(target).getDisplayLanguage(ui))
}

/** With a capital letter, in the interface language. */
internal fun Context.languageName(code: String): String {
    val ui = resources.configuration.locales[0]
    return Locale.forLanguageTag(code).getDisplayLanguage(ui).replaceFirstChar { it.titlecase(ui) }
}

private fun Context.partOfSpeech(code: String): String {
    val name = when (code) {
        "noun" -> R.string.pos_noun
        "verb" -> R.string.pos_verb
        "adj" -> R.string.pos_adj
        "adv" -> R.string.pos_adv
        "num" -> R.string.pos_num
        "intj" -> R.string.pos_intj
        "pron" -> R.string.pos_pron
        "prep" -> R.string.pos_prep
        "conj" -> R.string.pos_conj
        "particle" -> R.string.pos_particle
        "det" -> R.string.pos_det
        "postp" -> R.string.pos_postp
        "abbrev" -> R.string.pos_abbrev
        "phrase" -> R.string.pos_phrase
        "name" -> R.string.pos_name
        else -> return code
    }
    return getString(name)
}

/** Takes at most a part of the screen height, the rest scrolls. */
internal class LimitedScroll(context: Context) : ScrollView(context) {

    var share = MAX_SCREEN_SHARE

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = (resources.displayMetrics.heightPixels * share).toInt()
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            limit
        } else {
            minOf(limit, MeasureSpec.getSize(heightMeasureSpec))
        }
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
    }
}

private const val SEMIBOLD = 600
private const val MAX_SCREEN_SHARE = 0.55f
