package a.maxdic

import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.text.Normalizer
import java.util.Locale

internal class Entry(
    val id: Long,
    val lemma: String,
    val pos: String,
    val gender: String?,
    val plural: String?,
    val verbForms: String?,
    val ipa: String?,
    val note: String?,
    val senses: List<String>,
    /** Zipf frequency of the headword times 100, 0 if unknown. */
    val frequency: Int,
)

/** One dictionary file made by tools/build_db.py. Throws if the file is anything else. */
internal class Dictionary(file: File) : Closeable {

    // The default error handler deletes a damaged file. This one leaves that decision to the user.
    private val db = SQLiteDatabase.openDatabase(
        file.path,
        null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    ) { }

    val source: String
    val target: String
    val entries: Int
    val built: String
    val license: String
    val attribution: String

    /** Files built before 0.11 have no index of translations and no word frequencies. */
    val reversible: Boolean

    private val columns: String
    private val forms: String

    init {
        try {
            require(DatabaseUtils.longForQuery(db, "PRAGMA application_id", null) == APPLICATION_ID)
            require(db.version == VERSION)
            val meta = db.rawQuery("SELECT key, value FROM meta", null).use { rows ->
                buildMap { while (rows.moveToNext()) put(rows.getString(0), rows.getString(1)) }
            }
            source = meta.getValue("source").also { require(CODE.matches(it)) }
            target = meta.getValue("target").also { require(CODE.matches(it)) }
            entries = meta.getValue("entries").toInt()
            built = meta.getValue("built")
            license = meta.getValue("license")
            attribution = meta.getValue("attribution")
            reversible = DatabaseUtils.longForQuery(db, "SELECT count(*) FROM sqlite_master WHERE name = 'reverse'", null) > 0
            columns = "e.id, e.lemma, e.pos, e.gender, e.plural, e.verb_forms, e.ipa, e.note, e.senses, " +
                if (reversible) "e.freq" else "0"
            forms = "SELECT $columns, f.key FROM form f JOIN entry e ON e.id = f.entry"
            // Fails here, not at the first lookup, if a table or a column is missing.
            lookup("a")
        } catch (e: Exception) {
            db.close()
            throw e
        }
    }

    /** Entries for any form of a word. The spelling of [text] decides which entry comes first. */
    fun lookup(text: String): List<Entry> {
        val elided = if (source in ELIDING) ELISION.matchEntire(normalize(text))?.groupValues?.get(1) else null
        return (exact(text) + elided?.let(::exact).orEmpty()).distinctBy(Entry::id)
    }

    /** The article of one headword, spelled exactly so. */
    fun article(lemma: String): List<Entry> = exact(lemma).filter { it.lemma == lemma }

    private fun exact(text: String): List<Entry> {
        val found = entries("$forms WHERE f.key = ? ORDER BY e.id", normalize(text))
        val capital = text.firstOrNull()?.isUpperCase()
        // The sort is stable, so entries stay in dictionary order otherwise.
        return found.sortedWith(
            compareBy(
                { it.lemma != text },
                { !it.lemma.equals(text, ignoreCase = true) },
                { it.lemma.first().isUpperCase() != capital },
                { -it.frequency },
            ),
        )
    }

    /** Entries whose headword starts with [prefix], common words first. */
    fun suggest(prefix: String, limit: Int): List<Entry> {
        val from = normalize(prefix)
        if (from.isEmpty()) return emptyList()
        // One letter matches too many words to sort them by frequency while the user types.
        val order = if (reversible && from.length > 1) "e.freq DESC, f.key, e.id" else "f.key, e.id"
        val query = "$forms WHERE f.key >= ? AND f.key < ? ORDER BY $order LIMIT $MAX_SCAN"
        return db.rawQuery(query, arrayOf(from, from + LAST)).use { rows ->
            val found = LinkedHashMap<Long, Entry>()
            while (found.size < limit && rows.moveToNext()) {
                val entry = rows.entry()
                val headword = normalize(entry.lemma)
                val key = rows.getString(KEY)
                if (key == headword || key == headword.replace("ß", "ss")) found.putIfAbsent(entry.id, entry)
            }
            found.values.toList()
        }
    }

    /** True if only the target language can have this text. Turkish and Polish look the same as the source here. */
    fun isTarget(text: String): Boolean = target == "ru" && Russian.isRussian(text)

    /** Entries for a word or phrase of the target language, the best translation first. */
    fun translate(text: String, limit: Int): List<Entry> =
        if (reversible) translations(targetKey(text), limit, normalizeTarget(text.trim())) else emptyList()

    /** Entries for words of the target language that start with [prefix]. */
    fun suggestTranslations(prefix: String, limit: Int): List<Entry> {
        val from = normalizeTarget(prefix)
        if (!reversible || from.length < MIN_TARGET_PREFIX) return emptyList()
        val best = "SELECT entry, min(rank) AS rank FROM reverse WHERE key >= ? AND key < ? " +
            "GROUP BY entry ORDER BY min(rank), entry LIMIT $limit"
        return entries("SELECT $columns FROM ($best) r JOIN entry e ON e.id = r.entry ORDER BY r.rank, e.id", from, from + LAST)
    }

    private fun normalizeTarget(text: String): String = when (target) {
        "ru" -> Russian.normalize(normalize(text))
        "tr" -> Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(TURKISH)
        else -> normalize(text)
    }

    /** A key of the reverse table: words with one space between them, as stems if they are Russian. Same as in tools/build_db.py. */
    private fun targetKey(text: String): String = TARGET_WORD.findAll(normalizeTarget(text))
        .joinToString(" ") { if (target == "ru") Russian.stem(it.value) else it.value }

    /**
     * The key alone is not enough. Different words can have the same stem, such as друг and другой, so a translation
     * that is exactly [typed] moves up. One word can have two stems, such as ребенок and ребенк, so both are tried.
     */
    private fun translations(key: String, limit: Int, typed: String? = null): List<Entry> {
        val keys = listOf(key) + if (typed == null || target != "ru" || ' ' in key) emptyList() else Russian.otherStems(key)
        val query = "SELECT $columns, r.rank, r.key FROM reverse r JOIN entry e ON e.id = r.entry WHERE r.key IN (" +
            keys.joinToString(",") { "?" } + ")"
        val spellings = setOfNotNull(typed, typed?.takeIf { target == "ru" }?.let(Russian::baseOfNeuter))
        val found = db.rawQuery(query, keys.toTypedArray()).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val entry = rows.entry()
                    val exact = entry.translations().any { it in spellings }
                    add(Translation(entry, rows.getInt(RANK), exact, own = rows.getString(RANK + 1) == key))
                }
            }
        }
        // The dictionary form was typed, so there is no need to guess other stems.
        val known = found.any { it.own && it.exact }
        return found
            .filter { it.own || !known }
            .sortedWith(compareBy({ it.order }, { it.entry.id }))
            .map(Translation::entry)
            .distinctBy(Entry::lemma)
            .take(limit)
    }

    private class Translation(val entry: Entry, rank: Int, val exact: Boolean, val own: Boolean) {
        val order = rank - (if (exact) EXACT_BONUS else 0) + if (own) 0 else OTHER_STEM
    }

    private fun Entry.translations(): List<String> = senses.flatMap { sense ->
        normalizeTarget(sense.replace(BRACKETS, " ")).split(",", ";", " / ").map(String::trim)
    }

    /** Entries for words that look like [text], for when it is misspelled. */
    fun similar(text: String, limit: Int): List<Entry> {
        val word = normalize(text)
        if (word.length !in TYPO_LENGTHS || isTarget(word)) return emptyList()
        val accented = Typos.accented(word, source)
        val near = weights(accented + Typos.oneEdit(word, source)).ifEmpty { weights(neighbours("form", word)) }
        return near.keys
            .sortedWith(compareBy({ it !in accented }, { Typos.penalty(word, it) }, { near[it] }))
            .take(limit)
            .flatMap(::exact)
            .distinctBy(Entry::lemma)
            .take(limit)
    }

    /** Entries for a word of the target language that was typed without its accents. */
    fun accentedTranslations(text: String, limit: Int): List<Entry> {
        if (!reversible) return emptyList()
        val found = targetWeights(Typos.accented(normalizeTarget(text), target).map(::targetKey))
        return found.keys
            .sortedBy { found[it] }
            .flatMap { translations(it, MAX_PER_GUESS) }
            .distinctBy(Entry::lemma)
            .take(limit)
    }

    /** The same as [similar] for a misspelled word of the target language. */
    fun similarTranslations(text: String, limit: Int): List<Entry> {
        val word = normalizeTarget(text)
        if (!reversible || word.length !in TYPO_LENGTHS) return emptyList()
        val key = targetKey(word)
        if (key.isEmpty()) return emptyList()
        val accented = Typos.accented(word, target)
        val near = targetWeights((accented + Typos.oneEdit(word, target)).mapTo(HashSet(), ::targetKey))
            .ifEmpty { targetWeights(neighbours("reverse", key)) }
        return near.keys
            .sortedWith(compareBy({ it !in accented }, { Typos.penalty(key, it) }, { near[it] }))
            .take(limit)
            .flatMap { translations(it, MAX_PER_GUESS) }
            .distinctBy(Entry::lemma)
            .take(limit)
    }

    /** Keys with the same first letters and at most two typos after them. */
    private fun neighbours(table: String, word: String): List<String> {
        if (word.length < MIN_TWO_TYPOS) return emptyList()
        val start = word.take(2)
        val query = "SELECT DISTINCT key FROM $table WHERE key >= ? AND key < ? " +
            "AND length(key) BETWEEN ${word.length - 2} AND ${word.length + 2}"
        return db.rawQuery(query, arrayOf(start, start + LAST)).use { rows ->
            buildList {
                while (rows.moveToNext()) rows.getString(0).let { if (Typos.distance(word, it, 2) <= 2) add(it) }
            }
        }
    }

    /** Those of [keys] that exist, each with a number that is lower for a more common word. */
    private fun weights(keys: Collection<String>) = existing(
        keys,
        if (reversible) "SELECT f.key, -max(e.freq) FROM form f JOIN entry e ON e.id = f.entry" else "SELECT f.key, 0 FROM form f",
        "f.key",
    )

    private fun targetWeights(keys: Collection<String>) = existing(keys, "SELECT key, min(rank) FROM reverse", "key")

    private fun existing(keys: Collection<String>, select: String, column: String): Map<String, Int> = buildMap {
        for (part in keys.chunked(MAX_ARGUMENTS)) {
            val marks = part.joinToString(",") { "?" }
            db.rawQuery("$select WHERE $column IN ($marks) GROUP BY $column", part.toTypedArray()).use { rows ->
                while (rows.moveToNext()) put(rows.getString(0), rows.getInt(1))
            }
        }
    }

    private fun entries(query: String, vararg arguments: String): List<Entry> =
        db.rawQuery(query, arguments).use { rows -> buildList { while (rows.moveToNext()) add(rows.entry()) } }

    override fun close() = db.close()

    private fun Cursor.entry() = Entry(
        id = getLong(0),
        lemma = getString(1),
        pos = getString(2),
        gender = getString(3),
        plural = getString(4),
        verbForms = getString(5),
        ipa = getString(6),
        note = getString(7),
        senses = getString(8).split('\n'),
        frequency = getInt(9),
    )

    private companion object {
        const val APPLICATION_ID = 0x4D584443L
        const val VERSION = 1
        const val MAX_SCAN = 1000
        const val MAX_ARGUMENTS = 500
        const val MAX_PER_GUESS = 3
        const val MIN_TARGET_PREFIX = 3
        const val MIN_TWO_TYPOS = 5
        const val KEY = 10
        const val RANK = 10
        const val EXACT_BONUS = 60
        const val OTHER_STEM = 40

        /** Sorts after every letter, so it closes a range of keys with the same start. */
        const val LAST = '\uFFFF'
        val TYPO_LENGTHS = 3..30
        val BRACKETS = Regex("""\([^)]*\)|\[[^]]*]""")
        val CODE = Regex("[a-z]{2,3}")

        // French and Italian glue short words to the next one: l'homme, dell'uomo.
        val ELIDING = setOf("fr", "it")
        val ELISION = Regex("(?:[cdjlmnst]|qu|lorsqu|puisqu|jusqu|dell|nell|all|dall|sull|un|quest|quell)'(.+)")
    }
}

/** The same steps as normalize() in tools/build_db.py. Keep both in sync. */
private fun normalize(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC).replace('\u2019', '\'').lowercase(Locale.ROOT)

private val TARGET_WORD = Regex("""[\p{L}\p{N}]+(?:-[\p{L}\p{N}]+)*""")
private val TURKISH = Locale.forLanguageTag("tr")
