# 车机 SystemUI 自动昼夜与仪表小地图遮罩修复模块

此 LSPosed 模块作用于 `com.android.systemui` 和 `com.byd.launchermap`（v1.2 起）：

1. **`com.android.systemui`**：当前车机的 `UserBrightness.switchThemeWhenNightModeChanged(int)` 无论收到自动、白天还是夜间，都会调用 `UiModeManager.setNightMode(2)`。模块把收到的 `0/1/2` 原样交给 `UiModeManager`。
2. **`com.byd.launchermap`**（v1.2 新增）：针对 `910` 地图中 `BydAutoInstrumentProxy.isSRType()` 被置为 `false` 导致仪表属性 `0x40C0B02C`（仪表昼夜）和 `0x40C0B030`（小屏遮罩 ID）未注册监听、以及 `isRccProjectionProfile()==true` 导致右屏小地图提前跟主屏切黑的问题：
   - 仅在设备支持清单内补注册 `0x40C0B02C` 和 `0x40C0B030`（不触碰会销毁地图的 `0x28C02021` / `0x28C02033`）；
   - 将 `MeterSmallScreenActivity` 的底图、车道条和 `NightModeGlobal.isNightExtra()` 对齐仪表真实 `0x40C0B02C` 状态，消除傍晚地图先于仪表变黑的错位；
   - 在主线程安全执行 `onMeterSmallScreenMaskChanged(int)` 更新 `mask_layout` 遮罩图并同步缓存 `maskId`，同时在 `MeterSmallScreenActivity` 可见期间每 2 秒兜底比对一次，避免遮罩白边卡死。

若找不到目标类、字段，或调用失败，模块记录 LSPosed 日志并保留原逻辑。

模块 SystemUI 部分已对照当前比亚迪 DiLink 5.0 车机的 SystemUI APK 静态核对（SHA-256 `22af799805188c9c4a1b726d55a6d5846e6f1e66ed408e4bdda84ff6d3ee66be`）。仪表小地图部分已对照 `910_1022_已替换dex（带八方定位）.apk`（SHA-256 `015ecb2e7999405d21dd1183d33aee9d3a566ef20a88273ed38e4110dc2b3d95`）及车机 `framework.jar` 静态核对，**v1.2 尚待在车机实测傍晚/昼夜切换效果**。系统升级或换车型/地图版本后需重新核对。

## 当前版本与交付

更新日期：2026-11-30。当前发布制品为 **v1.2（versionCode 3）**，包名为 `com.alan.gps.systemuitheme`。

- [发布 APK](../dist/byd-systemui-auto-night-v1.2/byd-systemui-auto-night-v1.2.apk)
- [分享 ZIP](../dist/byd-systemui-auto-night-v1.2.zip)
- [安装说明](../dist/byd-systemui-auto-night-v1.2/README-zh.txt)
- APK SHA-256：`dffc7415239e7e82a5332d06da43475e743fcafe2342b8ef45e283e99c5a9bdf`。
- 发布证书 SHA-256：`1e40b078e7f73bd87eccd1413c042eb06a30dfcc773407d547de07f3ee7b007e`，与分享版 v1.1 一致。

2026-11-30 本地测试任务核对成功，3 个测试类的 11 项 JVM 测试报告为 0 失败、0 错误、0 跳过。发布 APK 通过签名与 SHA-256 清单校验，分享 ZIP 内的 APK 与独立交付 APK 一致。SystemUI 部分的历史驻车实测见 v1.1 分享说明；v1.2 新增地图功能的实车验收状态见上文。

## 构建

在项目根目录运行：

```bash
bash ./gradlew :systemui-theme:testDebugUnitTest :systemui-theme:assembleDebug :systemui-theme:assembleRelease
```

调试 APK 位于 `systemui-theme/build/outputs/apk/debug/systemui-theme-debug.apk`，未签名发布 APK 位于 `systemui-theme/build/outputs/apk/release/systemui-theme-release-unsigned.apk`。

本地发布签名文件位于 `systemui-theme/signing/`，包含 `release.p12` 和 `password.txt`，别名为 `byd-systemui-theme`。该目录已有 `.gitignore` 忽略规则，不应打进分享包或提交到仓库。原始备份位于 `~/Library/Application Support/GPS/SystemUI Theme Signing/`；2026-11-30 已核对两处密钥与密码文件内容一致，密钥证书与 v1.1、v1.2 发布 APK 一致。

## 从 v1.1 升级与车机启用

1. 车辆停稳并挂 P 档，确认 ADB 或其他恢复方式保持可用。
2. 分享版 v1.1 可直接覆盖安装 v1.2，无需卸载。若安装的是 `systemui-theme-debug.apk` 调试版，其签名不同，须先停用模块并卸载旧版，再安装发布版。
3. 在 LSPosed 中启用“BYD 自动昼夜修复”，保留“系统界面”作用域，并新增勾选“比亚迪地图 / 导航”。两个作用域分别为：

   - 系统界面（`com.android.systemui`）
   - 比亚迪地图 / 导航（`com.byd.launchermap`）

4. 不要勾“系统框架”（`system`）。驻车时重启 SystemUI 与地图进程，或重启车机，以加载新版本。LSPosed 日志中应能看到 `SystemUiThemeHook: UserBrightness hook installed` 和 `SystemUiThemeHook[MapMeter]: hooks installed`，以及地图初始化时的 `subscribed meter day/night + small-screen mask features`。

验证时：
1. 检查 `cmd uimode night` 和 `dumpsys uimode`：自动模式应保持 `mNightMode=0 (auto)`。
2. 傍晚或手动切换车机/仪表昼夜时，观察仪表右侧小地图：底图、底部车道条与边缘遮罩应随仪表同步切换，不再出现白边卡死。

如需回退，在 LSPosed 禁用本模块或取消作用域，重启 SystemUI 与地图，再卸载本 APK；ADB 回退命令为 `adb uninstall com.alan.gps.systemuitheme` 后重启车机。
