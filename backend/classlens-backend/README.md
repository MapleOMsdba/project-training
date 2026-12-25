# 课镜 ClassLens 后端（独立可运行实现）

Spring Boot 3.5 / Java 21 / MySQL 8.4 的独立后端，按 `ClassLens.openapi.yaml` v0.2 与 `数据库与接口.md` 的业务口径实现。它与 [后端设计 v0.2](../../docs/ClassLens后端设计-v0.2.md) 对应，但不是原课程 `sp-server` 的补丁：当前资料未包含该校源码，因此本工程提供了可运行的独立实现，后续可按 `README` 末尾的边界移植。配套的 Vue 3 + Vite + TypeScript 前端见 独立的 classlens-web 工程（本次未包含）。

## 1. 已实现

- `/api/v1` 六个业务接口：课次、实时课堂、名单、人工复核、报告、摄像头健康；成功体直接是 OpenAPI schema，错误体只有 `{code, message}`。
- 复用同一套统计：`v_attendance` 等价查询、`v_session_stats` 等价聚合计入 `live` / `attendance` / `report`；无样本/零分母返回空值，不伪造 0。
- 人工复核三态：`present` / `absent` / `pending`（删除覆盖），同值幂等、手工到课不伪造 `firstSeenAt`、班外学生拒绝写入。
- 设备入口 `POST /receiver`：支持 `multipart/form-data`（`key`、`json`，可选文件）和 JSON 调试请求；校验 Key；774 同事务占位与写签到；未知相机/班外/时间冲突不自动入账。
- 775 心跳更新 `lastHeartbeat` 和事件时间线，但**不等同于视频在线**；视频 `online`、`fps`、`previewUrl` 由内部媒体状态入口更新。
- 1036 补查服务：分页查询、游标推进、失败不推进、与 774 共用 `event_receipt` 去重；`SessionID` 30 分钟空闲过期前刷新，单飞登录，HTTP 401/403 或业务码 `-141` 只重登一次；同时兼容登录 `data.session_id` 对象和教程里的 `data` 字符串两种返回形状。
- 前端跨域：默认允许 `http://localhost:*` 与 `http://127.0.0.1:*` 携带会话 Cookie 访问 `/api/**`；只有 `/api/**` 被放行，`/internal/**`、`/receiver` 不暴露跨域策略。可用 `CORS_ALLOWED_ORIGIN_PATTERNS` 配置其他可信来源。
- 内部服务边界：采样写入、教学分段、演示摘要生成、媒体健康状态；均要求 `X-Internal-Token`。
- H2 内存数据库开箱即跑；MySQL 8.4 schema、视图、函数、触发器在真实实例上验证；默认 demo 数据固定为 2026-12-23、A301、CAM01、课次 101、40 人（S001–S036 已签到、S037–S040 待核实）。
- 配套 Vue 前端：教师登录、课次选择、实时统计、课堂观察/趋势、摘要、40 人名单筛选和人工复核；已通过 Edge 无头浏览器真实交互验收，测试结束后恢复 36/4 基线。
- 自动测试覆盖见第 6 节。

### 1.1 尚未实现或需要现场资料

- **原课程工程接入**：未修改 `sp-server` / Sa-plus，原因是没有收到源码。当前认证是本地 `app_user` + BCrypt + 服务端 HTTP Session；接入原工程时可替换为 Sa-Token/现有登录，Controller 路径和 DTO 保持。
- **真实视频/视觉**：后端不抓 RTSP、不解码视频、不输出真实 `previewUrl`。`/internal/cameras/{id}/media` 是给 BE04 媒体服务写的状态入口；演示模式预置 `online=true, fps=25` 和占位预览地址。真实视频健康和预览代理需 BE04 提供后接入。
- **云端千问**：实现的是 demo 模式的 `SummaryService` 模拟摘要（模型标识 `mock`，明确写“演示模式”）；没有调用真实百炼视觉模型，原因是未提供账号、额度和获准匿名帧。真实模型接入应替换该 Service，不影响考勤/统计。
- **真实设备认证细节**：当前按共享 Key 常量时间比较；实际固件是否相同、774/775 的 Content-Type、`msg_id` 类型仍需用测试盒抓包确认。课程 Java-SpringBoot 实现文档明确给出会话失效业务码 `-141`，后端现已同时处理 HTTP 401/403 与 `-141`；如现场固件还有别的失效码，需要按实测样例扩展。
- **历史课次/教务字段**：本工程独立 schema 把 `day` 作为 `DATE` 保存；原 `sp-server` 若用星期几/其他字段，移植时要做映射并验证 `startsAt/endsAt`。
- 未提供学生端/选课/人像库管理页面所需的完整 CRUD；Vue 前端是可运行的课堂核心页起步版，不含前端设计中的全部多路由、ECharts 封装、打印导出、Electron 或 Android。

### 1.2 与课程《Java-SpringBoot后端.md》的关系

已核对课程教程。它确认了真实盒子会使用 `sessionid` header、登录 `msg_id=257`、1036/1037/1046 查询和会话过期业务码 `-141`，这些协议点与本工程的 `SenseNebulaClient` / `EdgeBackfillService` 一致。不同之处：

- 教程面向 Spring Boot 入门（示例使用 JDK 8/较旧 Spring Boot、`RestTemplate`、JPA、`SenseApi` 静态 SessionID、`/getSnapPhoto`、`/getWarnFaces`、`/getAnatomySnapPhoto` 等演示接口）；本工程是 Java 21 + Spring Boot 3.5 + Spring JDBC 的 ClassLens 独立实现，不是那份教程示例工程的逐行翻版。
- 本工程的业务契约是 ClassLens OpenAPI v0.2 的六个 `/api/v1` 接口。**没有实现**教程中 `/getSnapPhoto`、`/getWarnFaces` 等通用演示接口，也没有把底库图片/抓拍图转 base64 返回给前端；如果小组仍需那组演示接口，可作为独立兼容 Controller 另加，但不能用 1037/1046 的身份无关结果写考勤。
- 教程的 CORS 示例使用允许任意来源；本工程默认只允许本地 localhost 前端，跨机联调时请显式设置 `CORS_ALLOWED_ORIGIN_PATTERNS`，不要把 `*` 带到真实部署。

## 2. 快速运行（H2，零外部依赖）

请安装 JDK 21 与 Maven 3.9，在仓库根目录打开终端。默认使用 H2，无需启动 MySQL。

```powershell
cd backend\classlens-backend
mvn spring-boot:run
```

默认监听 `http://localhost:8080`，H2 内存库、demo 模式、演示种子数据自动建立。

演示账号（仅本地 demo，务必更换）：

| 用户名 | 密码 | 可访问课次 |
|---|---|---|
| `teacher1` | `Demo@12345` | 101（A301 / CAM01） |
| `teacher2` | `Demo@12345` | 无，用于验证 403/隔离 |

登录后是 JSESSIONID Cookie 会话；也支持 HTTP Basic 方便 curl。OpenAPI 的六个业务接口之外新增了三个认证接口：

```text
POST /api/v1/auth/login    JSON: {"username":"teacher1","password":"Demo@12345"}
GET  /api/v1/auth/me
POST /api/v1/auth/logout
```

示例（另存 cookie 后访问）：

```powershell
curl.exe -i -c cookies.txt -H "Content-Type: application/json" `
  -d '{"username":"teacher1","password":"Demo@12345"}' `
  http://localhost:8080/api/v1/auth/login
curl.exe -b cookies.txt http://localhost:8080/api/v1/sessions
curl.exe -b cookies.txt http://localhost:8080/api/v1/sessions/101/live
```

> `POST /api/v1/auth/login` 的请求体只允许 `username/password`；全局 Jackson 设置未知字段时报 400。这是独立实现新增的本地认证，不属于原六接口的公开契约。

### 2.1 设备回调示例（774，最小演示报文）

```powershell
curl.exe -X POST http://localhost:8080/receiver `
  -F "key=change-me-demo-key" `
  -F 'json={"msg_id":774,"data":{"img_id":"demo-037","camera_name":"CAM01","snap_path":"demo/037.jpg","trigger":"2026-12-23 08:30:00"}}'
```

首次返回 `data.stage=saved` 并生成 `signId`；同报文再发一次返回 `data.duplicate=true`，不新增 `t_sign`。换一张抓拍（例如 `snap_path=demo/037-b.jpg`）可新增原始签到，但 `signed` 仍只增加一人。完整厂商报文建议带 `channel`、`snap_id`、`trigger` 等，规则见 `ReceiverIngestService`。

775 心跳示例：

```json
{"msg_id":775,"data":{"device_id":"demo-edge-01","trigger":"2026-12-23 08:31:00"}}
```

默认 Key `change-me-demo-key`、内部令牌 `dev-internal-token` 只用于本地演示。生产/接真机前必须用环境变量覆盖 `EDGE_PUSH_KEY`、`INTERNAL_TOKEN`，并设置 `APP_MODE=live`、`APP_SEED_ENABLED=false`。

## 3. 使用真实 MySQL 8

1. 准备数据库和账号（示例）：

```sql
CREATE DATABASE classlens CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'classlens'@'%' IDENTIFIED BY '请替换为本地开发密码';
GRANT ALL PRIVILEGES ON classlens.* TO 'classlens'@'%';
```

2. 依次执行 MySQL 迁移（必须先建表、视图/函数、再触发器；脚本使用 MySQL 客户端 `DELIMITER`）：

```powershell
$mysql = "mysql"  # 例如 C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe
& $mysql --host=127.0.0.1 --port=3306 --user=root classlens `
  --execute="SOURCE src/main/resources/db/mysql/schema.sql"
& $mysql --host=127.0.0.1 --port=3306 --user=root classlens `
  --execute="SOURCE src/main/resources/db/mysql/views_triggers.sql"
```

3. 指定 `mysql` profile 启动，按实际填写 `DB_URL/DB_USERNAME/DB_PASSWORD`。应用启动时若 `APP_SEED_ENABLED=true` 且课表为空，会写入 demo 种子（BCrypt 用户在运行时生成，不把明文密码写入 SQL）。

```powershell
$env:SPRING_PROFILES_ACTIVE = "mysql"
$env:DB_URL = "jdbc:mysql://localhost:3306/classlens?useUnicode=true&characterEncoding=utf8&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&allowPublicKeyRetrieval=true&useSSL=false"
$env:DB_USERNAME = "classlens"
$env:DB_PASSWORD = "请替换"
mvn spring-boot:run
```

也可以打完包后运行：

```powershell
mvn -DskipTests package
java -jar target/classlens-backend-0.2.0.jar --spring.profiles.active=mysql --server.port=8080
```

MySQL 表中 `DATETIME(3)` 表示 UTC；应用层用 `LocalDateTime` 显式按 UTC 写入/读取，再按教室 `time_zone`（默认 Asia/Shanghai）输出带偏移的 ISO-8601，避免依赖机器时区。生产 JDBC 建议使用带 `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true` 的 URL，与 `application-mysql.yml` 一致。

### 3.1 常用环境变量

| 变量 | 默认（demo/H2） | 说明 |
|---|---|---|
| `APP_MODE` | `demo` | `demo`/`live`；迁移到原工程时建议双库/profile 隔离 |
| `APP_SEED_ENABLED` | `true` | live 必须设 `false`，避免 demo 数据进入真实库 |
| `EDGE_PUSH_KEY` | `change-me-demo-key` | `/receiver` 的共享 Key；真机必须覆盖并核对厂商算法 |
| `INTERNAL_TOKEN` | `dev-internal-token` | `/internal/**` 的 `X-Internal-Token` |
| `CORS_ALLOWED_ORIGIN_PATTERNS` | `http://localhost:*,http://127.0.0.1:*` | 允许携带 Cookie 的浏览器来源模式，逗号分隔；跨机前端填如 `http://192.168.1.30:5173` |
| `HEARTBEAT_TTL_SECONDS` | `120` | `edgeOnline` 心跳新鲜度阈值 |
| `APP_DEMO_DATE` | `2026-12-23` | 仅在空库种子时使用 |
| `APP_DEMO_USERNAME` / `APP_DEMO_PASSWORD` | `teacher1` / `Demo@12345` | 仅 demo seed 使用，生产不要用 |
| `EDGE_ENABLED` | `false` | 打开 1036 定时补查 |
| `EDGE_BASE_URL` | `http://127.0.0.1:8081` | 盒子基地址，不填 `/api/json` |
| `EDGE_USERNAME` / `EDGE_PASSWORD` | 空 | 盒子控制台账号，只从服务端环境读取 |
| `EDGE_INITIAL_LOOKBACK_MINUTES` | `10` | 首次无游标时补查回看多久 |
| `EDGE_OVERLAP_SECONDS` | `30` | 每次补查与上次窗口重叠，重复由 `event_receipt` 吸收 |
| `EDGE_PAGE_SIZE` / `EDGE_MAX_PAGES` | `50` / `200` | 1036 分页，`qry_len` 上限 50 |
| `EDGE_RECONCILE_INTERVAL_MS` | `60000` | 补查调度间隔 |

### 3.2 1036 补查接入说明

`SenseNebulaClient` 实现：

- `POST /api/json` body `{"msg_id":"257",...}` 获取 `data.session_id`（也兼容教程中的 `data` 字符串），后续 header `sessionid`；HTTP 401/403 和业务 `code=-141` 均触发单飞重登，当前请求最多重试一次；
- `POST /api/json` body `{"msg_id":"1036", "channel":..., "start_time":"yyyy-MM-dd HH:mm:ss", "stop_time":..., "start_no":1, "qry_len":<=50}`。

`EdgeBackfillService` 仅在 `EDGE_ENABLED=true` 时定时执行，也可从运维代码调用 `reconcileCamera(cameraId)`。`1036` record 直接交给与 774 相同的归一键（`snap:<snap_id>` 或兜底哈希）和入账逻辑。**没有**使用 1037/1046 写出勤。没有真机时可用测试里的本地假 HTTP 服务写法模拟（见 `EdgeIntegrationTest`）。

## 4. 内部接口（BE04/BE05/BE06 边界）

这些接口不在六接口公开 OpenAPI 中，不带 `X-Internal-Token` 会 401；浏览器客户端不应依赖它们。

| 方法与路径 | 请求 | 作用 |
|---|---|---|
| `POST /internal/sessions/{id}/samples` | `{sampledAt,visible,assessable,headsUp,boxes?}` | 采样幂等 upsert；`headsUp ≤ assessable ≤ visible`，时间在课次内；boxes 是 0–1 原图归一化矩形且不得越界；可选 boxes 存短时 overlay |
| `PUT /internal/sessions/{id}/segments` | 替换为 `[{start:"HH:mm",end,activity}]` | `start<end`、不重叠、位于课次时间内；左闭右开 |
| `POST /internal/sessions/{id}/summary` | 无 body | demo 模式按实际采样生成群体统计概述（`model=mock`）；无样本或 live 模式不造摘要，返回已有成功摘要或 null |
| `PUT /internal/cameras/{id}/media` | `{online:boolean,fps:number,previewUrl:string|null}` | BE04 上报视频健康；更新后 `live.online/fps/previewUrl` 和 device 的 `online/fps` 跟随变化，心跳和已签到人数不变 |

`overlay` 只在 `online=true`、`overlay.sampledAt` 等于 `lastSample.sampledAt` 且存在合法 boxes 时返回；断流、无样本或坐标越界会被隐藏/拒绝。采样和媒体状态仅影响课堂观察，不进入考勤聚合。

## 5. 目录与关键实现

```text
src/main/java/com/classlens
  config/       AppProperties, AppConfig (Clock), SecurityConfig
  common/       ApiException, GlobalExceptionHandler, TimeUtil(UTC/时区/常量时间)
  dto/Dtos      OpenAPI DTO + 内部请求 DTO（records）
  model/        SessionRow
  service/      SessionService, AttendanceService, ReportService, ObservationService,
                SummaryService, DeviceHealthService, DemoDataInitializer, ReceiverIngestService
  integration/  SenseNebulaClient, EdgeSessionManager, EdgeBackfillService (1036)
  web/          AuthController, SessionController, CameraController,
                ReceiverController (/receiver), InternalController (/internal)
src/main/resources
  application.yml / application-mysql.yml
  db/h2/schema.sql
  db/mysql/schema.sql
  db/mysql/views_triggers.sql
src/test/java/com/classlens
  BackendApiIntegrationTest.java  12 个 API/规则集成测试（含 demo 持久库重启分支）
  EdgeIntegrationTest.java       1 个 1036 + 401 重登 + 跨通道去重用例（本地假 HTTP）
```

关键落点：

- `AttendanceService`: 名单聚合 SQL、`signed/effectiveStatus`、人工覆盖三态、班外校验、重复提交幂等。
- `ReceiverIngestService`: 归一化、Key 后置校验（在 Controller）、`snap_id` 优先/兜底哈希键、事务内 `event_receipt` + `t_sign`、拒绝/未匹配原因、`ingest_anomaly`。
- `ReportService`: live/report 复用同一名单和采样统计，摘要失败不影响考勤。
- `EdgeBackfillService`: 完整分页后才推进 `edge_sync_cursor(camera_id,1036,window_end)`；失败/未完整不推进。
- `db/mysql/views_triggers.sql`: `v_attendance`, `v_session_stats`, `v_head_rate`, `fn_percent`, `trg_review_bi/_bu`。

## 6. 验证记录

自动测试：

```powershell
mvn test
```

本工程交付时实际通过：

- `BackendApiIntegrationTest`: **13/13** 通过。覆盖六接口基线、完整名单 40 行、S036 首次时间、人工 present 幂等、人工 absent/pending 恢复、对自动签到学生撤销覆盖、非法 auto/额外字段/未授权/跨教师/班外、最小 774 去重与同学生不同抓拍、未知相机/班外/坏 Key、08:44:59 / 08:45:00 边界、冲突课次不入账、775 心跳与视频离线独立、媒体离线时签到不回退、采样/匿名框校验、分段替换/重叠拒绝、无样本 nullable、mock 摘要、本地会话登录、demo 持久库重启恢复，以及本地前端 CORS 预检允许、未知来源拒绝和 `/internal/**` 不放行。
- `EdgeIntegrationTest`: **1/1** 通过。本地假 HTTP 服务模拟 257 登录的两种 `data` 格式、1036 返回；先由 HTTP 401 触发一次重登并继续，再由单独一条 1036 返回业务码 `-141` 触发一次重登并恢复；验证每次只重试当前请求、`t_sign` 只入账一次、`event_receipt.source=backfill`，774 同 `snap_id` 推送为 duplicate、后续补查复用会话且不重复入账。

另以**真实隔离 MySQL 8.4.9 实例**（工程内临时数据目录，端口 3307，验证后已停止并清理）执行：

- 应用 `schema.sql` + `views_triggers.sql` 成功；
- 启动打包的 `classlens-backend-0.2.0.jar`，连接 MySQL 上的 `classlens` 数据库，运行真实 HTTP 冒烟：
  - 登录与 JSESSIONID Cookie；未登录 `/api/v1/sessions` 为 401；
  - `GET /sessions` 返回课次 101 / A301 / CAM01 / demo；
  - `GET /live` 基线 40/36/4/0，`GET /attendance` 40 行、S001 时间 `2026-12-23T08:00:00+08:00`；
  - `PUT` S037 present 两次幂等，signed=37、pending=3、firstSeenAt 仍为 null；非法 `auto` 返回 400；
  - 774 推送 S038 首次 saved，再次 duplicate（同 signId），MySQL 时间为正确 +08:00，signed=38、pending=2；报告一致；
  - 摄像头健康返回 CAM01、online=true、fps=25、lastHeartbeat/events 非空；
  - 内部采样 upsert 后最新样本与 overlay 正确；mock 摘要和 report 一致；logout 成功；
- 查询视图 `v_session_stats` 得 expected=40 signed=38 pending=2 absent=0；`v_head_rate` 在追加样本后 60/84=71.4；`fn_percent(50,64)=78.1`、`fn_percent(0,0)=NULL`；临时班外学生插入 `attendance_review` 被触发器拒绝（1644/45000），修改联合主键被 `trg_review_bu` 拒绝；临时测试行已清理。

实机、真实千问、真实视频解码和 Electron/手机打包没有验证，不得把本记录当作这些部分的验收结果。

## 7. 与课程工程合并时的边界

当前独立实现的替换点在 `web/` 与 `integration/` 两侧：

1. 把 `web/SessionController`、`CameraController` 的六接口 DTO 映射到 `sp-server` 原 Controller，沿用原登录/权限过滤器；把 `TeacherScope` 逻辑替换为原 `teacher_id` 归属。
2. 把 `ReceiverController` 的入站 Key 适配、`ReceiverIngestService` 的归一化/事务逻辑移入现有 `ReceiverController`，以实际 `AjaxJson` 响应形状替换本工程的 `{code,message,data}` debug 回包。
3. 将 `DemoDataInitializer` 与 H2 schema 留作测试；生产只执行 MySQL 迁移。原表 `t_curriculum_schedule.day`、`t_camera.channel/direction`、`t_sign` 等字段语义需按真实源码逐列映射（本工程已按 Q1/Q6 假设 `day DATE`）。
4. 把 BE04 的媒体状态/预览代理接入 `DeviceHealthService`；把 BE05 的采样接到内部服务；把 BE06 的真实 Qwen 适配替换 `SummaryService`。本工程未伪造上述外部结果。

若有新的实机脱敏报文（774/775/1036/516）或 `sp-server` 源码，可直接基于现有 `SenseNebulaClient`/`ReceiverIngestService` 做字段映射补齐，不影响已通过的契约测试。
