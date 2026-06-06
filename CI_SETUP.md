# LensLingo CI 自动编译指南

## 目标
通过 GitHub Actions 云端自动编译 APK，无需本地安装 Android Studio。

---

## 第一步：推送代码到 GitHub

### 1. 在 GitHub 创建新仓库
- 打开 https://github.com/new
- 仓库名填写 `LensLingo`
- 选择 **Public**（免费，Action 运行更快）
- 点击 **Create repository**

### 2. 初始化并推送

在项目根目录打开终端，执行：

```bash
cd C:\Users\hele7\WorkBuddy\2026-06-04-22-08-07\LensLingo
git init
git add .
git commit -m "Initial commit: LensLingo AR Translator MVP"
git branch -M main
git remote add origin https://github.com/你的用户名/LensLingo.git
git push -u origin main
```

推送完成后，GitHub Actions 会自动触发编译。

---

## 第二步：下载 APK

### 方式 A：GitHub 网页下载（推荐）

1. 打开仓库页面 → 点击 **Actions** 标签
2. 等待最新的 `Build APK` 工作流变绿 ✅（约 5~8 分钟）
3. 点击进入该运行记录 → 下滑到 **Artifacts** 区域
4. 点击 `LensLingo-debug-apk` 下载 ZIP
5. 解压 ZIP，得到 `app-debug.apk`

### 方式 B：手机直接下载

1. 用浏览器打开仓库 Actions 页面
2. 找到最新成功的运行记录
3. 下载 Artifact → 解压 → 安装 APK

---

## 第三步：安装到手机

### 开启"允许安装未知来源"

- **小米/红米**：设置 → 隐私保护 → 特殊权限设置 → 安装未知应用 → 浏览器/文件管理器 → 允许
- **华为**：设置 → 安全 → 更多安全设置 → 安装外部来源应用 → 允许
- **OPPO/vivo**：设置 → 密码与安全 → 系统安全 → 外部来源应用 → 允许
- **三星**：设置 → 生物识别和安全性 → 安装未知应用 → 允许
- **Pixel/原生 Android**：设置 → 应用 → 特殊应用权限 → 安装未知应用 → 文件管理器 → 允许

### 安装 APK

1. 将 `app-debug.apk` 传到手机（微信文件助手、数据线、邮件均可）
2. 在手机上点击 APK 文件
3. 按提示完成安装

---

## 触发重新编译

以下情况会自动触发编译：
- 推送代码到 `main` 或 `master` 分支
- 发起 Pull Request
- 手动触发：仓库页面 → Actions → Build APK → Run workflow

---

## 文件说明

| 文件 | 说明 |
|------|------|
| `.github/workflows/build.yml` | GitHub Actions 工作流定义 |
| `.gitignore` | Git 忽略规则 |
| `CI_SETUP.md` | 本指南 |

---

## 常见问题

**Q: Actions 运行失败，显示 "Could not find com.google.mlkit:..."**
A: 检查 `build.gradle.kts` 中的依赖版本号是否与 Google Maven 仓库一致。

**Q: 编译成功但 APK 无法安装**
A: 确保手机 Android 版本 ≥ 8.0 (API 26)，且 APK 签名未过期。

**Q: 如何编译 Release 版本？**
A: 将工作流中的 `assembleDebug` 改为 `assembleRelease`，并配置签名密钥。
