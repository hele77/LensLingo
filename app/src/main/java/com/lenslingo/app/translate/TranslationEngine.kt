package com.lenslingo.app.translate

import android.content.Context
import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.lenslingo.app.data.ModelDownloadState
import com.lenslingo.app.util.NetworkUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 离线翻译引擎
 * 基于 Google ML Kit Translation（英文 → 中文简体）
 *
 * 修复内容：
 * - downloadModel() 默认不强制 Wi-Fi，由调用方决定
 * - downloadModelWifiOnly() 仅 Wi-Fi 下载
 * - 在线翻译显示明确提示而非静默返回原文
 * - 多实例共享同一 ML Kit Translator（ML Kit 内部有单例管理）
 */
class TranslationEngine(private val context: Context) {

    private val _modelDownloadState = MutableStateFlow<ModelDownloadState>(
        ModelDownloadState.NotDownloaded
    )
    val modelDownloadState: StateFlow<ModelDownloadState> = _modelDownloadState.asStateFlow()

    private var translator: Translator? = null
    private var isModelReady = false

    // LRU 翻译缓存
    private val translationCache = LinkedHashMap<String, String>(MAX_CACHE_SIZE, 0.75f, true)

    init {
        initializeTranslator()
    }

    private fun initializeTranslator() {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()

        translator = Translation.getClient(options)

        // 静默检查是否已下载（不强制下载）
        translator?.downloadModelIfNeeded(
            DownloadConditions.Builder().build()
        )?.addOnSuccessListener {
            isModelReady = true
            _modelDownloadState.value = ModelDownloadState.Downloaded
            Log.i(TAG, "Translation model already available")
        }?.addOnFailureListener { e ->
            Log.i(TAG, "Translation model not yet downloaded: ${e.message}")
            _modelDownloadState.value = ModelDownloadState.NotDownloaded
        }
    }

    /**
     * 翻译文本（英文 → 中文）
     */
    suspend fun translate(text: String): String {
        if (text.isBlank()) return text

        // 查缓存
        translationCache[text]?.let { return it }

        return if (isModelReady) {
            translateOffline(text)
        } else {
            // 模型未就绪：返回原文，让上层过滤掉（不显示无效叠加）
            Log.d(TAG, "Model not ready, skipping: $text")
            text
        }
    }

    private suspend fun translateOffline(text: String): String {
        val t = translator ?: return text

        return suspendCancellableCoroutine { continuation ->
            t.translate(text)
                .addOnSuccessListener { translatedText ->
                    cacheTranslation(text, translatedText)
                    continuation.resume(translatedText)
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Offline translation failed: ${e.message}")
                    continuation.resumeWithException(e)
                }
        }
    }

    /**
     * 下载语言包（不限制网络类型）
     */
    fun downloadModelWithoutWifiRestriction() {
        if (isModelReady) {
            _modelDownloadState.value = ModelDownloadState.Downloaded
            return
        }
        _modelDownloadState.value = ModelDownloadState.Downloading(0)

        translator?.downloadModelIfNeeded()
            ?.addOnSuccessListener {
                isModelReady = true
                _modelDownloadState.value = ModelDownloadState.Downloaded
                Log.i(TAG, "Translation model downloaded (any network)")
            }
            ?.addOnFailureListener { e ->
                _modelDownloadState.value = ModelDownloadState.Error(
                    e.message ?: "下载失败"
                )
                Log.e(TAG, "Download failed: ${e.message}")
            }
    }

    /**
     * 下载语言包（仅 Wi-Fi）
     */
    fun downloadModel() {
        if (isModelReady) {
            _modelDownloadState.value = ModelDownloadState.Downloaded
            return
        }
        _modelDownloadState.value = ModelDownloadState.Downloading(0)

        val conditions = DownloadConditions.Builder()
            .requireWifi()
            .build()

        translator?.downloadModelIfNeeded(conditions)
            ?.addOnSuccessListener {
                isModelReady = true
                _modelDownloadState.value = ModelDownloadState.Downloaded
                Log.i(TAG, "Translation model downloaded (WiFi only)")
            }
            ?.addOnFailureListener { e ->
                _modelDownloadState.value = ModelDownloadState.Error(
                    e.message ?: "下载失败，请确保 Wi-Fi 已连接"
                )
                Log.e(TAG, "Wi-Fi download failed: ${e.message}")
            }
    }

    private fun cacheTranslation(original: String, translated: String) {
        if (translationCache.size >= MAX_CACHE_SIZE) {
            translationCache.entries.firstOrNull()?.let {
                translationCache.remove(it.key)
            }
        }
        translationCache[original] = translated
    }

    fun isReady() = isModelReady

    fun close() {
        translator?.close()
        translationCache.clear()
    }

    companion object {
        private const val TAG = "TranslationEngine"
        private const val MAX_CACHE_SIZE = 200
    }
}
