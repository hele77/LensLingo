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
 * 输出每个文字块的英文原文和归一化 Bounding Box
 */
class OcrEngine {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * 识别 ImageProxy 中的文字
     * @return 识别到的文字块列表（已归一化坐标）
     */
    suspend fun recognizeText(imageProxy: ImageProxy): List<TextBlock> {
        return suspendCancellableCoroutine { continuation ->
            val mediaImage: Image? = imageProxy.image
            if (mediaImage == null) {
                imageProxy.close()
                continuation.resume(emptyList())
                return@suspendCancellableCoroutine
            }

            val inputImage = InputImage.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees
            )

            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    val blocks = parseTextBlocks(
                        visionText,
                        imageProxy.width.toFloat(),
                        imageProxy.height.toFloat()
                    )
                    imageProxy.close()
                    continuation.resume(blocks)
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "OCR failed: ${e.message}")
                    imageProxy.close()
                    continuation.resumeWithException(e)
                }
        }
    }

    /**
     * 将 ML Kit 识别结果转换为 TextBlock 列表
     * Bounding Box 归一化为 [0.0, 1.0] 范围（相对于图像宽高）
     */
    private fun parseTextBlocks(
        visionText: Text,
        imageWidth: Float,
        imageHeight: Float
    ): List<TextBlock> {
        val results = mutableListOf<TextBlock>()

        for (block in visionText.textBlocks) {
            // 过滤掉过短或非英文主体内容
            if (block.text.trim().length < 1) continue
            if (!containsLatinChars(block.text)) continue

            val boundingBox = block.boundingBox ?: continue

            // 归一化坐标
            val normalizedRect = RectF(
                boundingBox.left / imageWidth,
                boundingBox.top / imageHeight,
                boundingBox.right / imageWidth,
                boundingBox.bottom / imageHeight
            )

            // 合并该 block 下所有 line 的文本
            val fullText = block.lines.joinToString(" ") { line ->
                line.elements.joinToString(" ") { it.text }
            }.trim()

            if (fullText.isNotEmpty()) {
                results.add(
                    TextBlock(
                        text = fullText,
                        boundingBox = normalizedRect,
                        confidence = 1.0f
                    )
                )
            }
        }

        Log.i(TAG, "OCR detected ${results.size} text blocks")
        return results
    }

    /**
     * 检查文本是否包含拉丁字符（英文为主）
     */
    private fun containsLatinChars(text: String): Boolean {
        val latinCount = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        return latinCount > 0
    }

    fun close() {
        recognizer.close()
    }

    companion object {
        private const val TAG = "OcrEngine"
    }
}
