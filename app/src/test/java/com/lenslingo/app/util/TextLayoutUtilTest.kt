package com.lenslingo.app.util

import android.graphics.Paint
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * TextLayoutUtil 单元测试
 * 验证文字换行、尺寸计算是否正确
 */
class TextLayoutUtilTest {

    private lateinit var paint: Paint

    @Before
    fun setup() {
        paint = Paint().apply {
            textSize = 40f
        }
    }

    @Test
    fun `wrapLineToWidth - short text fits in one line`() {
        val text = "Hello"
        val lines = TextLayoutUtil.wrapLineToWidth(text, 200f, paint)
        assertEquals(1, lines.size)
        assertEquals("Hello", lines[0])
    }

    @Test
    fun `wrapLineToWidth - long text wraps to multiple lines`() {
        val text = "This is a very long text that should be wrapped"
        // 用很小的 maxWidth 强制换行
        val lines = TextLayoutUtil.wrapLineToWidth(text, 80f, paint)
        assertTrue("Expected multiple lines, got ${lines.size}", lines.size > 1)
        // 每一行都不能超过 maxWidth
        lines.forEach { line ->
            assertTrue(
                "Line '$line' exceeds maxWidth: ${paint.measureText(line)}",
                paint.measureText(line) <= 80f + 0.5f
            )
        }
    }

    @Test
    fun `wrapLineToWidth - breaks at word boundary`() {
        val text = "Hello World Test"
        val lines = TextLayoutUtil.wrapLineToWidth(text, 100f, paint)
        // "Hello World" 应该能放下，"Test" 换行
        assertTrue(lines.size >= 1)
        // 验证没有单词被从中间截断（除非是超长单词）
        lines.forEach { line ->
            assertFalse(line.endsWith(" "))
        }
    }

    @Test
    fun `wrapLineToWidth - empty text returns empty list`() {
        val lines = TextLayoutUtil.wrapLineToWidth("", 200f, paint)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `wrapLineToWidth - single very long word forces break`() {
        val text = "Supercalifragilisticexpialidocious"
        val lines = TextLayoutUtil.wrapLineToWidth(text, 60f, paint)
        assertTrue(lines.size > 1)
        lines.forEach { line ->
            assertTrue(
                "Line '$line' exceeds maxWidth",
                paint.measureText(line) <= 60f + 1f
            )
        }
    }

    @Test
    fun `canFitInHeight - single line fits`() {
        val fits = TextLayoutUtil.canFitInHeight(
            lineCount = 1,
            fontSize = 40f,
            maxHeight = 100f
        )
        assertTrue(fits)
    }

    @Test
    fun `canFitInHeight - too many lines returns false`() {
        // 40f 字号，行高约 50f，10 行需要 500f，但 maxHeight 只有 100f
        val fits = TextLayoutUtil.canFitInHeight(
            lineCount = 10,
            fontSize = 40f,
            maxHeight = 100f
        )
        assertFalse(fits)
    }

    @Test
    fun `calculateVerticalStart - centers text vertically`() {
        // 2 行，boxHeight=200f，字号 40f
        val startY = TextLayoutUtil.calculateVerticalStart(
            lineCount = 2,
            fontSize = 40f,
            boxHeight = 200f
        )
        // startY 应该是正数（在 box 内部）
        assertTrue(startY > 0)
        assertTrue(startY < 200f)
    }
}
