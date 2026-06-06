package com.lenslingo.app.data

import android.graphics.RectF

/**
 * OCR 识别到的单个文本块
 * @param text 识别的英文原文
 * @param boundingBox 在预览坐标系中的边界框（归一化为 0.0~1.0）
 * @param confidence 识别置信度（0.0~1.0）
 */
data class TextBlock(
    val text: String,
    val boundingBox: RectF,
    val confidence: Float = 1.0f
)

/**
 * 翻译结果 —— 单个文本块的翻译
 * @param originalBlock 原始 OCR 块
 * @param translatedText 翻译后的中文文本
 * @param isOffline 是否使用离线翻译
 */
data class TranslationResult(
    val originalBlock: TextBlock,
    val translatedText: String,
    val isOffline: Boolean = true
)

/**
 * 翻译模型下载状态
 */
sealed class ModelDownloadState {
    object NotDownloaded : ModelDownloadState()
    data class Downloading(val progress: Int) : ModelDownloadState()
    object Downloaded : ModelDownloadState()
    data class Error(val message: String) : ModelDownloadState()
}

/**
 * 应用状态
 */
sealed class AppState {
    object Initializing : AppState()
    object CameraPermissionRequired : AppState()
    object Active : AppState()
    data class Error(val message: String) : AppState()
}

/**
 * 网络状态
 */
enum class NetworkMode {
    OFFLINE,   // 离线模式
    ONLINE     // 在线增强模式
}
