package io.github.andr3w7911.hitokoma.data.komga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTextTest {
    private fun assertAsks(expected: String, text: String) = assertEquals(expected, searchFor(text, "title"))

    @Test fun `escapes signs that Komga takes as commands`() {
        assertAsks("""(Nightfall\: Year)""", "Nightfall: Year")
        assertAsks("""(Fate\/Stay)""", "Fate/Stay")
        assertAsks("""(What\?)""", "What?")
        assertAsks("""(\[wolf\] \{fox\} \(cat\) \"dog\" \+\-\!\^\~\*\&\|\\)""", """[wolf] {fox} (cat) "dog" +-!^~*&|\""")
    }

    @Test fun `escapes words that Komga takes as commands, but not the same letters in other words`() {
        assertAsks("""(Salt \AND Pepper)""", "Salt AND Pepper")
        assertAsks("""(This \OR That)""", "This OR That")
        assertAsks("""(\NOT)""", "NOT")
        assertAsks("(and LAND ORDER)", "and LAND ORDER")
    }

    @Test fun `also asks for longer words when the last one is too short for Komga to find a part of it`() {
        assertAsks("((y) OR ( title:y*))", "y")
        assertAsks("((nightfall ye) OR (nightfall  title:ye*))", "nightfall ye")
        assertAsks("(nightfall yea)", "nightfall yea")
        assertAsks("(a yearling)", "a yearling")
        assertAsks("""((\OR) OR ( title:\OR*))""", "OR")
        assertEquals("((y) OR ( name:y*))", searchFor("y", "name"))
    }

    @Test fun `also asks for longer words when the last one is too long for that`() {
        assertAsks("(abcdefghij)", "abcdefghij")
        assertAsks("((abcdefghijk) OR ( title:abcdefghijk*))", "abcdefghijk")
    }

    @Test fun `a sign ends the word before it, but the last word can still go on`() {
        assertAsks("""((re\:) OR ( title:re*))""", "re:")
        assertAsks("""((spider\-m) OR (spider\- title:m*))""", "spider-m")
        assertAsks("""((Don\'t) OR (Don\' title:t*))""", "Don't")
    }

    @Test fun `keeps letters as they are in any language`() {
        assertAsks("(İstanbul)", "İstanbul")
        assertAsks("((進) OR ( title:進*))", "進")
        assertAsks("(हिन्दी)", "हिन्दी") // It has marks, which aren't letters, but belong to them.
    }

    @Test fun `asks nothing without a letter or a digit`() {
        for (text in listOf("", " ", "?", "!!! *", "★")) assertNull(searchFor(text, "title"))
    }
}
