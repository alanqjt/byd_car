# BYD 车机导航与主题辅助模块

本工程包含面向比亚迪 DiLink 5.0 车机及 910 车道级地图的两个独立 LSPosed 模块：

## 项目组成

- `systemui-theme/`：BYD 自动昼夜修复模块（包名 `com.alan.gps.systemuitheme`，当前 v1.2 / `versionCode 3`）。修复车机 SystemUI 强制 Android 夜间模式，并同步 910 地图仪表右侧小地图的昼夜与遮罩状态。说明见 [模块说明](systemui-theme/README.md)。
- `gps-bias/`：GPS 车道纠偏模块（包名 `com.qjt.gpsbias`，当前 v1.10 / `versionCode 11`）。在地图进程内按车头航向横移/纵移定位坐标，修正外置 GNSS 车标左右偏移，内置基于 MMKV 的调参界面并同步至 `/data/local/tmp/gpsbias.conf`。说明见 [模块说明](gps-bias/README.md)。

## 当前交付

- **自动昼夜修复 v1.2**：本地签名成品位于 `dist/byd-systemui-auto-night-v1.2/`（已加入 `.gitignore`，与 v1.1 同发布证书，可直接覆盖安装）。
- **GPS 车道纠偏 v1.10**：Gradle 本地可编 Debug 与未签名 Release APK，发布密钥备份在 `gps-bias/signing/module.keystore`（已忽略）。

## 本地构建

在项目根目录运行：

```bash
bash ./gradlew :systemui-theme:testDebugUnitTest :systemui-theme:assembleDebug :systemui-theme:assembleRelease :gps-bias:testDebugUnitTest :gps-bias:assembleDebug :gps-bias:assembleRelease
```
