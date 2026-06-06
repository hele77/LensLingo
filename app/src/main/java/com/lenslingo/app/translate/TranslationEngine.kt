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
 * 基于 Google ML Kit Translation（英文 → 中文简体，完全离线）
 * 有网络时可切换云端翻译 API 提升质量
 *
 * 工作流程：
 * 1. 首次使用时检查是否已下载离线语言包
 * 2. 已下载 → 直接离线翻译
 * 3. 未下载 + 有网 → 触发下载流程，同时用在线翻译兜底
 * 4. 未下载 + 无网 → 只能提示下载
 */
class TranslationEngine(private val context: Context) {

    private val _modelDownloadState = MutableStateFlow<ModelDownloadState>(
        ModelDownloadState.NotDownloaded
    )
    val modelDownloadState: StateFlow<ModelDownloadState> = _modelDownloadState.asStateFlow()

    private var translator: Translator? = null
    private var isModelReady = false

    // 翻译缓存（相同原文直接复用翻译，减少计算）
    private val translationCache = LinkedHashMap<String, String>(MAX_CACHE_SIZE, 0.75f, true)

    init {
        initializeTranslator()
    }

    /**
     * 初始化翻译器，检查并加载已下载的语言包
     */
    private fun initializeTranslator() {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.CHINESE)
            .build()

        translator = Translation.getClient(options)

        // 检查模型是否已经下载完成
        translator?.downloadModelIfNeeded()
            ?.addOnSuccessListener {
                isModelReady = true
                _modelDownloadState.value = ModelDownloadState.Downloaded
                Log.i(TAG, "Translation model is ready (already downloaded)")
            }
            ?.addOnFailureListener { e ->
                // 模型未下载时下载失败是正常情况，不打印 error
                Log.i(TAG, "Translation model not yet downloaded: ${e.message}")
                _modelDownloadState.value = ModelDownloadState.NotDownloaded
            }
    }

    /**
     * 翻译文本（英文 → 中文）
     * 自动选择离线/在线翻译策略
     */
    suspend fun translate(text: String): String {
        if (text.isBlank()) return text

        // 查缓存
        translationCache[text]?.let { cached ->
            return cached
        }

        return if (isModelReady) {
            translateOffline(text)
        } else if (NetworkUtil.isNetworkAvailable(context)) {
            // 离线包未就绪但有网络 → 用在线翻译
            translateOnline(text)
        } else {
            // 既没有模型又没有网络，返回原文
            Log.w(TAG, "No translation available (no model, no network): $text")
            text
        }
    }

    /**
     * 离线翻译（ML Kit 本地模型）
     */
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
     * 在线翻译（目前使用简单回退策略，可接入 Google Cloud Translation API）
     * TODO: 接入云端翻译 API（百度翻译 / Google Cloud Translation）
     */
    private suspend fun translateOnline(text: String): String {
        // 当前为 MVP 占位实现：若无离线包，返回原文并提示下载
        // 生产版本此处替换为云端 API 调用
        Log.w(TAG, "Online translation fallback (model not ready): $text")
        return text
    }

    /**
     * 主动下载离线翻译语言包
     * 建议在 Wi-Fi 环境下调用
     */
    fun downloadModel() {
        if (isModelReady) {
            _modelDownloadState.value = ModelDownloadState.Downloaded
            return
        }

        _modelDownloadState.value = ModelDownloadState.Downloading(0)

        val conditions = DownloadConditions.Builder()
            .requireWifi()  // 要求 Wi-Fi（可改为不限网络）
            .build()

        translator?.downloadModelIfNeeded(conditions)
            ?.addOnSuccessListener {
                isModelReady = true
                _modelDownloadState.value = ModelDownloadState.Downloaded
                Log.i(TAG, "Translation model downloaded successfully")
            }
            ?.addOnFailureListener { e ->
                _modelDownloadState.value = ModelDownloadState.Error(
                    e.message ?: "Unknown error"
                )
                Log.e(TAG, "Translation model download failed: ${e.message}")
            }
    }

    /**
     * 强制下载（不限 Wi-Fi）
     */
    fun downloadModelWithoutWifiRestriction() {
        if (isModelReady) return
        _modelDownloadState.value = ModelDownloadState.Downloading(0)

        translator?.downloadModelIfNeeded()
            ?.addOnSuccessListener {
                isModelReady = true
                _modelDownloadState.value = ModelDownloadState.Downloaded
            }
            ?.addOnFailureListener { e ->
                _modelDownloadState.value = ModelDownloadState.Error(e.message ?: "Download failed")
            }
    }

    private fun cacheTranslation(original: String, translated: String) {
        if (translationCache.size >= MAX_CACHE_SIZE) {
            // LRU：删除最老的条目
            translationCache.entries.firstOrNull()?.let {
                translationCache.remove(it.key)
            }
        }
        translationCache[original] = translated
    }

    fun isReady() = isModelReady

    fun close() {
        translator?.close()
    }

    companion object {
        private const val TAG = "TranslationEngine"
        private const val MAX_CACHE_SIZE = 200
    }
}
