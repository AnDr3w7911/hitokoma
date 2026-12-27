package io.github.andr3w7911.hitokoma

/**
 * Finds the same titles as Komga for a search [text]. All its words have to be in the title, each as a whole word or as 3
 * to 10 letters of one. A word after the [field] with a `*` behind it only has to be the start of one of those.
 *
 * Signs and the words `AND`, `OR` and `NOT` are commands, unless there's a backslash before them. This only knows what
 * the app uses. Komga finds nothing for commands it doesn't understand, so this does that for all others.
 */
class FakeSearch(text: String, private val field: String) {
    private val pieces = ArrayDeque(PIECE.findAll(text).map { it.value }.toList())
    private val isFound = group()

    fun finds(title: String) = isFound(wordsIn(title))

    /** Reads up to the closing bracket, or to the end. */
    private fun group(): (List<String>) -> Boolean {
        val choices = mutableListOf(mutableListOf<(List<String>) -> Boolean>())
        while (true) {
            when (val piece = pieces.removeFirstOrNull()) {
                null, ")" -> return { title -> choices.any { all -> all.all { it(title) } } }
                "(" -> choices.last() += group()
                "OR" -> choices += mutableListOf<(List<String>) -> Boolean>()
                else -> choices.last() += word(piece)
            }
        }
    }

    private fun word(piece: String): (List<String>) -> Boolean {
        val isStart = piece.startsWith("$field:") && piece.endsWith("*")
        val escaped = if (isStart) piece.substring(field.length + 1, piece.length - 1) else piece
        if (!ESCAPED.matches(escaped) || escaped == "AND" || escaped == "NOT") return { false }
        val plain = escaped.replace(Regex("""\\(.)"""), "$1").lowercase()
        return { title ->
            if (isStart) {
                title.any { word -> word.startsWith(plain) || plain.length <= 10 && word.dropLast(2).indices.any { word.startsWith(plain, it) } }
            } else {
                wordsIn(plain).all { it in title || it.length in 3..10 && title.any { word -> it in word } }
            }
        }
    }

    private companion object {
        val PIECE = Regex("""[()]|(\\.|[^\s()\\])+""")
        val ESCAPED = Regex("""(\\.|[\p{L}\p{M}\p{N}])+""")

        /** Some signs are part of a word if there are letters on both sides. */
        val WORD = Regex("""[\p{L}\p{M}\p{N}]+(['’.:][\p{L}\p{M}\p{N}]+)*""")

        fun wordsIn(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toList()
    }
}
