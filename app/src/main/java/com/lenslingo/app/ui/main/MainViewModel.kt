package com.lenslingo.app.ui.main

import android.content.Context
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lenslingo.app.data.ModelDownloadState
import com.lenslingo.app.data.NetworkMode
import com.lenslingo.app.data.TextBlock
import com.lenslingo.app.data.TranslationResult
import com.lenslingo.app.ocr.OcrEngine
import com.lenslingo.app.ocr.OcrResult
import com.lenslingo.app.translate.TranslationEngine
import com.lenslingo.app.util.NetworkUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面 ViewModel
 * 协调 OCR、翻译、AR 叠加的完整数据流
 *
 * 修复内容：
 * - 翻译结果持久化：空帧不立即清除，保留最近结果至少 MIN_DISPLAY_DURATION_MS
 * - 解决翻译文字一闪而过的问题
 */
class MainViewModel : ViewModel() {

    // ------------ UI 状态 ------------

    data class UiState(
        val isPaused: Boolean = false,
        val isTorchOn: Boolean = false,
        val networkMode: NetworkMode = NetworkMode.OFFLINE,
        val translationResults: List<TranslationResult> = emptyList(),
        val modelDownloadState: ModelDownloadState = ModelDownloadState.NotDownloaded,
        val statusMessage: String? = null,
        val showLowLightWarning: Boolean = false,
        val imageWidth: Int = 0,
        val imageHeight: Int = 0
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    // 截图触发事件（单次消费）
    private val _captureEvent = MutableStateFlow(false)
    val captureEvent: StateFlow<Boolean> = _captureEvent.asStateFlow()

    // ------------ 引擎 ------------
    private var ocrEngine: OcrEngine? = null
    private var translationEngine: TranslationEngine? = null
    private var currentAnalysisJob: Job? = null

    // 防抖：避免同一时刻多帧同时处理
    private var isProcessing = false

    // ========== 翻译显示持久化 ==========
    // 最近一次有翻译结果的时间戳
    private var lastTranslationTimestamp: Long = 0L
    // 最近一次有效的翻译结果（用于空帧时保持显示）
    private var lastValidResults: List<TranslationResult> = emptyList()
    private var lastValidImageWidth: Int = 0
    private var lastValidImageHeight: Int = 0
    // 最小显示时长：检测到文字后，至少保留 1.5 秒
    private val MIN_DISPLAY_DURATION_MS = 1500L

    /**
     * 初始化引擎（在 Activity 创建后调用，传入 Context）
     * 保证幂等，避免重复初始化
     */
    fun initialize(context: Context) {
        if (ocrEngine != null) return  // 已初始化，跳过

        ocrEngine = OcrEngine()
        translationEngine = TranslationEngine(context.applicationContext)

        // 观察翻译模型下载状态
        viewModelScope.launch {
            translationEngine?.modelDownloadState?.collect { state ->
                _uiState.update { it.copy(modelDownloadState = state) }
                when (state) {
                    is ModelDownloadState.Downloaded -> {
                        _uiState.update { it.copy(statusMessage = null) }
                    }
                    is ModelDownloadState.Downloading -> {
                        _uiState.update { it.copy(statusMessage = "正在下载离线翻译包…") }
                    }
                    is ModelDownloadState.NotDownloaded -> {
                        if (NetworkUtil.isNetworkAvailable(context)) {
                            translationEngine?.downloadModel()
                        }
                    }
                    is ModelDownloadState.Error -> {
                        _uiState.update { it.copy(statusMessage = "语言包下载失败，点击重试") }
                    }
                }
            }
        }

        updateNetworkMode(context)
    }

    /**
     * 处理相机帧（OCR + 翻译流水线）
     */
    fun processFrame(imageProxy: ImageProxy, context: Context) {
        if (_uiState.value.isPaused || isProcessing) {
            imageProxy.close()
            return
        }

        isProcessing = true
        currentAnalysisJob?.cancel()
        currentAnalysisJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                // 1. OCR 识别
                val ocrResult: OcrResult = ocrEngine?.recognizeText(imageProxy)
                    ?: OcrResult(emptyList(), 0, 0, 0)

                if (ocrResult.blocks.isEmpty()) {
                    // 空帧：不立即清除，检查是否超过最小显示时长
                    handleEmptyFrame()
                    return@launch
                }

                // 2. 翻译
                val translationResults = translateBlocks(ocrResult.blocks)

                // 3. 更新状态（保存有效结果 + 时间戳）
                withContext(Dispatchers.Main) {
                    lastValidResults = translationResults
                    lastValidImageWidth = ocrResult.imageWidth
                    lastValidImageHeight = ocrResult.imageHeight
                    lastTranslationTimestamp = System.currentTimeMillis()

                    _uiState.update {
                        it.copy(
                            translationResults = translationResults,
                            imageWidth = ocrResult.imageWidth,
                            imageHeight = ocrResult.imageHeight,
                            statusMessage = buildStatusMessage(it)
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Frame processing error: ${e.message}")
            } finally {
                isProcessing = false
            }
        }
    }

    /**
     * 空帧处理：保留最近翻译结果至少 MIN_DISPLAY_DURATION_MS
     */
    private suspend fun handleEmptyFrame() {
        val elapsed = System.currentTimeMillis() - lastTranslationTimestamp
        if (elapsed < MIN_DISPLAY_DURATION_MS && lastValidResults.isNotEmpty()) {
            // 仍在显示保护期内，保持上次结果
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        translationResults = lastValidResults,
                        imageWidth = lastValidImageWidth,
                        imageHeight = lastValidImageHeight,
                        statusMessage = null
                    )
                }
            }
        } else {
            // 超过保护期，安全清除
            withContext(Dispatchers.Main) {
                lastValidResults = emptyList()
                _uiState.update {
                    it.copy(
                        translationResults = emptyList(),
                        statusMessage = null
                    )
                }
            }
        }
    }

    private fun buildStatusMessage(state: UiState): String? {
        return when {
            state.modelDownloadState is ModelDownloadState.Downloading -> "正在下载离线翻译包…"
            state.modelDownloadState is ModelDownloadState.NotDownloaded
                    && state.networkMode == NetworkMode.OFFLINE -> "离线模式 · 无翻译包"
            state.networkMode == NetworkMode.OFFLINE -> null
            else -> null
        }
    }

    private suspend fun translateBlocks(textBlocks: List<TextBlock>): List<TranslationResult> {
        val engine = translationEngine ?: return emptyList()

        return textBlocks.mapNotNull { block ->
            try {
                val translated = engine.translate(block.text)
                // 仅在有实际翻译结果时保留
                if (translated.isNotBlank() && translated != block.text) {
                    TranslationResult(
                        originalBlock = block,
                        translatedText = translated,
                        isOffline = engine.isReady()
                    )
                } else if (engine.isReady()) {
                    TranslationResult(
                        originalBlock = block,
                        translatedText = translated,
                        isOffline = true
                    )
                } else {
                    null
                }
            } catch (e: Exception) {
                Log.w(TAG, "Translation failed for '${block.text}': ${e.message}")
                null
            }
        }
    }

    // ------------ 用户操作 ------------

    fun togglePause() {
        _uiState.update { it.copy(isPaused = !it.isPaused) }
        Log.i(TAG, "Pause toggled: ${_uiState.value.isPaused}")
    }

    fun toggleTorch() {
        _uiState.update { it.copy(isTorchOn = !it.isTorchOn) }
    }

    fun triggerCapture() {
        _captureEvent.value = true
    }

    fun onCaptureDone() {
        _captureEvent.value = false
    }

    fun updateNetworkMode(context: Context) {
        val isOnline = NetworkUtil.isNetworkAvailable(context)
        _uiState.update {
            it.copy(networkMode = if (isOnline) NetworkMode.ONLINE else NetworkMode.OFFLINE)
        }
    }

    fun downloadModel() {
        translationEngine?.downloadModelWithoutWifiRestriction()
    }

    fun downloadModelWifiOnly() {
        translationEngine?.downloadModel()
    }

    // ------------ 生命周期 ------------

    override fun onCleared() {
        super.onCleared()
        ocrEngine?.close()
        translationEngine?.close()
        Log.i(TAG, "ViewModel cleared, engines released")
    }

    companion object {
        private const val TAG = "MainViewModel"
    }
}
