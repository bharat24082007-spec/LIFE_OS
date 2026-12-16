package app.lifeos.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import app.lifeos.automation.LocationZone

class SemanticSearchTest {
    @Test fun semanticMatchesWithoutSharedWordsAndLexicalHitsRemainFirst() {
        val lexical = "The due amount for May"
        val telugu = "చెల్లింపు"
        val hindi = "शुल्क"
        val results = SemanticSearch.rank("payment", listOf(lexical), listOf(telugu, hindi, "birthday"), { it }) {
            SemanticSearch.embed(it)
        }
        assertEquals(listOf(lexical, telugu, hindi), results)
        assertTrue(SemanticSearch.similarity(SemanticSearch.embed("invoice"), SemanticSearch.embed("रुसूम")) == 0f)
        assertEquals(listOf("zebra"), SemanticSearch.rank("zebra", listOf("zebra"), listOf("yak"), { it }) {
            SemanticSearch.embed(it)
        })
    }

    @Test fun geofenceCoordinatesAreBounded() {
        assertEquals(LocationZone(17.5, 78.2, 125f), LocationZone.parse("17.5, 78.2, 125"))
        assertNull(LocationZone.parse("NaN,78.2,125"))
        assertNull(LocationZone.parse("90.5,78.2,125"))
        assertNull(LocationZone.parse("17,78,10"))
    }
}
