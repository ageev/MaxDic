package a.maxdic

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.text.Normalizer

/** What the dictionaries say about [word]. Never empty. */
internal class Found(val word: String, val hits: List<Hit>)

internal class Hit(val dictionary: Dictionary, val entries: List<Entry>)

/** What the search shows: a list and the article of its first word. */
internal class Results(
    val entries: List<Entry>,
    val best: Found?,
    /** Nothing matches, so these are words that look alike. */
    val similar: Boolean,
    /** A word of the target language was typed, but the dictionary is too old for that. */
    val outdated: Boolean,
)

/** Installed dictionaries. Each file is opened once per process. */
internal object Dictionaries {

    private var open: MutableMap<String, Dictionary>? = null

    /** The same as [open], for reading without the lock: a slow search must not hold up typing. */
    @Volatile
    private var list: List<Dictionary>? = null

    fun all(context: Context): List<Dictionary> = list ?: synchronized(this) {
        opened(context).values.toList().also { list = it }
    }

    /**
     * The whole selection if it is an entry of its own, otherwise its first word.
     * With [both] it may also be a word of the target language, if no dictionary has it as a source word.
     */
    @Synchronized
    fun find(context: Context, selection: String, both: Boolean = true): Found? {
        val whole = Normalizer.normalize(selection, Normalizer.Form.NFC).trim { !it.isLetterOrDigit() }
        val words = listOf(whole.takeIf { it.length <= MAX_PHRASE }, firstWord(whole))
        return words.filterNotNull().filter { it.isNotEmpty() }.distinct().firstNotNullOfOrNull { word ->
            hits(context) { it.lookup(word) }
                .ifEmpty { if (both) hits(context) { it.translate(word, MAX_TRANSLATIONS) } else emptyList() }
                .ifEmpty { null }
                ?.let { Found(word, it) }
        }
    }

    private fun hits(context: Context, entries: (Dictionary) -> List<Entry>): List<Hit> =
        opened(context).values.map { Hit(it, entries(it)) }.filter { it.entries.isNotEmpty() }

    /**
     * Words for what was typed so far, in both directions. May take a while, so call it off the main thread.
     * Null if the dictionary was removed or replaced in the meantime.
     */
    @Synchronized
    fun search(context: Context, dictionary: Dictionary, text: String): Results? {
        if (dictionary !in opened(context).values) return null
        // Words of the target language may take half of the list if the text can be in either language.
        val target = dictionary.isTarget(text)
        val limit = if (target || dictionary.target == "ru") MAX_SUGGESTIONS else MAX_SUGGESTIONS / 2
        val back = target || dictionary.target != "ru"
        fun both(source: (String, Int) -> List<Entry>, translations: (String, Int) -> List<Entry>) =
            (if (target) emptyList() else source(text, limit)) + if (back) translations(text, limit) else emptyList()

        val exact = both({ word, _ -> dictionary.lookup(word) }, dictionary::translate)
        // Missing accents are a safer guess than a longer word with the same beginning.
        val accented = if (exact.isEmpty() && back) dictionary.accentedTranslations(text, limit) else emptyList()
        val matches = exact + accented + both(dictionary::suggest, dictionary::suggestTranslations)
        val entries = matches
            .ifEmpty { both(dictionary::similar, dictionary::similarTranslations) }
            .distinctBy(Entry::lemma)
            .take(MAX_SUGGESTIONS)
        return Results(
            entries = entries,
            best = entries.firstOrNull()?.let { article(context, dictionary, it.lemma) },
            similar = matches.isEmpty(),
            outdated = target && !dictionary.reversible,
        )
    }

    /** Null if the dictionary was removed or replaced after the search. */
    @Synchronized
    fun article(context: Context, dictionary: Dictionary, lemma: String): Found? {
        if (dictionary !in opened(context).values) return null
        return Found(lemma, listOf(Hit(dictionary, dictionary.article(lemma))))
    }

    /** Copies and checks the file, so call it off the main thread. False if it is not a dictionary. */
    fun install(context: Context, uri: Uri): Boolean {
        return install(context) { draft ->
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No data")
            input.use { from -> draft.outputStream().use { from.copyTo(it) } }
        }
    }

    /** [fill] writes the dictionary into the file it gets. A broken one never replaces a working one. */
    fun install(context: Context, fill: (File) -> Unit): Boolean {
        val draft = File.createTempFile("import", ".tmp", context.cacheDir)
        try {
            fill(draft)
            val name = Dictionary(draft).use { fileName(it) }
            synchronized(this) {
                val dictionaries = opened(context)
                list = null
                dictionaries.remove(name)?.close()
                val file = File(folder(context), name)
                val moved = draft.renameTo(file)
                // Also brings back the old version if the move failed.
                if (file.exists()) dictionaries[name] = Dictionary(file)
                return moved
            }
        } catch (_: IOException) {
            return false
        } catch (_: RuntimeException) {
            // Not a database, a different one, or the file provider refused.
            return false
        } finally {
            draft.delete()
        }
    }

    @Synchronized
    fun remove(context: Context, dictionary: Dictionary) {
        val name = fileName(dictionary)
        list = null
        opened(context).remove(name)?.close()
        File(folder(context), name).delete()
    }

    private fun opened(context: Context): MutableMap<String, Dictionary> = open ?: run {
        val files = folder(context).listFiles { file -> file.extension == "db" }.orEmpty()
        val found = sortedMapOf<String, Dictionary>()
        for (file in files) runCatching { Dictionary(file) }.onSuccess { found[file.name] = it }
        found.also { open = it }
    }

    private fun folder(context: Context) = File(context.filesDir, "dictionaries").apply { mkdirs() }

    private fun fileName(dictionary: Dictionary) = "${dictionary.source}-${dictionary.target}.db"

    private const val MAX_PHRASE = 60
    private const val MAX_SUGGESTIONS = 30

    /** Full articles for a word of the target language in the popup. */
    private const val MAX_TRANSLATIONS = 3
}
