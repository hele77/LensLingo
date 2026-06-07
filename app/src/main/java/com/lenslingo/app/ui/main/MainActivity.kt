package com.lenslingo.app.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.lenslingo.app.R
import com.lenslingo.app.ar.ArOverlayView
import com.lenslingo.app.camera.CameraManager
import com.lenslingo.app.data.ModelDownloadState
import com.lenslingo.app.data.NetworkMode
import com.lenslingo.app.ui.permission.PermissionFragment
import com.lenslingo.app.ui.settings.SettingsActivity
import com.lenslingo.app.util.ScreenshotUtil
import kotlinx.coroutines.launch

/**
 * 主活动
 *
 * Bug 修复：
 * 1. 截图改为合成 PreviewView + ArOverlayView，保留中文翻译叠加
 * 2. 相机生命周期修复：onPause 不 shutdown，onResume 重新绑定相机
 * 3. AR 叠加更新携带 imageWidth/imageHeight
 */
class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()
    private lateinit var cameraManager: CameraManager

    private lateinit var previewView: PreviewView
    private lateinit var arOverlayView: ArOverlayView

    private var isCameraStarted = false

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCameraWithPermission()
            } else {
                showPermissionDeniedUI()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 保持屏幕常亮
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)

        viewModel.initialize(this)
        cameraManager = CameraManager(this)

        previewView = findViewById(R.id.preview_view)
        arOverlayView = findViewById(R.id.ar_overlay_view)

        setupClickListeners()
        observeUiState()

        checkAndRequestCameraPermission()
    }

    override fun onResume() {
        super.onResume()
        // 从设置页等返回时，如果相机已被 onStop 关闭，需重新启动
        if (isCameraStarted &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            cameraManager.startCamera(
                lifecycleOwner = this,
                previewView = previewView,
                onFrame = { imageProxy -> viewModel.processFrame(imageProxy, this) }
            )
            Log.i(TAG, "Camera restarted on resume")
        }
    }

    override fun onStop() {
        super.onStop()
        // onStop 时才真正释放相机（而不是 onPause），避免短暂切换时黑屏
        cameraManager.shutdown()
        Log.i(TAG, "Camera shutdown on stop")
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraManager.shutdown()
    }

    private fun checkAndRequestCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCameraWithPermission()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCameraWithPermission() {
        isCameraStarted = true
        findViewById<View>(R.id.permission_container)?.visibility = View.GONE

        cameraManager.startCamera(
            lifecycleOwner = this,
            previewView = previewView,
            onFrame = { imageProxy -> viewModel.processFrame(imageProxy, this) }
        )
        Log.i(TAG, "Camera started")
    }

    private fun showPermissionDeniedUI() {
        supportFragmentManager.beginTransaction()
            .replace(R.id.permission_container, PermissionFragment())
            .commit()
        findViewById<View>(R.id.permission_container)?.visibility = View.VISIBLE
    }

    private fun setupClickListeners() {
        // 截图按钮
        findViewById<View>(R.id.btn_capture).setOnClickListener {
            viewModel.triggerCapture()
        }

        // 暂停/继续
        findViewById<View>(R.id.btn_pause_resume).setOnClickListener {
            viewModel.togglePause()
            if (viewModel.uiState.value.isPaused) {
                cameraManager.pauseAnalysis()
            } else {
                cameraManager.resumeAnalysis()
                // 恢复时不清空叠加，等下一帧更新
            }
        }

        // 手电筒
        findViewById<View>(R.id.btn_torch).setOnClickListener {
            viewModel.toggleTorch()
            cameraManager.setTorchEnabled(viewModel.uiState.value.isTorchOn)
        }

        // 设置
        findViewById<View>(R.id.btn_settings).setOnClickListener {
            try {
                SettingsActivity.start(this)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open settings: ${e.message}")
                Toast.makeText(this, "无法打开设置页", Toast.LENGTH_SHORT).show()
            }
        }

        // 网络状态栏点击 → 下载模型
        findViewById<View>(R.id.tv_network_status)?.setOnClickListener {
            showDownloadDialog()
        }
    }

    /**
     * 弹出下载选项对话框
     */
    private fun showDownloadDialog() {
        val state = viewModel.uiState.value
        if (state.modelDownloadState is ModelDownloadState.Downloaded) {
            Toast.makeText(this, "离线翻译包已就绪", Toast.LENGTH_SHORT).show()
            return
        }
        if (state.modelDownloadState is ModelDownloadState.Downloading) {
            Toast.makeText(this, "翻译包下载中，请稍候…", Toast.LENGTH_SHORT).show()
            return
        }

        val isWifi = NetworkMode.ONLINE == state.networkMode
        if (!isWifi) {
            Toast.makeText(this, "请连接网络后下载翻译包（约 30MB）", Toast.LENGTH_LONG).show()
            return
        }

        // 有网络时直接下载（不强制要求 Wi-Fi）
        viewModel.downloadModel()
        Toast.makeText(this, "开始下载离线翻译包（约 30MB）…", Toast.LENGTH_LONG).show()
    }

    private fun observeUiState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {

                launch {
                    viewModel.uiState.collect { state ->
                        updateUi(state)
                    }
                }

                launch {
                    viewModel.captureEvent.collect { shouldCapture ->
                        if (shouldCapture) {
                            captureScreenshotWithOverlay()
                            viewModel.onCaptureDone()
                        }
                    }
                }
            }
        }
    }

    private fun updateUi(state: MainViewModel.UiState) {
        // 更新 AR 叠加层，传入图像尺寸以精准坐标映射
        if (!state.isPaused) {
            arOverlayView.updateTranslations(
                results = state.translationResults,
                imgWidth = state.imageWidth,
                imgHeight = state.imageHeight
            )
        }

        // 暂停/继续按钮图标
        findViewById<ImageButton>(R.id.btn_pause_resume)?.setImageResource(
            if (state.isPaused) R.drawable.ic_play else R.drawable.ic_pause
        )

        // 手电筒按钮图标
        findViewById<ImageButton>(R.id.btn_torch)?.setImageResource(
            if (state.isTorchOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
        )

        // 网络/模型状态指示
        val networkStatusView = findViewById<TextView>(R.id.tv_network_status)
        networkStatusView?.let { tv ->
            val isOffline = state.networkMode == NetworkMode.OFFLINE
            val isModelReady = state.modelDownloadState is ModelDownloadState.Downloaded
            val isDownloading = state.modelDownloadState is ModelDownloadState.Downloading

            tv.text = when {
                isDownloading -> "⬇ 下载中…"
                isOffline && !isModelReady -> "离线 · 点击下载翻译包"
                isOffline && isModelReady -> "离线模式"
                !isOffline && !isModelReady -> "在线 · 点击下载翻译包"
                else -> "✓ 在线增强"
            }
            tv.setBackgroundResource(
                if (isOffline) R.drawable.bg_status_offline else R.drawable.bg_status_online
            )
        }
    }

    /**
     * 截图 + AR 叠加合成
     *
     * 修复：不再只保存 previewView.bitmap（无叠加）
     * 而是将 previewView 和 arOverlayView 合并绘制为一张 Bitmap
     */
    private fun captureScreenshotWithOverlay() {
        try {
            val previewBitmap = previewView.bitmap ?: run {
                Toast.makeText(this, getString(R.string.screenshot_failed), Toast.LENGTH_SHORT).show()
                return
            }

            // 创建合成 Bitmap（与 PreviewView 等大）
            val compositeBitmap = Bitmap.createBitmap(
                previewView.width, previewView.height, Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(compositeBitmap)

            // 1. 绘制相机预览（缩放到 View 尺寸）
            val srcRect = android.graphics.Rect(0, 0, previewBitmap.width, previewBitmap.height)
            val dstRect = android.graphics.Rect(0, 0, previewView.width, previewView.height)
            canvas.drawBitmap(previewBitmap, srcRect, dstRect, null)

            // 2. 绘制 AR 翻译叠加层
            arOverlayView.draw(canvas)

            lifecycleScope.launch {
                val uri = ScreenshotUtil.saveBitmapToGallery(this@MainActivity, compositeBitmap)
                if (uri != null) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.screenshot_saved),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.screenshot_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                // 释放合成 Bitmap
                compositeBitmap.recycle()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Screenshot failed: ${e.message}")
            Toast.makeText(this, getString(R.string.screenshot_failed), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
