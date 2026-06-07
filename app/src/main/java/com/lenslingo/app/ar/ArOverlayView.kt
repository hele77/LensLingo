package com.lenslingo.app.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.Log
import android.view.View
import androidx.core.graphics.ColorUtils
import com.lenslingo.app.data.TranslationResult

/**
 * AR 翻译叠加层
 * 基于 Canvas 自定义 View，覆盖在 CameraX PreviewView 上方
 *
 * 坐标系修正说明：
 * ML Kit OCR 坐标基于"旋转后正立图像"，但 PreviewView 在竖屏时
 * 显示的是旋转后的画面，因此二者坐标系是一致的。
 * 关键：PreviewView 通常使用 FILL_CENTER 或 FIT_CENTER 缩放，
 * 需要根据 PreviewView 的实际显示区域（可能有黑边）做偏移修正。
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
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    // 背景遮罩 Paint
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val overlayRect = RectF()
    private val mappedRect = RectF()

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
     *
     * PreviewView 默认使用 FILL_CENTER（填满View，等比缩放，超出裁剪）
     * 需要计算实际缩放比和偏移量
     */
    private fun mapBoundingBox(bbox: RectF, viewWidth: Float, viewHeight: Float): RectF {
        val imgW = if (imageWidth > 0) imageWidth.toFloat() else viewWidth
        val imgH = if (imageHeight > 0) imageHeight.toFloat() else viewHeight

        // 计算 FILL_CENTER 缩放比（以填满 view 为准）
        val scaleX = viewWidth / imgW
        val scaleY = viewHeight / imgH
        val scale = maxOf(scaleX, scaleY)  // FILL_CENTER 取大值

        // 缩放后图像在 view 中的实际尺寸
        val scaledW = imgW * scale
        val scaledH = imgH * scale

        // 居中偏移（可能超出 view 边界，负值表示裁剪）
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

        // 映射到 View 坐标系
        val mapped = mapBoundingBox(bbox, viewWidth, viewHeight)

        val left = mapped.left
        val top = mapped.top
        val right = mapped.right
        val bottom = mapped.bottom
        val boxWidth = right - left
        val boxHeight = bottom - top

        if (boxWidth < MIN_BOX_SIZE || boxHeight < MIN_BOX_SIZE) return

        // 裁剪到 View 范围内（防止绘制超出）
        val clippedLeft = left.coerceIn(0f, viewWidth)
        val clippedTop = top.coerceIn(0f, viewHeight)
        val clippedRight = right.coerceIn(0f, viewWidth)
        val clippedBottom = bottom.coerceIn(0f, viewHeight)
        if (clippedRight - clippedLeft < MIN_BOX_SIZE) return

        // 字体大小：根据 box 高度自适应
        val fontSize = (boxHeight * FONT_SIZE_RATIO).coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
        textPaint.textSize = fontSize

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
        val cornerRadius = (boxHeight * 0.15f).coerceIn(4f, 12f)
        canvas.drawRoundRect(overlayRect, cornerRadius, cornerRadius, overlayPaint)

        // 绘制翻译文字
        textPaint.color = textColor
        drawFittedText(
            canvas = canvas,
            text = translatedText,
            centerX = (clippedLeft + clippedRight) / 2f,
            centerY = (clippedTop + clippedBottom) / 2f,
            maxWidth = (clippedRight - clippedLeft) - PADDING * 2,
            boxHeight = clippedBottom - clippedTop,
            fontSize = fontSize
        )
    }

    private fun drawFittedText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        centerY: Float,
        maxWidth: Float,
        boxHeight: Float,
        fontSize: Float
    ) {
        var currentFontSize = fontSize
        textPaint.textSize = currentFontSize

        val textWidth = textPaint.measureText(text)
        var adjustedText = text

        if (textWidth > maxWidth && maxWidth > 0) {
            currentFontSize = (currentFontSize * maxWidth / textWidth).coerceAtLeast(MIN_FONT_SIZE)
            textPaint.textSize = currentFontSize

            if (textPaint.measureText(text) > maxWidth) {
                adjustedText = truncateText(text, maxWidth)
            }
        }

        val fontMetrics = textPaint.fontMetrics
        val baseline = centerY - (fontMetrics.top + fontMetrics.bottom) / 2f
        canvas.drawText(adjustedText, centerX, baseline, textPaint)
    }

    private fun truncateText(text: String, maxWidth: Float): String {
        val ellipsis = "…"
        val ellipsisWidth = textPaint.measureText(ellipsis)
        val availableWidth = maxWidth - ellipsisWidth

        for (i in text.indices.reversed()) {
            val sub = text.substring(0, i)
            if (textPaint.measureText(sub) <= availableWidth) {
                return sub + ellipsis
            }
        }
        return ellipsis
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
        private val DEFAULT_OVERLAY_COLOR = ColorUtils.setAlphaComponent(
            Color.parseColor("#1565C0"), 0xCC
        )
    }
}
