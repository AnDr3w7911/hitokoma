package io.github.andr3w7911.hitokoma.data.komga

/**
 * What to ask Komga for, to find what the user typed in its [field]. Null if there's no letter or digit in it, because
 * Komga can't look for signs alone and would find everything.
 */
internal fun searchFor(text: String, field: String): String? {
    val words = text.take(MAX_LENGTH).split(SPACE).filter { LETTER.containsMatchIn(it) }
    if (words.isEmpty()) return null
    return words.withIndex().joinToString(" ", "(", ")") { (index, word) -> find(word, field, index == words.lastIndex) }
}

/**
 * Komga finds a part of a word only if that has 3 to 10 letters. So for a longer one, this also asks for its first and
 * last 10 letters. The user may still be typing the last word, so if that's shorter, any word that starts with it will
 * do. Whole words still come first.
 */
private fun find(word: String, field: String, isLast: Boolean): String {
    // Without its field, Komga would be content with one of the parts of "X-Men".
    fun ask(part: String) = "$field:${escape(part)}"

    val parts = KOMGA_WORD.findAll(word).map { it.value }.toList()
    val isStart = isLast && parts.last().length < 3
    if (!isStart && parts.none { it.length > 10 }) return ask(word)
    val pieces = parts.flatMap { if (it.length > 10) listOf(it.take(10), it.takeLast(10)) else listOf(it) }
    return "(${ask(word)} OR (${pieces.joinToString(" ", transform = ::ask)}${if (isStart) "*" else ""}))"
}

/** Without a backslash, Komga takes signs such as `:` and `/`, and these words, as commands. */
private fun escape(text: String) = COMMANDS.replace(text) { "\\" + it.value }

private val SPACE = Regex("""\s+""")
private val LETTER = Regex("""[\p{L}\p{Nd}\p{Nl}]""")
private val COMMANDS = Regex("""[^\p{L}\p{M}\p{N}]|\b(AND|OR|NOT)\b""")

/**
 * For Komga, some signs are part of a word if they have letters or digits on both sides, as in "Don't" and "1.5". A
 * number like "½" is a sign too.
 */
private val KOMGA_WORD =
    Regex("""([\p{L}\p{M}\p{Nd}\p{Nl}_]|(?<=\p{L})['’.:](?=\p{L})|(?<=\p{Nd})['’.,](?=\p{Nd}))+""")

/** The search for a read list is part of the address, and Komga refuses one that's too long. */
private const val MAX_LENGTH = 100
