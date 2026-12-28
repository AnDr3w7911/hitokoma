package io.github.andr3w7911.hitokoma.data.komga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTextTest {
    private fun assertAsks(expected: String, text: String) = assertEquals(expected, searchFor(text, "title"))

    @Test fun `escapes signs that Komga takes as commands`() {
        assertAsks("""(title:Nightfall\: title:Year)""", "Nightfall: Year")
        assertAsks("""(title:What\?)""", "What?")
        assertAsks(
            """(title:\[wolf\] title:\{fox\} title:\(cat\) title:\"dog\" title:\+\-\!\^\~\*\&\|\\pig)""",
            """[wolf] {fox} (cat) "dog" +-!^~*&|\pig""",
        )
    }

    @Test fun `escapes words that Komga takes as commands, but not the same letters in other words`() {
        assertAsks("""(title:Salt title:\AND title:Pepper)""", "Salt AND Pepper")
        assertAsks("""(title:This title:\OR title:That)""", "This OR That")
        assertAsks("""(title:\NOT)""", "NOT")
        assertAsks("(title:and title:LAND title:ORDER)", "and LAND ORDER")
    }

    @Test fun `asks for all parts of a word with a sign in it`() {
        assertAsks("""(title:Fate\/Stay)""", "Fate/Stay") // Without the field, one of them would be enough.
        assertAsks("(title:進撃の巨人)", "進撃の巨人")
        assertEquals("""(name:Fate\/Stay)""", searchFor("Fate/Stay", "name"))
    }

    @Test fun `also asks for longer words when the last one is too short for Komga to find a part of it`() {
        assertAsks("((title:y OR (title:y*)))", "y")
        assertAsks("(title:nightfall (title:ye OR (title:ye*)))", "nightfall ye")
        assertAsks("(title:nightfall title:yea)", "nightfall yea")
        assertAsks("(title:a title:yearling)", "a yearling")
        assertAsks("""((title:\OR OR (title:\OR*)))""", "OR")
        assertAsks("""((title:re\: OR (title:re*)))""", "re:")
        assertAsks("""((title:spider\-m OR (title:spider title:m*)))""", "spider-m")
        assertAsks("((title:進 OR (title:進*)))", "進")
        assertEquals("((name:y OR (name:y*)))", searchFor("y", "name"))
    }

    @Test fun `asks for both ends of a word that's too long for Komga to find a part of it`() {
        assertAsks("(title:abcdefghij)", "abcdefghij")
        assertAsks("((title:abcdefghijk OR (title:abcdefghij title:bcdefghijk)))", "abcdefghijk")
        assertAsks("((title:abcdefghijk OR (title:abcdefghij title:bcdefghijk)) title:lmn)", "abcdefghijk lmn")
        assertAsks("""((title:abcdefghijk\-l OR (title:abcdefghij title:bcdefghijk title:l*)))""", "abcdefghijk-l")
    }

    @Test fun `knows which signs are part of a word for Komga`() {
        assertAsks("""(title:Don\'t)""", "Don't")
        assertAsks("""(title:re\:s)""", "re:s")
        assertAsks("""(title:1\.5)""", "1.5")
        assertAsks("""((title:l\'apothicai OR (title:l\'apothica title:\'apothicai)))""", "l'apothicai")
        assertAsks("""((title:batman\_v01\_0 OR (title:batman\_v01 title:tman\_v01\_0)))""", "batman_v01_0")
        assertAsks("""((title:vol\.1 OR (title:vol title:1*)))""", "vol.1") // It isn't between two letters or two digits.
    }

    @Test fun `keeps letters as they are in any language`() {
        assertAsks("(title:İstanbul)", "İstanbul")
        assertAsks("(title:हिन्दी)", "हिन्दी") // It has marks, which aren't letters, but belong to them.
    }

    @Test fun `asks nothing without a letter or a digit, and leaves out signs between words`() {
        for (text in listOf("", " ", "?", "!!! *", "★", "_", "½", "①②③")) assertNull(searchFor(text, "title"))
        assertAsks("(title:Salt title:Pepper)", " Salt  & Pepper !")
        assertAsks("(title:Ranma)", "Ranma ½")
        assertAsks("((title:2½ OR (title:2*)))", "2½")
    }

    @Test fun `asks only for the start of a very long text`() {
        assertAsks(List(25) { "title:cat" }.joinToString(" ", "(", ")"), "cat ".repeat(1000))
    }
}
