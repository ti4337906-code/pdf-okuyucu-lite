package com.notdefterim.lite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class PdfReaderView(context: Context) : View(context) {

    var pdfPath: String = ""
    var pageCount: Int = 0
    var pageRatios: List<Float> = emptyList()

    var drawEnabled: Boolean = false
    var isHighlighter: Boolean = true
    var isEraser: Boolean = false
    var penColor: Int = 0x66FACC15
    var penWidthNorm: Float = 0.028f

    var singlePageMode: Boolean = false
        set(value) {
            if (field != value) {
                scroller.forceFinished(true)
                swipeOffsetX = 0f
                if (value && pageCount > 0) {
                    currentSinglePage = computeCurrentPageIndex().coerceIn(0, pageCount - 1)
                }
                field = value
                zoomFactor = 1f
                panX = 0f
                if (value) {
                    panY = 0f
                } else {
                    jumpToPage(currentSinglePage)
                }
                onZoomChanged?.invoke(1f)
                onPageChanged?.invoke(currentSinglePage)
                invalidate()
            }
        }

    var darkInvert: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var onPageChanged: ((Int) -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null
    var onStrokeAdded: ((LiteStroke) -> Unit)? = null
    var onStrokeErased: ((Int) -> Unit)? = null
    var onToggleChrome: (() -> Unit)? = null
    var onScrollActive: (() -> Unit)? = null

    private var strokes: List<LiteStroke> = emptyList()
    private val activePts = ArrayList<Pair<Float, Float>>()
    private var activeStrokePage = -1
    private var multiTouchBlock = false
    private var strokeDownTimeMs = 0L
    private var strokeDownX = 0f
    private var strokeDownY = 0f
    private var strokeMovedPastSlop = false

    private var highlightPage: Int = -1
    private var highlightRectNorm: RectF? = null

    private var zoomFactor = 1f
    private var panX = 0f
    private var panY = 0f
    private var currentSinglePage = 0
    private var lastReportedPage = -1
    private var swipeOffsetX = 0f

    // Cold-open layout race fix: defer jump until View has valid dimensions & pageRatios
    private var pendingJumpPage: Int? = null
    private var pendingJumpRect: RectF? = null

    private var insetTopPx = 0f
    private var insetBottomPx = 0f

    private val density = resources.displayMetrics.density
    private val pageGapDoc = 14f
    private val marginPx = 10f * density
    private val swipeThresholdPx = 48f * density

    private val scroller = OverScroller(context)

    private val bgLight = Color.parseColor("#EFEFF4")
    private val bgDark = Color.parseColor("#11110F")

    private val paperPaintLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8F8FA")
        style = Paint.Style.FILL
    }
    private val paperPaintDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#18181B")
        style = Paint.Style.FILL
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x16000000
        style = Paint.Style.FILL
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val invertBmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        // Warm ergonomic AMOLED night inversion (#11110F charcoal background + #E0DACC warm off-white ink)
        val cm = ColorMatrix(
            floatArrayOf(
                -0.84f, 0f, 0f, 0f, 224f,
                0f, -0.82f, 0f, 0f, 218f,
                0f, 0f, -0.78f, 0f, 204f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        colorFilter = ColorMatrixColorFilter(cm)
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val highlightFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66FACC15
        style = Paint.Style.FILL
    }
    private val highlightBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEAB308.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val reusablePath = Path()
    private val dstRect = RectF()
    private val hiRect = RectF()

    init {
        isClickable = true
        isFocusable = true
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val sys = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            insetTopPx = sys.top.toFloat()
            insetBottomPx = sys.bottom.toFloat()
            clampPan()
            invalidate()
            insets
        }
    }

    private fun safeTop(): Float = max(insetTopPx, 24f * density) + 8f * density
    private fun safeBot(): Float = max(insetBottomPx, 20f * density) + 12f * density
    private fun safeH(): Float = max(1f, height.toFloat() - safeTop() - safeBot())

    private fun baseScale(): Float {
        if (width <= 0) return 1f
        return ((width - marginPx * 2f).coerceAtLeast(100f)) / 1000f
    }

    private fun totalScale(): Float = baseScale() * zoomFactor
    private fun leftMargin(): Float = marginPx

    private fun ratioAt(i: Int): Float = pageRatios.getOrNull(i)?.coerceIn(0.35f, 3.5f) ?: 1.414f
    private fun pageDocHeight(i: Int): Float = 1000f * ratioAt(i)

    private fun pageTopDoc(index: Int): Float {
        var y = 0f
        for (i in 0 until index.coerceIn(0, pageCount)) {
            y += pageDocHeight(i) + pageGapDoc
        }
        return y
    }

    private fun totalDocHeight(): Float {
        if (pageCount <= 0) return 0f
        var y = 0f
        for (i in 0 until pageCount) {
            y += pageDocHeight(i)
            if (i < pageCount - 1) y += pageGapDoc
        }
        return y
    }

    private fun panXBounds(): Pair<Float, Float> {
        if (width <= 0) return 0f to 0f
        val pageWScaled = 1000f * totalScale()
        val l = leftMargin()
        return if (pageWScaled + 2f * l <= width.toFloat()) {
            val centered = (width.toFloat() - pageWScaled) / 2f - l
            centered to centered
        } else {
            (width.toFloat() - pageWScaled - 2f * l) to 0f
        }
    }

    private fun panYBounds(): Pair<Float, Float> {
        if (height <= 0 || pageCount <= 0) return 0f to 0f
        val s = totalScale()
        val contentH = if (singlePageMode) {
            pageDocHeight(currentSinglePage.coerceIn(0, pageCount - 1)) * s
        } else {
            totalDocHeight() * s
        }
        val topPad = safeTop()
        val availH = safeH()
        return if (contentH <= availH) {
            // Center single-page & short PDFs cleanly inside safe viewport
            val centered = topPad + (availH - contentH) / 2f
            centered to centered
        } else {
            val minY = height.toFloat() - safeBot() - contentH
            val maxY = topPad
            minY to maxY
        }
    }

    private fun clampPan() {
        if (width <= 0 || height <= 0) return
        val (minX, maxX) = panXBounds()
        val (minY, maxY) = panYBounds()
        panX = panX.coerceIn(minX, maxX)
        panY = panY.coerceIn(minY, maxY)
    }

    fun resetForDocument(newPath: String, initialPage: Int) {
        scroller.forceFinished(true)
        pdfPath = newPath
        zoomFactor = 1f
        panX = 0f
        panY = 0f
        swipeOffsetX = 0f
        currentSinglePage = initialPage.coerceAtLeast(0)
        lastReportedPage = -1
        highlightPage = -1
        highlightRectNorm = null
        activePts.clear()
        activeStrokePage = -1
        pendingJumpPage = initialPage.coerceAtLeast(0)
        pendingJumpRect = null
        onZoomChanged?.invoke(1f)
        invalidate()
    }

    fun setStrokes(list: List<LiteStroke>) {
        strokes = list
        invalidate()
    }

    fun clearHighlight() {
        if (highlightPage != -1 || highlightRectNorm != null) {
            highlightPage = -1
            highlightRectNorm = null
            invalidate()
        }
    }

    fun resetZoom() {
        scroller.forceFinished(true)
        zoomFactor = 1f
        panX = 0f
        clampPan()
        onZoomChanged?.invoke(1f)
        invalidate()
    }

    fun scrollToFraction(fraction: Float) {
        if (pageCount <= 0 || width <= 0 || height <= 0) return
        scroller.forceFinished(true)
        val f = fraction.coerceIn(0f, 1f)
        if (singlePageMode) {
            val idx = (f * (pageCount - 1)).toInt().coerceIn(0, pageCount - 1)
            if (idx != currentSinglePage) {
                currentSinglePage = idx
                clampPan()
                reportPageIfChanged()
                invalidate()
            }
        } else {
            val (minY, maxY) = panYBounds()
            panY = maxY + (minY - maxY) * f
            clampPan()
            reportPageIfChanged()
            invalidate()
        }
    }

    fun jumpToPage(pageIdx: Int, highlightRect: RectF? = null) {
        val target = pageIdx.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (width <= 0 || height <= 0 || pageCount <= 0 || pageRatios.isEmpty()) {
            pendingJumpPage = target
            pendingJumpRect = highlightRect
            return
        }
        scroller.forceFinished(true)
        pendingJumpPage = null
        pendingJumpRect = null

        if (highlightRect != null) {
            highlightPage = target
            highlightRectNorm = RectF(highlightRect)
        }
        if (singlePageMode) {
            currentSinglePage = target
            swipeOffsetX = 0f
            clampPan()
        } else {
            val s = totalScale()
            val topY = pageTopDoc(target) * s
            panY = if (highlightRect != null) {
                val rectCenterDoc = pageTopDoc(target) + highlightRect.centerY() * pageDocHeight(target)
                (height / 2f) - rectCenterDoc * s
            } else {
                safeTop() - topY
            }
            clampPan()
        }
        reportPageIfChanged()
        invalidate()
    }

    private fun consumePendingJumpIfReady() {
        val p = pendingJumpPage ?: return
        if (width > 0 && height > 0 && pageCount > 0 && pageRatios.isNotEmpty()) {
            val r = pendingJumpRect
            pendingJumpPage = null
            pendingJumpRect = null
            jumpToPage(p, r)
        }
    }

    fun notifyMetaReady() {
        consumePendingJumpIfReady()
        clampPan()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            consumePendingJumpIfReady()
            clampPan()
            invalidate()
        }
    }

    private fun computeCurrentPageIndex(): Int {
        if (pageCount <= 0) return 0
        if (singlePageMode) return currentSinglePage.coerceIn(0, pageCount - 1)
        val s = totalScale()
        val midDocY = ((height / 2f) - panY) / s
        var acc = 0f
        for (i in 0 until pageCount) {
            val h = pageDocHeight(i)
            if (midDocY <= acc + h + pageGapDoc / 2f) return i
            acc += h + pageGapDoc
        }
        return pageCount - 1
    }

    private fun reportPageIfChanged() {
        val idx = computeCurrentPageIndex()
        if (idx != lastReportedPage) {
            lastReportedPage = idx
            onPageChanged?.invoke(idx)
        }
    }

    // -------------------------------------------------------------------------
    // Drawing
    // -------------------------------------------------------------------------
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(if (darkInvert) bgDark else bgLight)
        if (pageCount <= 0 || width <= 0 || height <= 0) return

        consumePendingJumpIfReady()
        val s = totalScale()
        val pageW = 1000f * s
        val l = leftMargin()
        val activeBmpPaint = if (darkInvert) invertBmpPaint else bmpPaint
        val activePaperPaint = if (darkInvert) paperPaintDark else paperPaintLight

        canvas.save()
        canvas.translate(l + panX + if (singlePageMode) swipeOffsetX else 0f, panY)

        if (singlePageMode) {
            val idx = currentSinglePage.coerceIn(0, pageCount - 1)
            val pageH = pageDocHeight(idx) * s
            drawSinglePage(canvas, idx, 0f, pageW, pageH, activePaperPaint, activeBmpPaint)
        } else {
            var yDoc = 0f
            for (i in 0 until pageCount) {
                val hDoc = pageDocHeight(i)
                val topPx = yDoc * s
                val botPx = (yDoc + hDoc) * s
                if (botPx + panY >= -200f && topPx + panY <= height + 200f) {
                    drawSinglePage(canvas, i, topPx, pageW, hDoc * s, activePaperPaint, activeBmpPaint)
                }
                yDoc += hDoc + pageGapDoc
            }
        }
        canvas.restore()
    }

    private fun drawSinglePage(
        canvas: Canvas,
        pageIdx: Int,
        topPx: Float,
        pageW: Float,
        pageH: Float,
        paperPaint: Paint,
        activeBmpPaint: Paint
    ) {
        dstRect.set(0f, topPx, pageW, topPx + pageH)
        if (!darkInvert) {
            canvas.drawRect(2f, topPx + 3f, pageW + 2f, topPx + pageH + 4f, shadowPaint)
        }
        canvas.drawRect(dstRect, paperPaint)

        val bmp = PdfLiteEngine.getCachedPageBitmap(pdfPath, pageIdx)
        if (bmp != null && !bmp.isRecycled) {
            canvas.drawBitmap(bmp, null, dstRect, activeBmpPaint)
        }

        // Draw search / OCR highlight rectangle
        if (pageIdx == highlightPage && highlightRectNorm != null) {
            val r = highlightRectNorm!!
            hiRect.set(
                r.left * pageW,
                topPx + r.top * pageH,
                r.right * pageW,
                topPx + r.bottom * pageH
            )
            canvas.drawRoundRect(hiRect, 6f, 6f, highlightFillPaint)
            canvas.drawRoundRect(hiRect, 6f, 6f, highlightBorderPaint)
        }

        // Draw saved strokes (finger or stylus)
        for (st in strokes) {
            if (st.pageIndex == pageIdx && st.points.size >= 2) {
                drawStrokePath(canvas, st.points, st.colorInt, st.strokeWidthNorm * pageW, topPx, pageW, pageH)
            }
        }

        // Draw live in-progress stroke (suppressed during pinch-zoom / multi-touch)
        if (!multiTouchBlock && strokeMovedPastSlop && activeStrokePage == pageIdx && activePts.size >= 2) {
            drawStrokePath(canvas, activePts, penColor, penWidthNorm * pageW, topPx, pageW, pageH)
        }
    }

    private fun drawStrokePath(
        canvas: Canvas,
        pts: List<Pair<Float, Float>>,
        colorInt: Int,
        widthPx: Float,
        topPx: Float,
        pageW: Float,
        pageH: Float
    ) {
        reusablePath.reset()
        reusablePath.moveTo(pts[0].first * pageW, topPx + pts[0].second * pageH)
        for (k in 1 until pts.size) {
            reusablePath.lineTo(pts[k].first * pageW, topPx + pts[k].second * pageH)
        }
        strokePaint.color = colorInt
        strokePaint.strokeWidth = widthPx.coerceAtLeast(3f)
        canvas.drawPath(reusablePath, strokePaint)
    }

    // -------------------------------------------------------------------------
    // Gestures, 120Hz Smooth Fling, Pinch Zoom, Double-Tap & Finger Markup
    // -------------------------------------------------------------------------
    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scroller.forceFinished(true)
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val prevZoom = zoomFactor
                val newZoom = (zoomFactor * detector.scaleFactor).coerceIn(1f, 5f)
                if (newZoom != prevZoom) {
                    val ratio = newZoom / prevZoom
                    val fx = detector.focusX - leftMargin()
                    val fy = detector.focusY
                    panX = fx - (fx - panX) * ratio
                    panY = fy - (fy - panY) * ratio
                    zoomFactor = newZoom
                    clampPan()
                    onZoomChanged?.invoke(zoomFactor)
                    invalidate()
                }
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                scroller.forceFinished(true)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!drawEnabled) {
                    onToggleChrome?.invoke()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (drawEnabled) return false
                scroller.forceFinished(true)
                val targetZoom = if (zoomFactor > 1.25f) 1f else 2.4f
                val ratio = targetZoom / zoomFactor
                val fx = e.x - leftMargin()
                val fy = e.y
                panX = fx - (fx - panX) * ratio
                panY = fy - (fy - panY) * ratio
                zoomFactor = targetZoom
                clampPan()
                onZoomChanged?.invoke(zoomFactor)
                invalidate()
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (drawEnabled && e2.pointerCount == 1) return false
                onScrollActive?.invoke()
                if (singlePageMode && zoomFactor <= 1.05f && abs(distanceX) > abs(distanceY) * 0.85f) {
                    val atFirst = currentSinglePage == 0
                    val atLast = currentSinglePage >= pageCount - 1
                    val resisting = (atFirst && swipeOffsetX - distanceX > 0f) ||
                        (atLast && swipeOffsetX - distanceX < 0f)
                    val factor = if (resisting) 0.35f else 1f
                    swipeOffsetX -= distanceX * factor
                    invalidate()
                    return true
                }
                panX -= distanceX
                panY -= distanceY
                clampPan()
                reportPageIfChanged()
                invalidate()
                return true
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (drawEnabled) return false
                if (singlePageMode && zoomFactor <= 1.05f) {
                    return false
                }
                val (minX, maxX) = panXBounds()
                val (minY, maxY) = panYBounds()
                scroller.fling(
                    panX.toInt(),
                    panY.toInt(),
                    velocityX.toInt(),
                    velocityY.toInt(),
                    minX.toInt(),
                    maxX.toInt(),
                    minY.toInt(),
                    maxY.toInt()
                )
                postInvalidateOnAnimation()
                return true
            }
        }
    )

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            panX = scroller.currX.toFloat()
            panY = scroller.currY.toFloat()
            clampPan()
            reportPageIfChanged()
            postInvalidateOnAnimation()
        }
    }

    private fun screenToPageNorm(sx: Float, sy: Float): Triple<Int, Float, Float>? {
        val s = totalScale()
        val pageW = 1000f * s
        val localX = sx - leftMargin() - panX
        if (localX < 0f || localX > pageW) return null
        val normX = (localX / pageW).coerceIn(0f, 1f)

        if (singlePageMode) {
            val idx = currentSinglePage.coerceIn(0, pageCount - 1)
            val pageH = pageDocHeight(idx) * s
            val localY = sy - panY
            if (localY < 0f || localY > pageH) return null
            return Triple(idx, normX, (localY / pageH).coerceIn(0f, 1f))
        } else {
            val docY = (sy - panY) / s
            var acc = 0f
            for (i in 0 until pageCount) {
                val hDoc = pageDocHeight(i)
                if (docY >= acc && docY <= acc + hDoc) {
                    val normY = ((docY - acc) / hDoc).coerceIn(0f, 1f)
                    return Triple(i, normX, normY)
                }
                acc += hDoc + pageGapDoc
            }
            return null
        }
    }

    private fun tryEraseNear(pageIdx: Int, nx: Float, ny: Float) {
        val threshold = 0.045f
        for (i in strokes.indices.reversed()) {
            val st = strokes[i]
            if (st.pageIndex != pageIdx) continue
            if (st.points.any { hypot(it.first - nx, it.second - ny) < threshold }) {
                onStrokeErased?.invoke(i)
                return
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        val action = event.actionMasked
        val isMultiNow = event.pointerCount > 1 || scaleDetector.isInProgress || action == MotionEvent.ACTION_POINTER_DOWN

        // Any second finger or pinch-zoom immediately aborts & blocks drawing until ALL fingers lift
        if (isMultiNow) {
            if (!multiTouchBlock || activePts.isNotEmpty() || activeStrokePage != -1) {
                multiTouchBlock = true
                activePts.clear()
                activeStrokePage = -1
                strokeMovedPastSlop = false
                invalidate()
            }
        }

        if (drawEnabled) {
            if (multiTouchBlock) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    multiTouchBlock = false
                    activePts.clear()
                    activeStrokePage = -1
                    strokeMovedPastSlop = false
                    invalidate()
                }
                gestureDetector.onTouchEvent(event)
                return true
            }

            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    strokeDownTimeMs = event.eventTime
                    strokeDownX = event.x
                    strokeDownY = event.y
                    strokeMovedPastSlop = false
                    val hit = screenToPageNorm(event.x, event.y)
                    if (hit != null) {
                        if (isEraser) {
                            tryEraseNear(hit.first, hit.second, hit.third)
                        } else {
                            activeStrokePage = hit.first
                            activePts.clear()
                            activePts.add(Pair(hit.second, hit.third))
                        }
                        invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dist = hypot(event.x - strokeDownX, event.y - strokeDownY)
                    val elapsed = event.eventTime - strokeDownTimeMs
                    if (!strokeMovedPastSlop && dist >= 6f * density && elapsed >= 45L) {
                        strokeMovedPastSlop = true
                    }
                    val hit = screenToPageNorm(event.x, event.y)
                    if (hit != null) {
                        if (isEraser) {
                            if (strokeMovedPastSlop) tryEraseNear(hit.first, hit.second, hit.third)
                        } else if (hit.first == activeStrokePage) {
                            activePts.add(Pair(hit.second, hit.third))
                        }
                        if (strokeMovedPastSlop) invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!isEraser && strokeMovedPastSlop && activeStrokePage >= 0 && activePts.size >= 2) {
                        val completed = LiteStroke(
                            pageIndex = activeStrokePage,
                            isHighlighter = isHighlighter,
                            colorInt = penColor,
                            strokeWidthNorm = penWidthNorm,
                            points = activePts.toList()
                        )
                        onStrokeAdded?.invoke(completed)
                    }
                    activePts.clear()
                    activeStrokePage = -1
                    strokeMovedPastSlop = false
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    activePts.clear()
                    activeStrokePage = -1
                    strokeMovedPastSlop = false
                    invalidate()
                    return true
                }
            }
        }

        // Complete single-page horizontal swipe on finger lift
        if (singlePageMode && !drawEnabled && zoomFactor <= 1.05f &&
            (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) &&
            abs(swipeOffsetX) > 1f
        ) {
            if (swipeOffsetX <= -swipeThresholdPx && currentSinglePage < pageCount - 1) {
                currentSinglePage++
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                clampPan()
                reportPageIfChanged()
            } else if (swipeOffsetX >= swipeThresholdPx && currentSinglePage > 0) {
                currentSinglePage--
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                clampPan()
                reportPageIfChanged()
            }
            swipeOffsetX = 0f
            invalidate()
            return true
        }

        gestureDetector.onTouchEvent(event)
        return true
    }
}
