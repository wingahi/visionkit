# visionkit 说明文档

`visionkit` 是一个纯 Java、离线运行、无模型文件的轻量视觉算法组件库。它把常见的固定机位视觉、文档版面、缺陷检测和时序分析能力拆成可独立依赖的模块，并在上层提供任务级与场景级 API。

- 版本：`0.1.0`
- 编译目标：Java 21（`maven.compiler.release=21`）
- 构建方式：Maven 多模块
- 运行方式：普通 JVM 库；`visionkit-demo` 是独立的本地调试台

本文档只描述当前仓库中的实际实现。参数与实际行为以源码为准，实际使用的派生参数会在每次调用的 `paramsUsed` 中返回。

- 逐项能力与 API 用例见 [USAGE.md](USAGE.md)
- 调试台页面、接口与测试素材见 [DEMO.md](DEMO.md)

---

## 1. 模块结构

### 1.1 分层

| 层级 | 模块 | 职责 |
| --- | --- | --- |
| 算法层 | `visionkit-core` | 图像基础操作、形态学、连通域、MOG2 前景、MOT 跟踪、光流、变化点、RPCA、版面几何、数学工具、后端 SPI |
| 适配层 | `visionkit-awt` | `BufferedImage` 与 `ImageFrame` 互转 |
| 适配层 | `visionkit-pdfbox` | PDF 文本层到 `LayoutInput`，PDF 页面栅格化 |
| 可选后端 | `visionkit-opencv` | 反射接入 OpenCV 前景分割；未安装时该后端不可用 |
| 可选后端 | `visionkit-ejml` | 反射接入 EJML SVD；未安装时该后端不可用 |
| 媒体输入层 | `visionkit-media` | 媒体类型探测、图片读取、PDF 打开、纯 Java 视频解码 |
| 事件层 | `visionkit-events` | 在结构化事实之上运行内置规则，输出业务事件 |
| 任务层 | `visionkit-tasks` | `VisionAnalyzer` 与 `VisionScenes` 两类上层 API |
| 调试台 | `visionkit-demo` | 独立 Web 调试台，不属于父 POM 的模块列表 |

### 1.2 Maven 模块与依赖

| 模块 | 直接依赖 | 说明 |
| --- | --- | --- |
| `visionkit-parent` | 无 | 聚合 POM，统一 Java 21 与字符集；设置 `skipTests=true` |
| `visionkit-core` | 无外部依赖 | 纯 Java 算法，可单独打包使用 |
| `visionkit-awt` | `visionkit-core` | 只使用 `java.desktop` |
| `visionkit-pdfbox` | `visionkit-core`、PDFBox `3.0.4`（`optional=true`） | 提供 PDF 文本层与页面渲染 |
| `visionkit-opencv` | `visionkit-core` | OpenCV 通过反射使用，编译期不依赖 OpenCV |
| `visionkit-ejml` | `visionkit-core` | EJML 通过反射使用，编译期不依赖 EJML |
| `visionkit-media` | `core`、`awt`、`pdfbox`、PDFBox `3.0.4`、JCodec `0.2.5`、`jcodec-javase` `0.2.5` | 媒体探测与解码 |
| `visionkit-events` | `visionkit-core` | 事件规则只消费结构化的检测、跟踪、前景、光流、版面与缺陷结果 |
| `visionkit-tasks` | `core`、`media`、`events` | 上层任务与场景 API |
| `visionkit-demo` | `visionkit-core`、`visionkit-tasks`（`0.1.0`，来自本地仓库） | 独立 POM，不在父 POM 的 `modules` 中 |

依赖方向：

```
visionkit-core
  ├── visionkit-awt
  ├── visionkit-events
  ├── visionkit-pdfbox
  ├── visionkit-opencv
  ├── visionkit-ejml
  └── visionkit-media (core + awt + pdfbox + PDFBox + JCodec)
        └── visionkit-tasks (core + media + events)
              └── visionkit-demo (独立构建)
```

### 1.3 后端注册

`visionkit-opencv`、`visionkit-ejml`、`visionkit-pdfbox` 分别在
`META-INF/services/com.wgh.visionkit.spi.VisionBackend` 中注册后端。
`VisionBackends.registry().available()` 只返回真正可初始化的后端。显式要求原生后端（`BackendPolicy.REQUIRE_NATIVE`）或显式选择 EJML 线性代数时，缺失的后端会通过 `OPTIONAL_BACKEND_MISSING` 等错误码报告；`BackendPolicy.PREFER_NATIVE` 是唯一允许回退到纯 Java 实现的策略。

---

## 2. 依赖

### 2.1 运行环境

- JDK 21
- Maven 3.x

### 2.2 外部库

| 依赖 | 版本 | 使用模块 | 说明 |
| --- | --- | --- | --- |
| Apache PDFBox | `3.0.4` | `visionkit-pdfbox`、`visionkit-media` | PDF 文本层与页面渲染 |
| JCodec | `0.2.5` | `visionkit-media` | 纯 Java H.264 解码 |
| JCodec JavaSE | `0.2.5` | `visionkit-media` | 视频容器与 AWT 适配 |

OpenCV 与 EJML 没有编译期依赖，只有运行时出现在 classpath 上时才会被反射加载。

---

## 3. 能力总览

### 3.1 媒体与输入

| 能力 | 入口 | 说明 |
| --- | --- | --- |
| 媒体类型探测 | `MediaInputs.detectType(Path)` | 依据文件头与扩展名判断 `IMAGE / PDF / VIDEO / TEXT / UNKNOWN` |
| 媒体探测 | `MediaInputs.probe(Path)` | 返回容器、编码、尺寸、帧率、总帧数、是否可解码 |
| 图片读取 | `MediaInputs.readImage(...)` | ImageIO，单帧 |
| 多帧图片 | `MediaInputs.readImageSequence(Path)` | 动图 GIF、多页 TIFF |
| PDF | `MediaInputs.openPdf(...)` / `PdfDocumentSource` | 文本层 `LayoutInput`、页面尺寸、按 DPI 渲染 |
| 视频 | `MediaInputs.openVideo(...)` / `VideoFrameSequence` | 逐帧流式解码，支持采样、帧上限、取消 |

已验证的容器与编码：`mp4/mov` + `avc1`（H.264）。
`hvc1/hev1/vp09/av01/mp4v` 会被显式拒绝，错误码为 `UNSUPPORTED_FORMAT`。

### 3.2 核心算法

| 能力 | 主要类 | 说明 |
| --- | --- | --- |
| 图像基础操作 | `ImageOps` | 灰度、格式转换、直方图、ROI 裁剪、缩放 |
| 形态学 | `Morphology` | 腐蚀、膨胀、开运算、闭运算 |
| 连通域 | `ConnectedComponents` | 标记、按面积过滤、精确 blob 几何 |
| 前景分割 | `Mog2ForegroundSegmenter` | 固定机位 MOG2 背景建模，输出前景掩码、blob、场景变化分数 |
| 多目标跟踪 | `MotTracker` | 卡尔曼预测、匈牙利分配、低分检测二次关联、可选 OC-SORT 方向惩罚、颜色签名 |
| 稀疏光流 | `LucasKanadeFlow` | 金字塔 Lucas-Kanade，输出逐点位移与质量状态 |
| 时序变化点 | `ChangePointDetector` | PELT 精确分割，代价模型 `L2 / L1 / RBF` |
| 缺陷检测 | `RpcaDetector` | 分块 RPCA（不精确 ALM）分离低秩背景与稀疏缺陷 |
| 版面分析 | `LayoutAnalyzer` | 递归 XY-cut 区域、阅读顺序、表格网格、标题/正文分类 |
| 数学工具 | `Hungarian`、`KalmanFilter`、`Matrix`、`Vector`、`Svd` | 分配、滤波、矩阵与 SVD |
| 后端 SPI | `VisionBackends`、`BackendRegistry` | 纯 Java、可选原生/加速后端的策略选择 |

### 3.3 事件层

`visionkit-events` 把每帧的结构化事实（检测框、轨迹、前景、光流、版面、缺陷分数）交给 `EventEngine`，由内置规则生成事件并合并成时间区间。

内置规则由 `EventEngine` 注册，规则 id 与事件类型的对应关系可由 `EventCatalog.builtinRules()` 查询。事件类型共 28 种，覆盖：

- 区域类：`INTRUSION`、`LOITERING`、`REGION_OCCUPIED`、`REGION_VACANT`、`CROWD_GATHERING`
- 运动类：`WRONG_WAY`、`DIRECTION_CHANGE`、`RUNNING`、`SUDDEN_STOP`、`SPEED_ANOMALY`、`FALL_CANDIDATE`、`FOLLOWING`
- 目标类：`ABANDONED_OBJECT`、`OBJECT_REMOVED`、`OBJECT_THROWN`、`OCCLUSION`
- 轨迹类：`TARGET_LOST`、`TARGET_REAPPEARED`、`TRACK_INTERRUPTED`
- 镜头类：`CAMERA_SHAKE`、`CAMERA_OBSCURED`、`CAMERA_SHIFT`、`SCENE_CHANGE`、`NO_DETECTION`
- 计数类：`ENTRY`、`EXIT`、`PEAK_COUNT`
- 缺陷类：`SURFACE_DEFECT`

每个事件类型在 `EventType` 中同时声明了判定依据、所需输入和已知不可靠场景，这些文本会随事件一起返回。

### 3.4 任务层与场景层

`VisionAnalyzer`（任务层）提供：

- `analyzeImage(...)`：图片或 PDF
- `analyzeVideo(...)`：视频文件、流或调用方提供的 `FrameSequence`
- `analyzeFrames(...)`：调用方自备帧序列
- `analyzeText(...)`：纯文本或 PDF 文本层
- `reidentifyImage(...)` / `reidentifyVideo(...)`：同源外观候选分组
- `compareImages(...)` / `compareVideos(...)`：两份输入的外观匹配
- `compareVideosAligned(...)`：按帧号对齐的区域/数量差异

`VisionScenes`（场景层）提供 9 个业务方法：

| 方法 | 业务目标 | 必需/可选业务输入 |
| --- | --- | --- |
| `fixedCameraMonitoring` | 固定机位综合监控 | 无额外输入 |
| `zoneSafety` | 区域安全、逗留、聚集、逆行 | 入侵区域 `zones` |
| `footfallAndOccupancy` | 客流计数与区域占用 | 跨线 `lines`、占用区域 `occupancyRegions` |
| `cameraHealth` | 镜头遮挡、位移、抖动、场景切换 | 无额外输入 |
| `inspectSurface` | 单帧表面缺陷候选 | 单张图片 |
| `structureDocument` | 文档版面结构化 | PDF 文本层或页面图片 |
| `structureText` | 纯文本或 PDF 文本结构化 | 文本或 PDF |
| `groupSimilarObjects` | 单个输入内的相似物体候选分组 | 图片或视频 |
| `compareInputs` | 两份输入比较 | 图片+图片或视频+视频 |

场景层不会伪造业务几何：未提供区域/跨线时会返回 `SceneStatus.PARTIAL` 并附带 `NO_INTRUSION_ZONES`、`NO_CROSS_LINES` 等告警。

---

## 4. 快速上手

以下示例的素材来自仓库根目录的 `visionkit-demo/test-materials/`。

### 4.1 任务级：视频分析

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.AnalysisResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

VisionAnalyzer analyzer = new VisionAnalyzer();
AnalysisResult result = analyzer.analyzeVideo(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        AnalysisOptions.defaults());

System.out.println("kind = " + result.kind());
System.out.println("frames = " + result.diagnostics().framesProcessed());
result.events().forEach(event ->
        System.out.println(event.type() + " " + event.startFrame() + "-" + event.endFrame()));
```

### 4.2 场景级：区域安全

```java
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.Zone;
import com.wgh.visionkit.task.SceneOptions;
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;
import java.util.List;

VisionScenes scenes = new VisionScenes();
SceneOptions options = SceneOptions.builder()
        .zones(List.of(new Zone("gate", new Rect(10, 40, 80, 110))))
        .lines(List.of(new CrossLine("gate-line",
                new Point2D(100, 0), new Point2D(100, 150), false)))
        .build();

SceneResult result = scenes.zoneSafety(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"), options);

System.out.println(result.status());          // OK / PARTIAL / EMPTY / UNSUPPORTED
System.out.println(result.conclusions());     // 业务结论
System.out.println(result.limitations());     // 已知边界
```

### 4.3 事件层：自定义阈值

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.VisionAnalyzer;
import com.wgh.visionkit.events.EventConfig;

import java.nio.file.Path;
import java.util.List;

EventConfig events = EventConfig.builder()
        .dwell(8, 8)                       // 8 帧、8 像素内视为停留
        .occupancy(0.02, 0.005, 3)         // 占用/空闲覆盖率与确认帧数
        .build();

AnalysisOptions options = AnalysisOptions.builder()
        .maxFrames(40)
        .eventConfig(events)
        .build();

new VisionAnalyzer().analyzeVideo(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"), options);
```

---

## 5. 构建与运行

### 5.1 构建并安装到本地仓库

```bash
cd visionkit
mvn -q -DskipTests install
```

父 POM 设置了 `<skipTests>true</skipTests>`，因此常规 Maven 测试阶段不会执行任何测试。仓库中的 `src/test/java` 下是可手动运行的 `main` 类自检程序，不是 JUnit 测试。

### 5.2 编译校验

```bash
cd visionkit
mvn -q -DskipTests package
```

### 5.3 运行自检程序

自检程序都是普通 `main` 类。以核心模块为例：

```bash
cd visionkit
mvn -q -DskipTests test-compile
mvn -q -pl visionkit-core dependency:build-classpath -Dmdep.outputFile=target/cp.txt
java -cp "visionkit-core/target/classes:visionkit-core/target/test-classes:$(cat visionkit-core/target/cp.txt)" \
  com.wgh.visionkit.test.SelfTest
```

其他模块的自检类位于对应模块的 `src/test/java` 下，例如：

- `visionkit-core`：`SelfTest`、`MotGapTest`、`FlowGapTest`、`LayoutGapTest`、`RpcaGapTest`、`PrecisionBenchmark`
- `visionkit-awt`：`AwtSelfTest`
- `visionkit-media`：`MediaSelfTest`、`MediaGapTest`
- `visionkit-events`：`EventSelfTest`、`CameraGapTest`
- `visionkit-tasks`：`TaskSelfTest`、`SceneSelfTest`、`TemporalGapTest`
- `visionkit-pdfbox`：`PdfBoxSelfTest`
- `visionkit-ejml`：`EjmlSelfTest`
- `visionkit-opencv`：`OpenCvSelfTest`

带媒体或事件依赖的自检需要把对应模块的 `target/classes` 与依赖 classpath 一起加入 `-cp`。

### 5.4 启动调试台

```bash
cd visionkit-demo
./run-demo.sh          # 默认 http://127.0.0.1:8080
./run-demo.sh 18080    # 指定端口
```

脚本会先检查本地仓库中是否已安装 `visionkit-tasks:0.1.0`，缺失时自动执行 `mvn -q -DskipTests install`，然后编译 demo 并启动 `DemoServer`。

也可以手动启动：

```bash
cd visionkit-demo
mvn -q -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/cp.txt
java -cp "target/classes:$(cat target/cp.txt)" com.wgh.visionkit.demo.DemoServer 8080
```

更详细的页面、接口和测试素材说明见 [DEMO.md](DEMO.md)。

---

## 6. 目录说明

```
visionkit/
├── pom.xml                        父 POM，聚合 8 个模块
├── README.md                      本文件
├── USAGE.md                       能力与 API 用例文档
├── DEMO.md                        调试台说明文档
├── visionkit-core/
│   ├── pom.xml
│   └── src/main/java/com/wgh/visionkit/
│       ├── api/                   帧、掩码、矩形、检测、轨迹、错误码、后端枚举
│       ├── anomaly/               RPCA 缺陷检测与线性代数抽象
│       ├── flow/                  金字塔 Lucas-Kanade 光流
│       ├── image/                 图像操作、形态学、连通域
│       ├── layout/                版面几何、区域、阅读顺序、表格
│       ├── math/                  矩阵、向量、匈牙利、卡尔曼、SVD
│       ├── mot/                   多目标跟踪
│       ├── segmentation/          MOG2 前景与 blob
│       ├── spi/                   后端注册与选择
│       └── temporal/              PELT 变化点检测
├── visionkit-awt/                 BufferedImage <-> ImageFrame
├── visionkit-pdfbox/              PDF 文本层与页面渲染
├── visionkit-opencv/              可选 OpenCV 前景后端（反射）
├── visionkit-ejml/                可选 EJML SVD 后端（反射）
├── visionkit-media/               媒体探测、图片/PDF/视频输入
├── visionkit-events/              事件规则引擎
└── visionkit-tasks/               任务级与场景级 API

../visionkit-demo/                 独立调试台（与 visionkit 同级，见 DEMO.md）
```

补充说明：

- 各模块的 `target/` 是 Maven 构建产物，不属于源码。
- `visionkit-demo` 位于 `visionkit/` 的同级目录，不参与父 POM 的模块聚合。
- 仓库根目录下的设计文档不属于本组件库的运行时代码。

---

## 7. 设计约定与边界

1. **显式失败，不做隐式替换**：不支持的格式、越界输入、显式要求但缺失的后端都会抛出带 `ErrorCode` 的 `VisionException`；只有 `BackendPolicy.PREFER_NATIVE` 明确允许回退到纯 Java。
2. **参数可审计**：任务层从输入自动派生算法参数，实际值放在 `paramsUsed`；`ParamOverrides` 只覆盖非空字段。
3. **结果分层**：`AnalysisResult` 与 `SceneResult` 同时给出业务结论、事件、证据、诊断、告警和边界说明。
4. **部分结果显式标记**：视频达到 `maxFrames`、分析被取消、缺少业务几何时，会返回 `FRAME_BUDGET`、`CANCELLED`、`NO_CROSS_LINES` 等告警；场景状态为 `PARTIAL`。
5. **不是身份识别**：`reidentify*` 和 `compare*` 基于颜色/纹理/尺寸描述子，只给出外观候选与相似度，不提供人员或物体身份。
6. **固定机位假设**：前景、事件与镜头健康规则默认相机固定；明显的相机运动、强透视和大面积遮挡会降低结论可靠性。
7. **离线纯 Java**：除可选的 OpenCV/EJML 反射后端外，算法与解码均在 JVM 内完成，不访问网络。
8. **线程模型**：任务层每次调用创建自己的算法实例，不同调用可并发；单个 `EventEngine`、`MotTracker`、`Mog2ForegroundSegmenter` 是单流有状态对象，不应跨流或跨线程共享。
