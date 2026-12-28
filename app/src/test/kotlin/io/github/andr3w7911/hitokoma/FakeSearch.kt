package io.github.andr3w7911.hitokoma

/**
 * Finds the same titles as Komga for a search [text]. All its words have to be in the title, each as a whole word or as 3
 * to 10 letters of one. If a word falls apart because it has a sign in it, one of its parts is enough, but not after the
 * [field]. There, it can also have a `*` behind it. Then it only has to be the start of a word, or of a part of one.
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
        val hasField = piece.startsWith("$field:")
        val isStart = hasField && piece.endsWith("*")
        val escaped = piece.removePrefix("$field:").removeSuffix(if (isStart) "*" else "")
        if (!ESCAPED.matches(escaped) || escaped == "AND" || escaped == "NOT") return { false }
        val plain = escaped.replace(Regex("""\\(.)"""), "$1").lowercase()
        val parts = wordsIn(plain)
        return { title ->
            fun has(part: String) = part in title || part.length in 3..10 && title.any { part in it }
            when {
                isStart -> title.any { word ->
                    word.startsWith(plain) || plain.length <= 10 && word.dropLast(2).indices.any { word.startsWith(plain, it) }
                }
                hasField -> parts.all { has(it) }
                else -> parts.any { has(it) }
            }
        }
    }

    private companion object {
        val PIECE = Regex("""[()]|(\\.|[^\s()\\])+""")
        val ESCAPED = Regex("""(\\.|[\p{L}\p{M}\p{N}])+""")

        /** Some signs are part of a word if there are letters or digits on both sides. Numbers like "½" never are. */
        val WORD = Regex("""([\p{L}\p{M}\p{Nd}\p{Nl}_]|(?<=\p{L})['’.:](?=\p{L})|(?<=\p{Nd})['’.,](?=\p{Nd}))+""")

        fun wordsIn(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toList()
    }
}
