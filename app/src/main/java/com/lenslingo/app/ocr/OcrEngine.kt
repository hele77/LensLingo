package com.lenslingo.app.ocr

import android.graphics.RectF
import android.media.Image
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.lenslingo.app.data.TextBlock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR 文字识别器
 * 基于 Google ML Kit Text Recognition（完全离线）
 *
 * BoundingBox 坐标系说明：
 * - ML Kit 返回的坐标基于 **旋转后** 的图像（即正立图像）
 * - 归一化时使用旋转后的宽高（竖屏时 width/height 已经是正立的值）
 * - 输出中附带 rotationDegrees 供 ArOverlayView 做最终坐标映射
 *
 * 过滤逻辑（修复后）：
 * - 只按渲染高度过滤（boundingBox.height() < MIN_HEIGHT_PX 不翻译）
 * - 用户需求：文字太小时不翻，拉近了字大了再翻
 * - 不再按字符数过滤短词
 */
class OcrEngine {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * 识别 ImageProxy 中的文字
     * @return 识别到的文字块列表（坐标相对于旋转后图像，已归一化到 0.0~1.0）
     */
    suspend fun recognizeText(imageProxy: ImageProxy): OcrResult {
        return suspendCancellableCoroutine { continuation ->
            val mediaImage: Image? = imageProxy.image
            if (mediaImage == null) {
                imageProxy.close()
                continuation.resume(OcrResult(emptyList(), 0, 0, 0))
                return@suspendCancellableCoroutine
            }

            val rotationDegrees = imageProxy.imageInfo.rotationDegrees

            // InputImage 会根据 rotationDegrees 自动旋转，ML Kit 坐标基于旋转后图像
            val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)

            // 旋转后图像的实际宽高
            val (imgWidth, imgHeight) = if (rotationDegrees == 90 || rotationDegrees == 270) {
                imageProxy.height.toFloat() to imageProxy.width.toFloat()
            } else {
                imageProxy.width.toFloat() to imageProxy.height.toFloat()
            }

            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    val blocks = parseTextBlocks(visionText, imgWidth, imgHeight)
                    imageProxy.close()
                    continuation.resume(OcrResult(blocks, rotationDegrees, imgWidth.toInt(), imgHeight.toInt()))
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "OCR failed: ${e.message}")
                    imageProxy.close()
                    continuation.resumeWithException(e)
                }
        }
    }

    private fun parseTextBlocks(
        visionText: Text,
        imageWidth: Float,
        imageHeight: Float
    ): List<TextBlock> {
        val results = mutableListOf<TextBlock>()

        for (block in visionText.textBlocks) {
            val fullText = block.lines.joinToString(" ") { line ->
                line.elements.joinToString(" ") { it.text }
            }.trim()

            if (fullText.isBlank()) continue

            val boundingBox = block.boundingBox ?: continue

            // ========== 核心过滤逻辑（按渲染高度，非字符数）==========
            // 图像内原始高度小于阈值时不翻译（太小看不清，拉近了字大了再翻）
            // MIN_HEIGHT_PX = 24px：对 1080p 竖屏（imageHeight=1920）约占 1.25%
            // 这意味着只有当相机对准后文字在屏幕上看起来足够大时才会翻译
            if (boundingBox.height() < MIN_HEIGHT_PX) continue
            // =========================================================

            val normalizedRect = RectF(
                boundingBox.left / imageWidth,
                boundingBox.top / imageHeight,
                boundingBox.right / imageWidth,
                boundingBox.bottom / imageHeight
            )

            results.add(
                TextBlock(
                    text = fullText,
                    boundingBox = normalizedRect,
                    confidence = 1.0f
                )
            )
        }

        Log.i(TAG, "OCR detected ${results.size} blocks above height threshold ($MIN_HEIGHT_PX px)")
        return results
    }

    fun close() {
        recognizer.close()
    }

    companion object {
        // 最小渲染高度阈值：文字在图像中原始高度小于此值时不翻译
        // 用户需求：拉近了字大了再翻，避免小字翻译出来看不清
        private const val MIN_HEIGHT_PX = 24
        private const val TAG = "OcrEngine"
    }
}

/**
 * OCR 结果封装，携带坐标系信息
 */
data class OcrResult(
    val blocks: List<TextBlock>,
    val rotationDegrees: Int,
    val imageWidth: Int,
    val imageHeight: Int
)