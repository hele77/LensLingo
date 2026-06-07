package com.lenslingo.app.ar

import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ArOverlayView 单元测试
 * 验证坐标映射、裁剪、边界条件
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArOverlayViewTest {

    private lateinit var overlayView: ArOverlayView

    @Before
    fun setup() {
        overlayView = ArOverlayView(ApplicationProvider.getApplicationContext())
    }

    @Test
    fun `mapBoundingBox - identical aspect ratio maps exactly`() {
        overlayView.updateTranslations(emptyList(), imgWidth = 1080, imgHeight = 1920)

        val bbox = RectF(0.1f, 0.1f, 0.5f, 0.3f)
        val result = overlayView.mapBoundingBox(bbox, viewWidth = 1080f, viewHeight = 1920f)

        assertEquals(108f, result.left, 0.5f)
        assertEquals(192f, result.top, 0.5f)
        assertEquals(540f, result.right, 0.5f)
        assertEquals(576f, result.bottom, 0.5f)
    }

    @Test
    fun `mapBoundingBox - FILL_CENTER scaling with wider view`() {
        // 图像是 4:3，View 是 16:9 → FILL_CENTER 会按高度缩放，宽度溢出被裁剪
        overlayView.updateTranslations(emptyList(), imgWidth = 400, imgHeight = 300)

        val bbox = RectF(0f, 0f, 1f, 1f)  // 全图
        val result = overlayView.mapBoundingBox(bbox, viewWidth = 1600f, viewHeight = 900f)

        // scale = max(1600/400, 900/300) = max(4, 3) = 4
        // scaledW = 400*4 = 1600, scaledH = 300*4 = 1200
        // offsetX = (1600-1600)/2 = 0, offsetY = (900-1200)/2 = -150
        assertEquals(0f, result.left, 0.5f)
        assertEquals(-150f, result.top, 0.5f)
        assertEquals(1600f, result.right, 0.5f)
        assertEquals(1050f, result.bottom, 0.5f)
    }

    @Test
    fun `mapBoundingBox - zero image dimensions fallback to view size`() {
        overlayView.updateTranslations(emptyList(), imgWidth = 0, imgHeight = 0)

        val bbox = RectF(0.25f, 0.25f, 0.75f, 0.75f)
        val result = overlayView.mapBoundingBox(bbox, viewWidth = 800f, viewHeight = 1200f)

        // Fallback: image dimensions = view dimensions, scale = 1
        assertEquals(200f, result.left, 0.5f)
        assertEquals(300f, result.top, 0.5f)
        assertEquals(600f, result.right, 0.5f)
        assertEquals(900f, result.bottom, 0.5f)
    }

    @Test
    fun `mapBoundingBox - partial box inside normalized coordinates`() {
        overlayView.updateTranslations(emptyList(), imgWidth = 1000, imgHeight = 2000)

        val bbox = RectF(0.2f, 0.1f, 0.6f, 0.4f)
        val result = overlayView.mapBoundingBox(bbox, viewWidth = 1000f, viewHeight = 2000f)

        assertEquals(200f, result.left, 0.5f)
        assertEquals(200f, result.top, 0.5f)
        assertEquals(600f, result.right, 0.5f)
        assertEquals(800f, result.bottom, 0.5f)
    }
}
