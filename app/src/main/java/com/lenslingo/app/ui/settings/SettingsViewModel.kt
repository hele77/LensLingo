package com.lenslingo.app.ui.settings

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lenslingo.app.data.ModelDownloadState
import com.lenslingo.app.translate.TranslationEngine
import com.lenslingo.app.util.NetworkUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 设置页专用 ViewModel
 * 独立管理语言包下载状态，不依赖 MainViewModel
 */
class SettingsViewModel : ViewModel() {

    data class UiState(
        val modelDownloadState: ModelDownloadState = ModelDownloadState.NotDownloaded,
        val isNetworkAvailable: Boolean = false,
        val versionName: String = ""
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var translationEngine: TranslationEngine? = null

    fun initialize(context: Context, versionName: String) {
        if (translationEngine != null) return

        _uiState.update {
            it.copy(
                isNetworkAvailable = NetworkUtil.isNetworkAvailable(context),
                versionName = versionName
            )
        }

        translationEngine = TranslationEngine(context.applicationContext)

        viewModelScope.launch {
            translationEngine?.modelDownloadState?.collect { state ->
                _uiState.update { it.copy(modelDownloadState = state) }
                Log.d(TAG, "Download state: $state")
            }
        }
    }

    fun downloadModel() {
        translationEngine?.downloadModelWithoutWifiRestriction()
    }

    fun downloadModelWifiOnly() {
        translationEngine?.downloadModel()
    }

    override fun onCleared() {
        super.onCleared()
        translationEngine?.close()
    }

    companion object {
        private const val TAG = "SettingsViewModel"
    }
}
