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

/**
 * 相机管理器
 * 基于 CameraX，封装相机预览和图像分析流
 *
 * Bug 修复（黑屏问题）：
 * - shutdown() 会关闭 executor，再次调用 startCamera() 前需重建 executor
 * - startCamera() 幂等：先 unbindAll，再重新绑定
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
    private var isShutdown = false

    /**
     * 启动相机预览和分析
     * 支持重复调用（onResume 时重新启动）
     */
    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        onFrame: (ImageProxy) -> Unit
    ) {
        this.onFrameAnalyzed = onFrame
        this.lastLifecycleOwner = lifecycleOwner
        this.lastPreviewView = previewView

        // 若 executor 已被 shutdown，重建它
        if (isShutdown || cameraExecutor.isShutdown) {
            cameraExecutor = Executors.newSingleThreadExecutor()
            isShutdown = false
            Log.i(TAG, "Executor recreated")
        }

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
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
            // 先解绑所有，再重新绑定（支持 onResume 重启）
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
        if (cameraExecutor.isShutdown) {
            cameraExecutor = Executors.newSingleThreadExecutor()
        }
        imageAnalyzer?.setAnalyzer(cameraExecutor) { imageProxy ->
            onFrameAnalyzed?.invoke(imageProxy)
        }
        Log.d(TAG, "Analysis resumed")
    }

    /**
     * 完全释放相机资源
     * 调用后若需重用，需重新调用 startCamera()
     */
    fun shutdown() {
        try {
            cameraProvider?.unbindAll()
            if (!cameraExecutor.isShutdown) {
                cameraExecutor.shutdown()
            }
            camera = null
            imageAnalyzer = null
            isShutdown = true
            Log.i(TAG, "Camera resources released")
        } catch (e: Exception) {
            Log.w(TAG, "Shutdown error: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "CameraManager"
    }
}
