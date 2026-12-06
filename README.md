# Wi-Fi 指纹楼层定位系统（wifiyuce）

一套在 Android 设备上完全离线运行的 Wi-Fi 指纹楼层定位应用：采集 Wi-Fi 指纹、训练 KNN 楼层模型、实时识别楼层与相对高度，并通过 UDP / HTTP 把定位结果上报给机器人主控。

> 当前进度：第一至第五阶段已完成并经过真机验证，第六阶段（完整 APK 验收）进行中。  
> 下载最新 Debug APK：[wifiyuce-v0.1.0-debug.apk](https://github.com/yangxulongqi-alt/wifiyuce/releases/download/v0.1.0-debug/wifiyuce-v0.1.0-debug.apk)（7.3 MB，Android 8.0+，Debug 构建）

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

## 界面截图

| 指纹建库 | 指纹采集 |
|:---:|:---:|
| <img src="docs/images/ui_fingerprint_points.png" width="300" alt="指纹建库"> | <img src="docs/images/ui_capture.png" width="300" alt="指纹采集"> |

> 截图为开发阶段界面，当前版本已增加“清空”按钮和低帧数保存确认。

## 架构与流程

### 系统架构

![系统架构](docs/images/architecture.png)

### 使用流程

![使用流程](docs/images/workflow.png)

### 定位流程

![定位流程](docs/images/pipeline.png)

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

### 数据关系

```text
fingerprint_point (1)
  └── fingerprint_sample (N)          一次完整扫描 = 一个样本
        └── fingerprint_sample_ap (N) 一个样本包含多个 AP 观测

model_info ───────────────► files/models/knn-vN.json
inference_record / report_log（独立的历史与日志表）
```

采集点、样本、AP 明细构成 `1:N:N` 关系；删除采集点会级联删除其样本和 AP 明细。

### 指纹表结构

#### `fingerprint_point`（采集点）

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | INTEGER PK | 自增主键 |
| `name` | TEXT | 采集点名称 |
| `floor_num` | INTEGER | 楼层标签，支持负楼层；导入时按 `(name, floor_num)` 合并 |
| `x` / `y` / `z` | REAL，可空 | 可选坐标，当前采集流程不强制填写 |
| `description` | TEXT | 备注，默认空字符串 |
| `created_at` / `updated_at` | INTEGER | Unix 毫秒时间戳 |

索引：`idx_point_floor(floor_num)`。

#### `fingerprint_sample`（一次扫描样本）

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | INTEGER PK | 自增主键 |
| `point_id` | INTEGER FK | 指向 `fingerprint_point.id`，`ON DELETE CASCADE` |
| `floor_num` | INTEGER | 保存时的楼层快照，便于按楼层查询；修改采集点楼层时同步更新 |
| `scan_timestamp` | INTEGER | 系统扫描批次时间戳，单位微秒（`ScanResult.timestamp`） |
| `collected_at` | INTEGER | 采集入库时间，Unix 毫秒 |
| `device_id` | TEXT | 采集设备标识，默认空 |
| `ap_count` | INTEGER | 本批次包含的 AP 数量 |

约束：`UNIQUE(point_id, scan_timestamp)`，同一采集点重复收到同一扫描批次时不会重复入库。  
索引：`point_id`、`collected_at`、`scan_timestamp`。

#### `fingerprint_sample_ap`（AP 观测明细）

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | INTEGER PK | 自增主键 |
| `sample_id` | INTEGER FK | 指向 `fingerprint_sample.id`，`ON DELETE CASCADE` |
| `bssid` | TEXT | 大写 BSSID，是特征与匹配的主键 |
| `ssid` | TEXT | 仅用于界面展示；可能隐藏或重名，不参与匹配 |
| `rssi` | INTEGER | 信号强度，单位 dBm |
| `frequency` | INTEGER | 频率，单位 MHz |
| `ap_timestamp` | INTEGER | 单个 AP 的扫描时间戳，单位微秒 |

索引：`sample_id`、`bssid`。同一批次内若出现重复 BSSID，只保留 RSSI 最强的一条。

#### 其他表

| 表 | 关键字段 | 作用 |
|---|---|---|
| `model_info` | `version`、`parameters_json`、`sample_count`、`feature_count`、`accuracy`、`model_file` | 模型元数据；模型主体保存在 `files/models/knn-vN.json` |
| `inference_record` | `predicted_floor`、`estimated_height`、`match_score`、`matched_ap_count`、`status`、`inferred_at` | 每次实时定位结果 |
| `report_log` | `protocol`、`target`、`success`、`message`、`latency_ms`、`reported_at` | UDP / HTTP 上报日志 |

### 单条指纹样本示例

指纹库导出的 JSON 采用 `wifidiag-fingerprint` 格式，一条样本结构如下：

```json
{
  "format": "wifidiag-fingerprint",
  "version": 1,
  "exportedAt": 1796480000000,
  "points": [
    {
      "name": "F23-01",
      "floorNum": 23,
      "x": null,
      "y": null,
      "z": null,
      "description": "",
      "createdAt": 1796470000000,
      "updatedAt": 1796470000000,
      "samples": [
        {
          "scanTimestamp": 123456789012,
          "collectedAt": 1796480000000,
          "deviceId": "device-001",
          "apCount": 3,
          "aps": [
            {
              "bssid": "AA:BB:CC:DD:EE:01",
              "ssid": "AP-1",
              "rssi": -45,
              "frequency": 2437,
              "apTimestamp": 123456789000
            },
            {
              "bssid": "AA:BB:CC:DD:EE:02",
              "ssid": "AP-2",
              "rssi": -67,
              "frequency": 5180,
              "apTimestamp": 123456789010
            },
            {
              "bssid": "AA:BB:CC:DD:EE:03",
              "ssid": "",
              "rssi": -82,
              "frequency": 2412,
              "apTimestamp": 123456789020
            }
          ]
        }
      ]
    }
  ]
}
```

- `scanTimestamp` / `apTimestamp`：系统扫描时间戳，微秒；
- `collectedAt` / `exportedAt`：Unix 毫秒；
- `floorNum`：楼层标签，不要求连续；
- `bssid` 统一转大写，导入时会校验格式与 RSSI 范围。

### 特征向量与模型结构

训练时不会直接使用原始样本，而是先构建统一特征空间：

1. 以 **BSSID** 为特征键，而不是 SSID；
2. 汇总训练样本中出现过的全部 BSSID，得到 `features` 列表；
3. 可选按 `minFeatureAppearance` 过滤出现次数过少的 AP；
4. 每个样本转换为与 `features` 等长的 `double[]`，按 BSSID 填入 RSSI；
5. 该样本未观测到的 AP 记为 `NaN`，在模型 JSON 中序列化为 `null`。

模型文件采用 `wifidiag-knn-model` 格式，核心结构如下：

```json
{
  "format": "wifidiag-knn-model",
  "formatVersion": 1,
  "modelVersion": 11,
  "algorithm": "weighted-knn",
  "trainedAt": 1796480000000,
  "config": {
    "k": 5,
    "missingPenalty": 400.0,
    "minCommonAp": 8,
    "maxDistance": 30.0,
    "minMatchScore": 0.6,
    "featureFilterEnabled": false,
    "minFeatureAppearance": 2,
    "weightMode": "inverse"
  },
  "features": [
    "AA:BB:CC:DD:EE:01",
    "AA:BB:CC:DD:EE:02"
  ],
  "labels": [23, 23],
  "vectors": [
    {
      "label": 23,
      "pointId": 3,
      "groupKey": "3#0",
      "values": [-45, null]
    }
  ]
}
```

- `label`：楼层标签；
- `pointId`：来源采集点；
- `groupKey`：`采集点ID#会话序号`，同一采集点内两帧间隔超过 5 分钟视为新的采集会话，用于按组划分训练集 / 测试集，避免同组数据泄漏；
- `values`：与 `features` 一一对应，`null` 表示该样本未观测到该 BSSID；
- 完整文件中的 `report` 还包含混淆矩阵、各楼层准确率、测试明细与覆盖警告。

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

## 致谢

本项目的 Android Wi-Fi 扫描页面与部分工程结构参考了 PortableDiag 的开源项目 **WiFi Scanner**：

- 项目地址：<https://github.com/PortableDiag/WifiScanner>

感谢 PortableDiag 的公开实现与文档。该参考项目未附带独立许可证文件，相关代码与资源的权利归原作者所有；本项目仅在其基础上进行面向 Wi-Fi 指纹定位的改造与扩展。

