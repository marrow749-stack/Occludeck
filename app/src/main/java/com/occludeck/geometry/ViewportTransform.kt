package com.occludeck.geometry

import com.occludeck.domain.model.OcclusionMask
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class Point2D(val x: Float, val y: Float)

data class Rect2D(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

enum class ResizeHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT
}

data class ViewportTransform(
    val viewportWidth: Float,
    val viewportHeight: Float,
    val imageWidth: Float,
    val imageHeight: Float,
    val fitScale: Float,
    val zoom: Float,
    val effectiveScale: Float,
    val panX: Float,
    val panY: Float,
    val originX: Float,
    val originY: Float
) {
    val renderedWidth: Float get() = imageWidth * effectiveScale
    val renderedHeight: Float get() = imageHeight * effectiveScale

    val isValid: Boolean
        get() = viewportWidth > 0f && viewportHeight > 0f && imageWidth > 0f && imageHeight > 0f && effectiveScale > 0f

    companion object {
        val Empty = ViewportTransform(
            viewportWidth = 0f,
            viewportHeight = 0f,
            imageWidth = 0f,
            imageHeight = 0f,
            fitScale = 1f,
            zoom = 1f,
            effectiveScale = 1f,
            panX = 0f,
            panY = 0f,
            originX = 0f,
            originY = 0f
        )
    }
}

/**
 * Pure coordinate mapper decoupling image-space geometry from Compose/Android rendering.
 * All mask geometry is kept in original image pixel coordinates [0..imageWidth] x [0..imageHeight],
 * guaranteeing zero coordinate drift under arbitrary pinch-zoom and pan transforms.
 */
object ImageCoordinateMapper {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 8f

    fun computeTransform(
        viewportWidth: Float,
        viewportHeight: Float,
        imageWidth: Float,
        imageHeight: Float,
        zoom: Float,
        panX: Float,
        panY: Float
    ): ViewportTransform {
        if (viewportWidth <= 0f || viewportHeight <= 0f || imageWidth <= 0f || imageHeight <= 0f) {
            return ViewportTransform.Empty
        }
        val fitScale = min(viewportWidth / imageWidth, viewportHeight / imageHeight)
        val clampedZoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val effectiveScale = fitScale * clampedZoom
        val renderedW = imageWidth * effectiveScale
        val renderedH = imageHeight * effectiveScale

        val clampedPan = clampPan(
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            renderedWidth = renderedW,
            renderedHeight = renderedH,
            panX = panX,
            panY = panY
        )

        val originX = (viewportWidth - renderedW) / 2f + clampedPan.x
        val originY = (viewportHeight - renderedH) / 2f + clampedPan.y

        return ViewportTransform(
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            fitScale = fitScale,
            zoom = clampedZoom,
            effectiveScale = effectiveScale,
            panX = clampedPan.x,
            panY = clampedPan.y,
            originX = originX,
            originY = originY
        )
    }

    fun clampPan(
        viewportWidth: Float,
        viewportHeight: Float,
        renderedWidth: Float,
        renderedHeight: Float,
        panX: Float,
        panY: Float
    ): Point2D {
        val maxPanX = max(0f, (renderedWidth - viewportWidth) / 2f)
        val maxPanY = max(0f, (renderedHeight - viewportHeight) / 2f)
        return Point2D(
            x = panX.coerceIn(-maxPanX, maxPanX),
            y = panY.coerceIn(-maxPanY, maxPanY)
        )
    }

    fun imageToScreen(point: Point2D, transform: ViewportTransform): Point2D {
        if (!transform.isValid) return point
        return Point2D(
            x = transform.originX + point.x * transform.effectiveScale,
            y = transform.originY + point.y * transform.effectiveScale
        )
    }

    fun screenToImage(point: Point2D, transform: ViewportTransform): Point2D {
        if (!transform.isValid) return point
        return Point2D(
            x = (point.x - transform.originX) / transform.effectiveScale,
            y = (point.y - transform.originY) / transform.effectiveScale
        )
    }

    fun screenToClampedImage(point: Point2D, transform: ViewportTransform): Point2D {
        val img = screenToImage(point, transform)
        return Point2D(
            x = img.x.coerceIn(0f, transform.imageWidth),
            y = img.y.coerceIn(0f, transform.imageHeight)
        )
    }

    fun rectImageToScreen(rect: Rect2D, transform: ViewportTransform): Rect2D {
        val topLeft = imageToScreen(Point2D(rect.left, rect.top), transform)
        val bottomRight = imageToScreen(Point2D(rect.right, rect.bottom), transform)
        return Rect2D(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y)
    }

    fun maskToScreenRect(mask: OcclusionMask, transform: ViewportTransform): Rect2D {
        return rectImageToScreen(
            Rect2D(mask.left, mask.top, mask.right, mask.bottom),
            transform
        )
    }

    /**
     * Updates zoom and pan so the image point beneath [centroid] stays anchored while zooming and panning.
     */
    fun zoomAndPanAroundCentroid(
        currentTransform: ViewportTransform,
        zoomChange: Float,
        panDeltaX: Float,
        panDeltaY: Float,
        centroidX: Float,
        centroidY: Float
    ): Pair<Float, Point2D> {
        if (!currentTransform.isValid) {
            return MIN_ZOOM to Point2D(0f, 0f)
        }
        val imageAnchor = screenToImage(Point2D(centroidX, centroidY), currentTransform)
        val newZoom = (currentTransform.zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val newScale = currentTransform.fitScale * newZoom
        val newRenderedW = currentTransform.imageWidth * newScale
        val newRenderedH = currentTransform.imageHeight * newScale

        val desiredOriginX = (centroidX + panDeltaX) - imageAnchor.x * newScale
        val desiredOriginY = (centroidY + panDeltaY) - imageAnchor.y * newScale

        val rawPanX = desiredOriginX - (currentTransform.viewportWidth - newRenderedW) / 2f
        val rawPanY = desiredOriginY - (currentTransform.viewportHeight - newRenderedH) / 2f

        val clamped = clampPan(
            viewportWidth = currentTransform.viewportWidth,
            viewportHeight = currentTransform.viewportHeight,
            renderedWidth = newRenderedW,
            renderedHeight = newRenderedH,
            panX = rawPanX,
            panY = rawPanY
        )
        return newZoom to clamped
    }

    fun isPointInsideImageScreenBounds(screenPoint: Point2D, transform: ViewportTransform): Boolean {
        if (!transform.isValid) return false
        val right = transform.originX + transform.renderedWidth
        val bottom = transform.originY + transform.renderedHeight
        return screenPoint.x in transform.originX..right && screenPoint.y in transform.originY..bottom
    }

    fun hitTestHandle(
        screenPoint: Point2D,
        mask: OcclusionMask,
        transform: ViewportTransform,
        handleTouchRadiusPx: Float
    ): ResizeHandle? {
        if (!transform.isValid) return null
        val screenRect = maskToScreenRect(mask, transform)
        val candidates = listOf(
            ResizeHandle.TOP_LEFT to Point2D(screenRect.left, screenRect.top),
            ResizeHandle.TOP_RIGHT to Point2D(screenRect.right, screenRect.top),
            ResizeHandle.BOTTOM_LEFT to Point2D(screenRect.left, screenRect.bottom),
            ResizeHandle.BOTTOM_RIGHT to Point2D(screenRect.right, screenRect.bottom)
        )
        var closestHandle: ResizeHandle? = null
        var closestDist = Float.MAX_VALUE
        for ((handle, corner) in candidates) {
            val dist = hypot(screenPoint.x - corner.x, screenPoint.y - corner.y)
            if (dist <= handleTouchRadiusPx && dist < closestDist) {
                closestDist = dist
                closestHandle = handle
            }
        }
        return closestHandle
    }

    /**
     * Hit-tests masks in reverse drawing order (topmost mask wins).
     */
    fun hitTestMask(
        screenPoint: Point2D,
        masks: List<OcclusionMask>,
        transform: ViewportTransform,
        touchPaddingPx: Float
    ): OcclusionMask? {
        if (!transform.isValid) return null
        for (i in masks.indices.reversed()) {
            val mask = masks[i]
            val rect = maskToScreenRect(mask, transform)
            if (
                screenPoint.x >= rect.left - touchPaddingPx &&
                screenPoint.x <= rect.right + touchPaddingPx &&
                screenPoint.y >= rect.top - touchPaddingPx &&
                screenPoint.y <= rect.bottom + touchPaddingPx
            ) {
                return mask
            }
        }
        return null
    }

    fun minMaskSizeInImagePixels(imageWidth: Float, imageHeight: Float): Float {
        val minDim = min(imageWidth, imageHeight)
        return max(8f, minDim * 0.018f)
    }

    fun createNormalizedRect(
        startImage: Point2D,
        endImage: Point2D,
        imageWidth: Float,
        imageHeight: Float
    ): Rect2D? {
        if (imageWidth <= 0f || imageHeight <= 0f) return null
        val left = min(startImage.x, endImage.x).coerceIn(0f, imageWidth)
        val top = min(startImage.y, endImage.y).coerceIn(0f, imageHeight)
        val right = max(startImage.x, endImage.x).coerceIn(0f, imageWidth)
        val bottom = max(startImage.y, endImage.y).coerceIn(0f, imageHeight)
        val minSize = minMaskSizeInImagePixels(imageWidth, imageHeight)
        if ((right - left) < minSize || (bottom - top) < minSize) {
            return null
        }
        return Rect2D(left, top, right, bottom)
    }

    fun moveMask(
        mask: OcclusionMask,
        deltaImageX: Float,
        deltaImageY: Float,
        imageWidth: Float,
        imageHeight: Float
    ): OcclusionMask {
        val w = mask.width
        val h = mask.height
        val maxLeft = max(0f, imageWidth - w)
        val maxTop = max(0f, imageHeight - h)
        val newLeft = (mask.left + deltaImageX).coerceIn(0f, maxLeft)
        val newTop = (mask.top + deltaImageY).coerceIn(0f, maxTop)
        return mask.copy(
            left = newLeft,
            top = newTop,
            right = newLeft + w,
            bottom = newTop + h
        )
    }

    fun resizeMask(
        mask: OcclusionMask,
        handle: ResizeHandle,
        pointerImage: Point2D,
        imageWidth: Float,
        imageHeight: Float
    ): OcclusionMask {
        val minSize = minMaskSizeInImagePixels(imageWidth, imageHeight)
        val clampedX = pointerImage.x.coerceIn(0f, imageWidth)
        val clampedY = pointerImage.y.coerceIn(0f, imageHeight)

        var left = mask.left
        var top = mask.top
        var right = mask.right
        var bottom = mask.bottom

        when (handle) {
            ResizeHandle.TOP_LEFT -> {
                left = min(clampedX, right - minSize).coerceAtLeast(0f)
                top = min(clampedY, bottom - minSize).coerceAtLeast(0f)
            }
            ResizeHandle.TOP_RIGHT -> {
                right = max(clampedX, left + minSize).coerceAtMost(imageWidth)
                top = min(clampedY, bottom - minSize).coerceAtLeast(0f)
            }
            ResizeHandle.BOTTOM_LEFT -> {
                left = min(clampedX, right - minSize).coerceAtLeast(0f)
                bottom = max(clampedY, top + minSize).coerceAtMost(imageHeight)
            }
            ResizeHandle.BOTTOM_RIGHT -> {
                right = max(clampedX, left + minSize).coerceAtMost(imageWidth)
                bottom = max(clampedY, top + minSize).coerceAtMost(imageHeight)
            }
        }
        return mask.copy(left = left, top = top, right = right, bottom = bottom)
    }

    /**
     * Returns the tightest detected text label box containing (or within [hitToleranceImage] of)
     * [tapImage], preferring direct containment and smallest bounding area.
     */
    fun findBestLabelMatch(
        tapImage: Point2D,
        labelRects: List<Rect2D>,
        hitToleranceImage: Float
    ): Rect2D? {
        if (labelRects.isEmpty()) return null
        val tol = hitToleranceImage.coerceAtLeast(0f)

        val directMatches = labelRects.filter { rect ->
            tapImage.x in rect.left..rect.right && tapImage.y in rect.top..rect.bottom
        }
        if (directMatches.isNotEmpty()) {
            return directMatches.minByOrNull { it.width * it.height }
        }

        val nearbyMatches = labelRects.filter { rect ->
            tapImage.x in (rect.left - tol)..(rect.right + tol) &&
                tapImage.y in (rect.top - tol)..(rect.bottom + tol)
        }
        if (nearbyMatches.isEmpty()) return null

        return nearbyMatches.minByOrNull { rect ->
            val cx = (rect.left + rect.right) / 2f
            val cy = (rect.top + rect.bottom) / 2f
            hypot(tapImage.x - cx, tapImage.y - cy)
        }
    }

    /**
     * Generates a default-sized occlusion rectangle centered around [centerImage] when no text
     * label is detected at a double-tap location.
     */
    fun createDefaultBoxAt(
        centerImage: Point2D,
        imageWidth: Float,
        imageHeight: Float
    ): Rect2D? {
        if (imageWidth <= 0f || imageHeight <= 0f) return null
        val minSize = minMaskSizeInImagePixels(imageWidth, imageHeight)
        val boxW = (imageWidth * 0.18f).coerceIn(minSize * 2f, imageWidth * 0.45f).coerceAtMost(imageWidth)
        val boxH = (imageHeight * 0.075f).coerceIn(minSize * 1.8f, imageHeight * 0.25f).coerceAtMost(imageHeight)

        val halfW = boxW / 2f
        val halfH = boxH / 2f
        val left = (centerImage.x - halfW).coerceIn(0f, max(0f, imageWidth - boxW))
        val top = (centerImage.y - halfH).coerceIn(0f, max(0f, imageHeight - boxH))
        return Rect2D(
            left = left,
            top = top,
            right = (left + boxW).coerceAtMost(imageWidth),
            bottom = (top + boxH).coerceAtMost(imageHeight)
        )
    }

    /**
     * Identifies very small / potentially accidental masks relative to the image dimensions.
     */
    fun isTinyMask(
        mask: OcclusionMask,
        imageWidth: Float,
        imageHeight: Float
    ): Boolean {
        if (imageWidth <= 0f || imageHeight <= 0f) return false
        val wRatio = mask.width / imageWidth
        val hRatio = mask.height / imageHeight
        val areaRatio = (mask.width * mask.height) / (imageWidth * imageHeight)
        return wRatio < 0.03f || hRatio < 0.025f || areaRatio < 0.0012f
    }

    fun minCropSizeInImagePixels(imageWidth: Float, imageHeight: Float): Float {
        val minDim = min(imageWidth, imageHeight)
        return max(32f, minDim * 0.08f)
    }

    fun moveCropRect(
        cropRect: Rect2D,
        deltaImageX: Float,
        deltaImageY: Float,
        imageWidth: Float,
        imageHeight: Float
    ): Rect2D {
        val w = cropRect.width
        val h = cropRect.height
        val newLeft = (cropRect.left + deltaImageX).coerceIn(0f, max(0f, imageWidth - w))
        val newTop = (cropRect.top + deltaImageY).coerceIn(0f, max(0f, imageHeight - h))
        return Rect2D(newLeft, newTop, newLeft + w, newTop + h)
    }

    fun resizeCropRect(
        cropRect: Rect2D,
        handle: ResizeHandle,
        pointerImage: Point2D,
        imageWidth: Float,
        imageHeight: Float
    ): Rect2D {
        val minSize = minCropSizeInImagePixels(imageWidth, imageHeight)
        val clampedX = pointerImage.x.coerceIn(0f, imageWidth)
        val clampedY = pointerImage.y.coerceIn(0f, imageHeight)

        var left = cropRect.left
        var top = cropRect.top
        var right = cropRect.right
        var bottom = cropRect.bottom

        when (handle) {
            ResizeHandle.TOP_LEFT -> {
                left = min(clampedX, right - minSize).coerceAtLeast(0f)
                top = min(clampedY, bottom - minSize).coerceAtLeast(0f)
            }
            ResizeHandle.TOP_RIGHT -> {
                right = max(clampedX, left + minSize).coerceAtMost(imageWidth)
                top = min(clampedY, bottom - minSize).coerceAtLeast(0f)
            }
            ResizeHandle.BOTTOM_LEFT -> {
                left = min(clampedX, right - minSize).coerceAtLeast(0f)
                bottom = max(clampedY, top + minSize).coerceAtMost(imageHeight)
            }
            ResizeHandle.BOTTOM_RIGHT -> {
                right = max(clampedX, left + minSize).coerceAtMost(imageWidth)
                bottom = max(clampedY, top + minSize).coerceAtMost(imageHeight)
            }
        }
        return Rect2D(left, top, right, bottom)
    }

    fun hitTestRectHandle(
        screenPoint: Point2D,
        rectInImage: Rect2D,
        transform: ViewportTransform,
        handleTouchRadiusPx: Float
    ): ResizeHandle? {
        if (!transform.isValid) return null
        val screenRect = rectImageToScreen(rectInImage, transform)
        val candidates = listOf(
            ResizeHandle.TOP_LEFT to Point2D(screenRect.left, screenRect.top),
            ResizeHandle.TOP_RIGHT to Point2D(screenRect.right, screenRect.top),
            ResizeHandle.BOTTOM_LEFT to Point2D(screenRect.left, screenRect.bottom),
            ResizeHandle.BOTTOM_RIGHT to Point2D(screenRect.right, screenRect.bottom)
        )
        var closest: ResizeHandle? = null
        var minDist = Float.MAX_VALUE
        for ((handle, corner) in candidates) {
            val d = hypot(screenPoint.x - corner.x, screenPoint.y - corner.y)
            if (d <= handleTouchRadiusPx && d < minDist) {
                minDist = d
                closest = handle
            }
        }
        return closest
    }

    /**
     * Re-anchors existing masks into the new cropped image coordinate space, dropping masks that
     * fall outside the crop region or shrink below the minimum mask threshold.
     */
    fun adjustMasksAfterCrop(
        masks: List<OcclusionMask>,
        cropRect: Rect2D
    ): List<OcclusionMask> {
        val newW = cropRect.width
        val newH = cropRect.height
        if (newW <= 0f || newH <= 0f) return emptyList()
        val minSize = minMaskSizeInImagePixels(newW, newH)

        return masks.mapNotNull { mask ->
            val clippedLeft = max(mask.left, cropRect.left) - cropRect.left
            val clippedTop = max(mask.top, cropRect.top) - cropRect.top
            val clippedRight = min(mask.right, cropRect.right) - cropRect.left
            val clippedBottom = min(mask.bottom, cropRect.bottom) - cropRect.top
            if ((clippedRight - clippedLeft) >= minSize && (clippedBottom - clippedTop) >= minSize) {
                mask.copy(
                    left = clippedLeft.coerceIn(0f, newW),
                    top = clippedTop.coerceIn(0f, newH),
                    right = clippedRight.coerceIn(0f, newW),
                    bottom = clippedBottom.coerceIn(0f, newH)
                )
            } else {
                null
            }
        }
    }

    /**
     * Translates [masks] from the previously cropped coordinate space back into the untouched
     * original image's coordinate space using [previousCropRect].
     */
    fun remapMasksToOriginalSpace(
        masks: List<OcclusionMask>,
        previousCropRect: Rect2D?
    ): List<OcclusionMask> {
        if (previousCropRect == null) return masks
        return masks.map { mask ->
            mask.copy(
                left = mask.left + previousCropRect.left,
                top = mask.top + previousCropRect.top,
                right = mask.right + previousCropRect.left,
                bottom = mask.bottom + previousCropRect.top
            )
        }
    }

    /**
     * Computes the screen-space center of the inline minus/delete button placed beside
     * a mask's number badge, keeping it within the viewport and away from mask corners.
     */
    fun maskDeleteButtonCenter(
        screenRect: Rect2D,
        transform: ViewportTransform,
        badgeLeft: Float,
        badgeTop: Float,
        badgeWidth: Float,
        badgeHeight: Float,
        buttonRadiusPx: Float,
        gapPx: Float
    ): Point2D {
        val isAboveMask = badgeTop < screenRect.top
        val idealY = if (isAboveMask) {
            min(badgeTop + badgeHeight / 2f, screenRect.top - buttonRadiusPx - gapPx * 0.5f)
        } else {
            max(badgeTop + badgeHeight / 2f, screenRect.bottom + buttonRadiusPx + gapPx * 0.5f)
        }
        val maxY = max(buttonRadiusPx + 4f, transform.viewportHeight - buttonRadiusPx - 4f)
        val clampedY = idealY.coerceIn(buttonRadiusPx + 4f, maxY)

        val rightCandidateX = badgeLeft + badgeWidth + gapPx + buttonRadiusPx
        val maxX = max(buttonRadiusPx + 4f, transform.viewportWidth - buttonRadiusPx - 4f)
        val clampedX = if (rightCandidateX <= maxX) {
            rightCandidateX.coerceAtLeast(buttonRadiusPx + 4f)
        } else {
            (badgeLeft - gapPx - buttonRadiusPx).coerceIn(buttonRadiusPx + 4f, maxX)
        }
        return Point2D(clampedX, clampedY)
    }

    fun isPointNearCenter(point: Point2D, center: Point2D, radiusPx: Float): Boolean {
        return hypot(point.x - center.x, point.y - center.y) <= radiusPx
    }
}
