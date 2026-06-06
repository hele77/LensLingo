package com.lenslingo.app

import android.app.Application
import android.util.Log

/**
 * Application 入口
 * 初始化全局单例（翻译引擎等）
 */
class LensLingoApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.i(TAG, "LensLingo App started")
    }

    companion object {
        private const val TAG = "LensLingoApp"
        lateinit var instance: LensLingoApp
            private set
    }
}
