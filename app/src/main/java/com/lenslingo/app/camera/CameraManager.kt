package com.lenslingo.app.camera

import android.content.Context
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 相机管理器
 * 基于 CameraX，封装相机预览和图像分析流
 *
 * Bug 修复：
 * - shutdown() 后必须重新 fetch ProcessCameraProvider，不能重用已关闭的实例
 * - 幂等启动：isInitialized 标志位确保每次 startCamera 都能正确重建状态
 * - pauseAnalysis / resumeAnalysis 不影响 executor 状态
 */
class CameraManager(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageAnalyzer: ImageAnalysis? = null
    private var cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var onFrameAnalyzed: ((ImageProxy) -> Unit)? = null
    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastPreviewView: PreviewView? = null

    // 确保每次 startCamera 都能正确初始化（即使前一次已 shutdown）
    private val isInitialized = AtomicBoolean(false)

    /**
     * 启动相机预览和分析
     * 支持重复调用（onResume 时重新启动，或 shutdown 后重启）
     */
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        onFrame: (ImageProxy) -> Unit
    ) {
        this.onFrameAnalyzed = onFrame
        this.lastLifecycleOwner = lifecycleOwner
        this.lastPreviewView = previewView

        // 确保 executor 处于可用状态
        if (cameraExecutor.isShutdown || cameraExecutor.isTerminated) {
            cameraExecutor = Executors.newSingleThreadExecutor()
            Log.i(TAG, "Executor recreated")
        }

        // 如果之前已 shutdown，必须重新获取 ProcessCameraProvider（不能用旧实例）
        val needNewProvider = isInitialized.getAndSet(true)

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                // 每次都需要从 Future 获取新实例（ProcessCameraProvider.getInstance 有缓存，
                // 但 shutdown 后的实例不可重用，需重新获取）
                cameraProvider = cameraProviderFuture.get()
                bindCameraUseCases(lifecycleOwner, previewView)
            } catch (e: Exception) {
                Log.e(TAG, "Camera provider initialization failed: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindCameraUseCases(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        val provider = cameraProvider ?: return

        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

        val preview = Preview.Builder()
            .build()
            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

        imageAnalyzer = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .build()
            .also { analysis ->
                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    onFrameAnalyzed?.invoke(imageProxy)
                }
            }

        try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                imageAnalyzer
            )
            Log.i(TAG, "Camera bound successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Camera bind failed: ${e.message}")
        }
    }

    /**
     * 开启/关闭手电筒
     */
    fun setTorchEnabled(enabled: Boolean) {
        camera?.cameraControl?.enableTorch(enabled)
    }

    /**
     * 获取手电筒当前状态
     */
    fun isTorchOn(): Boolean {
        return camera?.cameraInfo?.torchState?.value == TorchState.ON
    }

    /**
     * 停止帧分析（暂停模式：保持预览，停止 OCR）
     * 注意：不关闭 executor
     */
    fun pauseAnalysis() {
        imageAnalyzer?.clearAnalyzer()
        Log.d(TAG, "Analysis paused")
    }

    /**
     * 恢复帧分析
     */
    fun resumeAnalysis() {
        if (cameraExecutor.isShutdown || cameraExecutor.isTerminated) {
            cameraExecutor = Executors.newSingleThreadExecutor()
        }
        imageAnalyzer?.setAnalyzer(cameraExecutor) { imageProxy ->
            onFrameAnalyzed?.invoke(imageProxy)
        }
        Log.d(TAG, "Analysis resumed")
    }

    /**
     * 完全释放相机资源
     * shutdown 后下次 startCamera() 会自动重建所有状态
     */
    fun shutdown() {
        try {
            cameraProvider?.unbindAll()
            if (!cameraExecutor.isShutdown) {
                cameraExecutor.shutdown()
            }
            camera = null
            imageAnalyzer = null
            isInitialized.set(false)
            Log.i(TAG, "Camera resources released")
        } catch (e: Exception) {
            Log.w(TAG, "Shutdown error: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "CameraManager"
    }
}