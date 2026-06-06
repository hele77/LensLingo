package com.lenslingo.app.ui.main

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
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
 * 负责：
 * 1. 权限检查与申请
 * 2. 相机生命周期绑定
 * 3. UI 状态观察与更新
 * 4. 控制按钮交互
 */
class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()
    private lateinit var cameraManager: CameraManager

    // 视图引用
    private lateinit var previewView: PreviewView
    private lateinit var arOverlayView: ArOverlayView

    // 权限请求启动器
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

        // 保持屏幕常亮（AR 使用场景）
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContentView(R.layout.activity_main)

        // 初始化 ViewModel（传入 Context）
        viewModel.initialize(this)

        // 初始化相机管理器
        cameraManager = CameraManager(this)

        // 绑定视图
        previewView = findViewById(R.id.preview_view)
        arOverlayView = findViewById(R.id.ar_overlay_view)

        setupClickListeners()
        observeUiState()

        // 检查相机权限
        checkAndRequestCameraPermission()
    }

    private fun checkAndRequestCameraPermission() {
        when {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED -> {
                startCameraWithPermission()
            }
            else -> {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    private fun startCameraWithPermission() {
        // 隐藏权限提示
        findViewById<View>(R.id.permission_container)?.visibility = View.GONE

        cameraManager.startCamera(
            lifecycleOwner = this,
            previewView = previewView,
            onFrame = { imageProxy ->
                viewModel.processFrame(imageProxy, this)
            }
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

        // 暂停/继续按钮
        findViewById<View>(R.id.btn_pause_resume).setOnClickListener {
            viewModel.togglePause()
            if (viewModel.uiState.value.isPaused) {
                cameraManager.pauseAnalysis()
            } else {
                cameraManager.resumeAnalysis()
                arOverlayView.clearOverlay()
            }
        }

        // 手电筒按钮
        findViewById<View>(R.id.btn_torch).setOnClickListener {
            viewModel.toggleTorch()
            cameraManager.setTorchEnabled(viewModel.uiState.value.isTorchOn)
        }

        // 设置按钮
        findViewById<View>(R.id.btn_settings).setOnClickListener {
            SettingsActivity.start(this)
        }

        // 离线状态栏点击 → 触发下载
        findViewById<View>(R.id.tv_network_status)?.setOnClickListener {
            viewModel.downloadModel()
        }
    }

    private fun observeUiState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {

                // 观察翻译结果 → 更新 AR 叠加
                launch {
                    viewModel.uiState.collect { state ->
                        updateUi(state)
                    }
                }

                // 观察截图事件
                launch {
                    viewModel.captureEvent.collect { shouldCapture ->
                        if (shouldCapture) {
                            captureScreenshot()
                            viewModel.onCaptureDone()
                        }
                    }
                }
            }
        }
    }

    private fun updateUi(state: MainViewModel.UiState) {
        // 更新 AR 叠加层
        if (!state.isPaused) {
            arOverlayView.updateTranslations(state.translationResults)
        }

        // 更新暂停/继续按钮
        val pauseBtn = findViewById<android.widget.ImageButton>(R.id.btn_pause_resume)
        pauseBtn?.setImageResource(
            if (state.isPaused) R.drawable.ic_play else R.drawable.ic_pause
        )

        // 更新手电筒按钮
        val torchBtn = findViewById<android.widget.ImageButton>(R.id.btn_torch)
        torchBtn?.setImageResource(
            if (state.isTorchOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off
        )

        // 更新网络状态指示
        val networkStatusView = findViewById<android.widget.TextView>(R.id.tv_network_status)
        networkStatusView?.let { tv ->
            val isOffline = state.networkMode == NetworkMode.OFFLINE
            val isModelReady = state.modelDownloadState is ModelDownloadState.Downloaded
            tv.text = when {
                isOffline && !isModelReady -> "离线 · 点击下载翻译包"
                isOffline -> "离线模式"
                else -> "在线增强"
            }
            tv.setBackgroundResource(
                if (isOffline) R.drawable.bg_status_offline else R.drawable.bg_status_online
            )
        }

        // 状态消息提示
        state.statusMessage?.let { msg ->
            // 不使用 Toast 避免频繁弹出；已在顶部状态栏显示
        }
    }

    private fun captureScreenshot() {
        // 从 PreviewView 获取当前帧的 Bitmap
        val bitmap = previewView.bitmap ?: run {
            Toast.makeText(this, getString(R.string.screenshot_failed), Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            val uri = ScreenshotUtil.saveBitmapToGallery(this@MainActivity, bitmap)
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
        }
    }

    override fun onPause() {
        super.onPause()
        // App 切换到后台时释放相机资源（PRD F-04 要求）
        cameraManager.shutdown()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraManager.shutdown()
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
