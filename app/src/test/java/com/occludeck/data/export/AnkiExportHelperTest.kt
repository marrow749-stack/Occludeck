package com.occludeck.data.export

import com.occludeck.domain.model.ColorCardMetadata
import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.domain.model.groupIntoColorCards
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
    fun `blank front question produces pure occlusion image without auto-generated text or placeholders`() {
        val card1Front = AnkiExportHelper.buildCardFrontHtml(mediaName = "occ_c1_q.png")
        val card2Front = AnkiExportHelper.buildCardFrontHtml(mediaName = "occ_c2_q.png")

        assertEquals("<img src=\"occ_c1_q.png\">", card1Front)
        assertEquals("<img src=\"occ_c2_q.png\">", card2Front)
        assertNotEquals(card1Front, card2Front)
        assertFalse(card1Front.contains("Card 1"))

        val card1Back = AnkiExportHelper.buildCardBackHtml(mediaName = "occ_c1_a.png")
        assertEquals("<img src=\"occ_c1_a.png\">", card1Back)
    }

    @Test
    fun `populated front question preserves generated occlusion image alongside editable prompt`() {
        val front = AnkiExportHelper.buildCardFrontHtml(
            mediaName = "occ_c1_q.png",
            frontQuestion = "Identify nerve\nLine 2"
        )
        assertEquals("<div>Identify nerve<br>Line 2</div><br><img src=\"occ_c1_q.png\">", front)
    }

    @Test
    fun `extra field is genuinely empty when omitted and supports html comments and extra images when provided`() {
        assertEquals("", AnkiExportHelper.buildCardExtraHtml())
        assertEquals("", AnkiExportHelper.buildCardExtraHtml(extraContent = "   \n  "))

        val withCommentsAndImages = AnkiExportHelper.buildCardExtraHtml(
            extraContent = "Posterior cord branch\nC5-C6",
            extraMediaNames = listOf("extra_1.jpg", "extra_2.png")
        )
        assertEquals(
            "Posterior cord branch<br>C5-C6<br><br><img src=\"extra_1.jpg\"><br><img src=\"extra_2.png\">",
            withCommentsAndImages
        )

        val withRawHtml = AnkiExportHelper.buildCardExtraHtml(
            extraContent = "<b>Key:</b> See <i>axillary</i> nerve"
        )
        assertEquals("<b>Key:</b> See <i>axillary</i> nerve", withRawHtml)
    }

    @Test
    fun `tags remain empty without defaults and support single or multiple user tags`() {
        assertEquals("", AnkiExportHelper.formatAnkiTags(emptyList()))
        assertEquals("", AnkiExportHelper.formatAnkiTags(listOf("  ", "")))

        val parsed = AnkiExportHelper.parseTagsInput("anatomy, upper_limb   brachial::plexus, anatomy")
        assertEquals(listOf("anatomy", "upper_limb", "brachial::plexus"), parsed)
        assertEquals("anatomy upper_limb brachial::plexus", AnkiExportHelper.formatAnkiTags(parsed))
    }

    @Test
    fun `buildFieldsPayload preserves blank and populated editable Anki fields`() {
        val threeFieldEmptyExtra = AnkiExportHelper.buildFieldsPayload(
            frontHtml = "<img src=\"q.png\">",
            backHtml = "<img src=\"a.png\">",
            extraHtml = "",
            modelFieldCount = 3
        )
        assertEquals("<img src=\"q.png\">\u001f<img src=\"a.png\">\u001f", threeFieldEmptyExtra)

        val threeFieldWithExtra = AnkiExportHelper.buildFieldsPayload(
            frontHtml = "<div>Prompt</div><br><img src=\"q.png\">",
            backHtml = "<img src=\"a.png\">",
            extraHtml = "<b>Note</b>",
            modelFieldCount = 3
        )
        assertEquals("<div>Prompt</div><br><img src=\"q.png\">\u001f<img src=\"a.png\">\u001f<b>Note</b>", threeFieldWithExtra)
    }

    @Test
    fun `color cards resolve unique front and extra per color while same-color masks share one card`() {
        val masks = listOf(
            OcclusionMask(id = "r1", left = 10f, top = 10f, right = 50f, bottom = 30f, color = MaskColor.CORAL),
            OcclusionMask(id = "r2", left = 10f, top = 40f, right = 50f, bottom = 60f, color = MaskColor.CORAL),
            OcclusionMask(id = "b1", left = 80f, top = 10f, right = 130f, bottom = 30f, color = MaskColor.COBALT)
        )
        val project = OccluDeckProject(
            id = "proj-1",
            title = "Brachial Plexus",
            imageFileName = "plexus.png",
            localImagePath = "/tmp/plexus.png",
            originalWidth = 500,
            originalHeight = 500,
            masks = masks,
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 1L,
            frontQuestion = "Identify highlighted root",
            extraContent = "Shared trunk overview",
            colorCardMetadata = mapOf(
                MaskColor.COBALT to ColorCardMetadata(
                    frontQuestion = "Which cord gives rise to the axillary nerve?",
                    extraContent = "C5-C6 fibers"
                )
            )
        )

        val groups = project.masks.groupIntoColorCards()
        assertEquals(2, groups.size)
        assertEquals(2, groups.first { it.color == MaskColor.CORAL }.masks.size)
        assertEquals(1, groups.first { it.color == MaskColor.COBALT }.masks.size)

        val redMeta = project.resolveMetadataForColor(MaskColor.CORAL)
        assertEquals("Identify highlighted root", redMeta.frontQuestion)
        assertEquals("Shared trunk overview", redMeta.extraContent)

        val blueMeta = project.resolveMetadataForColor(MaskColor.COBALT)
        assertEquals("Which cord gives rise to the axillary nerve?", blueMeta.frontQuestion)
        assertEquals("C5-C6 fibers", blueMeta.extraContent)

        val resetProject = project.copy(colorCardMetadata = emptyMap())
        assertEquals("Identify highlighted root", resetProject.resolveMetadataForColor(MaskColor.COBALT).frontQuestion)

        val blankProject = resetProject.copy(frontQuestion = "", extraContent = "")
        val pureImageMeta = blankProject.resolveMetadataForColor(MaskColor.COBALT)
        assertTrue(pureImageMeta.isEmpty)
        assertEquals("", AnkiExportHelper.buildCardExtraHtml(pureImageMeta.extraContent, pureImageMeta.extraImagePaths))
    }

    @Test
    fun `buildProjectDeckName creates separate subdecks under OccluDeck`() {
        assertEquals("OccluDeck::respi", AnkiExportHelper.buildProjectDeckName("respi"))
        assertEquals("OccluDeck::renal", AnkiExportHelper.buildProjectDeckName("renal"))
        assertEquals("OccluDeck::respi", AnkiExportHelper.buildProjectDeckName("OccluDeck::respi"))
        assertEquals("OccluDeck::a - b", AnkiExportHelper.buildProjectDeckName("a::b"))
        assertEquals("OccluDeck::occlusion 1", AnkiExportHelper.buildProjectDeckName("   "))
    }

    @Test
    fun `auto occlusion numbering increments sequentially across unnamed and named projects`() {
        val firstNumber = AnkiExportHelper.computeNextAutoOcclusionNumber(
            existingTitles = emptyList(),
            lastPersistedNumber = 0
        )
        assertEquals("occlusion 1", AnkiExportHelper.formatAutoOcclusionTitle(firstNumber))

        val secondNumber = AnkiExportHelper.computeNextAutoOcclusionNumber(
            existingTitles = listOf("occlusion 1"),
            lastPersistedNumber = firstNumber
        )
        assertEquals("occlusion 2", AnkiExportHelper.formatAutoOcclusionTitle(secondNumber))

        // Named projects do not break or reset unnamed sequence; deleted unnamed projects keep persisted counter
        val thirdAfterRenameAndDelete = AnkiExportHelper.computeNextAutoOcclusionNumber(
            existingTitles = listOf("respi", "renal"),
            lastPersistedNumber = secondNumber
        )
        assertEquals("occlusion 3", AnkiExportHelper.formatAutoOcclusionTitle(thirdAfterRenameAndDelete))

        // Existing higher-numbered occlusion title advances sequence cleanly
        val fifthNumber = AnkiExportHelper.computeNextAutoOcclusionNumber(
            existingTitles = listOf("Occlusion 4"),
            lastPersistedNumber = thirdAfterRenameAndDelete
        )
        assertEquals("occlusion 5", AnkiExportHelper.formatAutoOcclusionTitle(fifthNumber))
    }
}
