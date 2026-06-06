package com.lenslingo.app.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.lenslingo.app.BuildConfig
import com.lenslingo.app.R
import com.lenslingo.app.data.ModelDownloadState
import com.lenslingo.app.ui.main.MainViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * 设置界面
 * 功能：语言包管理、关于、隐私政策
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var viewModel: MainViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            title = getString(R.string.settings_title)
        }

        // 共享主 ViewModel（也可以单独创建 SettingsViewModel）
        viewModel = ViewModelProvider(this)[MainViewModel::class.java]
        viewModel.initialize(this)

        setupViews()
        observeState()
    }

    private fun setupViews() {
        // 版本信息
        findViewById<TextView>(R.id.tv_version)?.text = BuildConfig.VERSION_NAME

        // 下载语言包按钮
        findViewById<Button>(R.id.btn_download_lang_pack)?.setOnClickListener {
            viewModel.downloadModel()
        }
    }

    private fun observeState() {
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                updateLangPackStatus(state.modelDownloadState)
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
                progressBar.visibility = android.view.View.GONE
                btnDownload.isEnabled = true
                btnDownload.text = getString(R.string.lang_pack_download)
            }
            is ModelDownloadState.Downloading -> {
                tvStatus.text = getString(R.string.status_download_model)
                progressBar.visibility = android.view.View.VISIBLE
                btnDownload.isEnabled = false
            }
            is ModelDownloadState.Downloaded -> {
                tvStatus.text = getString(R.string.lang_pack_downloaded)
                progressBar.visibility = android.view.View.GONE
                btnDownload.isEnabled = false
                btnDownload.text = getString(R.string.lang_pack_downloaded)
            }
            is ModelDownloadState.Error -> {
                tvStatus.text = getString(R.string.error_model_download_failed)
                progressBar.visibility = android.view.View.GONE
                btnDownload.isEnabled = true
                Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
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
