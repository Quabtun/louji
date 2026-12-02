# 用户记录表 · 全应用更名与图标重设计（2026-12-01）

## 范围

- 面向用户的品牌名 `楼记` → `用户记录表`：桌面名、首页顶栏、引导页、设置/隐私、应用锁、更新弹窗、备份/分享/诊断文案。
- 「清爽白底黑白名单风」全套应用图标：4 套 SVG 母版 → 5 档 mipmap PNG + Android 13 单色图标 + `design/icon/*.png` 预览；同步重绘应用内 `ic_louji_mark.xml` 与顶栏徽标容器。
- 未改 `applicationId`、Kotlin 包名、数据库名、DataStore 名、`BackupManifest.app` 协议字段。

## 更名核对

| 文件 | 结果 |
|---|---|
| `res/values/strings.xml` | `app_name=用户记录表`；`shortcut_search=秒查位置/尾号` |
| `RecordListScreen.kt` | 顶栏标题「用户记录表」 |
| `OnboardingScreen.kt` | 主标题 + 「用户记录表不发送通知…」 |
| `SettingsScreen.kt` | 版本尾注 + 隐私说明 |
| `AppLockScreen.kt` | 3 处「用户记录表已锁定」 |
| `RecordDetailScreen.kt` | 脱敏分享标题「【用户记录表】」 |
| `Formatters.kt` | `用户记录表备份-…zip`、`用户记录表 · 位置` |
| `BackupManager.kt` | 两条用户提示已更名；`manifest.app != "louji"` 保持不变 |
| `DiagnosticLog.kt` | 「用户记录表诊断日志」 |
| `UpdateSheet.kt` / `GitHubUpdater.kt` | 安装权限提示 3 处已更名 |
| `BuildingShareCard.kt` | 分享卡标题与落款 2 处已更名 |

静态检索：`app/src/main` 内 `楼记` 0 命中；唯一保留的 `louji` 是备份协议 `BackupManifest.app = "louji"`。

兼容性核对：
- `applicationId` / `namespace` = `com.quabtun.louji`（debug 后缀 `.debug`）
- `Room.databaseBuilder(..., "louji.db")`
- DataStore `name = "louji_settings"`
- `BackupManifest.app: String = "louji"`，`BackupJsonTest` 断言仍为 `louji`

## 图标

母版：
- `louji-master.svg`：`#F8FAFC` 圆角方底 `rx=224`
- `louji-round-1024.svg`：`#F8FAFC` 圆形底
- `louji-foreground-108.svg`：透明底，`scale(0.10546875)` 复用同一套 1024 坐标
- `louji-monochrome-108.svg`：`<mask>` 纯白剪影，3 圆点 + 3 横条全部镂空

几何核对（脚本遍历 SVG 前景形状）：
- 最大尖角半径 `328.54px < 337.9px`
- 圆角矩形实际边界最大半径 `300.55px`
- 装订条尖角半径 `290.3px`

单色与透明底核对：
- `ic_launcher_monochrome.png`：非透明像素中非纯白像素数 = `0`
- `ic_launcher_foreground.png`：角落 alpha = `0`
- 单色图标在 `#2563EB` 上的合成预览为纯白表单 + 干净的透明条目孔

渲染：
```
node tools/icon/render.mjs
Rendered launcher icons into D:\code\Zcode\爬楼记录工具\app\src\main\res
```
已重新生成 5 档 × 4 个 launcher PNG（20 个）及 4 个 `design/icon/*.png`；尺寸校验通过（48/72/96/144/192，前景与单色 108/162/216/324/432）。

应用内：
- `ic_louji_mark.xml` 为 108×108 viewport，同一套深墨表单 + 绿/红/蓝状态点 + 白/银横向条目，并带 `#F8FAFC` 小底板，保证深色 Surface 上仍清晰。
- 顶栏 30dp 容器改为 `MaterialTheme.colorScheme.surface` + `BorderStroke(1.dp, outlineVariant)` 的圆角 Surface。
- 应用锁/引导页同一图标用法改为正方形尺寸，容器同步为 surface + border。

## 定向验证输出

```
node tools/icon/render.mjs
Rendered launcher icons into D:\code\Zcode\爬楼记录工具\app\src\main\res

:app:testDebugUnitTest --tests FormattersTest --tests BackupJsonTest
BUILD SUCCESSFUL
FormattersTest  tests=6  failures=0 errors=0
BackupJsonTest  tests=7  failures=0 errors=0

:app:assembleDebug
BUILD SUCCESSFUL
```

环境备注：仓库路径含中文，Gradle 通过 ASCII junction 执行 `-p D:/louji-build`。未运行 `connectedAndroidTest`。

APK 核对：
- `aapt2 dump badging`：`application-label:'用户记录表'`
- 图标资源解析到 `res/mipmap-anydpi-v26/ic_launcher.xml`
- 桌面抽屉显示「用户记录表」与新图标

## 证据

- [图标母版 512 预览](D:/code/Zcode/爬楼记录工具/design/icon/louji-512.png)
- [自适应图标合成预览](D:/code/Zcode/爬楼记录工具/design/icon/adaptive-preview.png)
- [单色图标蓝色主题合成](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/brand-mono-on-blue.png)
- [前景透明底洋红合成](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/brand-fg-on-magenta.png)
- [桌面抽屉：用户记录表新图标](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/brand-v2-06-drawer-bottom.png)
- [首页顶栏（浅色）](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/brand-v2-07-final-home.png)
- [首页顶栏（深色）](D:/code/Zcode/爬楼记录工具/docs/test-report/screens/brand-v2-03-home-dark.png)

## 说明

- 模拟器里仍保留旧的 release 包 `com.quabtun.louji`（v1.17，显示旧「楼记」图标）；本次验证的 debug 包 `com.quabtun.louji.debug` 已显示「用户记录表」。旧 release 包不影响代码与调试包，正式发布后才会替换。
- 应用锁/引导页容器为同一 Surface 原语，编译通过；因应用锁需系统安全锁、引导页只在首启出现，本次未重置设备数据做截图复测。
