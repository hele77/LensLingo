package com.lenslingo.app.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.lenslingo.app.R
import com.lenslingo.app.data.ModelDownloadState
import kotlinx.coroutines.launch

/**
 * 设置界面
 *
 * Bug 修复：
 * - 改用独立 SettingsViewModel，不再复用 MainViewModel（避免二次 initialize 崩溃）
 * - BuildConfig 引用改为通过 packageManager 获取，避免混淆导致的 crash
 * - 完善下载条件 UI（WiFi/移动网络选择）
 */
class SettingsActivity : AppCompatActivity() {

    private val viewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            title = getString(R.string.settings_title)
        }

        // 安全获取版本号（避免 BuildConfig 混淆 crash）
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
        } catch (e: Exception) {
            "1.0.0"
        }

        viewModel.initialize(this, versionName)

        setupViews()
        observeState()
    }

    private fun setupViews() {
        // 下载语言包按钮
        findViewById<Button>(R.id.btn_download_lang_pack)?.setOnClickListener {
            showDownloadOptions()
        }

        // 关于
        findViewById<View>(R.id.row_about)?.setOnClickListener {
            showAboutDialog()
        }
    }

    /**
     * 下载选项：Wi-Fi 限定 or 移动网络也可
     */
    private fun showDownloadOptions() {
        val state = viewModel.uiState.value

        if (state.modelDownloadState is ModelDownloadState.Downloaded) {
            Toast.makeText(this, getString(R.string.lang_pack_downloaded), Toast.LENGTH_SHORT).show()
            return
        }
        if (state.modelDownloadState is ModelDownloadState.Downloading) {
            Toast.makeText(this, getString(R.string.status_download_model), Toast.LENGTH_SHORT).show()
            return
        }
        if (!state.isNetworkAvailable) {
            Toast.makeText(this, getString(R.string.error_no_network), Toast.LENGTH_LONG).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.lang_pack_download))
            .setMessage("翻译包约 30MB，请选择下载方式：")
            .setPositiveButton("仅 Wi-Fi 下载") { _, _ ->
                viewModel.downloadModelWifiOnly()
                Toast.makeText(this, "已加入 Wi-Fi 下载队列", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("立即下载（含移动网络）") { _, _ ->
                viewModel.downloadModel()
                Toast.makeText(this, "开始下载翻译包…", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("取消", null)
            .show()
    }

    private fun showAboutDialog() {
        val version = viewModel.uiState.value.versionName
        AlertDialog.Builder(this)
            .setTitle("关于 LensLingo")
            .setMessage("版本：$version\n\nLensLingo 是一款 AR 实时翻译相机应用，基于 ML Kit 离线引擎，无需联网即可翻译英文文字。")
            .setPositiveButton("确定", null)
            .show()
    }

    private fun observeState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    updateLangPackStatus(state.modelDownloadState)
                    findViewById<TextView>(R.id.tv_version)?.text = state.versionName
                }
            }
        }
    }

    private fun updateLangPackStatus(state: ModelDownloadState) {
        val tvStatus = findViewById<TextView>(R.id.tv_lang_pack_status) ?: return
        val progressBar = findViewById<ProgressBar>(R.id.progress_download) ?: return
        val btnDownload = findViewById<Button>(R.id.btn_download_lang_pack) ?: return

        when (state) {
            is ModelDownloadState.NotDownloaded -> {
                tvStatus.text = getString(R.string.lang_pack_size_hint)
                progressBar.visibility = View.GONE
                btnDownload.isEnabled = true
                btnDownload.text = getString(R.string.lang_pack_download)
            }
            is ModelDownloadState.Downloading -> {
                tvStatus.text = getString(R.string.status_download_model)
                progressBar.visibility = View.VISIBLE
                btnDownload.isEnabled = false
                btnDownload.text = "下载中…"
            }
            is ModelDownloadState.Downloaded -> {
                tvStatus.text = getString(R.string.lang_pack_downloaded)
                progressBar.visibility = View.GONE
                btnDownload.isEnabled = false
                btnDownload.text = "✓ 已下载"
            }
            is ModelDownloadState.Error -> {
                tvStatus.text = "下载失败：${state.message}"
                progressBar.visibility = View.GONE
                btnDownload.isEnabled = true
                btnDownload.text = getString(R.string.lang_pack_download)
                Toast.makeText(this, "下载失败，请重试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                onBackPressedDispatcher.onBackPressed()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }
}
