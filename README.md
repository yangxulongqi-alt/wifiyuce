# Wi-Fi 指纹楼层定位系统（wifiyuce）

一套在 Android 设备上完全离线运行的 Wi-Fi 指纹楼层定位应用：采集 Wi-Fi 指纹、训练 KNN 楼层模型、实时识别楼层与相对高度，并通过 UDP / HTTP 把定位结果上报给机器人主控。

> 当前进度：第一至第五阶段已完成并经过真机验证，第六阶段（完整 APK 验收）进行中。  
> 最新进展见 [20261205进展.md](20261205进展.md)，需求文档见 [20261205v1.2.md](20261205v1.2.md)。

## 功能概览

### 1. Wi-Fi 扫描

- 原生 `WifiManager` 扫描，监听系统 `SCAN_RESULTS_AVAILABLE` 广播；
- 展示 SSID、BSSID、RSSI、频率、信道、安全类型等信息；
- 扫描状态机：就绪、扫描中、成功、失败、系统节流、Wi-Fi 关闭、定位关闭、权限拒绝；
- 扫描结果 CSV / JSON 导出；
- 失败重试与扫描 watchdog，避免把旧缓存当成新数据。

### 2. 指纹建库

- SQLite 本地存储：采集点、样本、样本 AP 明细；
- 采集点新建、编辑、删除；
- 按固定间隔连续扫描，每个新批次保存为一条样本；
- 实时 AP 监视器与数据质量统计（帧数、AP 数、同点稳定性）；
- 少于 10 帧保存时二次确认，支持“继续采集”；
- “清空”当前采集点样本，保留采集点信息，便于重新采集；
- 指纹 JSON 导入 / 导出，数据库备份 / 恢复。

### 3. 模型训练

- 以 BSSID 为特征构建统一 AP 特征集合；
- 按采集组划分训练集 / 测试集，避免同组数据泄漏；
- 距离加权 KNN；
- 可配置参数：K 值、缺失 AP 惩罚、最低共同 AP、最大距离、最低匹配得分、AP 特征筛选、距离权重方式；
- 展示准确率、未识别数、平均匹配距离、混淆矩阵、测试明细和采集覆盖警告；
- 模型 JSON 持久化与版本管理。

### 4. 实时定位

- 新扫描帧监听与实时推理；
- 定位可信度：成功、不可信、AP 不足、结果过期、模型未加载、扫描失败；
- 候选楼层与匹配得分；
- 相对高度计算：基准楼层、基准高度、默认层高、逐层高度映射；
- 时间窗口平滑，减少楼层跳动；
- 定位历史持久化与展示；
- 首页展示当前楼层、相对高度、最近定位和模型状态。

### 5. 网络上报

- UDP 与 HTTP 独立启停、独立周期、独立并发；
- 可配置设备 ID、目标地址、端口 / URL、超时、周期与重试次数；
- 以新的定位结果为触发点，按周期限流；
- 断网、超时、服务不可用时只记录日志，不影响本地定位；
- 上报日志持久化，可查看最近 30 条；
- 支持局域网 HTTP（Manifest 已开启 cleartext）。

## 应用结构

底部四个页签：

| 页签 | 作用 |
|---|---|
| 首页 | 扫描状态、环境检查、指纹库与模型概况 |
| 指纹建库 | 采集点管理、进入采集页 |
| 模型训练 | 参数设置、训练、评估与模型重载 |
| 实时定位 | 实时楼层 / 高度、定位设置、网络上报 |

## 技术栈

| 项目 | 说明 |
|---|---|
| 语言 | Java 17 |
| 平台 | Android 原生 Views，Material 3 |
| minSdk / targetSdk | 26 / 35 |
| 构建 | Gradle 8.11.1 + Android Gradle Plugin 8.7.3 |
| 本地存储 | SQLite + SharedPreferences |
| 模型 | 纯 Java 距离加权 KNN |
| 上报 | `DatagramSocket` + `HttpURLConnection` |
| 测试 | JUnit 4，当前 69 项单元测试 |

## 目录结构

```text
wifiyuce/
├── android/                     # 当前主交付：Android 原生应用
│   ├── app/src/main/java/com/wifidiag/fingerprint/
│   │   ├── ml/                  # 特征、KNN、训练、推理、模型编解码
│   │   ├── data/                # SQLite、仓库、设置持久化
│   │   ├── net/                 # 上报配置、Payload、UDP/HTTP、调度
│   │   ├── ui/                  # 首页、建库、训练、定位页面
│   │   ├── WifiScanEngine.java  # 扫描引擎
│   │   └── CaptureActivity.java # 指纹采集页
│   └── app/src/test/            # 单元测试
├── src/                         # 早期 Python / Flet 原型（非 Android 构建所需）
├── tests/                       # 早期 Python 原型测试
├── packages/                    # 早期 pyjnius-android 扩展
├── 20261205v1.2.md              # 需求文档
├── 20261205进展.md              # 开发进展报告
├── pyproject.toml               # 早期 Python 原型依赖
└── README.md
```

> `references/`、`build/`、`log/`、`.venv/` 等本地产物已加入 `.gitignore`，不会上传。

## 快速开始

### 环境要求

- JDK 17
- Android SDK，`compileSdk 35`、`build-tools 34.0.0`
- Android 设备或模拟器（Android 8.0+）
- 首次构建需要能访问 Google Maven / Maven Central

### 构建与测试

```bash
cd android
./gradlew testDebugUnitTest assembleDebug
```

Windows：

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

如果本机已有本地 Gradle 8.11.1，也可以：

```powershell
$env:ANDROID_HOME="c:\Users\<you>\Android\sdk"
& "path\to\gradle-8.11.1\bin\gradle.bat" `
  -p ".\android" testDebugUnitTest assembleDebug --console=plain --no-daemon
```

APK 输出：

```text
android/app/build/outputs/apk/debug/app-debug.apk
```

### 安装

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

部分设备直接 `adb install` 可能卡住，可改用：

```bash
adb push android/app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/app.apk
adb shell pm install -r -t /data/local/tmp/app.apk
adb shell am force-stop com.wifidiag.fingerprint
adb shell am start -n com.wifidiag.fingerprint/.MainActivity
```

## 使用流程

1. **首页**：授予定位权限，开启 Wi-Fi 与系统定位，请求一次扫描确认环境正常。
2. **指纹建库**：新建采集点并填写楼层，进入采集页。
3. **采集**：站稳后开始采集，建议每个采集点保存 15～30 帧；少于 10 帧会提示确认。
4. **训练**：进入模型训练页，设置 KNN 参数并训练；查看准确率、混淆矩阵和覆盖警告。
5. **实时定位**：开始定位，查看楼层、相对高度、匹配得分和共同 AP 数。
6. **网络上报**：在“上报设置”中配置 UDP / HTTP，开始定位后按周期上报；可在“上报日志”中查看结果。

## 数据与上报格式

### 本地数据表

| 表 | 作用 |
|---|---|
| `fingerprint_point` | 采集点与楼层 |
| `fingerprint_sample` | 每次扫描保存的样本 |
| `fingerprint_sample_ap` | 样本中的 BSSID / RSSI 明细 |
| `model_info` | 模型元数据与版本 |
| `inference_record` | 实时定位历史 |
| `report_log` | UDP / HTTP 上报日志 |

### 上报 JSON

```json
{
  "device_id": "robot_001",
  "floor": 23,
  "relative_height": 66.0,
  "match_score": 85.6,
  "matched_ap_count": 10,
  "status": "success",
  "timestamp": 1796480550
}
```

字段说明：

- `match_score`：百分比，保留 1 位小数；
- `timestamp`：秒级 Unix 时间戳；
- 无候选楼层时 `floor` / `relative_height` 为 `null`；
- `status`：`success`、`untrusted`、`insufficient_ap`、`stale`、`model_not_loaded`、`scan_failed`。

## 当前状态与已知限制

- 第一至第五阶段已完成，第六阶段验收进行中；
- 当前模型为 `knn-v11`，已调整缺失 AP 惩罚、最低共同 AP 与匹配阈值；
- 训练集仍需扩充：F19～F22 目前每层只有 1 个采集点，测试集尚未覆盖这些楼层；
- Android 会限制前台扫描频率，界面偶尔显示“失败”通常表示本轮没有拿到新结果，20 秒后会自动重试；
- UDP 没有送达确认，“发送成功”只表示数据已交给系统网络层；
- 为便于局域网联调，当前允许 HTTP 明文流量；正式部署可改为 HTTPS 或限制目标地址；
- 当前仓库未附带开源许可证，如需对外发布请先补充 `LICENSE`。

## 文档

- [需求文档](20261205v1.2.md)
- [开发进展报告](20261205进展.md)
- [早期方案分析](20261205cg解析.md)

## 上传到 GitHub

目标仓库：<https://github.com/yangxulongqi-alt/wifiyuce>

首次上传：

```bash
cd d:\claudecode\wifiyuce
git init
git add .
git commit -m "Initial commit: Wi-Fi fingerprint positioning Android app"
git branch -M main
git remote add origin https://github.com/yangxulongqi-alt/wifiyuce.git
git push -u origin main
```

GitHub 已不支持账号密码推送，HTTPS 方式需要使用 **Personal Access Token（PAT）**：

1. GitHub → Settings → Developer settings → Personal access tokens；
2. 新建 token，至少勾选 `repo` 权限；
3. 执行 `git push` 时，用户名填 GitHub 用户名，密码粘贴 token。

也可以使用 SSH：

```bash
git remote set-url origin git@github.com:yangxulongqi-alt/wifiyuce.git
git push -u origin main
```

如果远端已有提交，先同步再推送：

```bash
git pull --rebase origin main
git push -u origin main
```

不要在未确认的情况下使用 `git push --force`。
