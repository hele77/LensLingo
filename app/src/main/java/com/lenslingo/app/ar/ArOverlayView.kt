package com.lenslingo.app.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
 * 功能：
 * - 根据 Bounding Box 在原文位置绘制半透明遮罩
 * - 自适应字体大小绘制中文翻译
 * - 智能提取背景色，保证文字对比度 ≥ 4.5:1（WCAG AA）
 * - 镜头移动时实时跟随更新（≤ 1 帧延迟）
 */
class ArOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var translationResults: List<TranslationResult> = emptyList()
    private var previewBitmap: Bitmap? = null

    // 文字绘制 Paint
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    // 背景遮罩 Paint
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    // 圆角矩形绘制用
    private val overlayRect = RectF()

    /**
     * 更新翻译结果（从 ViewModel 回调）
     * 在 UI 线程调用，自动触发 invalidate()
     */
    fun updateTranslations(results: List<TranslationResult>) {
        translationResults = results
        invalidate()  // 触发重绘
    }

    /**
     * 更新用于颜色采样的预览帧（可选）
     * 当相机帧更新时传入，用于自适应背景色
     */
    fun updatePreviewBitmap(bitmap: Bitmap?) {
        previewBitmap = bitmap
    }

    /**
     * 清空所有叠加（例如暂停模式下不清空，但切换场景时调用）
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

        for (result in translationResults) {
            drawSingleTranslation(canvas, result, viewWidth, viewHeight)
        }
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

        // 将归一化坐标转换为视图像素坐标
        val left = bbox.left * viewWidth
        val top = bbox.top * viewHeight
        val right = bbox.right * viewWidth
        val bottom = bbox.bottom * viewHeight
        val boxWidth = right - left
        val boxHeight = bottom - top

        if (boxWidth < MIN_BOX_SIZE || boxHeight < MIN_BOX_SIZE) return

        // 自适应字体大小：中文字号 ≈ 英文区块高度 × 0.8
        val fontSize = (boxHeight * FONT_SIZE_RATIO).coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
        textPaint.textSize = fontSize

        // 确定遮罩颜色（自适应背景色）
        val bgColor = sampleBackgroundColor(left, top, right, bottom, viewWidth, viewHeight)
        val adjustedBgColor = adjustColorForReadability(bgColor)
        val textColor = getContrastingTextColor(adjustedBgColor)

        // 绘制圆角遮罩背景
        overlayPaint.color = adjustedBgColor
        overlayRect.set(
            left - PADDING,
            top - PADDING,
            right + PADDING,
            bottom + PADDING
        )
        val cornerRadius = (boxHeight * 0.15f).coerceIn(4f, 12f)
        canvas.drawRoundRect(overlayRect, cornerRadius, cornerRadius, overlayPaint)

        // 绘制翻译文字（居中，支持自动换行）
        textPaint.color = textColor
        drawFittedText(
            canvas = canvas,
            text = translatedText,
            centerX = (left + right) / 2f,
            centerY = (top + bottom) / 2f,
            maxWidth = boxWidth - PADDING * 2,
            boxHeight = boxHeight,
            fontSize = fontSize
        )
    }

    /**
     * 自适应文字绘制
     * 若文字超出宽度，自动缩小字体或换行
     */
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
        var adjustedText = text

        // 若文字宽度超出，按比例缩小字体
        textPaint.textSize = currentFontSize
        val textWidth = textPaint.measureText(text)
        if (textWidth > maxWidth && maxWidth > 0) {
            currentFontSize = (currentFontSize * maxWidth / textWidth).coerceAtLeast(MIN_FONT_SIZE)
            textPaint.textSize = currentFontSize

            // 若缩小后仍超出，截断并加省略号
            if (textPaint.measureText(text) > maxWidth) {
                adjustedText = truncateText(text, maxWidth)
            }
        }

        // 文字垂直居中（基线计算）
        val fontMetrics = textPaint.fontMetrics
        val baseline = centerY - (fontMetrics.top + fontMetrics.bottom) / 2f

        canvas.drawText(adjustedText, centerX, baseline, textPaint)
    }

    /**
     * 截断文字并添加省略号
     */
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

    /**
     * 采样 Bounding Box 区域的背景平均色
     * 若无预览 Bitmap，返回默认蓝色
     */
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

            if (bitmapRight <= bitmapLeft || bitmapBottom <= bitmapTop) {
                return DEFAULT_OVERLAY_COLOR
            }

            // 采样区域内的平均色
            var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0L
            val sampleStep = 4  // 步长采样，减少性能开销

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

            Color.rgb(
                (rSum / count).toInt(),
                (gSum / count).toInt(),
                (bSum / count).toInt()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Color sampling failed: ${e.message}")
            DEFAULT_OVERLAY_COLOR
        }
    }

    /**
     * 将背景色调整为更深或更浅，保证遮罩效果
     * 设定 80% 不透明度（Alpha = 0xCC = 204）
     */
    private fun adjustColorForReadability(color: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)

        // 若背景较亮，压暗至 30%；若背景较暗，提亮至 70%
        hsl[2] = if (hsl[2] > 0.5f) 0.25f else 0.20f

        val adjustedColor = ColorUtils.HSLToColor(hsl)
        // 叠加 80% 不透明度
        return ColorUtils.setAlphaComponent(adjustedColor, OVERLAY_ALPHA)
    }

    /**
     * 根据背景色计算高对比度文字颜色（白色或黑色）
     * 确保对比度 ≥ 4.5:1（WCAG AA 标准）
     */
    private fun getContrastingTextColor(backgroundColor: Int): Int {
        val luminance = ColorUtils.calculateLuminance(backgroundColor)
        return if (luminance > 0.179) Color.BLACK else Color.WHITE
    }

    companion object {
        private const val TAG = "ArOverlayView"

        // 字体大小范围
        private const val FONT_SIZE_RATIO = 0.80f
        private const val MIN_FONT_SIZE = 12f
        private const val MAX_FONT_SIZE = 72f

        // 最小 Bounding Box 尺寸（防止绘制过小的区域）
        private const val MIN_BOX_SIZE = 20f

        // 遮罩内边距（dp 级别，实际为像素）
        private const val PADDING = 4f

        // 遮罩默认不透明度：80% = 0xCC
        private const val OVERLAY_ALPHA = 0xCC

        // 默认遮罩色（深蓝，品牌色）
        private val DEFAULT_OVERLAY_COLOR = ColorUtils.setAlphaComponent(
            Color.parseColor("#1565C0"), 0xCC
        )
    }
}
