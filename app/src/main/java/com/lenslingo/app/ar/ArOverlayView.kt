package com.lenslingo.app.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.util.AttributeSet
import android.util.Log
import android.view.View
import androidx.core.graphics.ColorUtils
import com.lenslingo.app.data.TranslationResult
import com.lenslingo.app.util.TextLayoutUtil

/**
 * AR 翻译叠加层
 * 基于 Canvas 自定义 View，覆盖在 CameraX PreviewView 上方
 *
 * 修复内容：
 * - 多行文字渲染：支持 \n 换行 + 自动换行，避免长文本压缩成单行小字
 * - 垂直居中分布：多行文字在 bounding box 内均匀排列
 */
class ArOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var translationResults: List<TranslationResult> = emptyList()
    private var previewBitmap: Bitmap? = null

    // 相机图像的实际宽高（旋转后）
    private var imageWidth: Int = 0
    private var imageHeight: Int = 0

    // 文字绘制 Paint
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    // 背景遮罩 Paint
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val overlayRect = RectF()

    /**
     * 更新翻译结果
     */
    fun updateTranslations(
        results: List<TranslationResult>,
        imgWidth: Int = 0,
        imgHeight: Int = 0
    ) {
        translationResults = results
        if (imgWidth > 0) imageWidth = imgWidth
        if (imgHeight > 0) imageHeight = imgHeight
        invalidate()
    }

    /**
     * 更新用于颜色采样的预览帧
     */
    fun updatePreviewBitmap(bitmap: Bitmap?) {
        previewBitmap = bitmap
    }

    /**
     * 清空叠加
     */
    fun clearOverlay() {
        translationResults = emptyList()
        previewBitmap = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (translationResults.isEmpty()) return

        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        if (viewWidth <= 0 || viewHeight <= 0) return

        for (result in translationResults) {
            drawSingleTranslation(canvas, result, viewWidth, viewHeight)
        }
    }

    /**
     * 将归一化的 OCR BoundingBox 映射到 View 坐标系
     * internal 可见性以便单元测试
     */
    internal fun mapBoundingBox(bbox: RectF, viewWidth: Float, viewHeight: Float): RectF {
        val imgW = if (imageWidth > 0) imageWidth.toFloat() else viewWidth
        val imgH = if (imageHeight > 0) imageHeight.toFloat() else viewHeight

        val scaleX = viewWidth / imgW
        val scaleY = viewHeight / imgH
        val scale = maxOf(scaleX, scaleY)

        val scaledW = imgW * scale
        val scaledH = imgH * scale

        val offsetX = (viewWidth - scaledW) / 2f
        val offsetY = (viewHeight - scaledH) / 2f

        return RectF(
            bbox.left * scaledW + offsetX,
            bbox.top * scaledH + offsetY,
            bbox.right * scaledW + offsetX,
            bbox.bottom * scaledH + offsetY
        )
    }

    private fun drawSingleTranslation(
        canvas: Canvas,
        result: TranslationResult,
        viewWidth: Float,
        viewHeight: Float
    ) {
        val bbox = result.originalBlock.boundingBox
        val translatedText = result.translatedText

        if (translatedText.isBlank()) return

        val mapped = mapBoundingBox(bbox, viewWidth, viewHeight)

        val left = mapped.left
        val top = mapped.top
        val right = mapped.right
        val bottom = mapped.bottom
        val boxWidth = right - left
        val boxHeight = bottom - top

        if (boxWidth < MIN_BOX_SIZE || boxHeight < MIN_BOX_SIZE) return

        // 裁剪到 View 范围内
        val clippedLeft = left.coerceIn(0f, viewWidth)
        val clippedTop = top.coerceIn(0f, viewHeight)
        val clippedRight = right.coerceIn(0f, viewWidth)
        val clippedBottom = bottom.coerceIn(0f, viewHeight)
        if (clippedRight - clippedLeft < MIN_BOX_SIZE) return

        val clippedWidth = clippedRight - clippedLeft
        val clippedHeight = clippedBottom - clippedTop

        // 背景色
        val bgColor = sampleBackgroundColor(clippedLeft, clippedTop, clippedRight, clippedBottom, viewWidth, viewHeight)
        val adjustedBgColor = adjustColorForReadability(bgColor)
        val textColor = getContrastingTextColor(adjustedBgColor)

        // 绘制圆角背景
        overlayPaint.color = adjustedBgColor
        overlayRect.set(
            clippedLeft - PADDING,
            clippedTop - PADDING,
            clippedRight + PADDING,
            clippedBottom + PADDING
        )
        val cornerRadius = (clippedHeight * 0.15f).coerceIn(4f, 12f)
        canvas.drawRoundRect(overlayRect, cornerRadius, cornerRadius, overlayPaint)

        // 绘制多行翻译文字
        textPaint.color = textColor
        drawMultiLineText(
            canvas = canvas,
            text = translatedText,
            boxLeft = clippedLeft,
            boxTop = clippedTop,
            boxWidth = clippedWidth,
            boxHeight = clippedHeight
        )
    }

    /**
     * 多行文字绘制：支持换行 + 自动折行 + 字号自适应
     */
    private fun drawMultiLineText(
        canvas: Canvas,
        text: String,
        boxLeft: Float,
        boxTop: Float,
        boxWidth: Float,
        boxHeight: Float
    ) {
        if (boxWidth <= 0 || boxHeight <= 0) return

        val maxTextWidth = boxWidth - PADDING * 2
        val maxTextHeight = boxHeight - PADDING * 2

        // 1. 先按原始换行符拆分
        val rawLines = text.split("\n")

        // 2. 计算合适的字号（从最大开始尝试，直到所有行都能放下）
        var fontSize = (boxHeight * FONT_SIZE_RATIO).coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
        textPaint.textSize = fontSize

        var wrappedLines: List<String>
        var lineHeight: Float
        var totalTextHeight: Float

        // 逐步缩小字号，直到文字能放进 box
        while (fontSize >= MIN_FONT_SIZE) {
            textPaint.textSize = fontSize
            val fm = textPaint.fontMetrics
            lineHeight = fm.descent - fm.ascent + LINE_SPACING_EXTRA

            // 对每一行做自动折行（使用 TextLayoutUtil）
            wrappedLines = rawLines.flatMap { line ->
                TextLayoutUtil.wrapLineToWidth(line, maxTextWidth, textPaint)
            }

            totalTextHeight = wrappedLines.size * lineHeight

            if (totalTextHeight <= maxTextHeight && wrappedLines.all { textPaint.measureText(it) <= maxTextWidth }) {
                // 找到了合适的字号
                break
            }

            fontSize -= 1f
        }

        if (fontSize < MIN_FONT_SIZE) {
            fontSize = MIN_FONT_SIZE
            textPaint.textSize = fontSize
        }

        // 重新计算最终参数
        val fm = textPaint.fontMetrics
        val lineHeight = fm.descent - fm.ascent + LINE_SPACING_EXTRA
        val wrappedLines = rawLines.flatMap { line ->
            TextLayoutUtil.wrapLineToWidth(line, maxTextWidth, textPaint)
        }
        val totalTextHeight = wrappedLines.size * lineHeight

        // 垂直居中起始 Y
        val centerX = boxLeft + boxWidth / 2f
        val startY = boxTop + (boxHeight - totalTextHeight) / 2f - fm.ascent

        // 逐行绘制
        wrappedLines.forEachIndexed { index, line ->
            val lineY = startY + index * lineHeight
            canvas.drawText(line, centerX, lineY, textPaint)
        }
    }

    private fun sampleBackgroundColor(
        left: Float, top: Float, right: Float, bottom: Float,
        viewWidth: Float, viewHeight: Float
    ): Int {
        val bitmap = previewBitmap ?: return DEFAULT_OVERLAY_COLOR

        return try {
            val bitmapLeft = ((left / viewWidth) * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val bitmapTop = ((top / viewHeight) * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            val bitmapRight = ((right / viewWidth) * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val bitmapBottom = ((bottom / viewHeight) * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)

            if (bitmapRight <= bitmapLeft || bitmapBottom <= bitmapTop) return DEFAULT_OVERLAY_COLOR

            var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0L
            val sampleStep = 4

            for (y in bitmapTop until bitmapBottom step sampleStep) {
                for (x in bitmapLeft until bitmapRight step sampleStep) {
                    val pixel = bitmap.getPixel(x, y)
                    rSum += Color.red(pixel)
                    gSum += Color.green(pixel)
                    bSum += Color.blue(pixel)
                    count++
                }
            }

            if (count == 0L) return DEFAULT_OVERLAY_COLOR
            Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        } catch (e: Exception) {
            Log.w(TAG, "Color sampling failed: ${e.message}")
            DEFAULT_OVERLAY_COLOR
        }
    }

    private fun adjustColorForReadability(color: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[2] = if (hsl[2] > 0.5f) 0.25f else 0.20f
        val adjustedColor = ColorUtils.HSLToColor(hsl)
        return ColorUtils.setAlphaComponent(adjustedColor, OVERLAY_ALPHA)
    }

    private fun getContrastingTextColor(backgroundColor: Int): Int {
        val luminance = ColorUtils.calculateLuminance(backgroundColor)
        return if (luminance > 0.179) Color.BLACK else Color.WHITE
    }

    companion object {
        private const val TAG = "ArOverlayView"
        private const val FONT_SIZE_RATIO = 0.80f
        private const val MIN_FONT_SIZE = 12f
        private const val MAX_FONT_SIZE = 72f
        private const val MIN_BOX_SIZE = 20f
        private const val PADDING = 4f
        private const val OVERLAY_ALPHA = 0xCC
        private const val LINE_SPACING_EXTRA = 2f  // 行间距额外像素
        private val DEFAULT_OVERLAY_COLOR = ColorUtils.setAlphaComponent(
            Color.parseColor("#1565C0"), 0xCC
        )
    }
}
