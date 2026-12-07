# 三分屏扩展（ThreeSplitExt）

面向比亚迪 DiLink 5.0 的 LSPosed 模块（包名 `com.tsx.extender`，v1.1 / `versionCode 2`），用于在「选择 3 分屏应用」面板中追加自定义应用。

## 工作原理

- Hook 目标：系统框架（`android`）内的 `com.android.server.wm.BydSmartWmPolicy.getPrimaryActivityList()`。
- 配置文件：`/data/system/three_split_apps.txt`（每行一个包名，`#` 开头为注释）。
- 应用界面：列出车机全部启动器应用并按中文排序，勾选后通过 root 写入配置文件（`chown system:system`、`chmod 644`），重启车机后生效。

## 构建

在 [byd_car](../README.md) 根目录运行：

```bash
bash ./gradlew :three-split-ext:testDebugUnitTest :three-split-ext:assembleDebug :three-split-ext:assembleRelease
```

本地存在根目录 `signing/` 配置时，`assembleDebug` 与 `assembleRelease` 统一使用同一把证书签名。
