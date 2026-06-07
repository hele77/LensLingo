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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面 ViewModel
 * 协调 OCR、翻译、AR 叠加的完整数据流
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
        // 携带图像尺寸，供 ArOverlayView 做精准坐标映射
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
                // 1. OCR 识别（返回含坐标系信息的 OcrResult）
                val ocrResult: OcrResult = ocrEngine?.recognizeText(imageProxy)
                    ?: OcrResult(emptyList(), 0, 0, 0)

                if (ocrResult.blocks.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(translationResults = emptyList(), statusMessage = null)
                        }
                    }
                    return@launch
                }

                // 2. 翻译（并发翻译所有文字块）
                val translationResults = translateBlocks(ocrResult.blocks)

                // 3. 更新 UI 状态（携带图像尺寸）
                withContext(Dispatchers.Main) {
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
                // 仅在有实际翻译结果时保留（过滤掉返回原文的情况）
                if (translated.isNotBlank() && translated != block.text) {
                    TranslationResult(
                        originalBlock = block,
                        translatedText = translated,
                        isOffline = engine.isReady()
                    )
                } else if (engine.isReady()) {
                    // 模型已就绪但翻译结果与原文相同（可能本身就是中文或混合文本）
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
