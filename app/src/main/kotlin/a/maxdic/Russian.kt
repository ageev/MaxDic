package a.maxdic

import java.util.Locale

/** Snowball stemmer for Russian. tools/build_db.py uses the same algorithm for the keys of the Russian index. */
internal object Russian {

    private const val VOWELS = "аеиоуыэюя"

    // Endings of the first group count only after а or я.
    private val GERUND_1 = listOf("в", "вши", "вшись")
    private val GERUND_2 = listOf("ив", "ыв", "ивши", "ывши", "ившись", "ывшись")
    private val ADJECTIVE = words(
        "ее ие ое ые ими ыми ей ий ой ый ем им ом ым его ого ему ому их ых ею ою ую юю ая яя",
    )
    private val PARTICIPLE_1 = words("ем нн вш щ ющ")
    private val PARTICIPLE_2 = words("ивш ывш ующ")
    private val REFLEXIVE = listOf("сь", "ся")
    private val VERB_1 = words("ла на ете йте ли й л ем н ло но нно ет ют ны ть ешь")
    private val VERB_2 = words(
        "ила ыла ена ите ейте уйте или ыли ей уй ил ыл им ым ен ило ыло ено ует ит ыт уют ят ены ить ыть ишь ю ую",
    )
    private val NOUN = words(
        "а ев ов е ие ье и еи ии ами ями иями й ей ией ий ой ам ем ием ом ям иям о у ах ях иях ы ь ю ию ью я ия ья",
    )

    fun isRussian(text: String): Boolean = text.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }

    /** Lowercase, with е for ё. */
    fun normalize(text: String): String = text.lowercase(Locale.ROOT).replace('ё', 'е')

    fun stem(text: String): String {
        val word = normalize(text)
        val start = word.indexOfFirst { it in VOWELS } + 1
        if (start == 0) return word
        val head = word.substring(0, start)
        var tail = word.substring(start)
        tail = tail.drop(GERUND_1, GERUND_2) ?: inflection(tail.drop(REFLEXIVE) ?: tail)
        tail = tail.removeSuffix("и")
        for (ending in listOf("ость", "ост")) {
            if (tail.endsWith(ending) && start + tail.length - ending.length >= secondRegion(word)) {
                tail = tail.removeSuffix(ending)
                break
            }
        }
        val plain = tail.drop(listOf("ейше", "ейш"))
        tail = when {
            plain != null -> if (plain.endsWith("нн")) plain.dropLast(1) else plain
            tail.endsWith("нн") -> tail.dropLast(1)
            else -> tail.removeSuffix("ь")
        }
        return head + tail
    }

    /**
     * Possible stems of the same word in other forms, because о and е come and go:
     * ребенк gives ребенок, дня gives ден, сестер gives сестр. Also времен gives врем.
     */
    fun otherStems(stem: String): List<String> = buildList {
        if (stem.length > 3 && stem.endsWith("ен")) add(stem.dropLast(2))
        val short = stem.length <= 4 && stem.last() in VOWELS && stem.dropLast(1).none { it in VOWELS }
        val base = if (short) stem.dropLast(1).replace("ь", "") else stem
        if (base.length > 1 && base.takeLast(2).none { it in VOWELS || it == 'ь' || it == 'й' }) {
            for (vowel in "ое") add(base.dropLast(1) + vowel + base.last())
        }
        if (stem.length > 3 && stem[stem.length - 2] in "ое" && stem.last() !in VOWELS) {
            add(stem.dropLast(2) + stem.last())
        }
    }

    /** времени gives время. Null for other words. */
    fun baseOfNeuter(word: String): String? =
        listOf("мени", "менем", "мена", "мен", "менам", "менами", "менах")
            .firstOrNull { word.length > it.length && word.endsWith(it) }
            ?.let { word.removeSuffix(it) + "мя" }

    private fun inflection(tail: String): String {
        val adjective = tail.drop(ADJECTIVE)
        if (adjective != null) return adjective.drop(PARTICIPLE_1, PARTICIPLE_2) ?: adjective
        return tail.drop(VERB_1, VERB_2) ?: tail.drop(NOUN) ?: tail
    }

    /** Where the ending -ость may start: after the second vowel followed by a consonant. */
    private fun secondRegion(word: String): Int {
        var at = 0
        repeat(2) {
            while (at < word.length && word[at] !in VOWELS) at++
            while (at < word.length && word[at] in VOWELS) at++
            if (at == word.length) return Int.MAX_VALUE
            at++
        }
        return at
    }

    private fun String.drop(endings: List<String>): String? = drop(emptyList(), endings)

    /** Only the longest ending counts: if it does not fit, the shorter ones are not tried. */
    private fun String.drop(afterA: List<String>, always: List<String>): String? {
        val ending = (afterA + always).filter(::endsWith).maxByOrNull(String::length) ?: return null
        val rest = removeSuffix(ending)
        return rest.takeIf { ending in always || rest.endsWith("а") || rest.endsWith("я") }
    }

    private fun words(text: String) = text.split(' ')
}
