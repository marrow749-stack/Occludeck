package com.occludeck.geometry

import com.occludeck.domain.model.MaskColor
import com.occludeck.domain.model.OccluDeckProject
import com.occludeck.domain.model.OcclusionMask
import com.occludeck.domain.model.groupIntoColorCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCoordinateMapperTest {

    @Test
    fun `fit transform preserves image aspect ratio and centers image`() {
        // Portrait viewport 1000x2000, landscape image 2000x1000 -> fitScale = 0.5
        val transform = ImageCoordinateMapper.computeTransform(
            viewportWidth = 1000f,
            viewportHeight = 2000f,
            imageWidth = 2000f,
            imageHeight = 1000f,
            zoom = 1f,
            panX = 0f,
            panY = 0f
        )

        assertEquals(0.5f, transform.fitScale, 1e-4f)
        assertEquals(1000f, transform.renderedWidth, 1e-3f)
        assertEquals(500f, transform.renderedHeight, 1e-3f)
        assertEquals(0f, transform.originX, 1e-3f)
        assertEquals(750f, transform.originY, 1e-3f)
    }

    @Test
    fun `screenToImage and imageToScreen are exact inverses when zoomed and panned`() {
        val transform = ImageCoordinateMapper.computeTransform(
            viewportWidth = 1080f,
            viewportHeight = 1920f,
            imageWidth = 2400f,
            imageHeight = 1800f,
            zoom = 3.2f,
            panX = -180f,
            panY = 210f
        )

        val originalImagePt = Point2D(1425f, 910f)
        val screenPt = ImageCoordinateMapper.imageToScreen(originalImagePt, transform)
        val roundTrip = ImageCoordinateMapper.screenToImage(screenPt, transform)

        assertEquals(originalImagePt.x, roundTrip.x, 1e-3f)
        assertEquals(originalImagePt.y, roundTrip.y, 1e-3f)
    }

    @Test
    fun `zoomAndPanAroundCentroid keeps focal image point stationary under pinch centroid`() {
        val initial = ImageCoordinateMapper.computeTransform(
            viewportWidth = 1000f,
            viewportHeight = 1600f,
            imageWidth = 2000f,
            imageHeight = 2000f,
            zoom = 2f,
            panX = 0f,
            panY = 0f
        )

        val centroid = Point2D(720f, 950f)
        val imageAnchorBefore = ImageCoordinateMapper.screenToImage(centroid, initial)

        val (newZoom, newPan) = ImageCoordinateMapper.zoomAndPanAroundCentroid(
            currentTransform = initial,
            zoomChange = 1.5f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            centroidX = centroid.x,
            centroidY = centroid.y
        )

        val after = ImageCoordinateMapper.computeTransform(
            viewportWidth = 1000f,
            viewportHeight = 1600f,
            imageWidth = 2000f,
            imageHeight = 2000f,
            zoom = newZoom,
            panX = newPan.x,
            panY = newPan.y
        )
        val imageAnchorAfter = ImageCoordinateMapper.screenToImage(centroid, after)

        assertEquals(3f, newZoom, 1e-4f)
        assertEquals(imageAnchorBefore.x, imageAnchorAfter.x, 0.05f)
        assertEquals(imageAnchorBefore.y, imageAnchorAfter.y, 0.05f)
    }

    @Test
    fun `moveMask clamps strictly within original image bounds`() {
        val mask = OcclusionMask("m1", left = 100f, top = 200f, right = 300f, bottom = 350f)
        val movedPastRightBottom = ImageCoordinateMapper.moveMask(
            mask = mask,
            deltaImageX = 5000f,
            deltaImageY = 5000f,
            imageWidth = 1000f,
            imageHeight = 800f
        )

        assertEquals(800f, movedPastRightBottom.left, 1e-3f)
        assertEquals(1000f, movedPastRightBottom.right, 1e-3f)
        assertEquals(650f, movedPastRightBottom.top, 1e-3f)
        assertEquals(800f, movedPastRightBottom.bottom, 1e-3f)
        assertEquals(200f, movedPastRightBottom.width, 1e-3f)
        assertEquals(150f, movedPastRightBottom.height, 1e-3f)
    }

    @Test
    fun `resizeMask enforces minimum dimensions and image bounds`() {
        val mask = OcclusionMask("m1", left = 200f, top = 200f, right = 400f, bottom = 400f)
        val minSize = ImageCoordinateMapper.minMaskSizeInImagePixels(1000f, 1000f)

        val shrunk = ImageCoordinateMapper.resizeMask(
            mask = mask,
            handle = ResizeHandle.TOP_LEFT,
            pointerImage = Point2D(399f, 399f),
            imageWidth = 1000f,
            imageHeight = 1000f
        )

        assertTrue(shrunk.width >= minSize - 1e-3f)
        assertTrue(shrunk.height >= minSize - 1e-3f)
        assertEquals(400f, shrunk.right, 1e-3f)
        assertEquals(400f, shrunk.bottom, 1e-3f)
    }

    @Test
    fun `hitTestMask returns topmost overlapping mask`() {
        val transform = ImageCoordinateMapper.computeTransform(
            viewportWidth = 1000f,
            viewportHeight = 1000f,
            imageWidth = 1000f,
            imageHeight = 1000f,
            zoom = 1f,
            panX = 0f,
            panY = 0f
        )
        val bottom = OcclusionMask("m1", 100f, 100f, 300f, 300f, MaskColor.COBALT)
        val top = OcclusionMask("m2", 150f, 150f, 350f, 350f, MaskColor.CORAL)

        val hit = ImageCoordinateMapper.hitTestMask(
            screenPoint = Point2D(200f, 200f),
            masks = listOf(bottom, top),
            transform = transform,
            touchPaddingPx = 8f
        )
        assertNotNull(hit)
        assertEquals("m2", hit?.id)

        val miss = ImageCoordinateMapper.hitTestMask(
            screenPoint = Point2D(900f, 900f),
            masks = listOf(bottom, top),
            transform = transform,
            touchPaddingPx = 8f
        )
        assertNull(miss)
    }

    @Test
    fun `findBestLabelMatch picks tightest matching text label or nearby label`() {
        val outer = Rect2D(100f, 100f, 400f, 200f)
        val tight = Rect2D(120f, 120f, 260f, 165f)

        val direct = ImageCoordinateMapper.findBestLabelMatch(
            tapImage = Point2D(150f, 140f),
            labelRects = listOf(outer, tight),
            hitToleranceImage = 20f
        )
        assertEquals(tight, direct)

        val nearby = ImageCoordinateMapper.findBestLabelMatch(
            tapImage = Point2D(275f, 140f),
            labelRects = listOf(tight),
            hitToleranceImage = 20f
        )
        assertEquals(tight, nearby)

        val tooFar = ImageCoordinateMapper.findBestLabelMatch(
            tapImage = Point2D(700f, 700f),
            labelRects = listOf(tight),
            hitToleranceImage = 20f
        )
        assertNull(tooFar)
    }

    @Test
    fun `createDefaultBoxAt stays clamped within image bounds`() {
        val box = ImageCoordinateMapper.createDefaultBoxAt(
            centerImage = Point2D(10f, 10f),
            imageWidth = 1000f,
            imageHeight = 1000f
        )
        assertNotNull(box)
        assertEquals(0f, box!!.left, 1e-3f)
        assertEquals(0f, box.top, 1e-3f)
        assertTrue(box.width > 50f)
        assertTrue(box.height > 30f)
    }

    @Test
    fun `isTinyMask flags accidental small rectangles while ignoring normal labels`() {
        val tiny = OcclusionMask("t1", 100f, 100f, 118f, 115f, MaskColor.COBALT)
        val normal = OcclusionMask("n1", 100f, 100f, 320f, 170f, MaskColor.COBALT)

        assertTrue(ImageCoordinateMapper.isTinyMask(tiny, 1000f, 1000f))
        assertTrue(!ImageCoordinateMapper.isTinyMask(normal, 1000f, 1000f))
    }

    @Test
    fun `adjustMasksAfterCrop shifts inside masks and drops outside masks`() {
        val inside = OcclusionMask("in", 200f, 200f, 400f, 300f, MaskColor.COBALT)
        val outside = OcclusionMask("out", 10f, 10f, 80f, 60f, MaskColor.CORAL)
        val crop = Rect2D(100f, 100f, 600f, 500f)

        val adjusted = ImageCoordinateMapper.adjustMasksAfterCrop(listOf(inside, outside), crop)
        assertEquals(1, adjusted.size)
        assertEquals(100f, adjusted[0].left, 1e-3f)
        assertEquals(100f, adjusted[0].top, 1e-3f)
        assertEquals(300f, adjusted[0].right, 1e-3f)
        assertEquals(200f, adjusted[0].bottom, 1e-3f)
    }

    @Test
    fun `groupIntoColorCards groups same-color masks into one card and varied colors into separate cards`() {
        val g1 = OcclusionMask("g1", 10f, 10f, 50f, 40f, MaskColor.EMERALD)
        val g2 = OcclusionMask("g2", 60f, 10f, 110f, 40f, MaskColor.EMERALD)
        val r1 = OcclusionMask("r1", 10f, 60f, 50f, 90f, MaskColor.CORAL)
        val b1 = OcclusionMask("b1", 60f, 60f, 110f, 90f, MaskColor.COBALT)

        val cards = listOf(g1, r1, g2, b1).groupIntoColorCards()

        assertEquals(3, cards.size)
        assertEquals(MaskColor.EMERALD, cards[0].color)
        assertEquals(2, cards[0].masks.size)
        assertEquals(MaskColor.CORAL, cards[1].color)
        assertEquals(1, cards[1].masks.size)
        assertEquals(MaskColor.COBALT, cards[2].color)
        assertEquals(1, cards[2].masks.size)
    }

    @Test
    fun `maskDeleteButtonCenter positions minus button beside badge within viewport and hit-tests reliably`() {
        val transform = ImageCoordinateMapper.computeTransform(
            viewportWidth = 1000f,
            viewportHeight = 1000f,
            imageWidth = 1000f,
            imageHeight = 1000f,
            zoom = 1f,
            panX = 0f,
            panY = 0f
        )
        val screenRect = Rect2D(200f, 300f, 400f, 380f)
        val center = ImageCoordinateMapper.maskDeleteButtonCenter(
            screenRect = screenRect,
            transform = transform,
            badgeLeft = 200f,
            badgeTop = 270f,
            badgeWidth = 36f,
            badgeHeight = 24f,
            buttonRadiusPx = 12f,
            gapPx = 6f
        )

        assertEquals(254f, center.x, 1e-3f)
        assertTrue(center.y <= screenRect.top - 12f)
        assertTrue(ImageCoordinateMapper.isPointNearCenter(Point2D(260f, center.y), center, 24f))
        assertFalse(ImageCoordinateMapper.isPointNearCenter(Point2D(350f, center.y), center, 24f))
    }

    @Test
    fun `floating overlay project tracks pending Anki push and color card count accurately`() {
        val masks = listOf(
            OcclusionMask("m1", 10f, 10f, 80f, 40f, MaskColor.COBALT),
            OcclusionMask("m2", 90f, 10f, 160f, 40f, MaskColor.COBALT),
            OcclusionMask("m3", 10f, 50f, 80f, 90f, MaskColor.CORAL)
        )
        val pendingProject = OccluDeckProject(
            id = "p1",
            title = "PDF Capture",
            imageFileName = "capture.png",
            localImagePath = "/tmp/capture.png",
            originalWidth = 1080,
            originalHeight = 2400,
            masks = masks,
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
            sourceType = OccluDeckProject.SOURCE_OVERLAY,
            lastPushedAtEpochMs = null
        )

        assertTrue(pendingProject.isPendingAnkiPush)
        assertEquals(2, pendingProject.cardCount)

        val pushedProject = pendingProject.copy(lastPushedAtEpochMs = 2000L)
        assertFalse(pushedProject.isPendingAnkiPush)
        assertFalse(pendingProject.copy(masks = emptyList()).isPendingAnkiPush)
    }

    @Test
    fun `remapMasksToOriginalSpace and re-crop preserve mask position when expanding crop back out`() {
        // Original image 1000x800 cropped once to [100..600, 100..500]
        val firstCrop = Rect2D(100f, 100f, 600f, 500f)
        // User places a mask at [50..150, 40..90] in cropped space -> [150..250, 140..190] in original
        val maskInFirstCrop = OcclusionMask("m1", 50f, 40f, 150f, 90f, MaskColor.EMERALD)

        val restoredToOriginal = ImageCoordinateMapper.remapMasksToOriginalSpace(
            masks = listOf(maskInFirstCrop),
            previousCropRect = firstCrop
        )
        assertEquals(150f, restoredToOriginal[0].left, 1e-3f)
        assertEquals(140f, restoredToOriginal[0].top, 1e-3f)
        assertEquals(250f, restoredToOriginal[0].right, 1e-3f)
        assertEquals(190f, restoredToOriginal[0].bottom, 1e-3f)

        // User re-opens crop, expands left/top to include more of the original image: [40..700, 30..600]
        val expandedCrop = Rect2D(40f, 30f, 700f, 600f)
        val remapped = ImageCoordinateMapper.adjustMasksAfterCrop(restoredToOriginal, expandedCrop)
        assertEquals(1, remapped.size)
        assertEquals(110f, remapped[0].left, 1e-3f)
        assertEquals(110f, remapped[0].top, 1e-3f)
        assertEquals(210f, remapped[0].right, 1e-3f)
        assertEquals(160f, remapped[0].bottom, 1e-3f)
        assertEquals(MaskColor.EMERALD, remapped[0].color)
    }

    @Test
    fun `remapMasksToOriginalSpace without prior crop keeps original coordinates unchanged`() {
        val mask = OcclusionMask("m1", 120f, 80f, 240f, 140f, MaskColor.COBALT)
        val same = ImageCoordinateMapper.remapMasksToOriginalSpace(listOf(mask), previousCropRect = null)
        assertEquals(listOf(mask), same)
    }
}
