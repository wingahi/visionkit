# visionkit 能力与 API 用例文档

本文档给出 `visionkit` 每项能力与上层 API 的真实调用方式，覆盖输入、调用代码、输出与预期结果、适用与不适用场景。

阅读约定：

- 示例路径以仓库根目录为基准，测试素材位于 `visionkit-demo/test-materials/`。
- 标注“实测”的预期值来自 `visionkit-demo/test-materials/MANIFEST.md` 的当前实测结果（29/29 PASS）。
- 未标注实测的输出以类型和字段说明为主，不对具体数值作虚构承诺。
- 所有 API 都在 JVM 内离线执行；不支持的输入会抛出带 `ErrorCode` 的 `VisionException`。

---

## 1. 媒体层（visionkit-media）

### 1.1 媒体类型探测与 probe

**输入**：任意本地文件。

**调用**

```java
import com.wgh.visionkit.media.MediaInfo;
import com.wgh.visionkit.media.MediaInputs;

import java.nio.file.Path;

MediaInfo info = MediaInputs.probe(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"));

System.out.println(info.type());
System.out.println(info.container());
System.out.println(info.videoCodec());
System.out.println(info.width() + "x" + info.height());
System.out.println(info.fps() + " fps, frames=" + info.totalFrames());
System.out.println("decodable=" + info.decodable());
```

**输出与预期**

- 对 `walk-a.mp4`（实测）：`type=VIDEO`、`container=mp4/mov`、`videoCodec=H264`、`200x150`、`fps=10.0`、`totalFrames=40`、`decodable=true`。
- 对 `objects.png`（实测）：`type=IMAGE`、`container=imageio`、`videoCodec=none`、`160x120`、`totalFrames=1`、`decodable=true`。
- 对 `report.pdf`（实测）：`type=PDF`、`container=pdf`、`794x1123`、`totalFrames=1`、`decodable=true`。
- 对 `unsupported-hevc.mp4`（实测）：`type=VIDEO`、`videoCodec=hvc1`、`decodable=false`，`detail` 中说明编码不受支持。
- 已验证的容器/编码矩阵可直接调用 `MediaCapabilities.describeTable()` 获取；常量 `VERIFIED_CONTAINERS`、`VERIFIED_VIDEO_CODECS`、`REJECTED_SAMPLE_ENTRIES` 也可用于运行时判断。

**适用**

- 上传前判断文件类型、尺寸、帧率和可解码性。
- 为上层任务选择 `analyzeImage`、`analyzeVideo` 或 `analyzeText`。

**不适用**

- 不能替代完整解码验证；`probe` 只解码首帧确认尺寸。
- 对 `mkv/avi` 中的 H.264/MJPEG，JCodec 虽有解码类，但本模块未验证容器路径，不应视为已支持。

### 1.2 读取静态图片与多帧图片

**输入**：PNG/JPEG/GIF/BMP/TIFF/WebP 等 ImageIO 可读文件。

**调用**

```java
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.media.MediaInputs;

import java.nio.file.Path;
import java.util.List;

ImageFrame single = MediaInputs.readImage(
        Path.of("visionkit-demo/test-materials/images/objects.png"));

List<ImageFrame> animation = MediaInputs.readImageSequence(
        Path.of("path/to/animated.gif"));
```

**输出与预期**

- `single` 为 `ImageFrame`，可直接读取 `width()`、`height()`、`format()` 和像素。
- `readImageSequence` 返回每一帧/每一页；普通单帧图片返回长度为 1 的列表。
- 无可用 ImageIO reader 或解码失败时抛出 `UNSUPPORTED_FORMAT` / `INVALID_IMAGE`。

**适用**

- 单张图片分析与展示。
- 动图、多页 TIFF 的逐帧处理。

**不适用**

- 需要 alpha 语义或精确色彩管理时，需在调用方自行处理；本层只做像素转换。
- 损坏文件不会被修复或跳过。

### 1.3 打开 PDF

**输入**：带文本层或不带文本层的 PDF。

**调用**

```java
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.PdfDocumentSource;

import java.nio.file.Path;

try (PdfDocumentSource pdf = MediaInputs.openPdf(
        Path.of("visionkit-demo/test-materials/pdf/report.pdf"))) {
    int pages = pdf.pageCount();
    LayoutInput firstPage = pdf.layoutInput(0);
    ImageFrame rendered = pdf.renderPage(0, 144f);
    System.out.println("pages=" + pages
            + ", blocks=" + firstPage.textBlocks().size()
            + ", render=" + rendered.width() + "x" + rendered.height());
}
```

**输出与预期**

- `pageCount()` 返回页数；`layoutInput(page)` 返回该页文本块、分隔线、图片块与页面尺寸。
- `renderPage(page, dpi)` 返回按 DPI 栅格化的 `ImageFrame`。
- 没有文本层的 PDF 仍可渲染，但 `layoutInput` 的文本块为空。

**适用**

- 文档版面分析、PDF 文本结构化、将 PDF 页作为图片分析。

**不适用**

- 不做 OCR；扫描件没有文本层时不会自动生成文字。
- 不提取表单字段、不还原阅读语义。

### 1.4 逐帧读取视频

**输入**：`mp4/mov` + `avc1` 视频。

**调用**

```java
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.VideoFrameSequence;
import com.wgh.visionkit.media.VideoSourceConfig;

import java.nio.file.Path;

VideoSourceConfig config = new VideoSourceConfig(40, 1, () -> false);
try (VideoFrameSequence sequence = MediaInputs.openVideo(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"), config)) {
    while (sequence.next()) {
        ImageFrame frame = sequence.current();
        System.out.println(frame.frameId() + " " + frame.timestampNanos());
    }
    System.out.println("emitted=" + sequence.emittedFrames()
            + ", decoded=" + sequence.decodedFrames());
}
```

**输出与预期**

- `current()` 返回的帧缓冲会被下一次 `next()` 复用；需要保留时调用 `ImageOps.copy(frame)`。
- `meta()` 返回 `FrameMeta(fps, totalFrames, timeBaseNanos)`。
- 达到 `maxFrames`、采样或取消时停止；`cancelled()` / `exhausted()` 反映停止原因。
- `hvc1/hev1/vp09/av01/mp4v` 在打开或首帧解码时抛出 `UNSUPPORTED_FORMAT`，不会退化为黑帧。

**适用**

- 固定机位监控、客流统计、视频比较等流式处理。

**不适用**

- 不支持的编码、损坏容器、需要精确 PTS 的广播级场景。
- 可选的 JNI FFmpeg 后端未随仓库打包；当前 `MediaInputs` 只提供纯 Java 解码路径。

---

## 2. 核心算法（visionkit-core）

### 2.1 图像基础操作 ImageOps

**输入**：任意 `ImageFrame`。

**调用**

```java
import com.wgh.visionkit.api.ImageFrame;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.api.ResizeMode;
import com.wgh.visionkit.image.ImageOps;

ImageFrame gray = ImageOps.gray(frame);
int[] histogram = ImageOps.histogram(gray);
ImageFrame roi = ImageOps.roi(frame, new Rect(10, 10, 110, 90));
ImageFrame small = ImageOps.resize(frame, 80, 60, ResizeMode.BILINEAR);
ImageFrame copy = ImageOps.copy(frame);
```

**输出与预期**

- `gray` 为 `GRAY8`；`histogram` 为长度 256 的计数数组。
- `roi` 尺寸为指定矩形；越界矩形会抛 `InvalidImageException`。
- `resize` 支持 `NEAREST` 与 `BILINEAR`。
- `copy` 与源帧像素一致，用于需要跨帧保留的场景。

**适用**

- 预处理、预览缩略图、区域分析。

**不适用**

- 不做色彩空间管理、镜头畸变校正或去噪。

### 2.2 形态学与连通域

**输入**：二值 `Mask`。

**调用**

```java
import com.wgh.visionkit.api.Mask;
import com.wgh.visionkit.image.ConnectedComponents;
import com.wgh.visionkit.image.Morphology;
import com.wgh.visionkit.segmentation.Blob;

import java.util.List;

Mask mask = segmentation.foreground();
Mask opened = Morphology.open(mask, 1);
List<Blob> blobs = ConnectedComponents.label(opened, 20, 4096);

for (Blob blob : blobs) {
    System.out.println(blob.bbox() + " area=" + blob.area()
            + " centroid=" + blob.centroid());
}
```

**输出与预期**

- `Morphology` 提供 `erode / dilate / open / close`，返回新掩码。
- `ConnectedComponents.label(mask, minArea, maxBlobs)` 使用 4 邻域；面积小于 `minArea` 的块被过滤。
- 连通块数量超过 `maxBlobs` 时抛 `RESOURCE_LIMIT_EXCEEDED`，不会静默截断。
- 坐标系约定：像素 `(x,y)` 覆盖半开单元 `[x,x+1)×[y,y+1)`，质心位于像素中心坐标。

**适用**

- 前景后处理、去除噪点、统计目标数量。

**不适用**

- 重叠目标仍会连成一个块；需要实例分割时应接入外部检测器。

### 2.3 MOG2 前景分割

**输入**：尺寸固定的逐帧图像。

**调用**

```java
import com.wgh.visionkit.media.MediaInputs;
import com.wgh.visionkit.media.VideoFrameSequence;
import com.wgh.visionkit.media.VideoSourceConfig;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.segmentation.Mog2ForegroundSegmenter;
import com.wgh.visionkit.segmentation.SegmentationResult;

Mog2ForegroundSegmenter segmenter = new Mog2ForegroundSegmenter(
        Mog2Config.defaults());
try (VideoFrameSequence sequence = MediaInputs.openVideo(path,
        VideoSourceConfig.defaults())) {
    while (sequence.next()) {
        SegmentationResult result = segmenter.update(sequence.current());
        System.out.println("blobs=" + result.blobs().size()
                + " coverage=" + result.foreground().count()
                + " sceneChange=" + result.sceneChangeScore());
    }
} finally {
    segmenter.close();
}
```

**输出与预期**

- `SegmentationResult` 包含前景 `Mask`、`Blob` 列表、场景变化分数和后端信息。
- 第 0 帧只初始化背景模型，因此首帧前景掩码为空；这是模型行为，不是缺陷。
- 帧尺寸变化会抛 `InvalidImageException`。
- `Mog2Config` 默认：`history=500`、`varThreshold=16`、`detectShadows=true`、`learningRate=0.01`、`minBlobArea=20`、`maxBlobArea=0`、`useGrabCutRefinement=false`。

**适用**

- 固定机位、背景相对稳定的场景。

**不适用**

- 相机移动、剧烈光照变化、目标长期静止（会被背景模型吸收）。
- 阴影较多时 `detectShadows` 只能缓解；深色地面和反光仍可能产生假前景。

### 2.4 多目标跟踪 MOT

**输入**：逐帧检测框序列；可选传入源帧以启用颜色签名。

**调用**

```java
import com.wgh.visionkit.api.Detection;
import com.wgh.visionkit.api.Track;
import com.wgh.visionkit.api.TrackEvent;
import com.wgh.visionkit.mot.MotConfig;
import com.wgh.visionkit.mot.MotResult;
import com.wgh.visionkit.mot.MotTracker;

import java.util.List;

MotTracker tracker = new MotTracker(MotConfig.defaults());
try {
    List<Detection> detections = List.of(
            new Detection(10, 10, 50, 80, 0.9f, -1));

    MotResult first = tracker.update(0, 0L, detections);
    // 传入 frame 时，会为每个检测提取颜色签名并参与关联
    MotResult second = tracker.update(1, 33_333_333L, detections, frame);

    for (Track track : second.tracks()) {
        System.out.println(track.trackId() + " " + track.state()
                + " age=" + track.age() + " hits=" + track.hits());
    }
    for (TrackEvent event : second.events()) {
        System.out.println(event.type() + " track=" + event.trackId());
    }
} finally {
    tracker.close();
}
```

**输出与预期**

- `Track.state()`：`TENTATIVE`、`CONFIRMED`、`LOST`、`REMOVED`。
- `TrackEventType`：`NEW`、`CONFIRMED`、`LOST`、`REMOVED`、`REIDENTIFIED`。
- `MotResult.droppedDetections()` 报告因 `maxTracks` 被丢弃的检测数。
- `frameId` 必须严格递增，否则抛 `INVALID_INPUT`。
- 默认配置：`maxAge=30`、`minHits=3`、`iouThreshold=0.3`、`lowScoreThreshold=0.1`、`useByteTrack=true`、`useOcSort=false`、`maxTracks=1024`。

**适用**

- 检测框稳定的行人、车辆、物体跟踪；交叉通过时颜色签名可缓解同尺寸目标互换。

**不适用**

- 长时间完全遮挡后的身份保持；本实现没有重识别模型。
- 检测器本身漏检严重时，轨迹会被拆分为多条。

### 2.5 稀疏光流

**输入**：前后两帧与查询点列表。

**调用**

```java
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.flow.FlowConfig;
import com.wgh.visionkit.flow.FlowEstimation;
import com.wgh.visionkit.flow.FlowStatus;
import com.wgh.visionkit.flow.LucasKanadeFlow;

import java.util.List;

List<Point2D> points = List.of(
        new Point2D(20, 20), new Point2D(60, 20),
        new Point2D(20, 60), new Point2D(60, 60));

LucasKanadeFlow flow = new LucasKanadeFlow();
FlowEstimation estimation = flow.estimateDetailed(
        previous, current, points, FlowConfig.defaults());

for (int i = 0; i < points.size(); i++) {
    Point2D point = points.get(i);
    FlowStatus status = estimation.status().get(i);
    if (status == FlowStatus.OK) {
        System.out.println(point + " -> dx="
                + estimation.field().dxAt((int) point.x(), (int) point.y())
                + " dy="
                + estimation.field().dyAt((int) point.x(), (int) point.y()));
    }
}
```

**输出与预期**

- `FlowEstimation.field()` 是稠密 `FlowField`，`points()` 与 `status()` 按输入顺序对应。
- `FlowStatus`：`OK`、`LOW_TEXTURE`、`APERTURE`、`BORDER`、`OCCLUDED`。
- 平坦区域、孔径问题、边界窗口和前后向不一致点会分别被标记，而不是给出不可靠位移。
- 默认配置：金字塔 3 层、窗口 15、迭代 10 次、epsilon `1e-3`。

**适用**

- 镜头抖动/位移判断、运动方向估计、事件层的全局运动特征。

**不适用**

- 大位移、严重运动模糊、低纹理场景。
- 需要稠密语义光流或学习型光流的场景。

### 2.6 时序变化点检测

**输入**：T×D 特征序列与时间戳。

**调用**

```java
import com.wgh.visionkit.temporal.ChangePoint;
import com.wgh.visionkit.temporal.ChangePointConfig;
import com.wgh.visionkit.temporal.ChangePointDetector;
import com.wgh.visionkit.temporal.ChangePointResult;
import com.wgh.visionkit.temporal.CostModel;
import com.wgh.visionkit.temporal.FeatureSeries;
import com.wgh.visionkit.temporal.Segment;

double[][] values = {
        {1}, {1}, {1}, {9}, {9}, {9}
};
long[] timestamps = {0, 100, 200, 300, 400, 500};

FeatureSeries series = FeatureSeries.of(values, timestamps);
ChangePointResult result = new ChangePointDetector().detect(
        series, new ChangePointConfig(10.0, 2, CostModel.L2, 100));

for (ChangePoint point : result.changePoints()) {
    System.out.println("index=" + point.index()
            + " timestamp=" + point.timestamp()
            + " score=" + point.score());
}
for (Segment segment : result.segments()) {
    System.out.println(segment.startIndex() + ".." + segment.endIndex());
}
```

**输出与预期**

- 上述阶跃序列预期在 `index=3` 附近产生一个变化点，`segments` 覆盖前后两段。
- 序列长度必须满足 `length >= 2 * minSegmentLength`，否则抛 `INSUFFICIENT_DATA`。
- 代价模型支持 `L2`、`L1`、`RBF`；`penalty` 越大，变化点越少。

**适用**

- 视频特征突变、设备状态切换、指标拐点。

**不适用**

- 周期性或渐变型变化；需要先做差分或特征工程。
- 极短序列和缺失时间戳。

### 2.7 RPCA 表面缺陷检测

**输入**：单张灰度/彩色图像。

**调用**

```java
import com.wgh.visionkit.anomaly.RpcaConfig;
import com.wgh.visionkit.anomaly.RpcaDetector;
import com.wgh.visionkit.anomaly.RpcaResult;
import com.wgh.visionkit.media.MediaInputs;

RpcaResult result = new RpcaDetector().detect(
        MediaInputs.readImage(path), RpcaConfig.defaults());

System.out.println("score=" + result.imageScore());
System.out.println("sparseEnergy=" + result.sparseEnergy());
System.out.println("iterations=" + result.iterations()
        + " converged=" + result.converged());
System.out.println("defects=" + result.blobs().size());
```

**输出与预期**

- 图像先分块，每块用不精确 ALM 做 RPCA，稀疏分量超过 `threshold` 的像素构成缺陷掩码。
- `blobs()` 为缺陷连通块；块间有 halo，跨 tile 的细缺陷不会被截断。
- 在 `surface-defect.png` 上（实测，经场景封装）：`verdict=DEFECT_CANDIDATE`、`defectCount=2`。
- 默认配置：`tileSize=32`、`lambda=-1`（自动）、`maxIterations=200`、`tolerance=1e-7`、`threshold=10.0`、`minDefectArea=10`、`linearAlgebra=PURE_JAVA`。

**适用**

- 均匀或低秩背景上的划痕、污点、异物候选。

**不适用**

- 强纹理、印刷图案、曲面强反光；这些会产生大量稀疏噪声。
- 需要判定缺陷类型或测量尺寸的场景；本能力只给出候选区域。

### 2.8 版面几何分析

**输入**：页面尺寸、文本块、分隔线、图片块。

**调用**

```java
import com.wgh.visionkit.api.PageSize;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.layout.LayoutAnalyzer;
import com.wgh.visionkit.layout.LayoutConfig;
import com.wgh.visionkit.layout.LayoutInput;
import com.wgh.visionkit.layout.LayoutResult;
import com.wgh.visionkit.layout.PageLayout;
import com.wgh.visionkit.layout.Region;
import com.wgh.visionkit.layout.TextBlock;

import java.util.List;

LayoutInput input = new LayoutInput(
        new PageSize(600, 800),
        List.of(
                new TextBlock("报告标题", new Rect(40, 40, 560, 80), 24f, 1f),
                new TextBlock("正文段落", new Rect(40, 100, 280, 300), 11f, 1f),
                new TextBlock("右侧正文", new Rect(320, 100, 560, 300), 11f, 1f)),
        List.of(),
        List.of());

LayoutResult result = new LayoutAnalyzer().analyze(
        input, LayoutConfig.defaults());

for (PageLayout page : result.pages()) {
    for (Region region : page.regions()) {
        System.out.println(region.regionId() + " " + region.type()
                + " " + region.bbox());
    }
    System.out.println("readingOrder=" + page.readingOrder());
}
```

**输出与预期**

- `PageLayout.regions()` 为区域列表；`readingOrder()` 为区域 id 的阅读顺序。
- `RegionType`：`TITLE`、`PARAGRAPH`、`TABLE`、`FIGURE`、`HEADER`、`FOOTER`、`UNKNOWN`。
- 阅读顺序模式支持 `XY_CUT`、`DOCSTRUM`、`VORONOI`；后两者使用列近似。
- 文本块 bbox 必须在页面内；无可用文本块时抛 `INSUFFICIENT_DATA`。
- 表格检测是几何网格检测，合并单元格、无边框表格和倾斜扫描会降低效果。

**适用**

- 有文本层或已有 OCR 文本块的文档结构化。
- 双栏论文、报表、带表格页面的区域与阅读顺序提取。

**不适用**

- 无文本层的照片/扫描件；本模块不做 OCR。
- 语义字段抽取、表单模板匹配、标题语义分类。

### 2.9 数学工具

**输入**：矩阵、向量、代价矩阵或 8 维滤波状态。

**调用**

```java
import com.wgh.visionkit.math.Hungarian;
import com.wgh.visionkit.math.KalmanFilter;
import com.wgh.visionkit.math.Matrix;
import com.wgh.visionkit.math.PureJavaSvd;
import com.wgh.visionkit.math.Svd;
import com.wgh.visionkit.math.Vector;

int[] assignment = Hungarian.solve(new double[][]{
        {1, 2},
        {2, 1}
});

KalmanFilter filter = new KalmanFilter(
        new double[]{100, 100, 20, 40, 0, 0, 0, 0});
filter.predict();
double[] state = filter.update(new double[]{102, 101, 20, 41});

double vertex = Vector.dot(new double[]{1, 2}, new double[]{3, 4});
double[][] transposed = Matrix.transpose(new double[][]{{1, 2}, {3, 4}});

Svd.SvdResult svd = new PureJavaSvd().decompose(new double[][]{
        {1, 2},
        {3, 4}
});
System.out.println(java.util.Arrays.toString(svd.s()));
```

**输出与预期**

- `Hungarian.solve` 返回每个原始行分配到的列；无法分配的填充行返回 `-1`。
- `KalmanFilter` 状态为 `[cx, cy, w, h, vx, vy, vw, vh]`，`update` 返回更新后的状态。
- `Matrix` / `Vector` 提供转置、乘法、加减、软阈值、Frobenius 范数、点积、范数等静态方法。
- `Svd.decompose` 返回 `u`、按降序排列的奇异值 `s` 和 `vt`；`PureJavaSvd` 面向 RPCA tile 级别的小矩阵。

**适用**

- 目标关联、轨迹平滑、自定义算法扩展。

**不适用**

- 大规模稀疏矩阵、需要 GPU 加速的线性代数。

### 2.10 可选后端 SPI

**输入**：后端策略与算法配置。

**调用**

```java
import com.wgh.visionkit.api.BackendPolicy;
import com.wgh.visionkit.segmentation.ForegroundSegmenter;
import com.wgh.visionkit.segmentation.Mog2Config;
import com.wgh.visionkit.spi.VisionBackend;
import com.wgh.visionkit.spi.VisionBackends;

for (VisionBackend backend : VisionBackends.registry().available()) {
    System.out.println(backend.name() + " " + backend.info());
}

ForegroundSegmenter segmenter = VisionBackends.newForegroundSegmenter(
        BackendPolicy.PURE_JAVA, Mog2Config.defaults());
```

**输出与预期**

- `PURE_JAVA` 始终使用纯 Java 实现。
- `PREFER_NATIVE` 在可选后端不存在时使用纯 Java；后端存在但初始化失败时记录失败并回退到纯 Java。
- `REQUIRE_NATIVE` 在无可用后端时抛 `OPTIONAL_BACKEND_MISSING`，初始化失败时抛 `OPTIONAL_BACKEND_FAILED`。
- 显式请求 EJML 的 `RpcaConfig` 在 EJML 不在 classpath 时抛 `OPTIONAL_BACKEND_MISSING`。

**适用**

- 需要在纯 Java 与可选加速后端之间做显式选择的生产环境。

**不适用**

- 期望显式要求的后端缺失时自动替换的场景；`REQUIRE_NATIVE` 与显式 EJML 都会失败，只有 `PREFER_NATIVE` 允许回退到纯 Java。

---

## 3. 事件层（visionkit-events）

**输入**：每帧的结构化事实（检测、轨迹、前景、光流、版面、缺陷）。

**调用**

```java
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.Event;
import com.wgh.visionkit.events.EventConfig;
import com.wgh.visionkit.events.EventEngine;
import com.wgh.visionkit.events.FrameObservation;
import com.wgh.visionkit.events.Zone;

import java.util.ArrayList;
import java.util.List;

Zone gate = new Zone("gate", new Rect(10, 40, 80, 110));
CrossLine gateLine = new CrossLine("gate-line",
        new Point2D(100, 0), new Point2D(100, 150), false);

EventEngine engine = new EventEngine(EventConfig.builder()
        .zones(List.of(gate))
        .lines(List.of(gateLine))
        .dwell(8, 8)
        .occupancy(0.02, 0.005, 3)
        .build());

List<Event> all = new ArrayList<>();
// 每帧：
all.addAll(engine.accept(FrameObservation.builder(
                frame.frameId(), frame.timestampNanos(),
                frame.width(), frame.height())
        .detections(detections)
        .tracks(motResult.tracks())
        .trackEvents(motResult.events())
        .segmentation(segmentation)
        .flow(flow)
        .build()));
// 流结束：
all.addAll(engine.finish());
```

**输出与预期**

- `Event` 包含类型、起止帧、起止时间、轨迹 id、严重度、置信度、规则 id、证据和 `notes`。
- 同一事件跨多帧时由 `EventMerger` 合并为一个时间区间。
- 事件结束时 `PEAK_COUNT` 汇总最大并发数和跨线计数；`TARGET_LOST` 等生命周期事件在 `finish()` 时补全。
- 默认规则全部启用，可用 `EventConfig.Builder.disableRules(String...)` 关闭。
- 一个 `EventEngine` 只服务一条流，不可跨流或跨线程共享。

**适用**

- 在已有检测/跟踪结果上叠加业务规则。
- 需要可解释证据链的告警系统。

**不适用**

- 期望规则输出语义分类（如“打架”“跌倒确认”）的场景；这些规则给出的是候选和几何/时序证据。

---

## 4. 任务层（visionkit-tasks / VisionAnalyzer）

任务层从输入自动派生参数，实际参数见 `paramsUsed`；所有方法可并发调用，每次调用自行创建算法实例。

### 4.1 analyzeImage：图片与 PDF

**输入**：图片或 PDF 路径/流。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.AnalysisResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

VisionAnalyzer analyzer = new VisionAnalyzer();
AnalysisResult image = analyzer.analyzeImage(
        Path.of("visionkit-demo/test-materials/images/objects.png"),
        AnalysisOptions.defaults());

AnalysisResult pdf = analyzer.analyzeImage(
        Path.of("visionkit-demo/test-materials/pdf/report.pdf"),
        AnalysisOptions.defaults());
```

**输出与预期**

- 图片：`kind=image`，`artifacts` 含 `segmentation` 与 `rpca`（像素数不超过 4,000,000 时），`paramsUsed` 含 `rpcaThreshold` 等；无文本层时附带 `NO_TEXT_LAYER` 告警。
- `objects.png`（实测）：`kind=image`、存在 `segmentation` 与 `rpca`、`evidence=4`、`rpcaThreshold≈19.24`。
- PDF：逐页渲染并做版面分析，`kind=pdf`，`artifacts.layout` 为合并后的多页 `LayoutResult`；`paramsUsed` 含 `pdfDpi`、`pages`。
- `report.pdf`（实测）：`kind=pdf`、`pages=1`、`layout-region` 证据 4 条。
- 超过 4,000,000 像素的图片跳过 RPCA，并给出 `RPCA_SKIPPED` 告警。

**适用**

- 单图目标/缺陷候选分析、PDF 页面结构提取。

**不适用**

- 需要 OCR 的扫描件（无文本层）。
- 超大图片的缺陷分析（会跳过 RPCA）。

### 4.2 analyzeVideo：视频文件、流

**输入**：视频路径、`InputStream` + 名称。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.AnalysisResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

AnalysisResult result = new VisionAnalyzer().analyzeVideo(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        AnalysisOptions.builder().maxFrames(40).sampleRate(1).build());

System.out.println(result.kind());
System.out.println(result.artifacts().keySet());
System.out.println(result.events().size());
```

**输出与预期**

- `kind=video`。
- `artifacts` 可含 `changePoints`、`trackFeatures`、`eventCount`、`eventRules`。
- `paramsUsed` 含 `width`、`height`、`fps`、`noiseSigma`、`tileSize`、`varThreshold`、`learningRate`、`minBlobArea`、`maxAge`、`iouThreshold`、`flowWindow` 等。
- `walk-a.mp4` + 40 帧上限（实测）：`framesProcessed=40`，存在 `changePoints`，事件含 `SPEED_ANOMALY`、`PEAK_COUNT`。
- 达到 `maxFrames` 但仍有未处理帧时返回 `FRAME_BUDGET` 告警；取消时返回 `CANCELLED` 告警和部分结果。

**适用**

- 固定机位视频综合监控、事件检测、变更点与轨迹外观收集。

**不适用**

- 需要逐对象语义识别的场景。
- 编码不受支持或需要精确帧时间戳的场景。

### 4.3 analyzeFrames：调用方自备帧序列

**输入**：实现了 `FrameSequence` 的帧源。

**调用**

```java
import com.wgh.visionkit.api.FrameSequence;
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.AnalysisResult;
import com.wgh.visionkit.task.VisionAnalyzer;

try (FrameSequence frames = myFrameSource()) {
    AnalysisResult result = new VisionAnalyzer().analyzeFrames(
            frames, AnalysisOptions.defaults());
}
```

**输出与预期**

- 结果与 `analyzeVideo` 相同结构，`kind=video`。
- 帧序列的所有权归调用方；facade 不关闭它。

**适用**

- 从自定义相机、内存帧队列或测试桩输入。

**不适用**

- 需要媒体探测与容器信息的场景；这条路径没有容器/编码信息。

### 4.4 analyzeText：纯文本与 PDF 文本层

**输入**：字符串、UTF-8 文本文件或 PDF。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.AnalysisResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

VisionAnalyzer analyzer = new VisionAnalyzer();

AnalysisResult text = analyzer.analyzeText(
        "第一段内容。\n\n第二段内容。", AnalysisOptions.defaults());

AnalysisResult file = analyzer.analyzeText(
        Path.of("visionkit-demo/test-materials/text/notes.txt"),
        AnalysisOptions.defaults());

AnalysisResult pdfText = analyzer.analyzeText(
        Path.of("visionkit-demo/test-materials/pdf/report.pdf"),
        AnalysisOptions.defaults());
```

**输出与预期**

- 字符串/纯文本：`kind=text`，`artifacts` 含 `textParagraphs`、`textBlocks`、`layout`；无字体信息时给出 `TEXT_FONT_SIZE_UNKNOWN`。
- `notes.txt`（实测）：`textParagraphs=6`、存在 `TEXT_FONT_SIZE_UNKNOWN`、存在 `layout` 工件。
- PDF：`kind=pdf-text`，使用真实文本层与字体大小，`paramsUsed.titleFontScale` 可大于 1.3。
- 空文本返回 `EMPTY_TEXT` 告警和空结果。

**适用**

- 长文本段落切分、无 OCR 条件的文本结构分析。

**不适用**

- 图片中的文字（需要 OCR）。
- 版式复杂的文本语义抽取。

### 4.5 reidentify：同源外观候选分组

**输入**：图片或视频。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.ReIdResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

VisionAnalyzer analyzer = new VisionAnalyzer();
ReIdResult image = analyzer.reidentifyImage(
        Path.of("visionkit-demo/test-materials/images/objects.png"),
        AnalysisOptions.defaults());

ReIdResult video = analyzer.reidentifyVideo(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        AnalysisOptions.builder().maxFrames(40).build());
```

**输出与预期**

- 图片：`kind=image-reid`；视频：`kind=video-reid`。
- `groups()` 为外观相似候选组，`objects()` 为提取到的目标摘要。
- `objects.png`（实测）：`objects=4`、`groups=3`、`multiObjectGroups=1`（两个同色方块归为一组）。
- `walk-a.mp4`（实测）：`objects=1`、`groups=1`。
- 结果带有 `CAVEAT`：这是候选外观分组，不是身份。

**适用**

- 同一画面内相似物体的候选归并。
- 视频轨迹的外观摘要收集。

**不适用**

- 跨摄像头身份识别、人员重识别。
- 强光照、视角、遮挡变化下的稳定身份判断。

### 4.6 compareImages：两张图片比较

**输入**：两张图片路径。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.CompareResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

CompareResult result = new VisionAnalyzer().compareImages(
        Path.of("visionkit-demo/test-materials/images/compare-a.png"),
        Path.of("visionkit-demo/test-materials/images/compare-b.png"),
        AnalysisOptions.defaults());

System.out.println(result.mode());
System.out.println("matched=" + result.matched().size()
        + ", moved=" + result.movedOrDeformed().size()
        + ", onlyB=" + result.onlyB().size());
```

**输出与预期**

- `mode=image-image`。
- `matched`、`movedOrDeformed`、`onlyA`、`onlyB` 为外观匹配结果；`Pair` 含颜色/纹理/形状相似度、中心位移和面积变化。
- `compare-a.png` 与 `compare-b.png`（实测）：`matched=1`、`movedOrDeformed=1`、`onlyB=1`；绿色方块被报告为 `onlyB`，红方块被报告为 `movedOrDeformed`。
- 尺寸不同时附加 `SCALE_MISMATCH` 告警。
- 结果带有 `CAVEAT`：贪心一对一是外观匹配，不是语义身份。

**适用**

- 同视角、同光照下的前后对比、差异定位。

**不适用**

- 视角、尺度、光照差异大的图片。
- 需要语义级“同一物体”判断的场景。

### 4.7 compareVideos：两段视频外观比较

**输入**：两段视频路径。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.CompareResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

CompareResult result = new VisionAnalyzer().compareVideos(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        Path.of("visionkit-demo/test-materials/videos/walk-b.mp4"),
        AnalysisOptions.builder().maxFrames(40).build());

System.out.println("matched=" + result.matched().size()
        + ", onlyB=" + result.onlyB().size()
        + ", eventDelta=" + result.eventDelta());
```

**输出与预期**

- `mode=video-video`；按整条轨迹的外观特征匹配，不做逐帧时间对齐。
- `eventDelta` 为两段视频各事件类型计数差；`changeRegions` 为事件区域变化。
- `walk-a.mp4` 与 `walk-b.mp4`（实测）：存在匹配对（`matched=1`）、`onlyB=1`、`eventDelta` 非空。
- 任一侧没有确认轨迹时附加 `NO_TRACKS` 告警。

**适用**

- 同一机位不同版本视频的目标增减、外观差异概览。

**不适用**

- 需要精确时间对齐的场景；请使用 `compareVideosAligned`。
- 轨迹 id 不稳定或严重遮挡的视频。

### 4.8 compareVideosAligned：按帧号对齐比较

**输入**：两段分辨率一致、帧率一致的视频。

**调用**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.TemporalCompareResult;
import com.wgh.visionkit.task.VisionAnalyzer;

import java.nio.file.Path;

TemporalCompareResult result = new VisionAnalyzer().compareVideosAligned(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        Path.of("visionkit-demo/test-materials/videos/walk-b.mp4"),
        AnalysisOptions.builder().maxFrames(40).build());

System.out.println("ticks=" + result.ticks());
for (TemporalCompareResult.RegionChange change : result.changes()) {
    System.out.println(change.kind() + " cell=(" + change.cellX() + ","
            + change.cellY() + ") ticks=" + change.startTick() + ".." + change.endTick());
}
```

**输出与预期**

- `mode=video-video-aligned`。
- 两个流按帧号同步解码，各自维护背景模型；3×3 网格中前景覆盖率差超过 `0.02` 且持续至少 3 tick 的区域成为 `RegionChange`。
- `walk-a.mp4` 与 `walk-b.mp4`（实测）：`ticks=40`、`changes=2`（`ADDED=1`、`REMOVED=1`）。
- 帧尺寸不一致抛 `INVALID_IMAGE`；帧率差异超过 5% 时附加 `FPS_MISMATCH` 告警。
- 这是区域/数量对齐，不是目标身份跟踪；两段视频中都不移动的静态目标不可见。

**适用**

- 同机位、同帧率视频的“多了一个人”“某区域由占用变空”等差异。

**不适用**

- 帧率不同、时间偏移大的视频。
- 需要目标级身份对应关系的场景。

### 4.9 选项、覆盖与取消

**AnalysisOptions 默认值**

| 字段 | 默认值 | 说明 |
| --- | --- | --- |
| `maxFrames` | 300 | 最大处理帧数/PDF 页数 |
| `sampleRate` | 1 | 每 N 帧取 1 帧 |
| `pdfDpi` | 96 | PDF 渲染 DPI |
| `computeFlow` | true | 是否计算光流 |
| `maxEvidence` | 64 | 最大证据条数 |
| `textMaxParagraphChars` | 800 | 文本段落最大字符数 |
| `textMinParagraphChars` | 20 | 文本段落最小字符数 |
| `collectAppearance` | false | 是否收集轨迹外观特征 |

**参数覆盖**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.ParamOverrides;

AnalysisOptions options = AnalysisOptions.builder()
        .maxFrames(80)
        .overrides(ParamOverrides.builder()
                .varThreshold(20)
                .minBlobArea(30)
                .layout(10, 2, 1.5)
                .clusterThreshold(0.75)
                .matchThreshold(0.6)
                .build())
        .build();
```

只有非空字段会覆盖派生值；实际使用的值始终出现在 `paramsUsed`。

**取消**

```java
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.CancellationToken;
import com.wgh.visionkit.task.VisionAnalyzer;

CancellationToken token = new CancellationToken();
AnalysisOptions options = AnalysisOptions.builder()
        .cancellationToken(token)
        .maxFrames(300)
        .build();

// 另一个线程：token.cancel();
new VisionAnalyzer().analyzeVideo(path, options);
```

取消发生在帧边界；返回部分结果并在 `warnings` 中给出 `CANCELLED`，`diagnostics.cancelled()` 为 `true`。

---

## 5. 场景层（visionkit-tasks / VisionScenes）

场景层为每个已验证业务场景提供一个方法。业务几何（区域、跨线、占用区域）通过 `SceneOptions` 传入；未提供时返回 `PARTIAL` 并给出明确告警，不会臆造区域。

`SceneResult` 的公共字段：

- `status`：`OK`、`PARTIAL`、`EMPTY`、`UNSUPPORTED`
- `conclusions`：业务结论
- `events` / `evidence`：底层事实
- `paramsUsed` / `warnings` / `diagnostics`
- `capabilities` / `upstreamRequirements` / `limitations`

5.1–5.4 的“实测”值来自 `MANIFEST.md`，使用与 `MaterialsVerifier` 相同的场景配置。先定义共享配置：

```java
import com.wgh.visionkit.api.Point2D;
import com.wgh.visionkit.api.Rect;
import com.wgh.visionkit.events.CrossLine;
import com.wgh.visionkit.events.EventConfig;
import com.wgh.visionkit.events.Zone;
import com.wgh.visionkit.task.AnalysisOptions;
import com.wgh.visionkit.task.SceneOptions;

import java.util.List;

Zone gate = new Zone("gate", new Rect(10, 40, 80, 110));
CrossLine gateLine = new CrossLine("gate-line",
        new Point2D(100, 0), new Point2D(100, 150), false);

AnalysisOptions analysis = AnalysisOptions.builder()
        .maxFrames(40)
        .eventConfig(EventConfig.builder()
                .zones(List.of(gate))
                .occupancyRegions(List.of(gate))
                .lines(List.of(gateLine))
                .dwell(8, 8)
                .occupancy(0.02, 0.005, 3)
                .merging(2, 0)
                .build())
        .build();

SceneOptions sceneOptions = SceneOptions.builder()
        .zones(List.of(gate))
        .occupancyRegions(List.of(gate))
        .lines(List.of(gateLine))
        .analysis(analysis)
        .build();
```

### 5.1 fixedCameraMonitoring：固定机位综合监控

**输入**：固定机位视频；无需检测器。

**调用**

```java
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().fixedCameraMonitoring(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        sceneOptions);

System.out.println(result.conclusions().get("eventCount"));
System.out.println(result.conclusions().get("peakTracks"));
```

**输出与预期**

- `conclusions` 含 `eventCount`、`eventCounts`、`alerts`（最多 20 条）、`peakTracks`、`changePoints`、`cameraIncidents`、`framesProcessed`。
- `walk-a.mp4`（实测）：`status=OK`、`eventCount=10`、`peakTracks=2`。
- 事件来自前景、跟踪、光流、事件规则和变化点的组合。

**适用**

- 无检测器的固定机位快速巡检：有人/无人、逗留、聚集、镜头异常。

**不适用**

- 重遮挡、密集人群、需要目标分类的场景。

### 5.2 zoneSafety：区域安全

**输入**：视频 + 入侵区域 `zones`（可选跨线、占用区域）。

**调用**

```java
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().zoneSafety(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"), sceneOptions);
```

**输出与预期**

- `conclusions` 含 `zones`、`intrusionZonesConfigured`、`eventCounts`、`incidents`、`dwellFrames`、`dwellRadiusPx`、`crowdMinCount`。
- `walk-a.mp4` + 上述区域（实测）：`status=OK`，事件含 `INTRUSION`、`LOITERING`，`intrusionZonesConfigured=true`。
- 未提供 `zones` 时：`status=PARTIAL`，附加 `NO_INTRUSION_ZONES`，入侵不会触发，仅逗留/聚集/逆行有效。

**适用**

- 电子围栏、危险区域闯入、重点区域逗留与聚集。

**不适用**

- 需要精确人数统计的密集场景。
- 大角度俯视导致像素尺度差异巨大的场景（停留半径按像素计）。

### 5.3 footfallAndOccupancy：客流与区域占用

**输入**：视频 + 跨线 `lines`，可选占用区域。

**调用**

```java
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().footfallAndOccupancy(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"), sceneOptions);
```

**输出与预期**

- `conclusions` 含 `lines`、`lineCounts`、`peakCount`、`entryEvents`、`exitEvents`、`occupancyByRegion`、`framesProcessed`。
- `walk-a.mp4` + 上述跨线（实测）：`status=OK`、`lineCounts={gate-line={entry=1, exit=0}}`、`peakCount=1`。
- 缺少跨线时：`status=PARTIAL`，附加 `NO_CROSS_LINES`，仅报告峰值并发数。
- 缺少占用区域时：附加 `NO_OCCUPANCY_REGIONS`。

**适用**

- 门店/通道进出计数、区域占用/空闲切换、峰值人数。

**不适用**

- 高密度人群的精确计数；遮挡会低估。
- 目标在跨线附近抖动时可能重复计数。

### 5.4 cameraHealth：镜头健康

**输入**：固定机位视频。

**调用**

```java
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().cameraHealth(
        Path.of("visionkit-demo/test-materials/videos/walk-a.mp4"),
        sceneOptions);

System.out.println(result.conclusions().get("healthy"));
System.out.println(result.conclusions().get("cameraFaults"));
```

**输出与预期**

- `conclusions` 含 `healthy`、`cameraFaults`、`sceneChanges`、`noDetectionStretches`、`eventCounts`、`incidents`、`framesProcessed`。
- `walk-a.mp4`（实测）：`status=OK`、`healthy=true`、`cameraFaults=0`。
- 遮挡由前景覆盖率推断；大物体贴近镜头会产生相同签名。
- 夜间无光但镜头正常时报告 `NO_DETECTION`，不是镜头故障。

**适用**

- 任何其他场景分析前的镜头可用性检查。

**不适用**

- 失焦、曝光异常、镜头污渍的精细诊断（本组件未建模）。

### 5.5 inspectSurface：表面缺陷检测

**输入**：单张图片。

**调用**

```java
import com.wgh.visionkit.task.SceneOptions;
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().inspectSurface(
        Path.of("visionkit-demo/test-materials/images/surface-defect.png"),
        SceneOptions.defaults());
```

**输出与预期**

- `conclusions` 含 `defectScore`、`defectCount`、`sparseEnergy`、`defectRegions`、`defectThreshold`、`verdict`。
- `verdict`：`DEFECT_CANDIDATE`、`NO_DEFECT_DETECTED`、`NOT_ANALYSED`。
- `surface-defect.png`（实测）：`status=OK`、`verdict=DEFECT_CANDIDATE`、`defectCount=2`。
- 输入视频：返回 `UNSUPPORTED`，并提示先抽帧。
- RPCA 未执行（如像素超预算）时：`PARTIAL` + `RPCA_UNAVAILABLE`。

**适用**

- 均匀表面上的划痕、污点、异物候选。

**不适用**

- 纹理表面、曲面强反光、需要缺陷分类或尺寸测量的场景。

### 5.6 structureDocument：文档版面结构化

**输入**：PDF（推荐带文本层）或页面图片。

**调用**

```java
import com.wgh.visionkit.task.SceneOptions;
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

VisionScenes scenes = new VisionScenes();

SceneResult pdf = scenes.structureDocument(
        Path.of("visionkit-demo/test-materials/pdf/report.pdf"),
        SceneOptions.defaults());

SceneResult photo = scenes.structureDocument(
        Path.of("visionkit-demo/test-materials/images/page-without-text.png"),
        SceneOptions.defaults());
```

**输出与预期**

- `conclusions` 含 `textLayer`、`pages`、`regions`、`regionsByType`、`tables`、`readingOrder`、`blocks`。
- `report.pdf`（实测）：`status=OK`、`textLayer=true`、`regions=4`、`pages=1`。
- `page-without-text.png`（实测）：`status=PARTIAL`、告警 `NO_TEXT_LAYER`；只返回前景块，不伪造文字。
- 输入视频或纯文本：`UNSUPPORTED`。

**适用**

- 有文本层的 PDF、已有 OCR 文本块的页面图片。

**不适用**

- 无 OCR 的扫描件/照片的字段抽取。
- 合并单元格、无边框表格、倾斜扫描的精确表格还原。

### 5.7 structureText：文本结构化

**输入**：字符串、文本文件或 PDF。

**调用**

```java
import com.wgh.visionkit.task.SceneOptions;
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

VisionScenes scenes = new VisionScenes();

SceneResult fromString = scenes.structureText(
        "第一段。\n\n第二段。", SceneOptions.defaults());

SceneResult fromFile = scenes.structureText(
        Path.of("visionkit-demo/test-materials/text/notes.txt"),
        SceneOptions.defaults());
```

**输出与预期**

- 字符串版本 `conclusions` 含 `paragraphs`、`pages`、`chars`、`regionsByType`、`empty`。
- 文件版本 `conclusions` 含 `pages`、`regionsByType`、`blocks`。
- `notes.txt`（实测）：文件版本 `status=OK`；字符串版本 `paragraphs=6`、`pages=1`。
- 纯文本没有真实字体大小，标题比例是合成值并附加 `TEXT_FONT_SIZE_UNKNOWN`。

**适用**

- 长文本段落切分、合同/报告/日志的粗略结构。

**不适用**

- 需要语义字段抽取、实体识别或精确排版的场景。

### 5.8 groupSimilarObjects：相似物体候选分组

**输入**：图片或视频。

**调用**

```java
import com.wgh.visionkit.task.SceneOptions;
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().groupSimilarObjects(
        Path.of("visionkit-demo/test-materials/images/objects.png"),
        SceneOptions.defaults());
```

**输出与预期**

- `conclusions` 含 `objectCount`、`groupCount`、`multiObjectGroups`、`groups`、`caveat`。
- `objects.png`（实测）：`status=OK`、`multiObjectGroups=1`。
- 每个组含 `groupId`、`objectIds`、`meanSimilarity`、`minSimilarity`、`pairCount`。
- 没有检测器时对象来自显著前景块；粘连目标会合并，破碎目标会拆分。

**适用**

- 同画面内相同颜色/纹理/尺寸物体的候选归并。

**不适用**

- 需要身份或类别的场景。
- 旋转、遮挡、强光照变化条件下的稳定分组。

### 5.9 compareInputs：两份输入比较

**输入**：两张图片或两段视频。

**调用**

```java
import com.wgh.visionkit.task.SceneOptions;
import com.wgh.visionkit.task.SceneResult;
import com.wgh.visionkit.task.VisionScenes;

import java.nio.file.Path;

SceneResult result = new VisionScenes().compareInputs(
        Path.of("visionkit-demo/test-materials/images/compare-a.png"),
        Path.of("visionkit-demo/test-materials/images/compare-b.png"),
        SceneOptions.defaults());
```

**输出与预期**

- `conclusions` 含 `mode`、`matched`、`movedOrDeformed`、`onlyA`、`onlyB`、`pairs`、`eventDelta`、`changeRegionCount`、`caveat`。
- `compare-a.png` 与 `compare-b.png`（实测）：`status=OK`、`matched>0`、`onlyB>0`。
- 图片+视频等混合类型：`UNSUPPORTED`。
- 视频比较没有时间对齐；需要逐帧对齐时使用 `VisionAnalyzer.compareVideosAligned`。

**适用**

- 同视角、同光照的前后对比与差异概览。

**不适用**

- 视角、尺度、光照变化大的输入。
- 需要语义身份判断的场景。

---

## 6. 结果读取与边界

### 6.1 SceneStatus 语义

| 状态 | 含义 |
| --- | --- |
| `OK` | 必需输入齐全，未触发预算、取消或额外告警 |
| `PARTIAL` | 缺少可选业务几何、触发帧预算、被取消，或存在额外告警；结果仍可用但需阅读 `warnings` |
| `EMPTY` | 没有可解码/可处理的帧或页面 |
| `UNSUPPORTED` | 输入类型与能力不匹配；`conclusions.reason` 给出原因 |

### 6.2 必须检查的字段

1. `status`：不要只看 `conclusions`。
2. `warnings`：`NO_TEXT_LAYER`、`NO_CROSS_LINES`、`FRAME_BUDGET`、`CANCELLED`、`RPCA_SKIPPED`、`NO_TRACKS` 等直接改变结论可信度。
3. `paramsUsed`：阈值是从输入派生的，换素材后必须重新确认。
4. `limitations`：事件类型和场景方法都会带上已知失效条件。
5. `diagnostics.cancelled()`：即使状态不是 `PARTIAL`，也应确认是否取消。

### 6.3 已知边界汇总

- 前景与事件默认假设固定机位；明显相机运动会产生假事件。
- 无检测器时目标是前景块，遮挡会低估数量并拆分轨迹。
- `reidentify*` 与 `compare*` 是外观候选，不是身份。
- RPCA 假设全局低秩背景；强纹理与曲面反光会产生假缺陷。
- 版面分析需要文本层；无 OCR。
- 视频比较的 `compareVideos` 不做时间对齐；`compareVideosAligned` 只做区域/数量对齐。
- 不支持格式、显式要求但缺失的后端、越界输入都会显式失败；只有 `PREFER_NATIVE` 允许回退到纯 Java。
