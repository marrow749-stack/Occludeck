package com.occludeck.data.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class AnkiExportHelperTest {

    @Test
    fun `writePairsToHiddenFolder creates nomedia markers in root and project folders and replaces stale cards`() {
        val tempBase = createTempDirectory("occludeck_export_test").toFile()
        try {
            val staleDir = File(tempBase, "${AnkiExportHelper.OCCLUDER_DROID_FOLDER}/heart_diagram")
            staleDir.mkdirs()
            val staleCard = File(staleDir, "card_99_question.png").apply { writeText("stale") }

            val srcDir = File(tempBase, "src").apply { mkdirs() }
            val q1 = File(srcDir, "q1.png").apply { writeText("q1") }
            val a1 = File(srcDir, "a1.png").apply { writeText("a1") }
            val q2 = File(srcDir, "q2.png").apply { writeText("q2") }
            val a2 = File(srcDir, "a2.png").apply { writeText("a2") }

            val outFolder = AnkiExportHelper.writePairsToHiddenFolder(
                baseDir = tempBase,
                projectTitle = "heart_diagram",
                pairs = listOf(q1 to a1, q2 to a2)
            )

            assertTrue(File(tempBase, "${AnkiExportHelper.OCCLUDER_DROID_FOLDER}/.nomedia").exists())
            assertTrue(File(outFolder, ".nomedia").exists())
            assertFalse(staleCard.exists())
            assertTrue(File(outFolder, "card_1_question.png").exists())
            assertTrue(File(outFolder, "card_1_answer.png").exists())
            assertTrue(File(outFolder, "card_2_question.png").exists())
            assertTrue(File(outFolder, "card_2_answer.png").exists())
        } finally {
            tempBase.deleteRecursively()
        }
    }

    @Test
    fun `buildCardFrontHtml produces unique text across cards and exports`() {
        val card1Front = AnkiExportHelper.buildCardFrontHtml(
            encodedTitle = "PDF Card",
            cardIndex = 0,
            totalCards = 3,
            colorLabel = "Blue",
            mediaName = "q1.png",
            uniqueCardToken = "abc123-1-run1"
        )
        val card2Front = AnkiExportHelper.buildCardFrontHtml(
            encodedTitle = "PDF Card",
            cardIndex = 1,
            totalCards = 3,
            colorLabel = "Red",
            mediaName = "q2.png",
            uniqueCardToken = "abc123-2-run1"
        )
        val secondExportCard1 = AnkiExportHelper.buildCardFrontHtml(
            encodedTitle = "PDF Card",
            cardIndex = 0,
            totalCards = 3,
            colorLabel = "Blue",
            mediaName = "q1_new.png",
            uniqueCardToken = "def456-1-run2"
        )

        assertNotEquals(card1Front, card2Front)
        assertNotEquals(card1Front, secondExportCard1)
        assertTrue(card1Front.contains("Card 1 of 3"))
        assertTrue(card2Front.contains("Card 2 of 3"))

        val card1Back = AnkiExportHelper.buildCardBackHtml(
            encodedTitle = "PDF Card",
            cardIndex = 0,
            totalCards = 3,
            colorLabel = "Blue",
            mediaName = "a1.png"
        )
        assertEquals(true, card1Back.contains("a1.png"))
        assertFalse(card1Back.contains("q1.png"))
    }
}
