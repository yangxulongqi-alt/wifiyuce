# Android 模块

Wi-Fi 指纹楼层定位系统的 Android 原生实现。

完整项目说明、功能、构建与上传步骤见根目录 [README.md](../README.md)。

## 构建

```bash
./gradlew testDebugUnitTest assembleDebug
```

Windows：

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

APK 输出：

```text
app/build/outputs/apk/debug/app-debug.apk
```

## 模块结构

```text
app/src/main/java/com/wifidiag/fingerprint/
├── ml/      特征构建、KNN、训练、推理、模型编解码
├── data/    SQLite、仓库、设置持久化
├── net/     上报配置、Payload、UDP/HTTP、上报调度
├── ui/      首页、指纹建库、模型训练、实时定位
├── WifiScanEngine.java
├── CaptureActivity.java
└── MainActivity.java
```

- `minSdk 26` / `targetSdk 35`
- Java 17
- Gradle 8.11.1 / Android Gradle Plugin 8.7.3
