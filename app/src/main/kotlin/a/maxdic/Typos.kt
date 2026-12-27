package a.maxdic

import kotlin.math.abs

/** Guesses for a misspelled word. All words here are lowercase and normalized. */
internal object Typos {

    private const val MAX_ACCENTED = 600
    private const val LATIN = "abcdefghijklmnopqrstuvwxyz"

    private val ACCENTED = mapOf(
        "de" to mapOf('a' to "ä", 'o' to "ö", 'u' to "ü"),
        "es" to mapOf('a' to "á", 'e' to "é", 'i' to "í", 'n' to "ñ", 'o' to "ó", 'u' to "úü"),
        "fr" to mapOf('a' to "àâ", 'c' to "ç", 'e' to "éèêë", 'i' to "îï", 'o' to "ô", 'u' to "ùûü"),
        "it" to mapOf('a' to "à", 'e' to "èé", 'i' to "ì", 'o' to "ò", 'u' to "ù"),
        "pl" to mapOf('a' to "ą", 'c' to "ć", 'e' to "ę", 'l' to "ł", 'n' to "ń", 'o' to "ó", 's' to "ś", 'z' to "źż"),
        "tr" to mapOf('c' to "ç", 'g' to "ğ", 'i' to "ı", 'o' to "ö", 's' to "ş", 'u' to "ü", 'ı' to "i"),
    )

    private fun alphabet(language: String) = when (language) {
        "ru" -> "абвгдежзийклмнопрстуфхцчшщъыьэюя"
        "de" -> LATIN + "äöüß"
        else -> LATIN + ACCENTED[language].orEmpty().values.joinToString("")
    }

    /** The same word with accents added: eleve gives élève. German also has ae, oe, ue and ss. */
    fun accented(word: String, language: String): Set<String> {
        val letters = ACCENTED[language] ?: return emptySet()
        var found = setOf("")
        for (letter in word) {
            // Accents that were typed stay. Too many ways to accent a long word: the rest of it stays as it is.
            val options = if (found.size > MAX_ACCENTED) "$letter" else letter + letters[letter].orEmpty()
            found = found.flatMapTo(LinkedHashSet()) { start -> options.map { start + it } }
        }
        if (language == "de") {
            found = found + word.replace("ae", "ä").replace("oe", "ö").replace("ue", "ü") + word.replace("ss", "ß")
        }
        return found - word
    }

    /** Every word that is one typo away: a missing, extra, wrong or swapped letter. */
    fun oneEdit(word: String, language: String): Set<String> {
        val alphabet = alphabet(language)
        val found = LinkedHashSet<String>()
        for (i in 0..word.length) {
            val head = word.substring(0, i)
            val tail = word.substring(i)
            if (tail.length > 1) found += head + tail[1] + tail[0] + tail.substring(2)
            if (tail.isNotEmpty()) found += head + tail.substring(1)
            for (letter in alphabet) {
                found += head + letter + tail
                if (tail.isNotEmpty()) found += head + letter + tail.substring(1)
            }
        }
        return found - word
    }

    /** Number of typos between two words, or a number above [max] if there are more. */
    fun distance(a: String, b: String, max: Int): Int {
        if (abs(a.length - b.length) > max) return max + 1
        var beforeLast = IntArray(b.length + 1)
        var last = IntArray(b.length + 1) { it }
        var row = IntArray(b.length + 1)
        for (i in 1..a.length) {
            row[0] = i
            var best = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                row[j] = minOf(last[j] + 1, row[j - 1] + 1, last[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    row[j] = minOf(row[j], beforeLast[j - 2] + 1)
                }
                best = minOf(best, row[j])
            }
            if (best > max) return max + 1
            val free = beforeLast
            beforeLast = last
            last = row
            row = free
        }
        return last[b.length]
    }

    /** Lower is more likely. People rarely miss the first letter, and often swap two letters. */
    fun penalty(typed: String, guess: String): Int {
        val first = if (typed.first() == guess.first()) 0 else 2
        val swapped = if (typed.length == guess.length && typed.toList().sorted() == guess.toList().sorted()) 0 else 1
        return first + swapped
    }
}
