# BYD 车机导航与主题辅助模块

本工程包含面向比亚迪 DiLink 5.0 车机及 910 车道级地图的四个独立 LSPosed 模块：

## 项目组成

- `systemui-theme/`：BYD 自动昼夜修复模块（包名 `com.alan.gps.systemuitheme`，当前 v1.2 / `versionCode 3`）。修复车机 SystemUI 强制 Android 夜间模式，并同步 910 地图仪表右侧小地图的昼夜与遮罩状态。说明见 [模块说明](systemui-theme/README.md)。
- `gps-bias/`：GPS 车道纠偏模块（包名 `com.qjt.gpsbias`，当前 v1.10 / `versionCode 11`）。在地图进程内按车头航向横移/纵移定位坐标，修正外置 GNSS 车标左右偏移，内置基于 MMKV 的调参界面并同步至 `/data/local/tmp/gpsbias.conf`。说明见 [模块说明](gps-bias/README.md)。
- `three-split-ext/`：三分屏扩展模块（包名 `com.tsx.extender`，当前 v1.1 / `versionCode 2`）。Hook 系统框架 `BydSmartWmPolicy.getPrimaryActivityList()`，为 DiLink 5.0 三分屏选择列表添加自定义应用，内置应用勾选界面。说明见 [模块说明](three-split-ext/README.md)。
- `dual-view-nav/`：910 双视图导航模块（包名 `com.qjt.dualviewnav`，当前 v1.0 / `versionCode 1`，作者：`by-可达鸭`）。在 `com.byd.launchermap` 中控全屏内实现同屏双 `MapSurfaceView`（左 `MAIN` 3D 车道级 + 右 `EX_2` 2D 前路/全览/北上），并将完整开关与参数卡片直接嵌入 910 地图内置「设置 → Debug」调试界面，隔离仪表 `EX_1`。说明见 [模块说明](dual-view-nav/README.md)。

## 当前交付

- **自动昼夜修复 v1.2**：本地签名成品位于 `dist/byd-systemui-auto-night-v1.2/`（已加入 `.gitignore`，与 v1.1 同发布证书，可直接覆盖安装）。
- **GPS 车道纠偏 v1.10**：Gradle 本地可编 Debug 与未签名 Release APK，发布密钥备份在 `gps-bias/signing/module.keystore`（已忽略）。

## 统一签名（Debug / Release 一致）

项目根目录 `signing/` 存放各模块共用的本地签名配置（`byd_car.p12`、`password.txt`、`signing.properties`，已在 `.gitignore` 中忽略，不会提交到 GitHub）。存在该目录时，`assembleDebug` 与 `assembleRelease` 统一使用同一把证书签名（调试版与正式版可直接互相覆盖安装）；克隆仓库且无 `signing/` 时，Debug 自动回退默认调试证书，Release 产出未签名 APK。

## 本地构建

在项目根目录运行：

```bash
bash ./gradlew testDebugUnitTest assembleRelease
```

打包完成后，所有 Release APK 会自动去掉 `-release` 后缀并汇总到根目录 `build/apks/`（如 `systemui-theme-v1.2.apk`、`gps-bias-v1.10.apk`、`three-split-ext-v1.1.apk`、`dual-view-nav-v1.0.apk`）；执行 `./gradlew clean`（或 Android Studio 的 Clean Project）自动清空该目录，单模块 `:xxx:clean` 仅清除对应模块的 APK。
