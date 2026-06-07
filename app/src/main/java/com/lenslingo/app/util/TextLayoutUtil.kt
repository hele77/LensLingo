package com.lenslingo.app.util

import android.graphics.Paint

/**
 * 文字排版工具
 * 提供可单元测试的文字换行、尺寸计算功能
 */
object TextLayoutUtil {

    /**
     * 将单行文本按最大宽度自动折行
     * @param text 原文本
     * @param maxWidth 最大宽度（像素）
     * @param paint 用于测量文字宽度的 Paint
     * @return 折行后的文本行列表
     */
    fun wrapLineToWidth(text: String, maxWidth: Float, paint: Paint): List<String> {
        if (text.isEmpty()) return emptyList()
        if (paint.measureText(text) <= maxWidth) return listOf(text)

        val lines = mutableListOf<String>()
        var remaining = text.trim()

        while (remaining.isNotEmpty()) {
            var low = 0
            var high = remaining.length
            var bestBreak = 0

            while (low <= high) {
                val mid = (low + high) / 2
                val sub = remaining.substring(0, mid.coerceAtMost(remaining.length))
                val width = paint.measureText(sub)
                if (width <= maxWidth) {
                    bestBreak = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }

            if (bestBreak == 0) {
                bestBreak = 1
            }

            // 尝试在单词边界截断
            var breakPoint = bestBreak
            if (breakPoint < remaining.length) {
                val lastSpace = remaining.lastIndexOf(' ', breakPoint)
                if (lastSpace > 0 && lastSpace > breakPoint * 0.5f) {
                    breakPoint = lastSpace
                }
            }

            lines.add(remaining.substring(0, breakPoint).trimEnd())
            remaining = remaining.substring(breakPoint).trimStart()
        }

        return lines
    }

    /**
     * 计算多行文字在指定字号下是否能放入指定高度
     */
    fun canFitInHeight(
        lineCount: Int,
        fontSize: Float,
        maxHeight: Float,
        lineSpacingExtra: Float = 2f
    ): Boolean {
        val paint = Paint().apply { textSize = fontSize }
        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent + lineSpacingExtra
        return lineCount * lineHeight <= maxHeight
    }

    /**
     * 计算多行文字的垂直起始位置（居中）
     */
    fun calculateVerticalStart(
        lineCount: Int,
        fontSize: Float,
        boxHeight: Float,
        lineSpacingExtra: Float = 2f
    ): Float {
        val paint = Paint().apply { textSize = fontSize }
        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent + lineSpacingExtra
        val totalHeight = lineCount * lineHeight
        return (boxHeight - totalHeight) / 2f - fm.ascent
    }
}
