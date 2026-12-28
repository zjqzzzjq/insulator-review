# 分工书 · 乙：桌面应用与数据库设计（Desktop & Web UI） · V1.0 正式设计版

> **给接手 AI Agent 的说明**：你负责本项目的**本地桌面前端（JavaFX 外壳 + WebView 页面）**、**Spring Boot 应用层（REST API、登录权限、台账/任务/上传/复核/查询/审计）**、**数据库视图/查询/种子/重置设计**、**数据集划分与模型评估脚本**。请先完整阅读《绝缘子巡检图像检测与复核管理系统-课设架构.md》（桌面版 V1.0）与《分工书-甲-数据库设计与视觉模块.md》的接口契约部分。**不要修改甲的文件**（见 §4）；需要变更契约先写 `CHANGELOG.md` 并通知甲。
> 课程验收依据《数据库课设任务书模版2026》：各表至少 20 条记录，每人上机至少 60 学时；按个人日志、逐表计数及实际运行结果验收。

---

## 0. 一句话目标

在 7 天内交付：一个**双击即可打开的本地桌面程序**（JavaFX 窗口 + 内嵌 WebView），窗口内完成"登录 → 线路/用户 → 建任务 → 批量上传 → 发起检测 → 待复核队列 → Canvas 复核工作台 → 历史查询/CSV 保存到本地"的完整闭环；后端为纯 REST/JSON + 静态资源，同进程拉起、只监听 `127.0.0.1` 随机端口。

---

## 0.1 工作量再平衡（2026-12-26 调整，两本分工书同步）

原方案中甲同时承担数据库、PL/SQL、视觉、调度、训练与数据准备，工作量偏重；现把以下 4 项划给乙，接口不变：

| 原属甲 | 现属乙 | 你要做什么 |
|---|---|---|
| `db/04_seed_base.sql` | 乙 | 基础表种子（用户/线路/任务/图像/模型/轮次/框/审计），每张表最终不少于 20 行，模型版本按真实导出清单登记；见 §5.4 |
| `db/99_demo_reset.sql` | 乙 | 30 秒恢复到演示前状态；见 §5.4 |
| `python/prepare_dataset.py` | 乙 | CPLID 转换与分组划分（有可信杆塔号按杆塔，否则按同场景/连续拍摄/同源合成分组；排除 `labels/defect`），产出 `data.yaml` 交甲训练；见 §5.7 |
| `python/evaluate.py` | 乙 | 评估 mAP@0.5、P、R、单图 CPU 耗时、零候选图占比；见 §5.7 |

你仍不碰：`01_ddl.sql`、`03_plsql.sql`、`visual/**`、`detect/**`、`proc/**`、`mapper/detect/**`、`python/train_yolo.py`、`python/export_onnx.py`。
协作点：`04` 在甲的 `03_plsql.sql` 之后执行；甲的 `train_yolo.py` 读你的 `data.yaml`；你的 `evaluate.py` 读甲导出的权重/ONNX 并把指标回填 `MODEL_VERSION.map50`。

---

## 1. 角色与边界

| 项 | 内容 |
|---|---|
| 角色 | 乙：桌面应用与数据库设计 |
| 你拥有 | 父 `pom.xml`、`server/pom.xml`、`desktop/**`、`server/src/main/resources/static/app/**`、`server/.../common/**`、`config/**`、`security/**`、`line/**`、`task/**`、`image/**`、`review/**`、`query/**`、`audit/**`、`web/**`、`server/src/main/resources/application.yml`、`db/02_view.sql`、`db/04_seed_base.sql`、`db/05_seed_review.sql`、`db/06_grant.sql`、`db/99_demo_reset.sql`、`python/prepare_dataset.py`、`python/evaluate.py` |
| 你不碰 | `db/01_ddl.sql`、`db/03_plsql.sql`、`python/train_yolo.py`、`python/export_onnx.py`、`server/.../visual/**`、`detect/**`、`proc/**`、`mapper/detect/**` |
| 工作量说明 | 经再平衡（2026-12-26）：从甲接回 `db/04_seed_base.sql`、`db/99_demo_reset.sql`、`python/prepare_dataset.py`、`python/evaluate.py`（见 §0.1）。你的数据库设计职责 = **视图 + 查询 SQL + 基础种子 + 复核种子 + 重置脚本**，与甲的**表结构 + PL/SQL** 互补 |
| 必须与甲对齐 | 表/视图列名、`ProcDao` 4 个方法、`/api/detect/**`、`RawBox` JSON 字段、`/api/review/submit` 调 `ProcDao.submitReview` |

---

## 2. 冻结契约（不可改；只允许新增）

### 2.1 运行环境

| 组件 | 版本/约定 |
|---|---|
| JDK | 21 |
| Spring Boot | 3.3.x（内嵌 Tomcat） |
| JavaFX | 21 LTS（`javafx-controls`、`javafx-web`；Maven 依赖带 `win` classifier） |
| 构建 | Maven 3.9+，多模块：父 POM + `server` + `desktop` |
| 前端 | 原生 HTML5 + CSS3 + ES2017 JavaScript，**无框架、无 npm、无打包器**；不使用 Thymeleaf |
| 数据库 | Oracle 26ai Free（FREEPDB1），schema `INSULATOR_APP` |
| 数据目录 | `app.file-root`，默认 `${user.home}/insulator-data` |

### 2.2 数据库表契约（10 表，甲建；你只读列名）

| 表 | 关键列 |
|---|---|
| `APP_USER` | `user_id, username, password_hash, display_name, role_code(ADMIN/INSPECTOR/REVIEWER), status(ACTIVE/DISABLED/LOCKED), created_at, last_login_at` |
| `POWER_LINE` | `line_id, line_code, line_name, voltage_level, start_station, end_station, status(ACTIVE/DISABLED)` |
| `INSPECTION_TASK` | `task_id, task_code, line_id, owner_id, task_type(ROUTINE/SPECIAL/FAULT), planned_date, task_state(DRAFT/OPEN/DETECTING/REVIEWING/ARCHIVED), created_at, archived_at` |
| `INSPECTION_IMAGE` | `image_id, task_id, file_key, thumb_key, sha256, pixel_width, pixel_height, file_size, captured_at, weather_code, quality_flag(OK/BLUR/OVEREXPOSED/DECODE_FAIL), uploaded_at`；UK(`task_id`,`sha256`) |
| `MODEL_VERSION` | `model_id, model_code, model_version, model_kind(DET), input_size, weight_sha256, map50, is_active(Y/N), registered_at` |
| `DETECTION_RUN` | `run_id, image_id, run_no, model_id, score_threshold, run_state(PENDING/RUNNING/SUCCESS/FAILED/CANCELLED), result_source(ONLINE/OFFLINE_IMPORT), started_at, finished_at, elapsed_ms, retry_cnt, error_msg` |
| `DETECTION_BOX` | `box_id, run_id, parent_box_id, class_code, score, x1, y1, x2, y2, est_shed_cnt` |
| `IMAGE_REVIEW` | `review_id, run_id, reviewer_id, verdict(PRESENT/ABSENT/UNREADABLE), note_text, submitted_at`；UK(`run_id`) |
| `REVIEW_ITEM` | `item_id, review_id, box_id, decision(KEEP/REJECT/ADJUST/ADD), x1, y1, x2, y2, reason_code` |
| `AUDIT_EVENT` | `event_id, actor_id, event_type, target_type, target_id, occurred_at, detail_json` |

### 2.3 视图契约（**你写 `db/02_view.sql`**，甲与你的 Mapper 共用）

必须实现以下 5 个视图，列名不得改：

| 视图 | 定义口径 | 关键列 |
|---|---|---|
| `V_CURRENT_RUN` | 每图 `run_no` 最大的 `SUCCESS` 轮次 | `run_id, image_id, run_no, model_id, result_source` |
| `V_REVIEW_QUEUE` | 当前成功轮次 LEFT JOIN 正式复核，未复核且任务状态 `DETECTING/REVIEWING` | `run_id, image_id, task_id, line_id, captured_at, weather_code, quality_flag, candidate_cnt` |
| `V_IMAGE_FILTER` | 图像 + 任务 + 线路 + 复核状态；未复核输出 `PENDING` | `image_id, task_id, line_id, line_name, captured_at, weather_code, quality_flag, file_key, thumb_key, review_status, verdict, reviewer_id, submitted_at` |
| `V_REVIEW_RESULT` | 当前轮次 LEFT JOIN 复核 + 明细聚合，未复核图也在结果中 | `image_id, task_id, line_id, line_name, captured_at, weather_code, quality_flag, run_id, review_id, reviewer_id, review_status, verdict, note_text, submitted_at, keep_cnt, reject_cnt, adjust_cnt, add_cnt` |
| `V_TASK_PROGRESS` | 任务维度：图数/已检/已复核/待复核/完成率 | `task_id, task_code, line_id, line_name, planned_date, task_state, image_cnt, detected_cnt, reviewed_cnt, pending_cnt, completion_rate` |

### 2.4 Java 接口（冻结）

```java
// 甲实现、乙调用
public interface ProcDao {
    long startRun(long imageId, long modelId, double scoreThreshold);
    void finishRun(long runId, String boxesJson);
    long submitReview(long runId, long reviewerId, String verdict, String itemsJson, String note);
    String isArchivable(long taskId);
}
// 说明：submitReview 对应 PL/SQL 过程 P_SUBMIT_REVIEW(p_run_id, p_reviewer_id, p_verdict, p_items_json CLOB, p_note, p_review_id OUT NUMBER)
// —— 5 个 IN + 1 个 OUT，返回值即 OUT 的 review_id；重复提交由过程抛 -20004（BizException），不会返回旧 id。
```

```java
// 甲实现、甲调用；乙只需知道配置项
public interface VisualEngine {
    String code(); // "offline" | "onnx:yolo26n-v1"
    List<RawBox> detect(java.nio.file.Path imagePath, DetectParams p) throws VisualException;
}
public record DetectParams(long imageId, String modelCode, int inputSize, double scoreThreshold, double iouThreshold) {}
public record RawBox(String classCode, double score, int x1, int y1, int x2, int y2, Integer estShedCnt) {}
```

```java
// 乙提供、全项目使用
public record Result<T>(int code, String msg, T data) {
    public static <T> Result<T> ok(T d) { return new Result<>(0, "ok", d); }
    public static <T> Result<T> ok() { return new Result<>(0, "ok", null); }
    public static <T> Result<T> fail(int c, String m) { return new Result<>(c, m, null); }
}
public class BizException extends RuntimeException {
    private final int code;
    public BizException(int code, String msg) { super(msg); this.code = code; }
    public int getCode() { return code; }
}
```

### 2.5 `window.insulatorBridge` 契约（乙实现）

| 方法 | 入参 | 返回 | 用途 |
|---|---|---|---|
| `saveFile(suggestedName, base64Content)` | 字符串、Base64 | 保存绝对路径；取消 `""` | CSV 导出 |
| `chooseImages()` | — | `[{"name":"a.jpg","size":123,"token":"一次性票据"}]` 的 JSON 字符串；取消 `[]` | 可选选图 |
| `openDataDir()` | — | 数据目录绝对路径 | 打开数据目录 |
| `appInfo()` | — | `{"version":"1.0","dataRoot":"...","engine":"onnx|offline"}` | 关于/状态栏 |
| `closeApp()` | — | `""` | 退出 |

> JS 调用必须写 `if (window.insulatorBridge) { ... } else { fallback }`，保证浏览器调试也能跑。

### 2.6 统一响应与错误码

- 成功：`{"code":0,"msg":"ok","data":...}`；业务失败：HTTP 200 + `{"code":-20004,"msg":"该轮次已提交过复核","data":null}`。
- 未登录：HTTP 401 + `code=401`；无权限：HTTP 403 + `code=403`；参数错误 `400`；系统异常 `500`。
- 错误码：`-20001` 无复核权限、`-20002` 轮次状态非法、`-20003` 已被新轮次取代、`-20004` 已提交复核、`-20005` 候选框未处理/重复、`-20006` 引用非本轮框、`-20007` 人工框坐标非法、`-20008` 图级结论与明细矛盾、`-20009` 已归档只读、`-20010` 轮次非 RUNNING、`-20020` 非法状态迁移。

---

## 3. 环境与命令

```bash
mvn -v
mvn -pl server -am test
mvn -pl desktop -am install -DskipTests && mvn -f desktop/pom.xml javafx:run        # 弹出桌面窗口
mvn -pl desktop -am package           # 打包 jar
sqlplus INSULATOR_APP@//localhost:1521/FREEPDB1
@db/02_view.sql
@db/05_seed_review.sql
```

---

## 4. 文件所有权

| 路径 | 归属 | 说明 |
|---|---|---|
| `pom.xml`（父）、`server/pom.xml`、`desktop/pom.xml` | 乙 | 依赖一次性配齐 |
| `desktop/src/main/java/com/insulator/desktop/**` | 乙 | `DesktopLauncher`、`MainWindow`、`DesktopBridge` |
| `server/src/main/resources/static/app/**` | 乙 | 全部页面、CSS、JS |
| `server/.../common/**` | 乙 | `Result`、`ErrorCode`、`BizException`、`GlobalExceptionHandler`、`FileStore`、`Constants` |
| `server/.../config/**`、`security/**` | 乙 | 拦截器、密码工具、会话 |
| `server/.../line/**`、`task/**`、`image/**`、`review/**`、`query/**`、`audit/**`、`web/**` | 乙 | 业务 Controller/Service/Mapper |
| `server/src/main/resources/mapper/{line,task,image,review,query,audit}/**` | 乙 | MyBatis XML |
| `server/src/main/resources/application.yml` | 乙 | 配置唯一出口 |
| `db/02_view.sql`、`db/04_seed_base.sql`、`db/05_seed_review.sql`、`db/06_grant.sql`、`db/99_demo_reset.sql` | 乙 | 数据库视图、基础种子、走流程复核种子、授权示例、演示重置 |
| `db/01_ddl.sql`、`db/03_plsql.sql` | 甲 | 只读（表结构、PL/SQL 过程/函数/触发器） |
| `python/prepare_dataset.py`、`python/evaluate.py` | 乙 | 数据集划分、评估 |
| `python/train_yolo.py`、`python/export_onnx.py`、`visual/**`、`detect/**`、`proc/**`、`mapper/detect/**` | 甲 | 只读 |

---

## 5. 数据库设计任务（乙负责部分）

> 你同样承担数据库设计：**视图口径、查询 SQL、索引使用验证、基础种子数据、走过程生成复核种子数据、演示重置**。所有 SQL 落在 `db/`，不要只写在 Mapper 里。

### 5.1 `db/02_view.sql`（5 视图，精确 SQL）

```sql
SET DEFINE OFF;
ALTER SESSION SET CURRENT_SCHEMA = INSULATOR_APP;

CREATE OR REPLACE VIEW v_current_run AS
SELECT run_id, image_id, run_no, model_id, result_source
FROM (
    SELECT r.run_id, r.image_id, r.run_no, r.model_id, r.result_source,
           ROW_NUMBER() OVER (PARTITION BY r.image_id ORDER BY r.run_no DESC) AS rn
    FROM detection_run r
    WHERE r.run_state = 'SUCCESS'
)
WHERE rn = 1;

CREATE OR REPLACE VIEW v_review_queue AS
SELECT c.run_id, i.image_id, i.task_id, t.line_id,
       i.captured_at, i.weather_code, i.quality_flag,
       NVL(b.cand_cnt, 0) AS candidate_cnt
FROM v_current_run c
JOIN inspection_image i ON i.image_id = c.image_id
JOIN inspection_task  t ON t.task_id  = i.task_id
LEFT JOIN image_review v ON v.run_id = c.run_id
LEFT JOIN (SELECT run_id, COUNT(*) cand_cnt FROM detection_box GROUP BY run_id) b
       ON b.run_id = c.run_id
WHERE v.review_id IS NULL
  AND t.task_state IN ('DETECTING','REVIEWING');

CREATE OR REPLACE VIEW v_image_filter AS
SELECT i.image_id, i.task_id, t.line_id, l.line_name,
       i.captured_at, i.weather_code, i.quality_flag, i.file_key, i.thumb_key,
       NVL(v.verdict, 'PENDING') AS review_status,
       v.verdict, v.reviewer_id, v.submitted_at
FROM inspection_image i
JOIN inspection_task t ON t.task_id = i.task_id
JOIN power_line      l ON l.line_id = t.line_id
LEFT JOIN v_current_run c ON c.image_id = i.image_id
LEFT JOIN image_review  v ON v.run_id   = c.run_id;

CREATE OR REPLACE VIEW v_review_result AS
SELECT i.image_id, i.task_id, t.line_id, l.line_name,
       i.captured_at, i.weather_code, i.quality_flag,
       c.run_id, v.review_id, v.reviewer_id,
       NVL(v.verdict, 'PENDING') AS review_status,
       v.verdict, v.note_text, v.submitted_at,
       NVL(x.keep_cnt, 0)   AS keep_cnt,
       NVL(x.reject_cnt, 0) AS reject_cnt,
       NVL(x.adjust_cnt, 0) AS adjust_cnt,
       NVL(x.add_cnt, 0)    AS add_cnt
FROM inspection_image i
JOIN inspection_task t ON t.task_id = i.task_id
JOIN power_line      l ON l.line_id = t.line_id
LEFT JOIN v_current_run c ON c.image_id = i.image_id
LEFT JOIN image_review  v ON v.run_id   = c.run_id
LEFT JOIN (
    SELECT review_id,
           SUM(CASE WHEN decision = 'KEEP'   THEN 1 ELSE 0 END) AS keep_cnt,
           SUM(CASE WHEN decision = 'REJECT' THEN 1 ELSE 0 END) AS reject_cnt,
           SUM(CASE WHEN decision = 'ADJUST' THEN 1 ELSE 0 END) AS adjust_cnt,
           SUM(CASE WHEN decision = 'ADD'    THEN 1 ELSE 0 END) AS add_cnt
    FROM review_item GROUP BY review_id
) x ON x.review_id = v.review_id;

CREATE OR REPLACE VIEW v_task_progress AS
SELECT t.task_id, t.task_code, t.line_id, l.line_name,
       t.planned_date, t.task_state,
       COUNT(i.image_id) AS image_cnt,
       COUNT(c.run_id)   AS detected_cnt,
       COUNT(v.review_id) AS reviewed_cnt,
       COUNT(CASE WHEN c.run_id IS NOT NULL AND v.review_id IS NULL THEN 1 END) AS pending_cnt,
       CASE WHEN COUNT(i.image_id) = 0 THEN 0
            ELSE ROUND(COUNT(v.review_id) / COUNT(i.image_id), 4) END AS completion_rate
FROM inspection_task t
JOIN power_line l ON l.line_id = t.line_id
LEFT JOIN inspection_image i ON i.task_id = t.task_id
LEFT JOIN v_current_run c ON c.image_id = i.image_id
LEFT JOIN image_review v ON v.run_id = c.run_id
GROUP BY t.task_id, t.task_code, t.line_id, l.line_name, t.planned_date, t.task_state;
```

**自检**：`SELECT * FROM v_review_result WHERE review_status='PENDING'` 必须能查到未复核图（不能写成 `verdict='PENDING'`，NULL 不参与等值比较）。

### 5.2 查询 SQL 设计（`query` 模块与说明书素材）

- 四条件组合查询统一走 `V_REVIEW_RESULT`（或 `V_IMAGE_FILTER`），**日期左闭右开**：
  `captured_at >= :startTs AND captured_at < :endTsExclusive`，其中 `endTsExclusive = endDate.plusDays(1).atStartOfDay()`。
- `reviewStatus` 对应 `review_status = :reviewStatus`，可选值 `PENDING/PRESENT/ABSENT/UNREADABLE`。
- `lineId`、`weather` 为空时不拼该条件（MyBatis `<if test="lineId != null">`）。
- 排序 `ORDER BY captured_at DESC, image_id DESC`；分页用 `OFFSET :offset ROWS FETCH NEXT :size ROWS ONLY`。
- 用同一组绑定参数记录 SQL、数据规模、执行计划和耗时；说明索引扫描或全表扫描的原因，小表选择全表扫描也应保留实测计划。
- 组合查询测试数据：至少覆盖 3 条线路、7 天日期、4 种 reviewStatus、3 种天气，保证现场筛选有结果也有空结果。

### 5.3 `db/05_seed_review.sql`（走 `P_SUBMIT_REVIEW` 生成复核数据）

目标：`IMAGE_REVIEW` 目标 40 行（验收下限 ≥20）、`REVIEW_ITEM` 目标 70 行（验收下限 ≥20）、`AUDIT_EVENT` 由触发器自动产生。

- 匿名块处理固定的 40 个演示轮次，首次执行时均须在 `V_REVIEW_QUEUE`。为每条：
  1. 读取该 run 的 `DETECTION_BOX`（`box_id, x1, y1, x2, y2`）；
  2. 构造 items：每个框随机 `KEEP`（多数）或 `REJECT`（少数）；`verdict` 按有效框数量选 `PRESENT`（有效框≥1）或 `ABSENT`（全部驳回）；可选 1 条 `UNREADABLE`（`note` 非空且 items 为空——按已冻结的 `P_SUBMIT_REVIEW` 规则：UNREADABLE 不要求覆盖候选框）；
  3. 用 `JSON_OBJECT` / `JSON_ARRAYAGG` 以 `RETURNING CLOB` 拼 `items_json`，零行时传合法空数组 `[]`（字段 `boxId,decision,x1,y1,x2,y2,reasonCode`），调用 `p_submit_review(run_id, reviewer_id, verdict, items_json, note, v_review_id)`（过程 5 IN + 1 OUT，见甲分工书 §5.3）；
  4. 复核人从 `APP_USER` 取 `role_code='REVIEWER' AND status='ACTIVE'` 的任一 `user_id`。
- 匿名块在某条复核失败时输出 run_id 并重新抛出，由调用脚本统一回滚；单独执行时启用 `WHENEVER SQLERROR EXIT FAILURE ROLLBACK`。
- 以确定的演示图像业务键和轮次号选取 40 条，已复核的跳过，至少保留一张待复核图供现场操作。复跑计数应相同。
- 运行前 `SET SERVEROUTPUT ON`；执行后验证 `SELECT COUNT(*) FROM image_review` ≥20 且 `audit_event` 有 `REVIEW_SUBMIT` 行。

### 5.4 `db/04_seed_base.sql` 与 `db/99_demo_reset.sql`（本次从甲划入）

#### `db/04_seed_base.sql` 和最终验收数据规模

| 表 | 行数 | 要求 |
|---|---|---|
| `APP_USER` | 21 | 至少 1 个 `admin`、2 个 `inspector`、2 个 `reviewer`；其余普通用户；密码统一 `<自设测试口令>`，哈希用你的 `PasswordUtil` 生成（**必须能被 `/api/auth/login` 校验通过**）；`status` 含 1 个 `DISABLED`、1 个 `LOCKED` 用于异常演示 |
| `POWER_LINE` | 20 | `line_code` 唯一；至少 1 条 `DISABLED` |
| `INSPECTION_TASK` | 24 | 覆盖 `DRAFT/OPEN/DETECTING/REVIEWING/ARCHIVED` 五种状态；至少 3 条 `DETECTING` 或 `REVIEWING`（供 `05_seed_review` 消费） |
| `INSPECTION_IMAGE` | 60 | `file_key`、`thumb_key` 非空且路径风格与 `FileStore` 一致；由实际落盘图片计算 `sha256`（64 位小写十六进制）；尺寸/大小/天气/质量各值都有覆盖；`captured_at` 分布在近 7 天 |
| `MODEL_VERSION` | ≥20（D5 补齐） | 从甲的导出清单按版本键登记真实 ONNX；文件哈希须匹配，未评估时 `map50=NULL`。D2 先使用已有真实版本。 |
| `DETECTION_RUN` | 80 | 覆盖 `PENDING/RUNNING/SUCCESS/FAILED/CANCELLED`；`SUCCESS` 占多数且每图 `run_no` 连续；至少 10 张图**无** SUCCESS 轮次（进检测队列）；`result_source` 含 `ONLINE`/`OFFLINE_IMPORT` |
| `DETECTION_BOX` | 120 | 只挂在 `SUCCESS` 轮次；坐标在原图 `pixel_width/height` 内且 `x1<x2,y1<y2`；`score` 0~1；`class_code='STRING'`；部分 `est_shed_cnt` 非空 |
| `AUDIT_EVENT` | 最终目标 44 | 40 次复核提交由触发器写入，其余 4 条由实际操作产生或明确标注为演示事件；随机造数与实测分开。 |

> 最终验收登记至少 20 个不同的真实 ONNX 产物。甲在同一次单类训练中按 epoch 保存检查点（例如每 2 个 epoch 保存一次），逐个导出，记录版本、epoch、文件路径及实际 SHA-256，按哈希去重。只启用已在 Java 验证的部署版本；未测版本的 `map50` 留 NULL。D2 可先用 D0 实际导出的预训练版本关联离线演示数据，D5 用甲的清单幂等补齐，D6 按库内实数验收。

- `IMAGE_REVIEW` 与 `REVIEW_ITEM` **不要硬插**，由 `05_seed_review.sql` 调 `P_SUBMIT_REVIEW` 生成。
- 固定种子和业务键，以 `MERGE` 或存在性检查加载指定演示记录。全量清理由 `99_demo_reset.sql` 在独立演示库执行。
- 日期以 `SYSTIMESTAMP - NUMTODSINTERVAL(n,'DAY')` 生成，保证"查询近 7 天"有数据；组合查询要覆盖 至少 3 条线路、7 个不同日期、4 种 `review_status`、3 种天气；逐维覆盖，另选一个有结果和一个无结果的四条件组合。
- **不要硬编码自增 ID**：用 `SELECT user_id INTO ... FROM app_user WHERE username='...'` 或 `INSERT ... RETURNING` 取 ID，避免 IDENTITY 起始值不同导致外键错位。
- 写入顺序遵循架构 §4.4 建表顺序；`APP_USER.password_hash` 可先用 `PasswordUtil` 跑一个小 main 生成 21 个哈希再贴进脚本（或同哈希复用）。
- 正式验收在 `04`、`05` 和模型版本登记完成后执行 §5.6 的十表计数。D2 的阶段截图只记录当时已有数据。

#### `db/99_demo_reset.sql` 目标

- 按外键逆序清空：`REVIEW_ITEM` → `IMAGE_REVIEW` → `DETECTION_BOX` → `DETECTION_RUN` → `INSPECTION_IMAGE` → `INSPECTION_TASK` → `POWER_LINE` → `AUDIT_EVENT` → `APP_USER`（用 `DELETE`，不用 `TRUNCATE`；两个触发器只对 INSERT/UPDATE 生效，DELETE 不触发）。 保留模型版本与权重清单，重置前暂停调度和写入；只在演示库操作。
- 重置由 SQL*Plus 使用 `@@04_seed_base.sql`、`@@05_seed_review.sql` 相对当前脚本调用；子脚本沿用外层事务，校验通过后统一提交，异常回滚并报告。
- 目标 30 秒内完成；`audit_seq` 不必重置（不复用已用 `event_id` 即可）。
- 验收：reset 后 `SELECT COUNT(*) FROM image_review` ≥20、`v_review_queue` 非空、桌面端登录与复核队列可用。

### 5.5 `db/06_grant.sql`（答辩讲解用，不接入应用）

按架构 §5.5 写 `rl_inspector/rl_reviewer/rl_admin` 角色与 `app_runtime` 授权示例；**不修改 `application.yml` 连接账号**（课设单账号）。

### 5.6 数据库设计自检

```sql
-- 5 视图可查、无编译错误
SELECT object_name, status FROM user_objects WHERE object_type='VIEW';
-- 未复核查询
SELECT COUNT(*) FROM v_review_result WHERE review_status='PENDING';
-- 任务进度
SELECT task_id, image_cnt, detected_cnt, reviewed_cnt, pending_cnt, completion_rate FROM v_task_progress WHERE ROWNUM<=5;
-- 正式验收：十张表逐表不少于 20 行。
SELECT 'APP_USER' t, COUNT(*) c FROM app_user UNION ALL SELECT 'POWER_LINE', COUNT(*) FROM power_line UNION ALL
SELECT 'INSPECTION_TASK', COUNT(*) FROM inspection_task UNION ALL SELECT 'INSPECTION_IMAGE', COUNT(*) FROM inspection_image UNION ALL
SELECT 'MODEL_VERSION', COUNT(*) FROM model_version UNION ALL SELECT 'DETECTION_RUN', COUNT(*) FROM detection_run UNION ALL
SELECT 'DETECTION_BOX', COUNT(*) FROM detection_box UNION ALL SELECT 'IMAGE_REVIEW', COUNT(*) FROM image_review UNION ALL
SELECT 'REVIEW_ITEM', COUNT(*) FROM review_item UNION ALL SELECT 'AUDIT_EVENT', COUNT(*) FROM audit_event;
```

### 5.7 Python 数据准备与评估脚本（本次从甲划入）

> 两个脚本都在 `python/`，由你维护；训练与 ONNX 导出（`train_yolo.py`、`export_onnx.py`）仍归甲。环境：Python 3.11+、`ultralytics`（支持 YOLO26）、`torch`、`onnx`、`opencv-python`。

#### `python/prepare_dataset.py`

**数据集：CPLID（Chinese Power Line Insulator Dataset）**
- 项目地址：`https://github.com/InsulatorData/InsulatorDataSet`
- 免费 ZIP 直链：`https://github.com/InsulatorData/InsulatorDataSet/archive/refs/heads/master.zip`（下载解压到 `data/cplid/`，不入库）
- 用途：**单类整串绝缘子检测**。目录与标签来源：

| 目录 | 数量 | 用哪些标注 |
|---|---|---|
| `Normal_Insulators/` | 600 张无人机实拍正常图 | `Normal_Insulators/labels`（VOC XML） |
| `Defective_Insulators/` | 248 张合成缺陷图 | **只用** `Defective_Insulators/labels/insulator`（VOC XML，整串框） |

- `Defective_Insulators/labels/defect` 标注的是**局部缺陷**，**必须排除在整串训练标签之外**（不要读这个目录，也不要把其中的框合并进来）。
- 转换：VOC XML `<bndbox>`（xmin,ymin,xmax,ymax，1-based 像素）→ YOLO 归一化 `class cx cy w h`；类别名统一 `insulator_string`，`nc=1`。转换后过滤 `w<=0` 或 `h<=0` 的坏框并计数记录。

**划分规则（不得按图随机切）**
- CPLID **尚未确认每张图都有可靠杆塔号**，不要假装按杆塔分组。
- 有可信编号时：按杆塔分组。
- 缺编号时依据可核实的同场景、拍摄批次或同源背景分组。合成图只有能核实来源时才填写 `source_image` 并与来源同组；无法排除与验证/测试图同源时，先从正式训练和计分数据剔除，仍可用于界面演示。
- 分组依据必须写进 `manifest.json`：`source_file, group_id, group_basis (tower|scene|burst|synthetic_source), source_image, sha256, split, box_count`；写 README 的"数据划分"小节说明哪些图缺编号、依据是什么。
- 按组划分 train/val/test（约 7:2:1），**同一组不得跨 split**（防同源样本泄漏）；随机种子固定 `20261226`。

**输出**
- `python/dataset/{images,labels}/{train,val,test}` + `python/dataset/data.yaml` + `python/dataset/manifest.json`。
- `data.yaml`：`path` 用相对路径；`train/val/test` 指向 `images/...`；`nc: 1`；`names: ['insulator_string']`（与 `RawBox.classCode='STRING'` 的映射写进 README：训练类别名 `insulator_string` ↔ 业务 `class_code='STRING'`）。
- 打印各 split 的图片数/框数；自检：`train ∩ val ∩ test = ∅`（按 `group_id`），`labels/defect` 没有任何框进入数据集。
- 交付时间：D3 下午产出 `data.yaml`，通知甲在 D4 启动训练。

#### `python/evaluate.py`

- 输入：甲训练产出的权重 `best.pt`（或导出的 ONNX）；数据集 `data.yaml` 的 val/test。指标是**真实训练结果**（与种子里 `map50` 占位值区分）。
- 输出 `metrics.json` 和 `metrics.md`。验证集选模型，固定后仅在留出测试集报告最终结果。mAP@0.5 按置信度排序的 PR 曲线计算，保留低分候选；线上工作点 P/R 与零候选率按 `conf=0.25`、NMS IoU=0.45 分别计算。CPU 耗时报答辩机 Java 实测并注明测量范围。
- 把 `mAP@0.5` 回填 `MODEL_VERSION.map50`（`UPDATE model_version SET map50=... WHERE model_code=... AND model_version=...`），并交给说明书测试章节。
- 若指标不理想：如实记录，**不要编造数字**；线上可保留 `visual.engine=offline`，在说明书说明。
- 交付时间：D5 甲导出 ONNX 后运行并回填。

---

## 6. 桌面外壳（`desktop` 模块）

### 6.1 父 POM 与模块

父 `pom.xml`：`packaging=pom`，`<modules><module>server</module><module>desktop</module></modules>`，统一 `java.version=21`、`spring-boot.version=3.3.x`、`javafx.version=21.0.x`。

`server/pom.xml` 关键依赖：`spring-boot-starter-web`、`spring-boot-starter-jdbc`、`spring-boot-starter-validation`、`mybatis-spring-boot-starter 3.0.x`、`ojdbc11 23.x`、`onnxruntime 1.19.x`、`metadata-extractor 2.19.0`、`thumbnailator 0.4.20`、`spring-security-crypto`（BCrypt）、`spring-boot-starter-test`。**不要引入 thymeleaf**。 `server` 主产物为普通依赖 jar；可执行 Boot jar 如需生成，使用单独 classifier。

`desktop/pom.xml`：依赖 `server`（同版本）、`org.openjfx:javafx-controls:21.0.x`、`org.openjfx:javafx-web:21.0.x`；配置 `javafx-maven-plugin`（mainClass=`com.insulator.desktop.DesktopLauncher`）。 打包时用普通 main 包装类 `DesktopMain` 转调 `DesktopLauncher.main(args)`，分发目录包含桌面 jar、server、运行依赖及 Windows JavaFX 原生库，并在主 jar 的 manifest 列明相对 Class-Path。

### 6.2 `DesktopLauncher`（必须按此生命周期）

```java
public class DesktopLauncher extends Application {
    private static ConfigurableApplicationContext ctx;
    private DesktopBridge bridge;

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        ctx = new SpringApplicationBuilder(InsulatorApplication.class)
                .headless(false).run(args);
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        int port = ((WebServerApplicationContext) ctx).getWebServer().getPort();
        WebView webView = new WebView();
        WebEngine engine = webView.getEngine();
        engine.setJavaScriptEnabled(true);
        bridge = new DesktopBridge(stage, ctx);
        engine.getLoadWorker().stateProperty().addListener((obs, old, st) -> {
            if (st == Worker.State.SUCCEEDED && isAppPage(engine.getLocation(), port)) {
                JSObject win = (JSObject) engine.executeScript("window");
                win.setMember("insulatorBridge", bridge);
            }
        });
        engine.load("http://127.0.0.1:" + port + "/app/index.html");
        stage.setTitle("绝缘子巡检图像检测与复核管理系统 V1.0");
        stage.setScene(new Scene(webView, 1440, 900));
        stage.setMinWidth(1280);
        stage.setMinHeight(800);
        stage.setOnCloseRequest(e -> { ctx.close(); Platform.exit(); });
        stage.show();
    }
}
```

- 启动后 Spring Boot 必须只监听 `127.0.0.1`、`server.port=0`（随机端口）；页面一律用相对路径 `/api/...`。
- `isAppPage` 按 URI 的 scheme、host、port 和规范化路径逐项匹配 `http://127.0.0.1:{实际端口}/app/`，禁止外部页面获得桥。`stage` 生命周期内持有 `bridge` 强引用；页面切换后重新注入同一实例。
- `InsulatorApplication` 放在 `com.insulator` 包，`@SpringBootApplication` + `@MapperScan(basePackages="com.insulator", annotationClass=org.apache.ibatis.annotations.Mapper.class)`；**不要**在桌面端启动时打印大量日志到控制台（可设 `logging.level.root=WARN`）。 各 Mapper 接口标注 `@Mapper`；启动类开启 `@EnableScheduling`。
- 可选单实例：`FileLock` 锁 `%LOCALAPPDATA%/insulator-review/app.lock`。

### 6.3 `DesktopBridge` 实现要点

```java
public class DesktopBridge {
    private final Stage stage; private final ConfigurableApplicationContext ctx;
    public String saveFile(String suggestedName, String base64Content) {
        FileChooser fc = new FileChooser();
        fc.setInitialFileName(sanitize(suggestedName));
        File f = fc.showSaveDialog(stage);
        if (f == null) return "";
        byte[] data = Base64.getDecoder().decode(base64Content);
        Files.write(f.toPath(), data);
        return f.getAbsolutePath();
    }
    public String openDataDir() { ... Files.createDirectories(root); Desktop.getDesktop().open(root.toFile()); ... }
    public String appInfo() { ... return "{\"version\":\"1.0\",\"dataRoot\":\"...\",\"engine\":\"...\"}"; }
    public String chooseImages() { /* FileChooser multiple, 为手选文件签发绑定当前会话的一次性票据，返回 JSON 数组字符串 */ }
    public String closeApp() { Platform.runLater(() -> { ctx.close(); Platform.exit(); }); return ""; }
}
```

> `Desktop.getDesktop().open()` 在 Windows 可用；若失败退化为返回路径字符串，前端提示"请手动打开"。`saveFile` 的 Base64 解码失败要捕获并返回空串/错误提示，不能把异常抛回 JS。

### 6.4 打包与兜底

- 开发：`mvn -pl desktop -am install -DskipTests && mvn -f desktop/pom.xml javafx:run`。
- 交付：`mvn -pl desktop -am package` 后用 `jpackage --type app-image --name InsulatorReview --input desktop/target/dist --main-jar desktop-1.0.0.jar --main-class com.insulator.desktop.DesktopMain`。
- 若 `jpackage` 失败，答辩用 `mvn -pl desktop -am install -DskipTests && mvn -f desktop/pom.xml javafx:run` 启动桌面窗口，不阻塞交付。

---

## 7. Spring Boot 应用层（乙）

### 7.1 包结构

```text
server/src/main/java/com/insulator/
├── InsulatorApplication.java
├── common/       Result, PageResult, ErrorCode, BizException, GlobalExceptionHandler, FileStore, Constants
├── config/       WebConfig, MyBatisConfig, JacksonConfig
├── security/     SessionUser, PasswordUtil, LoginInterceptor, RoleInterceptor, @RequireRole
├── line/         LineController, LineService, LineMapper
├── task/         TaskController, TaskService, TaskMapper
├── image/        UploadController, ImageService, ImageMapper
├── review/       ReviewController, ReviewService, ReviewMapper
├── query/        QueryController, QueryService, QueryMapper, CsvExporter
├── audit/        AuditController, AuditMapper
└── web/          HomeController（可选）
```

### 7.2 通用层

- `Result`、`BizException` 见 §2.4。
- `ErrorCode`：业务码到中文提示的映射表（见 §2.6）；`bizMsg(int ora)` 供甲调用。
- `GlobalExceptionHandler`（`@RestControllerAdvice`）：`BizException` → HTTP 200 + `Result.fail(code,msg)`；`MethodArgumentNotValidException`/`BindException` → `code=400`；`SQLException`/`DataAccessException` 解析 `ORA-00001` 为"数据重复"、其他为 `500`；日志记录异常栈但不返回给前端。
- `FileStore` 统一生成相对路径并验证解析后的真实路径位于数据根内。原图使用 `origin/{taskId}/{sha}.{ext}`，保留实际 JPG/PNG 类型；缩略图用 `thumb/{taskId}/{sha}.jpg`。同任务重复由数据库唯一键拦截，同一图片可用于不同任务。文件暂存后在持锁事务内发布，回滚清理本次新建文件。
- `Constants`：Session key `LOGIN_USER`、角色常量、状态常量、`DATE_FMT`、`TS_FMT`。
- `JacksonConfig`：`LocalDateTime` 序列化 `yyyy-MM-dd HH:mm:ss`，`LocalDate` `yyyy-MM-dd`；反序列化同格式。

### 7.3 安全与登录

- `PasswordUtil`：BCrypt（`org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder`），`hash(raw)`、`matches(raw, hash)`。**与甲确认种子密码哈希一致**（默认明文 `<自设测试口令>`）。
- `LoginInterceptor`：拦截 `/api/**`，放行 `/api/auth/login`；从 `HttpSession` 取 `LOGIN_USER`，无则返回 HTTP 401 + `Result.fail(401,"请先登录")`。
- `RoleInterceptor` / `@RequireRole({"ADMIN"})`：在 HandlerMethod 上读取注解，角色不匹配返回 HTTP 403 + `Result.fail(403,"无权限执行该操作")`。
- `WebConfig`：注册拦截器，`addPathPatterns("/api/**")`，排除 `/api/auth/login`；静态资源 `/app/**` 放行（默认）。
- `AuthController`：`POST /api/auth/login`（校验用户名/状态/密码，写 Session，更新 `last_login_at`，返回 `SessionUser`）、`GET /api/auth/me`、`POST /api/auth/logout`。登录失败统一提示"用户名或密码错误"；停用用户提示"账号已停用"。

### 7.4 业务模块要点（路径见架构 §7）

| 模块 | 关键实现 |
|---|---|
| 线路 `line` | 列表分页/关键字/状态；`save` 新增或更新（`lineId` 空为新增）；`toggle` 启停用；仅 ADMIN 可写 |
| 用户 `user` | 列表不返回 `password_hash`；`save` 新增时必须有密码并加密；`toggle` 停用/启用；仅 ADMIN |
| 任务 `task` | `create`：生成 `task_code`（如 `TK-yyyyMMdd-序号`），状态 `DRAFT`，`owner_id` 取当前用户；`open`：`DRAFT→OPEN`；`archive`（**乙只负责归档入口**，`OPEN→DETECTING→REVIEWING` 由甲的 `RunService`/调度器推进）：`@Transactional` 内先 `SELECT task_id FROM inspection_task WHERE task_id=? FOR UPDATE`（**与甲的发起检测共用同一把任务锁**）→ 调 `procDao.isArchivable(taskId)` → 返回 `Y` 才 `UPDATE inspection_task SET task_state='ARCHIVED', archived_at=SYSTIMESTAMP`（触发器只允许 `REVIEWING→ARCHIVED`）。归档服务在同一事务中写入 `TASK_ARCHIVE` 审计，`actor_id` 取当前 Session 用户，`target_type='INSPECTION_TASK'`、`target_id=task_id`、`event_id=audit_seq.NEXTVAL`。状态或审计写入失败则一起回滚；重复归档不新增审计。非 `Y` 抛 `BizException(400, 原因)`。注意 `DETECTING` 时 `isArchivable` 也会返回 `N:任务状态为DETECTING，不能归档`，等甲把任务推到 `REVIEWING` 再归档；`GET /api/task/{id}` 返回 `task`、`progress`（`V_TASK_PROGRESS`）、`images`（含 `imageId, fileKey, thumbKey, capturedAt, weatherCode, qualityFlag, currentRunId, runState, reviewed`，以及 `runs[]` 历史清单） |
| 上传 `image` | `POST /api/upload`：接收批次可选 `weatherCode`（页面下拉选取，缺省 UNKNOWN；按天气字典校验），遍历 `MultipartFile`：① 大小/扩展名检查；② 读取字节算 SHA256；③ 解码 `ImageIO.read` 失败 → `DECODE_FAIL` 拒绝并返回 `{fileName, ok:false, error:"无法解码"}`；④ 每文件事务锁任务行，归档则返回只读错误；查同任务 `sha256` 是否存在 → 存在返回"重复图片"；⑤ `FileStore.store` 原图 + `Thumbnailator` 512 缩略图；⑥ 读 EXIF `DateTimeOriginal`（`metadata-extractor`，无则用当前时间）与 `quality_flag`（可选：拉普拉斯方差 < 60 记 BLUR，但**不拒绝**，仅标记）；⑦ 插 `INSPECTION_IMAGE`，捕获 `ORA-00001` 转为"重复图片"；⑧ 返回 `{fileName, ok:true, imageId}`，失败清理本次新建文件。每个文件独立结果，不因一个失败回滚整批 |
| 复核 `review` | `GET /api/review/queue` 查 `V_REVIEW_QUEUE` 分页；`GET /api/review/{runId}` 查 run + image + line + boxes，组装 `ReviewContextVO`（架构 §7.5），若已复核返回 `reviewed:true`、`review`（含 reviewId、verdict、note、reviewerId、submittedAt、items[]），页面叠加历史修订并只读；`POST /api/review/submit`：从 Session 取 `reviewerId`，将 `items` 用 Jackson 序列化为 JSON 数组（字段 `boxId,decision,x1,y1,x2,y2,reasonCode`），调用 `procDao.submitReview(runId, reviewerId, verdict, itemsJson, note)`（过程 5 IN + 1 OUT，返回新 `review_id`），方法加 `@Transactional`，捕获 `BizException` 原样抛出（重复提交 → `-20004`，提示"该轮次已提交复核"）。**不要自己写 INSERT IMAGE_REVIEW/REVIEW_ITEM** |
| 查询 `query` | `GET /api/query/list` 查 `V_REVIEW_RESULT`（或 `V_IMAGE_FILTER`）四条件；`GET /api/query/export.csv`：同一 WHERE，不分页，输出 UTF-8 BOM + 中文表头，字段含逗号/引号/换行时用双引号转义；时间格式 `yyyy-MM-dd HH:mm:ss` |
| 模型 `model` | 列表/新增/启停用；新增记录 `weight_sha256`、`map50` 等；在同一事务串行切换启用版本（先锁模型版本表，停旧、启新）；无启用版本时禁止开始新轮次，在途轮次仍关联原 model_id；仅 ADMIN 写 |
| 审计 `audit` | 查 `AUDIT_EVENT` 分页，按 `occurred_at DESC`；仅 ADMIN |

### 7.5 文件与图片接口

- `GET /api/image/{id}/thumb`：从 `INSPECTION_IMAGE.thumb_key` 经 `FileStore.resolve` 读文件，返回 `image/jpeg`；不存在返回 404。
- `GET /api/image/{id}/origin`：同上读 `file_key`。 原图响应使用实际 MIME 类型。
- 返回时设置 `Cache-Control: max-age=3600`（可选）。

### 7.6 上传异常与提示

| 情况 | 返回 |
|---|---|
| 扩展名不是 jpg/jpeg/png | `ok:false, error:"仅支持 JPG/PNG"` |
| 超过大小限制 | 单文件 20MB、整请求 200MB。容器拒绝超限 multipart 时整个请求返回明确错误；已解析的文件分别返回业务校验结果。 |
| 同任务重复（SHA256） | `ok:false, error:"重复图片：该任务已上传过相同文件"` |
| 无法解码 | `ok:false, error:"图片损坏，无法解码"` |
| 正常 | `ok:true, imageId`；`quality_flag` 可为 `BLUR` 仍入库 |

---

## 8. 静态页面与 JS（`server/src/main/resources/static/app/`）

### 8.1 文件清单

```text
static/app/
├── index.html            登录
├── home.html             首页（任务进度摘要 + 待复核数）
├── lines.html            线路台账
├── users.html            用户管理
├── tasks.html            任务列表 + 建任务
├── task-detail.html      任务详情 + 天气选择与上传 + 检测进度 + 归档
├── review-queue.html     待复核队列
├── workbench.html        复核工作台（Canvas）
├── query.html            历史查询 + 导出
├── models.html           模型版本
├── audit.html            审计
├── css/app.css
└── js/
    ├── api.js            统一 fetch 封装、登录态检查、错误提示
    ├── ui.js             toast、分页条、表格渲染、日期格式化
    ├── upload.js         文件选择 + FormData 上传 + 结果表
    ├── canvas.js         坐标换算、缩放/平移、框渲染、命中测试
    ├── workbench.js      复核交互与提交
    └── query.js          查询表单 + CSV 保存（bridge）
```

### 8.2 前端通用约定

- 业务页面加载时调用 `api.me()` 校验会话；登录页可查询已有会话，401 时留在当前页显示表单。
- `api.js`：

```js
const api = {
  async request(method, url, body) {
    const opt = { method, headers: {}, credentials: 'same-origin' };
    if (body instanceof FormData) opt.body = body;
    else if (body !== undefined) { opt.headers['Content-Type'] = 'application/json'; opt.body = JSON.stringify(body); }
    const resp = await fetch(url, opt);
    if (resp.status === 401) { if (!location.pathname.endsWith('/index.html')) location.replace('index.html'); throw new Error('未登录'); }
    if (resp.status === 403) { ui.toast('无权限执行该操作'); throw new Error('403'); }
    const j = await resp.json();
    if (j.code !== 0) { ui.toast(j.msg || '操作失败'); throw new Error(j.msg); }
    return j.data;
  },
  get(url) { return this.request('GET', url); },
  post(url, body) { return this.request('POST', url, body); },
  upload(url, formData) { return this.request('POST', url, formData); }
};
```

- 所有接口路径写相对 `/api/...`，不写 `localhost:端口`。
- 前端只做体验层校验；范围/必填等最终由服务端与数据库校验。错误提示统一用 `ui.toast(j.msg)`。

### 8.3 复核工作台（最关键页面）

**页面布局**：顶部工具栏（图片信息、缩放比例、重置视图、上一张/下一张、提交按钮）；左侧/中央画布；右侧候选框列表 + 图级结论（PRESENT/ABSENT/UNREADABLE）+ 备注 + 操作提示（"拖动框可移动；拖 8 个手柄可改大小；在空白处按住拖动可补框"）。

**状态模型**：

```js
// 示例值三份文档统一：runId=101, imageId=12, taskId=3, boxId 5001/5002/5003（见架构 §7.4/§7.5）
const state = {
  runId: 101, image: null,         // {imageWidth, imageHeight, originUrl}
  boxes: [],                       // 来自 ReviewContextVO.boxes
  items: new Map(),                // key: boxId 或 'new-<n>' -> {boxId, decision, x1,y1,x2,y2, reasonCode}
  added: [],                       // 新增框列表 {tempId, x1,y1,x2,y2, reasonCode:'MISS'}
  selected: null,                  // 当前选中框
  view: { scale: 1, tx: 0, ty: 0 } // 画布变换
};
```

**坐标换算（`canvas.js` 必须只有这一处实现）**：

```js
// 原图坐标 → 画布 CSS 坐标
function toScreen(x, y, view) { return { x: x * view.scale + view.tx, y: y * view.scale + view.ty }; }
// 画布鼠标事件 → 原图坐标（整数）
function toImage(clientX, clientY, canvas, view) {
  const r = canvas.getBoundingClientRect();
  const x = (clientX - r.left - view.tx) / view.scale;
  const y = (clientY - r.top  - view.ty) / view.scale;
  return { x: Math.round(x), y: Math.round(y) };
}
```

- 画布尺寸随容器 `resize` 调整；考虑 `devicePixelRatio`：`canvas.width = cssW * dpr; canvas.height = cssH * dpr; ctx.setTransform(dpr,0,0,dpr,0,0)`。
- 初始视图：`scale = min(cssW / imgW, cssH / imgH)`，居中 `tx = (cssW - imgW*scale)/2`，`ty = (cssH - imgH*scale)/2`。
- 滚轮缩放以鼠标位置为中心：`newScale = clamp(scale * factor, fitScale*0.5, 8)`；`tx = mx - (mx - tx) * newScale / scale`（y 同理）。
- 平移使用空格键加拖动或“平移”工具；“补框”工具下在空白处拖动创建框。
- 渲染顺序：drawImage 原图 → 每个候选框：KEEP/未处理蓝色，REJECT 红色虚线，ADJUST 橙色，ADD 绿色；选中框加粗并画 8 个手柄；标签显示 `#boxId score`（和 `estShedCnt` 如"估计 26 片"）。
- 命中测试：先判断手柄（半径 6px），再判断框内；坐标比较用**画布坐标**避免误差。
- 交互：
  - 单击框 → 选中，右侧列表高亮；按 `K`/按钮"确认"→ decision=KEEP；`R`/按钮"驳回"→ REJECT；
  - 拖动框体 → 修改 `x1..y2`，decision 自动置 `ADJUST`（限制在原图范围内，`x1<x2` 最小 4px）；
  - 拖手柄 → 改对应边，保持 `x1<x2, y1<y2`；
  - 选择“补框”工具后在空白处拖动 → 生成临时框，松开后加入 `added`（decision=ADD，reasonCode='MISS'）；可选中后删除（删除只删临时框）；
  - 支持撤销（至少保留上一步，可选）。
- 提交前组装 `items`：`UNREADABLE` 有备注时直接提交空明细；`PRESENT/ABSENT` 每个候选框恰好一条：未操作过的默认按 KEEP？**不允许**——必须明确处理；若存在未处理候选框，提示"还有 n 个框未处理"并高亮，不发请求（服务端也会以 -20005 拒绝）。`added` 每项 `boxId:null, decision:'ADD'`。
- 图级结论联动：PRESENT 至少 1 个有效框（KEEP/ADJUST/ADD）；ABSENT 有效框必须为 0；UNREADABLE 需填写备注且 items 为空（按甲的过程约定提交）。
- 提交：`POST /api/review/submit`，body `{runId, verdict, note, items}`；成功后 `ui.toast('复核已提交')` 并加载下一张（`/api/review/queue` 取下一页/下一条）；失败按 `code` 显示中文提示（-20004 等）。
- 已复核的图进入工作台时 `reviewed:true`：只读展示，提交按钮禁用，提示"该轮次已提交复核"。

**Canvas 单测/自测**：写一个纯函数测试（可用浏览器控制台或 Node 不可用时的页面自检按钮）：随机生成 200 组原图坐标 → `toScreen` → `toImage`，误差 ≤1px；缩放到 200%、平移后仍成立。

### 8.4 其他页面要点

- `task-detail.html`：文件多选上传（`<input type=file multiple accept="image/*">`），显示每个文件结果（成功/失败原因）；"发起检测"按钮调 `POST /api/detect/start {taskId}`，响应 `{items:[{imageId, runId, runState}]}`；每 2 秒轮询 `GET /api/detect/status?taskId=`，响应 `{items:[{imageId, runId, runState, elapsedMs, errorMsg, candidateCnt}]}`，更新每张图状态（PENDING/RUNNING/SUCCESS/FAILED）；单图重跑调 `POST /api/detect/start {imageId}` 返回 `{imageId, runId, runState}`；"离线导入"可弹 JSON 文本框/文件选择调 `/api/detect/import`；"归档"调 `/api/task/{id}/archive`，失败展示 `msg` 原因。
- `review-queue.html`：分页列表，显示缩略图、线路、拍摄时间、天气、候选数；"开始复核"跳 `workbench.html?runId=...`。
- `query.html`：线路下拉（`/api/line/list`）、开始/结束日期（`<input type=date>`）、复核状态（全部/PENDING/PRESENT/ABSENT/UNREADABLE）、天气；查询调 `/api/query/list`；"导出 CSV" 调 `fetch('/api/query/export.csv?...')` → `arrayBuffer()` → 按字节分块编码 Base64（保留 BOM） → `window.insulatorBridge.saveFile(...)`；无 bridge 时用 `<a download>`。
- `models.html`：列表 + 新增（`modelCode, modelVersion, inputSize, weightSha256, map50, isActive`）+ 启停用。 启用前展示对应 ONNX 文件与哈希，甲的引擎按轮次再次验证。
- `audit.html`：审计列表（时间、操作人、事件类型、目标、详情 JSON 折叠展示）。
- `home.html`：调 `/api/task/list?size=5` 与 `/api/review/queue?size=1` 展示摘要卡片。

### 8.5 样式

- 深色侧边栏 + 浅色内容区；字体 `"Microsoft YaHei", "Segoe UI", sans-serif`；表格斑马纹、按钮主色 `#2563eb`；复核页深灰画布背景 `#1f2937`；toast 右上角 3 秒消失。
- 不引入外部 CDN（离线可用）：图标用 Unicode/内联 SVG。

---

## 9. 逐日计划（乙）

| 日 | 上午 | 下午 | 交付物 |
|---|---|---|---|
| **D0** | JDK/Maven/IDEA 环境；建父 POM + `server` + `desktop` 空模块 | 写 `Result`/`ErrorCode`/`BizException`/`GlobalExceptionHandler`/`FileStore`；`DesktopLauncher` 能弹出空窗口加载 `/app/index.html`；与甲冻结 `ProcDao`/`VisualEngine`/`RawBox` | 能启动的桌面空壳、契约文件 |
| **D1** | `application.yml`（`127.0.0.1`、`port=0`）；登录/拦截器/`@RequireRole`/`PasswordUtil`；`db/02_view.sql` 5 视图 | 线路台账、用户管理（API + 页面）；**桌面窗口内登录并管线路** | `02_view.sql`、登录/线路页截图 |
| **D2** | 任务模块（列表/建任务/open/详情/进度）；`task-detail` 页面 | 批量上传（SHA256/缩略图/EXIF/去重/中文错误）+ 图片列表；**`04_seed_base.sql`**（D2 基础数据，D5 补齐模型，覆盖 3 线路/7 天/多状态轮次）；**`05_seed_review.sql`**（调 `P_SUBMIT_REVIEW` 生成 ≥20 条复核） | 上传 3 张（正常/重复/损坏）截图、`04`/`05` 种子与计数截图 |
| **D3** | 复核队列页；`workbench.html` + `canvas.js` 坐标换算与渲染；`api.js`/`ui.js`/`app.css` | 叠框、选中、缩放/平移、右侧列表联动；**联调 A**：上传→检测→队列→画布出框；**`python/prepare_dataset.py`** 产出 `data.yaml` 交甲 | 画布对齐截图、坐标自测通过、`data.yaml` |
| **D4** | 复核交互：确认/驳回/改框（拖拽+手柄）/补框；图级结论与校验 | 提交调 `ProcDao.submitReview`，9 个复核错误码中文提示；**联调 B**：复核落库、重复提交、回滚 | 复核全流程截图、错误提示截图 |
| **D5** | 历史查询页（四条件）+ CSV 导出 + `insulatorBridge.saveFile`；模型/审计页 | 任务归档按钮（展示 `F_IS_ARCHIVABLE` 原因）；UI 统一与空态/加载态；**`python/evaluate.py`** 跑甲导出的权重/ONNX，回填 `map50` | 查询页、CSV 本地保存截图、`metrics.md` |
| **D6** | 修 bug；**`99_demo_reset.sql`**（30 秒恢复）并验证；桌面 `jpackage` 打包尝试；`mvn -pl desktop -am install -DskipTests && mvn -f desktop/pom.xml javafx:run` 全流程回归 | 12 条异常用例走查；与甲回归两遍 | 打包产物或兜底启动说明、reset 计时截图、回归记录 |
| **D7** | 说明书需求/界面/测试/安全章节素材 | PPT + 彩排两遍 | 说明书章节、PPT、录屏 |

---

## 10. 验收清单（乙）

- [ ] `mvn -pl desktop -am install -DskipTests && mvn -f desktop/pom.xml javafx:run` 弹出桌面窗口并加载登录页；不打开外部浏览器
- [ ] Spring Boot 只监听 `127.0.0.1` 随机端口（日志/`netstat` 可见）
- [ ] 登录成功/失败/停用用户提示正确；未登录访问 `/api/**` 返回 401；角色不符 403
- [ ] 线路/用户 CRUD 正常，用户列表不泄露 `password_hash`
- [ ] 批量上传：正常入库、重复被拦、损坏被拒、缩略图可显示；每文件独立结果
- [ ] 多框补录：打开一张检测成功、零候选的图，连续补两个框，以 `PRESENT` 提交；按返回的 `review_id` 核实落库两条 `ADD`，两条 `box_id` 都为 NULL。
- [ ] 归档联调：在 `REVIEWING` 任务中留一张已检测但未复核的图。第一次归档应显示未复核原因且状态仍为 `REVIEWING`；完成该图复核，确认任务非空、所有图的当前成功轮次均已复核且无 `PENDING/RUNNING` 后，再次归档应变为 `ARCHIVED`。
- [ ] 分别验证空任务、存在未检测成功的图、存在排队或运行中的轮次、任务仍为 `DETECTING` 时，归档入口显示 `F_IS_ARCHIVABLE` 返回的原因。
- [ ] 同时上传并归档。先上传则新图也必须复核；先归档则上传被拒。成功归档后用任务 ID 查到恰好一条本次 `TASK_ARCHIVE` 审计，失败或重复提交无新增事件。
- [ ] 归档与发起检测并发时不会互相穿：两者都对 `INSPECTION_TASK` 行 `FOR UPDATE` 加锁
- [ ] 复核队列含零候选图；工作台画布框与原图对齐（≤3px）；缩放/平移/改框/补框坐标正确
- [ ] 提交复核：确认/驳回/改框/补框各 1 个 → 成功；**同一张图补 2 个框**（两条 `box_id IS NULL` 的 ADD）→ 成功；漏处理 → -20005 中文提示；重复提交 → -20004 中文提示
- [ ] 巡检员账号 POST `/api/review/submit` → 403
- [ ] 查询四条件（含 `PENDING`、同一天日期范围）结果正确；CSV 用 Excel 打开无乱码，通过桌面桥保存到本地
- [ ] `db/02_view.sql` 可重复执行；`db/05_seed_review.sql` 生成 `IMAGE_REVIEW` ≥20 且 `AUDIT_EVENT` 有对应行
- [ ] 在演示库完成 `04`、`05` 和模型登记后，10 表各 ≥20、总计 ≥200，覆盖至少 3 条线路、7 天、5 种任务状态和 3 种天气。
- [ ] `db/99_demo_reset.sql` 30 秒内恢复，reset 后登录、队列、查询可用
- [ ] `python/prepare_dataset.py`：CPLID 转换正确（Normal `labels` + Defective `labels/insulator`，**排除 `labels/defect`**）；分组划分有依据（`manifest.json` 记录 `group_id/group_basis/source_image`），无同组跨 split；产出 `data.yaml`（`nc=1`, `insulator_string`）
- [ ] `python/evaluate.py` 输出 `metrics.json`/`metrics.md`，`MODEL_VERSION.map50` 已回填（真实训练指标，与种子占位值区分），数字非编造
- [ ] `window.insulatorBridge.saveFile` 在桌面端可用；无 bridge 时浏览器调试不报错

---

## 11. 交付与合并约定

1. 每日 21:00 前提交到分支 `feat/yi`，在 `dayN/` 放 `README.md` + 截图；合并到 `main` 打 tag `dayN`。
2. 你依赖甲的：`db/01_ddl.sql`（D1 上午前）、`db/03_plsql.sql`（D2 前）、`ProcDao` 实现（D3 前）、`/api/detect/**`（D3 前）、`RawBox` 字段（冻结）、训练权重/ONNX（D5 前，供 `evaluate.py`）。甲依赖你的：`04_seed_base.sql`（D2）、`data.yaml`（D3 下午）、`evaluate.py` 指标（D5）。甲未就绪时：用 `OfflineJsonEngine` + 手写 `DETECTION_BOX` 数据先做页面；`ProcDao` 未就绪时先写调用代码并用接口 mock 测前端。
3. 合并顺序：`01_ddl.sql`（甲）→ `02_view.sql`（你）→ `03_plsql.sql`（甲）→ `04_seed_base.sql`（你）→ `05_seed_review.sql`（你）→ `99_demo_reset.sql`（你）。
4. 契约变更：只允许新增字段/接口；改语义必须写 `CHANGELOG.md` 并通知甲。`Result`、`ErrorCode`、`ProcDao`、`RawBox`、`/api/**` 路径冻结。
5. 交付前自测：
   ```bash
   mvn -pl server -am test
   mvn -pl desktop -am install -DskipTests && mvn -f desktop/pom.xml javafx:run
   ```

---

## 12. 常见坑（提前规避）

| 坑 | 处理 |
|---|---|
| WebView 里 `fetch` 不生效/跨域 | 页面由 Spring 静态资源同源提供，只用相对路径 `/api/...`；不要 `file://` 打开 HTML |
| 端口写死 8080 | `server.port=0`，`DesktopLauncher` 从 `WebServerApplicationContext` 取实际端口拼 URL |
| `loadWorker` 未完成就注入 bridge | 在 `State.SUCCEEDED` 回调里 `engine.executeScript("window")` 再 `setMember` |
| WebView 不支持 ES2020 语法 | 只用 ES2017：不用 `?.`、`??`、`Array.at`；用 `var/let/const`、`async/await`、模板字符串 |
| WebView 无法多选文件 | 启用乙的 `chooseImages()` 和 `/api/upload-by-path`，仅接受本会话手选文件的一次性票据。 |
| 画布坐标偏 | 只在 `canvas.js` 一处换算；`getBoundingClientRect` 取鼠标相对坐标；`dpr` 用 `setTransform`；缩放/平移后公式一致 |
| 画布模糊 | `canvas.width = cssW*dpr`，CSS 尺寸保持 `cssW` |
| 提交漏框 | 前端拦截并高亮未处理框；服务端 `-20005` 兜底 |
| `KEEP` 带坐标被 CHECK 拒绝 | 前端提交时 KEEP/REJECT 的 `x1..y2` 必须为 `null`；ADJUST/ADD 四坐标齐全 |
| 未复核查询空白 | 用 `review_status='PENDING'`，不要用 `verdict='PENDING'` |
| 日期查不到当天 | 结束日期 `plusDays(1)` 作为开区间上界 |
| 错误码显示 500 | `GlobalExceptionHandler` 解析 `SQLException.getErrorCode()`（正数 20004）→ `-ora`，从 `ErrorCode` 取中文 |
| CSV Excel 乱码 | 响应头 `text/csv;charset=UTF-8`，正文开头加 `\uFEFF` |
| 重复上传抛 500 | 捕获 `ORA-00001`/`DuplicateKeyException` 转中文提示 |
| `spring-boot-starter-thymeleaf` 残留 | 不引入；静态页放 `static/app/` |
| 种子硬编码自增 ID | 用唯一业务键（`username`/`line_code`/`task_code`）查出 ID 再插子表 |
| 种子密码登录不通过 | 哈希必须用 `PasswordUtil` 同一算法/盐规则生成；生成后先用登录接口验证 1 个账号 |
| `05_seed_review` 一条都跑不出来 | `V_REVIEW_QUEUE` 只收 `task_state IN ('DETECTING','REVIEWING')` 且未复核的 SUCCESS 轮次；`04` 必须准备足够此类数据，且 `APP_USER` 有 ACTIVE 的 REVIEWER |
| reset 后外键报错 | 严格按 `REVIEW_ITEM → IMAGE_REVIEW → DETECTION_BOX → DETECTION_RUN → INSPECTION_IMAGE → INSPECTION_TASK → POWER_LINE → AUDIT_EVENT → APP_USER` 顺序 DELETE |
| 划分泄漏 | 不用 `random.shuffle` 直接切图；有可信杆塔号按杆塔，否则按同场景/连续拍摄/同源合成分组；`manifest.json` 记录 `group_id/group_basis`，同组不得跨 split |
| `labels/defect` 混进训练 | 只读 `Normal_Insulators/labels` 与 `Defective_Insulators/labels/insulator`；`defect` 是局部缺陷框，整串单类训练必须排除 |
| CPLID 无杆塔号却号称"按杆塔划分" | 如实写"按可核实分组依据分组"，答辩讲清合成图与源图同组 |
| 同一复核单补第 2 个框报 ORA-00001 | 核对请求中两条明细均为 `decision=ADD`、`boxId=null`；由甲核实数据库已按架构 §4.3 建立条件唯一索引 `uk_item_once` 并移除旧普通复合唯一约束。 |
| 归档时提示"任务状态为DETECTING，不能归档" | 正常：归档只允许 `REVIEWING→ARCHIVED`；等甲把任务推进到 REVIEWING（每图均有当前成功轮次）后再归档 |
| 归档和发起检测并发 | 两边都先 `SELECT ... FROM inspection_task WHERE task_id=? FOR UPDATE` 锁任务行，再各自校验/更新 |
| 调 `submitReview` 返回 0 | 过程是 5 IN + 1 OUT，`registerOutParameter(6, Types.NUMERIC)` 后 `getLong(6)`；不要用 `{? = call ...}` |

---

## 附录 A　接口速查（与架构 §7 一致）

| 模块 | 方法 | 路径 | 角色 |
|---|---|---|---|
| 认证 | POST | `/api/auth/login` | 公开 |
| 认证 | GET | `/api/auth/me` | 登录 |
| 认证 | POST | `/api/auth/logout` | 登录 |
| 用户 | GET | `/api/user/list` | ADMIN |
| 用户 | POST | `/api/user/save`、`/api/user/toggle` | ADMIN |
| 线路 | GET | `/api/line/list` | 登录 |
| 线路 | POST | `/api/line/save`、`/api/line/toggle` | ADMIN |
| 任务 | GET | `/api/task/list`、`/api/task/{id}` | 登录 |
| 任务 | POST | `/api/task/create`、`/api/task/{id}/open`、`/api/task/{id}/archive` | INSPECTOR,ADMIN |
| 上传 | POST | `/api/upload` | INSPECTOR,ADMIN |
| 图片 | GET | `/api/image/{id}/thumb`、`/api/image/{id}/origin` | 登录 |
| 检测（甲） | POST/GET | `/api/detect/start`、`/api/detect/status`、`/api/detect/import` | INSPECTOR,ADMIN / 登录 |
| 复核 | GET | `/api/review/queue`、`/api/review/{runId}` | REVIEWER,ADMIN |
| 复核 | POST | `/api/review/submit` | REVIEWER |
| 查询 | GET | `/api/query/list`、`/api/query/export.csv` | 登录 |
| 模型 | GET | `/api/model/list` | 登录 |
| 模型 | POST | `/api/model/save`、`/api/model/toggle` | ADMIN |
| 审计 | GET | `/api/audit/list` | ADMIN |

## 附录 B　交付物清单（乙）

- [ ] 父 `pom.xml`、`server/pom.xml`、`desktop/pom.xml`
- [ ] `desktop/src/main/java/com/insulator/desktop/{DesktopLauncher,MainWindow,DesktopBridge}.java`
- [ ] `server/src/main/resources/static/app/**`（11 个页面 + CSS + 6 个 JS）
- [ ] `server/.../common/**`、`config/**`、`security/**`、`line/**`、`task/**`、`image/**`、`review/**`、`query/**`、`audit/**`、`web/**`
- [ ] `server/src/main/resources/mapper/**`（除 `detect/`）
- [ ] `db/02_view.sql`、`db/04_seed_base.sql`、`db/05_seed_review.sql`、`db/06_grant.sql`、`db/99_demo_reset.sql`
- [ ] `python/prepare_dataset.py`、`python/evaluate.py`（`train_yolo.py`、`export_onnx.py` 由甲交付）；`python/dataset/data.yaml`、`python/dataset/manifest.json`、`python/output/metrics.md`
- [ ] `application.yml`
- [ ] `day0`–`day7` 对应截图与说明
