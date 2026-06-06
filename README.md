# LensLingo — AR 实时翻译相机

> 开镜即用，无需联网，英文叠加中文，旅途阅读像母语一样流畅

---

## 快速上手

### 环境要求

| 工具 | 推荐版本 |
|------|---------|
| Android Studio | Hedgehog 2023.1.1+ |
| JDK | 17 |
| Android Gradle Plugin | 8.3.2 |
| Kotlin | 2.0.0 |
| 最低 Android | 8.0 (API 26) |
| 目标 Android | 14 (API 34) |

### 构建步骤

```bash
# 1. 用 Android Studio 打开 LensLingo/ 目录
# 2. 等待 Gradle Sync 完成（首次约 5-10 分钟，会下载依赖）
# 3. 连接 Android 设备或启动模拟器
# 4. 点击 Run ▶ 或执行：
./gradlew installDebug
```

### 注意事项

- 模拟器不支持真实相机流，请使用**真机**调试
- 首次运行后，在"设置 → 语言包管理"下载离线翻译模型（约 30 MB，建议 Wi-Fi 环境）
- 授予相机权限后即可开始使用

---

## 项目架构

```
LensLingo/
├── app/
│   └── src/main/
│       ├── java/com/lenslingo/app/
│       │   ├── LensLingoApp.kt          ← Application 入口
│       │   ├── data/
│       │   │   └── Models.kt            ← 数据模型（TextBlock, TranslationResult 等）
│       │   ├── camera/
│       │   │   └── CameraManager.kt     ← CameraX 封装（预览 + 图像分析）
│       │   ├── ocr/
│       │   │   └── OcrEngine.kt         ← ML Kit 离线 OCR（英文文字识别）
│       │   ├── translate/
│       │   │   └── TranslationEngine.kt ← ML Kit 离线翻译（英→中）+ 缓存
│       │   ├── ar/
│       │   │   └── ArOverlayView.kt     ← Canvas AR 叠加层（核心渲染）
│       │   ├── ui/
│       │   │   ├── main/
│       │   │   │   ├── MainActivity.kt  ← 主活动（权限 + 相机生命周期）
│       │   │   │   └── MainViewModel.kt ← 主 ViewModel（OCR→翻译流水线）
│       │   │   ├── permission/
│       │   │   │   └── PermissionFragment.kt
│       │   │   └── settings/
│       │   │       └── SettingsActivity.kt
│       │   └── util/
│       │       ├── NetworkUtil.kt       ← 网络状态检测
│       │       └── ScreenshotUtil.kt    ← 截图保存（兼容 Android 10+）
│       └── res/
│           ├── layout/
│           │   ├── activity_main.xml    ← 主界面（全屏相机 + AR 叠加 + 控制栏）
│           │   ├── activity_settings.xml
│           │   └── fragment_permission.xml
│           ├── drawable/               ← 图标 + 背景 Drawable
│           └── values/                 ← strings / colors / themes
```

---

## 核心数据流

```
相机帧 (CameraX)
    ↓
OcrEngine.recognizeText()     [ML Kit，离线，≤ 200ms]
    ↓  List<TextBlock> (文字 + BoundingBox)
TranslationEngine.translate()  [ML Kit 离线翻译，≤ 100ms/块]
    ↓  List<TranslationResult>
MainViewModel._uiState
    ↓
ArOverlayView.updateTranslations()
    ↓  Canvas 绘制（半透明遮罩 + 中文）
用户看到 AR 翻译叠加
```

---

## 关键技术决策

| 问题 | 选择 | 理由 |
|------|------|------|
| 相机 | CameraX | Jetpack 官方，兼容 Android 5+，生命周期感知 |
| OCR | ML Kit Text Recognition v2 | 完全离线，拉丁字母识别精度高，Google 维护 |
| 翻译 | ML Kit Translation | 离线英→中，包大小约 30 MB，集成简单 |
| AR 渲染 | Canvas 自定义 View | 轻量低延迟，适合实时帧级渲染 |
| 架构 | MVVM + StateFlow | 单向数据流，生命周期安全 |
| 翻译缓存 | LRU Map（200条） | 避免相同文字重复翻译，节省 CPU |

---

## PRD 功能覆盖情况

| 功能编号 | 功能 | 状态 | 备注 |
|---------|------|------|------|
| F-01 | 实时 OCR 文字识别 | ✅ 完成 | OcrEngine.kt |
| F-02 | AR 翻译叠加渲染 | ✅ 完成 | ArOverlayView.kt |
| F-03 | 离线翻译引擎 | ✅ 完成 | TranslationEngine.kt |
| F-04 | 权限管理与相机接入 | ✅ 完成 | MainActivity + PermissionFragment |
| F-05 | 一键截图保存 | ✅ 完成 | ScreenshotUtil.kt |
| F-06 | 暂停/继续模式 | ✅ 完成 | ViewModel togglePause() |
| F-07 | 翻译语言包管理 | ✅ 完成 | SettingsActivity |
| F-08 | 手电筒控制 | ✅ 完成 | CameraManager.setTorchEnabled() |

---

## 下一步待完善（对应 PRD Phase 2/3）

1. **云端翻译 API 接入**：`TranslationEngine.translateOnline()` 中替换为百度翻译 / Google Cloud Translation
2. **亮度检测**：读取相机曝光值，低于阈值时显示"光线不足"提示
3. **Firebase Crashlytics**：集成崩溃上报
4. **单元测试**：OcrEngine、TranslationEngine 核心逻辑测试
5. **历史记录**：Room 数据库存储翻译历史（PRD US-07）
6. **多语种扩展**：ML Kit 支持 50+ 语言，扩展到日/法/西语

---

*LensLingo v1.0 — 2026-06-04*
