# PaperFlow 1.5 · PDF 编辑器（Android 原生工程）

PaperFlow 是一个 Java 原生 Android PDF 编辑器工程，界面为简体中文。
使用 Android 系统文件选择器和 PDFBox-Android；PDF 在本地处理，不需要网络权限。
**此交付为源码工程，不是已经编译、签名或真机验证的 APK。**

## 1.5 可视化图片编辑

- 在浏览模式轻点 PaperFlow 添加的图片，直接出现蓝色旋转选框；也可从工具栏进入“选中图片 · 拖动编辑”。
- 新插入图片自动选中，底部工具自动收起，仅保留完成、删除和分页操作。
- 拖动图片内部移动；拖动任一角等比缩放（对角固定）；拖动圆形旋转手柄绕中心自由旋转。
- 手势期间绘制真实图片预览，不留下原位置残影；松手提交一次可撤销的 PDF 修改，取消手势不提交。
- 双指仍缩放 PDF 页面，图片编辑模式不会误触滑动翻页；使用独立翻页按钮。
- V1.4 及之后以 PaperFlow 可编辑印章注释保存的图片，导出重新打开后仍可选择；原 PDF 固有图片及旧版固化图片不支持。
- 图片移动限制中心留在页面内，允许边缘被页面裁切；缩放保持比例。选中图层在编辑预览中临时置顶，退出选择后恢复 PDF 原注释顺序。
- 继承 V1.4 的整行原文编辑、工具折叠和 V1.3 启动修复。PDF 注释显示依赖阅读器设置。
- 新增纯 Java 手势几何测试，以及待真机执行的图片像素、导出、触摸事件测试。

## 1.3 本次修复

- 修复启动闪退：先执行 `setContentView(root)` 创建 DecorView，再配置状态栏与 WindowInsets。
- 移除启动阶段对 `Window.getInsetsController()` 的调用，改用兼容的系统栏外观标志，规避部分厂商 ROM 内部 DecorView 为空时的空指针。
- 将首次 `requestApplyInsets()` 延后到根布局构建完成并进入消息队列后执行。
- 版本号更新为 1.3（versionCode 4）；保留启动首页仪器测试作为回归检查。

该修复针对用户提供的 `PhoneWindow.getInsetsController()` 空指针堆栈。当前环境仍未连接用户手机，也未执行 Android 模拟器/真机测试或 GitHub 云端构建。

## 1.2 本次修复

- 将 Android 11+ 状态栏与 WindowInsets API 移入隔离的 API 30 helper，避免 Android 8.0–10 启动时加载新系统类。
- 移除 API 27 才提供的 `windowLightNavigationBar` 主题项，改为运行时按系统版本设置。
- 启动初始化失败时显示错误详情并提供复制按钮，方便定位剩余问题。
- `onDestroy` 对未完成初始化的画布与 PDF 编辑器增加空值保护。
- 更新 GitHub Actions 工作流为 `.github/workflows/main.yml`，升级 Actions 主版本并兼容两种常见仓库目录层级。

本次修复针对启动阶段的系统 API 兼容风险；由于当前环境没有 Android SDK、模拟器和用户设备日志，尚不能宣称已在目标手机上验证闪退已彻底解决。

## 1.1 本次复查

- 常规竖屏手机采用两排编辑工具；宽屏采用一排；紧凑横屏采用右侧工具区。
- 小屏和横屏保留独立上一页、下一页和跳页入口；必要时隐藏页码条以腾出预览空间。
- 同一页添加内容或识别原文后保留缩放；双指缩放时可随手势中心平移。
- 编辑失败后回滚并重新同步页数和编辑状态；回滚失败时停止使用不完整文档。
- 新增文字的边界检查、图片任务结束后的资源清理及布局适配测试。

以上为源码修改，未完成 Android 编译、安装或真实屏幕渲染验证。

## 1. 功能

| 模块 | 实现 |
| --- | --- |
| 打开与导出 | 系统文件选择器打开 PDF，另存编辑后的 PDF 副本 |
| 多页浏览 | 上一页/下一页、页码跳转、页码条、适配页面时左右滑动、双指缩放 |
| 页面管理 | 移动至指定位置、复制、删除、顺/逆时针旋转、框选裁剪 |
| 添加内容 | 文字、图片、矩形、直线、手写；颜色、线宽、字号 |
| 原文编辑 | 识别普通横排文本绘制片段，选中后删除或替换 |
| 历史 | 最近 6 步撤销/重做，导出前提示未保存修改 |
| 界面 | 浅色工作台、蓝色选中态、独立分页栏、横向工具栏、加载与错误反馈 |

## 2. 构建 APK

推荐 Android Studio（支持 AGP 8.7.3 的版本）、JDK 17、Android SDK Platform 35、
Build Tools 35.0.0、Gradle 8.9。最低系统版本 Android 8.0（API 26）。

1. 解压 ZIP，使用 Android Studio 的 **Open** 打开含 `settings.gradle` 的 PaperFlow-Android 目录。
2. 在 SDK Manager 安装 Android SDK Platform 35 和 Build Tools 35.0.0。
3. Gradle JDK 选择 17。工程未附带 Gradle Wrapper 二进制文件；
   在 Gradle 设置中选择本地 Gradle 8.9，或在已安装 Gradle 8.9 的终端执行：
   `gradle wrapper --gradle-version 8.9`，再进行 Gradle Sync。
4. 等待 Google Maven 与 Maven Central 的依赖下载完成。
5. 在 Android Studio 中执行 Build > Build APK(s)，或在工程根目录运行：

   ```bash
   gradle testDebugUnitTest assembleDebug
   ```

   如已生成 Wrapper，可改用 `./gradlew testDebugUnitTest assembleDebug`
   （Windows 使用 `gradlew.bat`）。

6. 调试 APK 的预期路径：
   `app/build/outputs/apk/debug/app-debug.apk`。新版本号为 1.5（versionCode 6）。
   可通过 Android Studio Run 安装到连接的手机/模拟器，或手动安装调试 APK。

也可以将本工程放入自己的 GitHub 仓库，在 Actions 中运行 **Build PaperFlow APK v1.5**。
工程内附 `.github/workflows/main.yml`，配置了 JDK、SDK、Gradle、单元测试和 APK 构建。
该工作流需要提交到用户自己的 GitHub 仓库后运行；当前未能访问用户仓库，也未执行远程构建。

## 3. 多页翻页设计

- `page` 始终为 0 基索引，显示为 1 基页码；索引限制在有效范围内。
- PDF 页面通过单线程 worker 加载和渲染，避免 UI 主线程承担 PDF 操作。
- 每次翻页签发新渲染令牌，旧请求即使稍后返回也不能覆盖当前页。
- 加载过程中上一页/下一页仍可使用；页码条和跳转不依赖画布手势。
- 适配页面时横向滑动翻页；放大后单指拖动为平移，防止误翻页。
- 页面移动、删除、复制、撤销、重做后重新获取实际页数与有效索引。
- 某页渲染失败时，仍可通过独立分页栏跳转到其他页。

## 4. 原文编辑边界

原文编辑不是用白色矩形遮盖。对支持的顶层 `Tj` / `TJ` 文本绘制操作，
程序以仅含位移量的 `TJ` 替换原操作，保留后续文字的文本矩阵推进，
然后在原基线附近写入替换文字。V1.4 起会合并相邻文字片段，以整行连续编辑；不提供 Word 式全文重排。

- 支持有可提取 Unicode 映射的普通横排文本，且页面旋转为 0°。
- 不支持扫描件 OCR、嵌套 Form XObject、Type 3 字体、竖排、复杂排版、
  文本裁剪模式和某些编码异常的字体。
- 替换采用新字体/颜色/字号，不保证复刻原字体、字距或自动段落重排。
- Helvetica 可编码的新增文字为 PDF 文本对象；其他 Unicode（包括常见中文）
  使用 Android 系统字形的矢量轮廓，不是可搜索、可再次识别的 PDF 文本。
- 裁剪只调整 CropBox；原文删除不是经过审计的安全涂黑/脱敏功能。
  不应使用本程序处理需要不可恢复删除的机密信息。
- 有打开密码的 PDF 暂不支持输入密码；限制编辑权限的 PDF 按只读处理。
- 复杂表单、数字签名、交互式批注、超大 PDF 及特殊字体兼容性尚需真机验证。
  编辑或重新保存数字签名 PDF 可能导致签名失效。
- 撤销/重做采用临时 PDF 快照，大文件的编辑耗时与缓存占用可能较高。
  应用进程被系统终止时，未导出的修改不保证恢复。

## 5. 测试与验收

当前交付环境没有 Android SDK、Gradle 或 Android 模拟器，因此没有完成 Android
依赖解析、完整类型检查、APK 编译、安装或真机 UI 测试。

本次实际完成：16 个 Java 文件的 JDK 语法解析、3 个 XML 文件解析，以及
21,603 次原有独立 Java 断言和 72,010 次新增图片手势几何断言（旋转、四角等比缩放、固定对角、移动边界和角度归一化）。
这些断言不涉及 Android UI、PDFBox 依赖或 APK 编译。
设备端回滚、页序、图片像素和手势测试尚未执行。

工程中附带 `PageMathTest`、`RenderGateTest`、`LayoutModeTest`、`PdfEditorDeviceTest` 和 `MainActivityStartupTest`（启动首页冒烟测试）。
连接 Android 设备或启动模拟器后运行：

```bash
gradle testDebugUnitTest connectedDebugAndroidTest
```

设备测试会生成 12 页 PDF，检查逐页渲染、文本识别、页面移动、复制、删除、
旋转、裁剪、撤销/重做和导出重新打开；另检查被替换的原文不再出现在文本提取结果中。
这些设备测试在交付环境中尚未执行。

手动验收建议：
1. 打开 12 页以上 PDF，从第一页连续点击下一页到末页，再快速反向翻页。
2. 快速点击不同页码，确认最终显示内容与页码一致。
3. 双指缩放后拖动页面；通过上一页/下一页按钮仍可翻页。
4. 移动、复制、删除中间页与末页，核对页数和当前页。
5. 对普通文字 PDF 删除/替换一段文本，插入图片、手写与图形。
6. 导出副本并在其他 PDF 阅读器中打开，确认页数、顺序和修改结果。
7. 对扫描 PDF 检查原文工具的提示；确认不会声称已完成 OCR。
8. 插入图片，拖动图片、四角和旋转手柄；检查实时预览、撤销重做、双指页面缩放、翻页和导出重开。
9. 将图片放在页面边缘或旋转页面后再选中，检查手柄和导出位置；有重叠注释时以退出编辑后的正常渲染为准。

## 6. 目录

- `MainActivity.java`：中文工作台、系统文件选择器、分页和编辑交互
- `PdfCanvas.java`：页面画布、缩放、平移、翻页与编辑手势
- `PdfEditor.java`：PDFBox 编辑、导出、文本片段处理与历史
- `ImageTransform.java`：图片移动、旋转命中与固定对角等比缩放几何
- `PageMath.java`：页面索引和旋转坐标换算
- `RenderGate.java`：异步渲染的最新请求判定
- `LayoutMode.java`：可用屏幕空间与工具栏布局策略
- `SystemBarCompat.java`：Android 系统栏与 Insets 兼容处理，避免 DecorView 初始化前访问 WindowInsetsController
- `tools/`：无需 Android SDK 的独立语法与回归检查
- `app/src/test`：纯 Java 单元测试
- `app/src/androidTest`：Android 设备测试
- `.github/workflows/main.yml`：可选 CI 构建配置
