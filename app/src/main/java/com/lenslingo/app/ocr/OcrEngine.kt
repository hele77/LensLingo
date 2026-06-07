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

            // 过滤：长度 ≤ 2、纯数字、纯标点、非拉丁字符
            if (!isWorthTranslating(fullText)) continue

            val boundingBox = block.boundingBox ?: continue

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

        Log.i(TAG, "OCR detected ${results.size} translatable blocks (rotation=${0})")
        return results
    }

    /**
     * 判断一段文字是否值得翻译
     * 过滤规则：
     * - 拉丁字母总数 ≤ 2（如"OK"、单字母等）
     * - 纯数字或纯标点
     * - 不含拉丁字母
     */
    private fun isWorthTranslating(text: String): Boolean {
        if (text.length < 2) return false

        val latinCount = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        if (latinCount <= 2) return false

        // 纯数字/符号（去掉空格后全是非字母）
        val letterOnly = text.filter { it.isLetter() }
        if (letterOnly.isEmpty()) return false

        // 只有1个单词且长度≤2（如 "OK", "Hi"）
        val words = text.trim().split("\\s+".toRegex()).filter { it.isNotEmpty() }
        if (words.size == 1 && words[0].length <= 2) return false

        return true
    }

    fun close() {
        recognizer.close()
    }

    companion object {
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
