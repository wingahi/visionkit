# visionkit-demo 说明文档

`visionkit-demo` 是 `visionkit` 的本地 Web 调试台。它不包含算法实现，而是通过 Maven 依赖调用已安装到本地仓库的 `visionkit-core` 与 `visionkit-tasks`，用浏览器页面准备输入并绘制返回结果。

- 源码目录：`visionkit-demo/`（与 `visionkit/` 同级）
- 默认地址：`http://127.0.0.1:8080`
- 服务只绑定回环地址 `127.0.0.1`
- 线程池：8 个请求线程

---

## 1. 启动方式

### 1.1 一键启动

```bash
cd visionkit-demo
./run-demo.sh          # 使用 8080
./run-demo.sh 18080    # 使用自定义端口
```

`run-demo.sh` 的实际步骤：

1. 检查本地仓库 `~/.m2/repository/com/wgh/visionkit/visionkit-tasks/0.1.0/visionkit-tasks-0.1.0.jar` 是否存在。
2. 不存在时进入 `../visionkit` 执行 `mvn -q -DskipTests install`。
3. 在 `visionkit-demo` 下执行 `mvn -q -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt`。
4. 以 `target/classes` + 依赖 classpath 启动 `com.wgh.visionkit.demo.DemoServer`。

### 1.2 手动启动

```bash
cd visionkit-demo
mvn -q -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt
java -cp "target/classes:$(cat target/cp.txt)" com.wgh.visionkit.demo.DemoServer 8080
```

启动成功时控制台输出：

```text
visionkit demo running at http://127.0.0.1:8080
```

### 1.3 前置条件

- JDK 21
- Maven 3.x
- 首次构建需要能访问 Maven 仓库以下载 PDFBox、JCodec 等依赖

### 1.4 注意

`visionkit-demo` 不在 `visionkit/pom.xml` 的 `modules` 中，是独立 POM。它依赖的是**已安装的** `0.1.0` 构件，而不是 `visionkit` 的源码目录。修改 `visionkit` 源码后，需要重新执行：

```bash
cd visionkit
mvn -q -DskipTests install
```

---

## 2. 页面

### 2.1 `/`：五项核心能力调试台

页面标题为“visionkit 调试台”，包含五个标签页：

| 标签页 | 能力 | 输入 | 主要输出 |
| --- | --- | --- | --- |
| MOT 多目标跟踪 | `MotTracker` | 页面生成的逐帧检测框序列 | 轨迹框、状态、事件、结构化 JSON |
| 版面几何 | `LayoutAnalyzer` | 文本块/分隔线/图片块 JSON | 区域、阅读顺序、表格、告警 |
| 固定机位前景分割 | `Mog2ForegroundSegmenter` | 页面生成的序列或上传多张图片 | 前景掩码、blob、场景变化分数 |
| 时序变化点 | `ChangePointDetector` | 1 维示例序列或粘贴的数值序列 | 变化点、分段、图表 |
| RPCA 缺陷检测 | `RpcaDetector` | 示例图或上传图片 | 缺陷掩码、缺陷 blob、收敛信息 |

页面上的每个标签页都有示例预设和可编辑参数；页面只负责生成请求和可视化，算法全部由本地 Java 服务通过 HTTP 调用。

#### MOT 标签页

- 示例场景：`walk`（双向行走）、`cross`（交叉通过）、`dropout`（中途低分漏检）。
- 参数：`maxAge`、`minHits`、`iouThreshold`、`lowScoreThreshold`、`useByteTrack`、`useOcSort`、`maxTracks`。
- 输出：检测框、跟踪框、轨迹、`NEW/CONFIRMED/LOST/REMOVED/REIDENTIFIED` 事件、结构化 JSON。

#### 版面几何标签页

- 示例页面：`article`（双栏论文页）、`table`（含表格页面）、`simple`（单栏简单页）。
- 参数：`minRegionArea`、`xyCutMinGap`、`readingOrderMode`（`XY_CUT / DOCSTRUM / VORONOI`）、`detectTables`、`maxRegions`。
- 输入 JSON 可直接编辑；输出区域、阅读顺序、表格与告警。

#### 前景分割标签页

- 示例序列：`box`（移动方块）、`circle`（移动圆）。
- 可上传多张图片；页面会统一缩放到第一张的尺寸。
- 参数：`history`、`varThreshold`、`detectShadows`、`learningRate`、`minBlobArea`、`maxBlobArea`、`useGrabCutRefinement`。
- 提示：MOG2 首帧只初始化背景模型，第 0 帧掩码必为空。

#### 变化点标签页

- 示例序列：`steps`（两次阶跃）、`three`（三次阶跃）、`subtle`（微弱变化）。
- 参数：`penalty`、`minSegmentLength`、`costModel`（`L2 / L1 / RBF`）、`maxChangePoints`。
- 文本框非空时覆盖内置示例数据。

#### RPCA 标签页

- 示例图像：`scratch`（划痕缺陷）、`blob`（污点缺陷）、`clean`（干净背景）。
- 上传图片会缩放到最长边 200。
- 参数：`tileSize`、`lambda`、`maxIterations`、`tolerance`、`threshold`、`minDefectArea`、`linearAlgebra`。
- 选择 `EJML` 时，如果运行环境没有 EJML，会返回 `OPTIONAL_BACKEND_MISSING`，用于观察显式失败。

### 2.2 `/layers`：上层能力调试台

页面标题为“visionkit 上层能力调试台”，覆盖媒体层、任务层、事件层和场景层。

- “能力层 / 类型”可选：
  - `video`：任务级 `analyzeVideo`
  - `image`：任务级 `analyzeImage`（图片/PDF）
  - `text`：任务级 `analyzeText`
  - `events`：事件层（内部同样调用 `analyzeVideo`）
  - `reid`：同源物体候选分组
  - `compare`：两份输入外观比较
  - `aligned`：两份视频时序对齐比较
  - `scene`：场景方法（9 个）
  - `probe`：媒体探测
- 文件 A、文件 B：`compare`、`aligned`、`compareInputs` 需要两个文件。
- 文本：`analyzeText` / `structureText` 可用文本框替代文件。
- 选项 JSON：`{"analysis":{"maxFrames":120,"sampleRate":1},"zones":[],"lines":[]}`。
- 运行后可查看：耗时、解码/处理帧数、堆增量、后端、取消状态、事件、状态、告警、边界、证据帧画布、事件时间线、结构化结论、`paramsUsed`、`diagnostics`。
- 点击事件表行会请求证据帧并叠加事件区域。
- “取消”按钮发送取消请求；解码在帧边界停止。

### 2.3 其他路由

| 路由 | 方法 | 说明 |
| --- | --- | --- |
| `/`、`/index.html` | GET | 五项核心能力页面 |
| `/layers`、`/layers.html` | GET | 上层能力页面 |
| `/health`、`/api/health` | GET | 健康检查，返回可用后端列表 |
| 其他静态路径 | GET | 返回 404 JSON，不提供目录浏览 |

---

## 3. 接口用法

### 3.1 响应约定

五个核心能力接口和 `/api/layers/*` 使用统一结构：

成功：

```json
{
  "ok": true,
  "result": { }
}
```

失败：

```json
{
  "ok": false,
  "code": "INVALID_INPUT",
  "message": "...",
  "context": { },
  "retryable": false
}
```

`/health` 是例外，直接返回：

```json
{
  "ok": true,
  "service": "visionkit-demo",
  "backends": ["pdfbox"]
}
```

所有 JSON 响应都带 `Cache-Control: no-store`。

### 3.2 五项核心能力接口

这五个接口只接受 `POST`，请求体为 JSON。

#### `POST /api/mot`

请求：

```json
{
  "frames": [
    {
      "frameId": 0,
      "timestampNanos": 0,
      "detections": [
        {"x1": 10, "y1": 10, "x2": 50, "y2": 80, "score": 0.9, "classId": -1}
      ]
    }
  ],
  "params": {
    "maxAge": 30,
    "minHits": 3,
    "iouThreshold": 0.3,
    "lowScoreThreshold": 0.1,
    "useByteTrack": true,
    "useOcSort": false,
    "maxTracks": 1024
  }
}
```

响应 `result`：

- `frames`：每帧的 `tracks`、`events`、`droppedDetections`
- `trackCount`：出现过的最大轨迹 id
- `droppedDetections`：累计丢弃检测数
- `config`：实际使用的 MOT 配置

#### `POST /api/layout`

请求：

```json
{
  "page": {"width": 600, "height": 800},
  "textBlocks": [
    {"text": "标题", "x1": 40, "y1": 40, "x2": 560, "y2": 80,
     "fontSize": 24, "confidence": 1}
  ],
  "rules": [
    {"x1": 40, "y1": 90, "x2": 560, "y2": 90, "thickness": 1}
  ],
  "imageBlocks": [
    {"x1": 40, "y1": 300, "x2": 260, "y2": 460}
  ],
  "params": {
    "minRegionArea": 1,
    "xyCutMinGap": 8,
    "readingOrderMode": "XY_CUT",
    "detectTables": true,
    "maxRegions": 4096
  }
}
```

响应 `result`：

- `page`：页面尺寸
- `pages`：每页的 `regions`、`readingOrder`、`tables`
- `warnings`：版面告警

#### `POST /api/foreground`

请求：

```json
{
  "frames": [
    {
      "width": 240,
      "height": 160,
      "format": "GRAY8",
      "data": "<base64 像素>"
    }
  ],
  "params": {
    "history": 500,
    "varThreshold": 16,
    "detectShadows": true,
    "learningRate": 0.01,
    "minBlobArea": 20,
    "maxBlobArea": 0,
    "useGrabCutRefinement": false
  }
}
```

帧的 `frameId` 与 `timestampNanos` 由服务按数组顺序生成；请求中的同名字段不会参与计算。

响应 `result`：

- `width`、`height`、`frameCount`
- `masks`：每帧掩码，base64 位打包（每像素 1 bit）
- `scores`：每帧场景变化分数
- `blobs`：每帧 blob 列表
- `backend`：实际后端
- `note`：说明第 0 帧掩码为空

#### `POST /api/changepoint`

请求：

```json
{
  "series": [[1], [1], [1], [9], [9], [9]],
  "timestamps": [0, 100, 200, 300, 400, 500],
  "params": {
    "penalty": 20,
    "minSegmentLength": 2,
    "costModel": "L2",
    "maxChangePoints": 100
  }
}
```

`series` 的每一项可以是数值或数值数组。响应 `result`：

- `length`、`dimension`
- `changePoints`：`index`、`timestamp`、`score`
- `segments`：`startIndex`、`endIndex`、`score`

#### `POST /api/rpca`

请求：

```json
{
  "image": {
    "width": 160,
    "height": 120,
    "format": "GRAY8",
    "data": "<base64 像素>"
  },
  "params": {
    "tileSize": 32,
    "lambda": -1,
    "maxIterations": 60,
    "tolerance": 0.000001,
    "threshold": 20,
    "minDefectArea": 8,
    "linearAlgebra": "PURE_JAVA"
  }
}
```

响应 `result`：

- `imageScore`、`sparseEnergy`
- `defectMask`：base64 位打包掩码
- `blobs`：缺陷块
- `iterations`、`converged`
- `backend`、`width`、`height`

### 3.3 上层能力接口

#### `POST /api/layers/run`

请求为 `multipart/form-data`，可带 `X-Job-Id` 请求头；不传时服务端生成 UUID。

| 字段 | 说明 |
| --- | --- |
| `kind` | `probe`、`video`、`image`、`text`、`events`、`reid`、`compare`、`aligned`、`scene` |
| `scene` | `kind=scene` 时的场景名 |
| `file` | 文件 A |
| `fileB` | 文件 B（`compare`、`aligned`、`compareInputs` 需要） |
| `text` | `analyzeText` / `structureText` 的文本输入 |
| `options` | 选项 JSON |

`options` 结构：

```json
{
  "analysis": {
    "maxFrames": 120,
    "sampleRate": 1,
    "pdfDpi": 144,
    "computeFlow": true,
    "collectAppearance": true
  },
  "zones": [
    {"id": "gate", "x1": 10, "y1": 40, "x2": 80, "y2": 110}
  ],
  "occupancyRegions": [
    {"id": "gate", "x1": 10, "y1": 40, "x2": 80, "y2": 110}
  ],
  "lines": [
    {"id": "gate-line", "x1": 100, "y1": 0, "x2": 100, "y2": 150,
     "entryPositive": false}
  ]
}
```

注意：Demo 的 `analysis` 默认 `maxFrames=120`、`pdfDpi=144`，与库默认值（`maxFrames=300`、`pdfDpi=96`）不同。

场景名与 `kind=scene` 的对应：

| `scene` | 调用 |
| --- | --- |
| `fixedCameraMonitoring` | `VisionScenes.fixedCameraMonitoring` |
| `zoneSafety` | `VisionScenes.zoneSafety` |
| `footfallAndOccupancy` | `VisionScenes.footfallAndOccupancy` |
| `cameraHealth` | `VisionScenes.cameraHealth` |
| `inspectSurface` | `VisionScenes.inspectSurface` |
| `structureDocument` | `VisionScenes.structureDocument` |
| `structureText` | `VisionScenes.structureText`（文件或文本） |
| `groupSimilarObjects` | `VisionScenes.groupSimilarObjects` |
| `compareInputs` | `VisionScenes.compareInputs`（需要 `fileB`） |

响应 `result` 的公共字段：

- `jobId`、`kind`、`layer`
- `events`、`evidence`、`paramsUsed`、`warnings`、`diagnostics`
- 任务级：`mode`、`artifacts`
- 场景级：`scene`、`status`、`conclusions`、`capabilities`、`upstreamRequirements`、`limitations`
- `reid`：`kind`、`groups`、`objects`、`caveat`
- `compare`：`mode`、`pairs`、`movedOrDeformed`、`onlyA`、`onlyB`、`eventDelta`、`changeRegions`、`caveat`
- `aligned`：`mode`、`ticks`、`changes`、`counts`、`caveat`

示例：

```bash
curl -s -X POST http://127.0.0.1:8080/api/layers/run \
  -H 'X-Job-Id: demo-1' \
  -F kind=video \
  -F file=@test-materials/videos/walk-a.mp4 \
  -F 'options={"analysis":{"maxFrames":40}}'
```

```bash
curl -s -X POST http://127.0.0.1:8080/api/layers/run \
  -H 'X-Job-Id: demo-2' \
  -F kind=scene \
  -F scene=zoneSafety \
  -F file=@test-materials/videos/walk-a.mp4 \
  -F 'options={"analysis":{"maxFrames":40},"zones":[{"id":"gate","x1":10,"y1":40,"x2":80,"y2":110}]}'
```

#### `POST /api/layers/cancel?job=<jobId>`

取消指定任务；取消在帧边界生效。

```json
{
  "ok": true,
  "result": {"cancelled": true}
}
```

任务不存在时 `cancelled=false`，仍返回 200。

#### `GET /api/layers/frame?job=<jobId>&frame=<n>&stream=a|b`

返回指定任务的证据帧 PNG（data URL）：

```json
{
  "ok": true,
  "result": {
    "image": "data:image/png;base64,...",
    "width": 200,
    "height": 150,
    "frame": 12
  }
}
```

- `stream=a` 读取文件 A，`stream=b` 读取文件 B。
- 图片输入忽略 `frame`；视频按帧号解码。
- 任务不存在或无保留输入返回 404；帧不存在返回 `NO_FRAMES`。

#### `GET /api/materials`

运行 `MaterialsVerifier`，返回测试素材的 PASS/FAIL 报告：

```json
{
  "ok": true,
  "root": ".../visionkit-demo/test-materials",
  "passed": 29,
  "failed": 0,
  "total": 29,
  "elapsedMillis": 0,
  "checks": [
    {"capability": "mediaProbe", "detail": "...", "passed": true, "message": ""}
  ]
}
```

素材根目录默认是启动目录下的 `test-materials`，可用 JVM 参数覆盖：

```bash
-Dvisionkit.materials=/absolute/path/to/materials
```

### 3.4 限制与行为

- 单次上传上限 256 MB。
- 任务保留 60 分钟，过期后清理临时文件。
- `/api/layers` 返回的掩码采用每像素 1 字节（255 表示命中）；超过 1,500,000 像素的掩码会被标记 `skipped=true` 并附原因。
- `/api/foreground` 与 `/api/rpca` 的掩码采用每像素 1 bit 的 base64 打包，两者格式不同。
- `events` 类型在 Demo 中与 `video` 使用同一分析路径，事件来自 `analyzeVideo` 的默认事件配置。

---

## 4. 测试素材

目录：`visionkit-demo/test-materials/`

素材由 `com.wgh.visionkit.demo.TestMaterialsGenerator` 确定性合成，全部是真实文件（H.264 MP4 / PNG / PDF / TXT），不含外部版权内容。

### 4.1 素材清单

| 文件 | 内容 | 用途 |
| --- | --- | --- |
| `videos/walk-a.mp4` | 200×150、10 fps、40 帧；红色目标先原地驻留约 1 秒，然后向右穿过 x=100 的门禁线；背景含静态纹理点和静态标记 | 视频分析、事件层、重识别、比较、场景方法 |
| `videos/walk-b.mp4` | 与 A 同分辨率/帧率；目标移动更快，并在下方新增一个移动目标 | 两份视频比较、序列对齐 |
| `videos/unsupported-hevc.mp4` | 由 `walk-a.mp4` 复制并把 `avc1` 改写为 `hvc1` | 验证不支持编码显式失败 |
| `images/objects.png` | 160×120；两个红色方块、一个蓝色方块、底部一条线 | 图片分析、同源分组 |
| `images/compare-a.png` | 红方块在 (20,20)，蓝方块在 (100,20) | 图片比较 A |
| `images/compare-b.png` | 红方块右移 10 px，蓝方块不动，新增绿色方块 | 图片比较 B |
| `images/surface-defect.png` | 200×150 均匀表面 + 深色缺陷块 + 浅色划痕 | 表面缺陷检测 |
| `images/page-without-text.png` | 300×400 页面照片，只有文字状线条、没有文本层 | 文档结构无文本层降级 |
| `pdf/report.pdf` | A4 单页，26 pt 标题、11 pt 正文、9 pt 页脚，带真实文本层 | PDF 分析、文本分析、文档结构 |
| `text/notes.txt` | 标题 + 60 句超长段落 + 一个短段落 | 文本分析与文本结构化 |

### 4.2 已实测预期

完整对照见 `test-materials/MANIFEST.md`。当前实测为 **29/29 PASS**，关键结果包括：

- `walk-a.mp4`：`framesProcessed=40`，存在 `changePoints`，事件含 `SPEED_ANOMALY`、`PEAK_COUNT`。
- `objects.png`：`kind=image`，存在 `segmentation` 与 `rpca`，`evidence=4`，`rpcaThreshold≈19.24`。
- `objects.png` 分组：`objects=4`、`groups=3`、`multiObjectGroups=1`。
- `compare-a.png` + `compare-b.png`：`matched=1`、`movedOrDeformed=1`、`onlyB=1`。
- `walk-a.mp4` + `walk-b.mp4` 对齐比较：`ticks=40`、`changes=2`（`ADDED=1`、`REMOVED=1`）。
- `walk-a.mp4` 场景方法：`fixedCameraMonitoring` 状态 `OK`、`eventCount=10`、`peakTracks=2`；`zoneSafety` 含 `INTRUSION`/`LOITERING`；`footfallAndOccupancy` 的 `lineCounts={gate-line={entry=1, exit=0}}`、`peakCount=1`；`cameraHealth` 的 `healthy=true`、`cameraFaults=0`。
- `surface-defect.png`：`verdict=DEFECT_CANDIDATE`、`defectCount=2`；输入视频返回 `UNSUPPORTED`。
- `report.pdf`：`kind=pdf`、`pages=1`、`layout-region` 证据 4 条；文本分析存在 `TITLE` 区域。
- `notes.txt`：`textParagraphs=6`，告警 `TEXT_FONT_SIZE_UNKNOWN`。
- `page-without-text.png`：`structureDocument` 返回 `PARTIAL` + `NO_TEXT_LAYER`。
- `unsupported-hevc.mp4`：`decodable=false`，错误信息明确为不支持的编码。

### 4.3 重新生成素材

```bash
cd visionkit-demo
mvn -q -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt

java -cp "target/classes:$(cat target/cp.txt)" \
  com.wgh.visionkit.demo.TestMaterialsGenerator test-materials
```

### 4.4 命令行校验

```bash
cd visionkit-demo
java -cp "target/classes:$(cat target/cp.txt)" \
  com.wgh.visionkit.demo.MaterialsVerifier test-materials
```

任一断言失败时退出码非 0。

### 4.5 通过服务校验

```bash
java -cp "target/classes:$(cat target/cp.txt)" \
  com.wgh.visionkit.demo.DemoServer 18080

curl -s http://127.0.0.1:18080/api/materials | python3 -m json.tool
```

---

## 5. 常见问题

### 5.1 启动时提示构件不存在

`run-demo.sh` 会自动执行 `visionkit` 的安装。如果自动安装失败，请手动执行：

```bash
cd visionkit
mvn -q -DskipTests install
```

然后重新启动 demo。

### 5.2 端口被占用

换一个端口：

```bash
./run-demo.sh 18080
```

服务只监听 `127.0.0.1`，不会对局域网开放。

### 5.3 修改 visionkit 源码后页面没有变化

Demo 依赖的是本地仓库中的 `0.1.0` 构件，不是源码目录。重新安装后重启：

```bash
cd visionkit
mvn -q -DskipTests install
cd ../visionkit-demo
./run-demo.sh
```

### 5.4 前景分割第 0 帧全空

这是 MOG2 的正常行为：首帧只用于初始化背景模型，不产生前景。接口响应中的 `note` 也会说明这一点。

### 5.5 上传 hevc 视频报错

`unsupported-hevc.mp4` 是负例素材，用于验证“不支持格式显式失败而不是静默降级”。错误码为 `UNSUPPORTED_FORMAT`，属于预期行为。

### 5.6 场景返回 PARTIAL

常见原因：

- `zoneSafety` 没有提供 `zones`：`NO_INTRUSION_ZONES`
- `footfallAndOccupancy` 没有提供 `lines`：`NO_CROSS_LINES`
- `footfallAndOccupancy` 没有提供占用区域：`NO_OCCUPANCY_REGIONS`
- `structureDocument` 输入是没有文本层的图片：`NO_TEXT_LAYER`
- 视频达到 `maxFrames`：`FRAME_BUDGET`
- 分析被取消：`CANCELLED`

查看响应中的 `warnings` 即可定位。

### 5.7 页面画布没有图像

- 任务级结果只有事件时，画布绘制事件/证据区域；没有几何结果时提示“没有可绘制的中间结果”。
- 点击事件表行可以按帧号请求证据帧；如果任务已过期（60 分钟）或输入文件已清理，会提示证据帧不可用。
- 掩码超过 1,500,000 像素时响应中 `skipped=true`，页面不会绘制该掩码。

### 5.8 取消后结果仍返回

取消是协作式的，在帧边界生效；已处理的帧会作为部分结果返回，并带 `CANCELLED` 告警。取消不会丢弃已经完成的结果。

### 5.9 PDF 渲染尺寸与库默认值不同

Demo 的 `analysis.pdfDpi` 默认是 144；库的 `AnalysisOptions` 默认是 96。需要一致时在 `options.analysis.pdfDpi` 中显式指定。

### 5.10 选择 EJML 后报 OPTIONAL_BACKEND_MISSING

`visionkit-ejml` 通过反射加载 EJML，且仓库不强制引入 EJML。未把 EJML 放入运行 classpath 时，显式选择 EJML 会返回 `OPTIONAL_BACKEND_MISSING`，这是预期行为。

### 5.11 上传大文件或大量帧

- 单次上传上限 256 MB。
- Demo 默认 `maxFrames=120`；长视频请显式提高 `options.analysis.maxFrames`，或先降低 `sampleRate` 的采样密度。
- 任务在 60 分钟后自动清理；长时间调试时可以用新的 `X-Job-Id` 重新提交。
