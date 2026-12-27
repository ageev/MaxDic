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

    private fun exact(text: String): List<Entry> {
        val found = db.rawQuery("$SELECT WHERE f.key = ? ORDER BY e.id", arrayOf(normalize(text))).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.entry()) }
        }
        val capital = text.firstOrNull()?.isUpperCase()
        // The sort is stable, so entries stay in dictionary order otherwise.
        return found.sortedWith(compareBy({ it.lemma != text }, { it.lemma.first().isUpperCase() != capital }))
    }

    /** Entries whose headword starts with [prefix]. */
    fun suggest(prefix: String, limit: Int): List<Entry> {
        val from = normalize(prefix)
        if (from.isEmpty()) return emptyList()
        val query = "$SELECT WHERE f.key >= ? AND f.key < ? ORDER BY f.key, e.id LIMIT $MAX_SCAN"
        return db.rawQuery(query, arrayOf(from, from + '\uFFFF')).use { rows ->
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
    )

    private companion object {
        const val APPLICATION_ID = 0x4D584443L
        const val VERSION = 1
        const val MAX_SCAN = 1000
        const val KEY = 9
        const val SELECT = "SELECT e.id, e.lemma, e.pos, e.gender, e.plural, e.verb_forms, e.ipa, e.note, e.senses, " +
            "f.key FROM form f JOIN entry e ON e.id = f.entry"
        val CODE = Regex("[a-z]{2,3}")

        // French and Italian glue short words to the next one: l'homme, dell'uomo.
        val ELIDING = setOf("fr", "it")
        val ELISION = Regex("(?:[cdjlmnst]|qu|lorsqu|puisqu|jusqu|dell|nell|all|dall|sull|un|quest|quell)'(.+)")
    }
}

/** The same steps as normalize() in tools/build_db.py. Keep both in sync. */
private fun normalize(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFC).replace('\u2019', '\'').lowercase(Locale.ROOT)
