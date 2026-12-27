package a.maxdic

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.text.Normalizer

/** What the dictionaries say about [word]. Never empty. */
internal class Found(val word: String, val hits: List<Hit>)

internal class Hit(val dictionary: Dictionary, val entries: List<Entry>)

/** What the search shows: a list and the article of its best word. */
internal class Results(
    val hits: List<Hit>,
    val best: Found?,
    /** Nothing matches, so these are words that look alike. */
    val similar: Boolean,
    /** A Russian word was typed, but some dictionaries are too old for that. */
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

    /** The whole selection if it is an entry of its own, otherwise its first word. */
    @Synchronized
    fun find(context: Context, selection: String): Found? {
        val whole = Normalizer.normalize(selection, Normalizer.Form.NFC).trim { !it.isLetterOrDigit() }
        val words = listOf(whole.takeIf { it.length <= MAX_PHRASE }, firstWord(whole))
        return words.filterNotNull().filter { it.isNotEmpty() }.distinct().firstNotNullOfOrNull { word ->
            opened(context).values
                .map { Hit(it, if (Russian.isRussian(word)) it.translate(word, MAX_TRANSLATIONS) else it.lookup(word)) }
                .filter { it.entries.isNotEmpty() }
                .ifEmpty { null }
                ?.let { Found(word, it) }
        }
    }

    /** Words for what was typed so far, in both directions. May take a while, so call it off the main thread. */
    @Synchronized
    fun search(context: Context, text: String): Results {
        val dictionaries = opened(context).values
        val russian = Russian.isRussian(text)
        val exact = dictionaries.associateWith { if (russian) it.translate(text, MAX_SUGGESTIONS) else it.lookup(text) }
        val hits = exact.map { (dictionary, entries) ->
            val longer = if (russian) {
                dictionary.suggestTranslations(text, MAX_SUGGESTIONS)
            } else {
                dictionary.suggest(text, MAX_SUGGESTIONS)
            }
            hit(dictionary, entries + longer)
        }.filter { it.entries.isNotEmpty() }
        val similar = hits.isEmpty()
        val shown = if (similar) {
            dictionaries.map { hit(it, it.similar(text, MAX_SUGGESTIONS)) }.filter { it.entries.isNotEmpty() }
        } else {
            // The language that has the word itself goes first, then the one where it is more common.
            hits.sortedWith(compareBy({ exact.getValue(it.dictionary).isEmpty() }, { if (russian) 0 else -it.entries[0].frequency }))
        }
        return Results(
            hits = shown,
            best = shown.firstOrNull()?.let { article(context, it.dictionary, it.entries[0].lemma) },
            similar = similar,
            outdated = russian && dictionaries.any { !it.reversible && it.target == "ru" },
        )
    }

    private fun hit(dictionary: Dictionary, entries: List<Entry>) =
        Hit(dictionary, entries.distinctBy(Entry::lemma).take(MAX_SUGGESTIONS))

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

    /** Full articles for a Russian word in the popup. */
    private const val MAX_TRANSLATIONS = 3
}
