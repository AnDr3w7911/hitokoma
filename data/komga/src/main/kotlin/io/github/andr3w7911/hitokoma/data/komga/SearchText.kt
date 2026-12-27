package io.github.andr3w7911.hitokoma.data.komga

/**
 * What to ask Komga for, to find what the user typed in its [field]. Null if there's no letter or digit in it, because
 * Komga can't look for signs alone and would find everything.
 *
 * Komga finds a part of a word only if that has 3 to 10 letters. So while the user types a shorter or longer one, this
 * also asks for words that go on after it. Whole words still come first.
 */
internal fun searchFor(text: String, field: String): String? {
    val last = WORD.findAll(text).lastOrNull() ?: return null
    val whole = "(${escape(text)})"
    if (last.value.length in 3..10) return whole
    val before = text.substring(0, last.range.first)
    return "($whole OR (${escape(before)} $field:${escape(last.value)}*))"
}

/** Without a backslash, Komga takes signs such as `:` and `/`, and these words, as commands. */
private fun escape(text: String) = COMMANDS.replace(text) { "\\" + it.value }

private val WORD = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*""")
private val COMMANDS = Regex("""[^\p{L}\p{M}\p{N}\s]|\b(AND|OR|NOT)\b""")
