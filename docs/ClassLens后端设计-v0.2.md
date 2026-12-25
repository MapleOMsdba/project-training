# 课镜 ClassLens｜后端设计 v0.2

> 状态：后端实现设计评审稿，**尚未编码、尚未执行数据库迁移、尚未接真机和云端**。
> 本版取代 `人脸识别课堂考勤-后端设计-v0.1.md`。旧稿是在未拿到 ClassLens 项目资料时写的通用方案，其中 Flask、自动缺勤、迟到、请假等设计不适用于当前项目，不应照稿实现。

> **实现更新（2026-12-23）：** 已新增独立 Spring Boot 工程 `classlens-backend`，实现了六个公开接口、本地会话认证、774/775 接收去重、1036 补查、人工复核、统计与内部采样接口，并通过 H2 自动测试与 MySQL 8.4 冒烟验证。随后核对课程《Java-SpringBoot后端.md》，补齐了真实设备会话过期业务码 `-141`、登录 `data` 两种返回形状，以及本地前端 `/api/**` 的 CORS。实现范围、启动方式与尚未验证的外部部分见 [classlens-backend/README.md](../classlens-backend/README.md)。设计仍作为架构与规则依据保留。

## 0. 设计依据与优先级

本版已核对以下资料：

- `README.md`、`课程方案.md`、`数据库与接口.md`、`联调说明.md`、`前端设计.md`、`团队任务分配.md`、`测试验收.md`
- `ClassLens.openapi.yaml`、`fixtures.json`
- `课镜-需求分析与系统设计.docx`
- `3-SenseNebula-AIE_智能边缘节点_接口参考.pdf`（文档版本 08，系统版本 2.1.3，2021-04-20，共 211 页）

发生差异时按现有约定处理：

1. **字段、可空值、状态枚举和返回结构以 OpenAPI v0.2 为准**；成功响应直接返回 schema 本身，不再套一层 `{data: ...}`。
2. **考勤和采样统计口径以《数据库与接口》及其一致性说明为准**；`fixtures.json` 是联调预期例子，不是业务规则来源。
3. **设备字段以 PDF 为设计参考，以现场固件报文和 `sp-server` 源码为最终事实**。该 PDF 早于项目实际固件，不能把示例字段当成已验证的报文。
4. 原始课程验收用例见 `测试验收.md`，后端设计必须能通过其中与 BE01–BE07 有关的断言。

### 0.1 本版首先纠正的四件事

| 事项 | 结论 |
|---|---|
| 技术路线 | 不是新建 Python 服务；在现有课程 Spring Boot 工程（`sp-server` / Sa-plus 工程）上扩展，沿用登录、权限与数据访问基础 |
| 考勤状态 | 首版只有 `auto / pending / present / absent`；**没有迟到、早退、请假、自动缺勤**。无证据一直是 `pending`，只有教师明确选择 `absent` 才是缺勤 |
| 身份补查 | 774 推送与 1036 告警图片查询可用于考勤补查；**1037 抓拍查询和 1046 人体抓拍查询没有身份字段，不能用来补写签到**。PDF 3.16 才是 1036，3.13 是 1037 |
| 设备接入 | 设备原始入口是现有 `POST /receiver`，不是 `/api/v1`；回调使用表单字段和文件，业务层六个接口是浏览器/Electron/手机用，两者必须分开适配 |

## 1. 第一轮范围

### 1.1 要做

- 读取现有教务表：只展示当前教师有权限的课次、班级名单、教室和摄像头绑定。
- 接收商汤边缘节点 774 布控推送与 775 心跳；通过 `POST /receiver` 保持原入口。
- 短时断线后用 1036 按时间窗分页补查，统一走同一套幂等、匹配、去重逻辑。
- 把有效识别写入 `t_sign`，同一学生多条有效抓拍都保留，但统计按学生去重，取最早有效时间。
- 教师人工确认到课、确认缺勤、撤销人工覆盖；人工结果优先，重复提交幂等。
- 读取课堂姿态采样，形成实时指标、报告、分段加权统计。
- 读取最近成功的课堂摘要；模型失败时保留考勤和趋势，摘要返回 `null`。
- 返回摄像头三段链路状态和近期脱敏事件；断流仍返回 200，不能回退考勤。

### 1.2 第一轮明确不做

- 多摄像头融合、跨教室轨迹、进出方向判定、早退、迟到、自动缺勤、请假审批。
- 人脸算法训练或重新比对；只接收盒子已经识别出的人像标志。
- 重做教务、排班、调班、选课。首版按课程期间不调班的现有班级名单统计。
- 在校园公网暴露 RTSP、设备口令、`SessionID`、模型密钥或原始人脸特征。
- 让视觉采样或大模型修改任何签到、名单和人数计数。

### 1.3 两个必须分开的数据世界

`mode` 只有 `demo` 和 `live`，不能由请求参数临时切换，更不能在 live 失败时静默回退 demo。推荐使用**两套部署配置、两套数据库 schema**（例如 `classlens_live` 与 `classlens_demo`）运行同一份代码：

- live 实例才启动设备回调/补查/真实采样写入；demo 实例只使用明确标注的种子数据或回放样例。
- 客户端拿到的 `mode` 来自当前服务端配置/数据源；不来自前端传参或某个字符串前缀的推断。
- 若一定要用单实例同时提供两种模式，必须先为所有考勤、采样、摘要表设计并强制 `mode` 维度及隔离约束；这超出本版最小改动，不建议在课程第一轮做。
- `fixtures.json` 只作静态联调样例，不能自动灌入 live 库。

## 2. 总体架构与技术落点

### 2.1 模块化单体

```mermaid
flowchart LR
    UI["Vue 页面 / Electron / 手机 Web"] -->|"HTTPS /api/v1 JSON"| API["业务 Controller"]
    DEV["商汤边缘节点"] -->|"HTTP 推送 774 / 775"| RCV["ReceiverController /receiver"]
    API --> ATT["考勤服务 BE03"]
    API --> OBS["课堂观察 BE05 / BE07"]
    API --> DEVQ["设备健康 BE04"]
    API --> SUM["摘要 BE06"]
    RCV --> ING["回调适配与事件归一化 BE02"]
    ING --> ATT
    SCH["补查调度器"] --> GW["EdgeGateway + SessionManager"]
    GW -->|"/api/json: 257 / 516 / 1036"| DEV
    GW --> ATT
    ATT --> DB[("MySQL：live / demo 分库")]
    OBS --> DB
    SUM --> DB
    SUM -->|"仅获准匿名素材、服务端密钥"| QWEN["云端千问（可关闭）"]
    MEDIA["媒体/视觉采样服务 BE04/BE05"] -->|"帧率、在线、采样"| OBS
```

仍然是单个 Spring Boot 应用 + MySQL，不引入消息队列或微服务。设备接入、考勤判定、统计查询、摘要适配是清楚分层的模块；六个业务 Controller 不直接接触商汤报文或 `t_sign`。

### 2.2 模块职责与任务卡对应

| 模块 | 任务卡 | 主要职责 | 禁止越界 |
|---|---|---|---|
| 课次与数据层 | BE01 | 课表/班级/教室/摄像头联查、迁移脚本、种子、教师可见范围 | 不把摄像头账号密码返回前端；不改动教务原义 |
| 设备回调与补查 | BE02 | 774/775 适配、Key 校验、`event_receipt` 去重、1036 分页补查、SessionID 管理、脱敏日志 | 不自己调用人脸比对；不把 775 当视频在线；不按 1037/1046 写签到 |
| 考勤业务 | BE03 | 名单、有效签到聚合、人工覆盖、幂等 PUT、统一计数 | 不自动判缺勤；不让前端传入 `auto` 或计算后的总数覆盖服务端 |
| 设备与媒体 | BE04 | 视频在线、帧率、预览代理、三段链路状态 | 不把 `lastHeartbeat`、历史抓拍量当作当前画面在线或当前人数 |
| 视觉采样 | BE05 | 采样接收、约束校验、匿名框短缓存、观察数据 | 不提交或修改身份、签到 |
| 云端摘要 | BE06 | 千问适配、输入脱敏、失败与额度处理、摘要存储 | 模型输出不能回写考勤；无可用结果不写空串 |
| 课堂聚合 | BE07 | 实时/报告复用查询、加权指标、排序、空值 | 不平均各样本百分比；不在缺样本处补零 |

建议包边界：`controller` 只做 HTTP 映射、鉴权和契约 DTO；`application/service` 放事务和业务规则；`integration/edge` 封装 `/receiver` 报文归一化、SessionManager 与 1036 客户端；`query` 只读视图/DTO 组装；`summary` 封装外部模型；`domain` 放状态与统计口径。具体类名可按现有 Sa-plus 工程习惯调整。

## 3. 业务口径（实现时必须一致）

### 3.1 应到名单

- `expected` 为课次 `t_curriculum_schedule.class_id` 对应班级的现有学生数，经由 `t_student.class_id` 左连接得到。
- 首版假设课程期间不调班。若以后允许调班且需还原历史人数，应增加课次名单快照，不能用今天的名单修改历史应到数。
- 名单必须保留没有签到、没有人工记录的学生；API 返回 40 行而不是只返回已签到的人。

### 3.2 自动签到证据

`t_sign` 是原始到课事实，允许多条；签到统计不是 `count(*)`，而是按学生去重、取首次有效时间。

首版有效签到定义为：

- 由本版考勤入账服务写入，或可被同一套规则确认属于该课次；
- `curriculum_schedule_id = sessionId`、`student_id` 在应到名单内；
- `direction` 为核对后的「进」方向（课程资料暂约定值 1；现场字典如不是 1，必须配置或映射，不在代码中猜）；
- 事件触发时间在课次本地时间窗口 `[start, stop)` 内，且匹配过程唯一命中。

首版不根据 `similarity` 阈值自行二次判定：盒子已经调用人像库并推送比中结果，身份键是 `img_id`，不是 `person_name`。仍需保留 `similarity / threshold / quality` 等必要元数据作诊断（实际数据留存范围见 8.1）；如果现场发现 push 也包含未达阈值的候选，再按实际报文增加规则并有测试后再改。

### 3.3 人工覆盖、自动结果和最终名单状态

`attendance_review` 仅保存教师人工结论；`status` 只允许 `present` 或 `absent`。请求 `pending` 表示**撤销人工覆盖**，物理删除该学生该课次的覆盖行，不保存一个 `pending` 状态到该表。

最终状态的计算优先级：**人工覆盖 > 有效签到（auto） > pending**。

| 有有效签到？ | 人工覆盖 | 名单 `status/effectiveStatus` | 计入 `signed`？ | `firstSeenAt` |
|---|---|---|---|---|
| 否 | 无 | `pending` | 否 | `null` |
| 否 | `present` | `present` | 是 | **仍为 `null`，不伪造时间** |
| 否 | `absent` | `absent` | 否 | `null` |
| 是 | 无 | `auto` | 是 | 最早有效签到时间 |
| 是 | `present` | `present` | 是 | 最早有效签到时间 |
| 是 | `absent` | `absent` | 否 | 最早有效签到时间（证据仍在） |

由表可得：

```text
expected = 名单总人数
signed   = effectiveStatus ∈ {auto, present} 的人数
pending  = effectiveStatus = pending 的人数
absent   = effectiveStatus = absent 的人数
expected = signed + pending + absent
```

`pending` **不是缺勤**。连续缺少签到、画面只看到更低人数、遮挡、短时离开画面，都不能自动变成 `absent` 或早退。

### 3.4 人工复核 API 的精确语义

`PUT /api/v1/sessions/{sessionId}/attendance/{studentId}` 的请求体严格为 `{"status": "present|absent|pending"}`，只允许 `status` 一个属性；其他值或额外字段返回 400。`auto` 是服务端推导状态，客户端不得提交。

| 请求 `status` | 数据库动作 | 响应 `status` | 响应 `effectiveStatus` |
|---|---|---|---|
| `present` | 按 `(session_id, student_id)` upsert 人工行 | `present` | 恒为 `present` |
| `absent` | 同上 | `absent` | 恒为 `absent` |
| `pending` | 删除该人工行（不存在也不报错） | `pending` | 原有效签到仍在则为 `auto`，否则为 `pending` |

实现要求：

- 先鉴权、检查课次归属、学生属于该课次班级；班外学生拒绝写入。未登录 401；教师访问非自己课次 403；不存在/不可见 404；其余坏状态或班外写入用 OpenAPI 已声明的 400/404，不新增 409 响应。
- 写入/删除与重新读取有效状态在同一事务内完成；同值重复提交不新增行、不增加任何人数。`updated_at` 用数据库 UTC 时间。
- 人工确认到课不插入 `t_sign`、不修改 `t_sign.ts`，因此 `firstSeenAt` 保持真实证据或 `null`。
- 撤销覆盖恢复的是「当前真实签到」：有有效签到则 `auto`，没有则 `pending`；即使自动结果是在人工确认后才通过补查到达，也要能恢复 `auto`。
- 人工 `absent` 覆盖优先于自动签到；撤销该缺勤后再看是否已有 `t_sign` 回到 `auto`，无则 `pending`。
- 数据库原表已有自动签到行时不删除、不锁定为人工结果；原始事实始终保留。

### 3.5 比例与空值

- 到课率口径：`signed / expected`；抬头率：`SUM(heads_up) / SUM(assessable)`，不是各样本抬头率的平均。全程只汇总有效样本；分段按 3.6 的时间归属汇总每个样本。
- `fn_percent(n, d)` 建议：`ROUND(100.0 * n / NULLIF(d, 0), 1)`；分母为零或 `d IS NULL` 返回 `NULL`，不能返回 0。界面/报告显示「—」，JSON 中比例不是本版公开字段，不能把 `NULL` 替换成 `0%`。
- 6 个公开响应本身不携带百分比字段：Live/Report 只返回计数，前端按同一公式计算并四舍五入到一位小数。后端内部给摘要模型或视图的比率仍按同样口径。
- 返回 0 与无数据的区别：`visible = 0` 是有效观测；`lastSample = null`、`samples = []` 才表示没有样本，不能把 `visible` 默认成 0 或沿用上一条旧样本。

### 3.6 采样与教学环节

- `classroom_sample` 主键 `(session_id, sampled_at)`；相同 `sampled_at` 幂等覆盖，不新增重复曲线点。
- 每条必须满足 `0 <= heads_up <= assessable <= visible`，且计数非负。非法样本直接拒绝并记诊断计数，不裁剪、不修补成合法值。
- `samples` 按 `sampled_at` 升序；没有样本返回 `[]`，中间缺采样保持空缺，不用 0 或前值填充。
- `lesson_segment` 使用课次当地 `HH:mm`，左闭右开；要求 `start < end`，同一课次不重叠。按 `start_time <= sample_local_time < end_time` 归属，**08:22 属于 08:22 开始的下一段**。
- 整体和分段抬头率均由原始计数求和后再除；例如 26/32 与 24/32 合成 50/64，约 78.1%，不是 (81.3% + 75%) / 2。
- `lesson_summary` 每个课次保留最近一次**成功**摘要。失败/超时/限额/无效输出不能写空字符串覆盖成功值；从未成功时接口返回 `summary: null`。

### 3.7 课次时间与边界

- 774 的 `trigger` 和 1036 的 `trigger` 是设备/课次本地日期时间字符串（示例 `yyyy-MM-dd HH:mm:ss`），按教室所在时区解释（项目样例 UTC+08:00），转成 UTC 存 `t_sign.ts`，输出 ISO-8601 带偏移时间。
- 同一教室、同一天，按 `start_time <= trigger_local_time < stop_time` 匹配。**开始时刻计入、结束时刻不计入**：08:44:59 属于前一节，08:45:00 属于后一节。
- 必须同时满足相机→教室绑定、相机属于目标教室、课次唯一匹配、学生 `img_id` 存在、学生属于该课次班级。任何一个条件不满足都不能自动写 `t_sign`。
- 多条重叠课次同时命中是 `SESSION_CONFLICT`，不是选第一条或最后一条。现有 `SaveSnapshot` 接受结束时刻、后匹配覆盖前匹配的问题必须修正（见 9.1）。
- 设备时间必须先校准。若 `trigger` 无法解析、无时区信息却又不属于约定本地格式，要拒绝并留诊断，不能按服务器临时时区猜。

## 4. 设备回调、去重与补查

### 4.1 原始入口与协议

原始入口保持课程工程中的 `ReceiverController`，由设备直接调用 `POST /receiver`。对 HTTP 推送，PDF 9.3/9.4 给出的是 `multipart/form-data`，涉及 `key`、`json`、可选文件 `snap`、`img`、`snap_frame`。项目需求还说明 `json` 是表单字段解码后的字符串。

- `json` 内 `msg_id=774` 是人脸/人体布控结果，`msg_id=775` 是设备心跳。
- 现有例子为了展示解码后的 JSON，不保证实际 Content-Type、字符集、字段类型与源码一致；实现前按 9.2 的 Q1/Q2 核对 `sp-server` 的 Controller 方法签名和现场报文。`msg_id` 在不同示例中有字符串和整数两种写法，解析时接受等价的 774/775，但未知类型拒绝并留诊断。
- 该入口不放到 `/api/v1`，不受浏览器登录态保护；它使用设备 Key/来源校验。不能把它重定向到 `/api/v1`，也不能让原始 `json` 直接进入业务 Service。
- 在原始入站边界限制 multipart 总大小、单文件大小、请求超时、连接数；只读需要字段，禁止把上传文件名直接当本地存储路径。

### 4.2 入站鉴权：接真机前的硬门槛

现有资料明确说示例 `key` 校验未完成。设计上必须先解决，不能先上线再补：

- 使用厂商约定的 Key 校验原始回调。PDF 的 HTTP 推送字段有 `key`，配置查询接口 1299 能读取设备当前 HTTP `url/key`；但 PDF 没有给出算法细节，**不要假设** Key 一定只是字符串相等。
- 若现场确认是共享密钥，使用服务端环境变量保存，与表单 `key` 用常量时间比较；预期值不写代码、不进日志、不通过 API 返回。
- 另加来源 IP/网段允许列表（若现场网络允许）。Key 缺失、错误、来源错误在解析业务 JSON、写库前拒绝并计数，不创建 `event_receipt`。
- 接真机前用模拟器证明：缺 Key、错 Key、重放、错 `device_id` 都不能写入签到；正确 Key 的同一事件重发不重复。具体 HTTP 状态和响应格式以厂商/现有控制器实测为准，不能把测试模拟器的假设当成现场保证。若厂商设备不检查非 2xx 响应或没有重试策略，也要按真实行为记录。

### 4.3 事件归一化与幂等键

回调和补查先归一化成同一种内部事件，只包含白名单字段：

| 内部字段 | 774 / 1036 来源 | 说明 |
|---|---|---|
| `msg_id` | `msg_id` | 只允许 774 入考勤；775 单独处理 |
| `camera_name` | `camera_name` | 精确匹配 `t_camera.cameraname`，记录原值用于异常 |
| `channel` | `channel` | 与 `t_camera.channel` 核对，不匹配则拒绝 |
| `img_id` | `img_id` | 映射 `t_student.img_id`；缺失不能凭姓名补 |
| `snap_id` | `snap_id` | 首选设备事件标识 |
| `snap_path` | `snap_path` | 仅用于无 `snap_id` 时的稳定兜底键，不做公开 URL |
| `trigger` | `trigger` | 考勤时间；`create_time`、`received_at` 不替代它 |
| 诊断字段 | `similarity`, `threshold`, `quality`, `lib_id`, `ranking`, `obj_label`, `alive_type` 等 | 按实际报文存在与否接收并脱敏记录，用于排错；不用于前端 |

**首选幂等键**：`snap_id` 经规范化后作为 `event_key`。同一 `snap_id` 的 774 推送与 1036 补查必须得到同一个键，从而跨通道去重。

**兜底幂等键**：只有缺少 `snap_id`、但有 `snap_path`、`trigger` 和 `channel` 时，才用

`SHA-256(camera_id + "|" + channel + "|" + canonical_trigger_utc + "|" + normalized_snap_path)`

生成固定长度键。两者都没有稳定抓拍标识时标记 `rejected/NO_STABLE_EVENT_ID`，不能每次随机生成 UUID 或仅凭相似度就当新事件。若推送带原始抓拍文件但补查只带路径，不能拿文件内容的临时哈希当跨通道键。

`event_receipt` 已有 `PK(camera_id, event_key)`。对同一 `camera_id` 的同一 `event_key`，无论来源是 774 推送还是 1036 补查，只有第一次成功占位者决定结果；重复请求不插入新 `t_sign`、不覆盖原 `stage` 或 `sign_id`。首次结果是 `unmatched/rejected` 时，重复仍返回同样结果，不能隔几分钟自动再解释成 saved。

上述 `event_key` 规则只解决「同一次抓拍」；同一学生的多次不同 `snap_id` 抓拍各自保留一条 `t_sign`，统计再按学生去重。

### 4.4 774 处理流程与结果

```mermaid
sequenceDiagram
    participant E as 商汤边缘节点
    participant R as ReceiverController
    participant S as AttendanceService
    participant DB as MySQL
    E->>R: POST /receiver (key, json, 文件可选)
    R->>R: 校验来源/Key；解析并白名单归一化
    R->>S: ingest(normalized, source=push)
    S->>DB: 开启事务，查/占位 event_receipt → t_sign/receipt 同事务
    alt 重复 event_key
        S->>DB: 读取原 stage / sign_id
        S-->>R: duplicate，不新增签到
    else 唯一匹配且学生在本班
        S->>DB: INSERT t_sign，更新 receipt 为 saved
    else 业务上无法匹配
        S->>DB: receipt 记 unmatched / rejected 及原因，提交
    end
    R-->>E: HTTP 200，沿用现有 AjaxJson 形状（响应字段需源码/抓包固化）
```

核心步骤：

1. 验证入站鉴权（4.2），读取 `json` 并检查是对象；只接受本轮需要的 `msg_id`。774 必须有合法 `data`。
2. 归一化并解析时间。按 `camera_name`（加 `channel` 核对）找到已登记相机；未知相机无法满足 `event_receipt.camera_id` 外键，写入独立异常表（见 6.2），不写 `t_sign`。
3. 生成 `event_key`。在事务中先按 `(camera_id, event_key)` 查已有回执；存在即沿原结果返回。否则插入占位，保持唯一键并发保护。
4. 找学生：`t_student.img_id = data.img_id`。找不到是 `unmatched/UNKNOWN_IMG_ID`；找到但 `class_id` 不等于课次班级是 `unmatched/OUTSIDE_CLASS`，都不能自动入账。
5. 找课次：用相机所属教室和 `trigger` 本地时间匹配唯一课次，要求学生在本班。无课次 `unmatched/NO_SESSION`；多个 `rejected/SESSION_CONFLICT`；时间/相机/课表不一致则记明确原因。
6. 对纯人体事件（实际报文若含 `obj_label=2`）不能当人脸签到。建议只接受 `obj_label=1` 或字段缺省但身份字段完整的实际人脸布控报文；启用该判断前以现场抓包确认字段可靠性。
7. 插入 `t_sign`：`ts = trigger 的 UTC`、`student_id`、`curriculum_schedule_id`、`direction` 按核对后的进向、`picture` 最多保存私有相对路径。回执更新为 `stage='saved', sign_id=新id`。**占位和签到同事务提交，任何技术异常整体回滚**，不能留下「有回执但无签到」的中间状态。
8. 业务上的 `unmatched/rejected` 不是技术故障：保留回执与原因并提交事务，便于老师/管理员查原因，HTTP 仍按现有回包语义返回；不新增签到。

重复请求的响应应尽量与第一次成功结果等价：保留原 `sign_id`；若原结果未入账，保持未入账。源码里的 `AjaxJson` 具体字段、HTTP 200/4xx 含义必须从 `ReceiverController` 和现场设备兼容性测试固定下来；六个 OpenAPI 接口不描述这个原始回调契约。

### 4.5 775 心跳与设备健康

PDF 9.3 的 775 只有 `device_id`、`trigger`，**没有 `camera_name/channel`**；它只表示收到设备心跳，不代表当前画面在解码，更不代表当前可见人数。

- 新增配置映射 `camera_edge_binding(camera_id, device_id)`（或等价配置）解决 775 归属。若一个设备下多相机而协议无通道，不能猜测广播给所有相机；需现场确认或只标记节点心跳。
- 775 更新对应相机的 `lastHeartbeat` 缓存（时间用设备 `trigger` 或经验证归一后的时间，首次无心跳为 `null`），并追加时间线 `msgId=775, stage=heartbeat`。未知 `device_id` 记异常/指标，不写签到。
- 设备健康响应 `GET /cameras/{cameraId}/health` 永远尽量返回 200；其中：
  - `online`：视频链路是否有可用帧，由 BE04 媒体帧健康提供；例如「最近一次成功解码帧在 TTL 内」。不能由 `lastHeartbeat`、`lastSample` 或历史签到推出。
  - `edgeOnline`：最近一次节点会话/接口交互或有效心跳是否在可配置新鲜期内；只表示节点连接，不代表视频。
  - `serviceOnline`：本后端签到服务正常返回时为 `true`。服务确实不可用则走统一 503 `{code,message}`，不返回半截 Device 对象。
  - `fps`：BE04 最近窗口的解码帧率；断流/无媒体探测时为 0，不能编造 25。
  - `lastHeartbeat`：最近 775 的时间或 `null`，断流时保留最后值。
  - `events`：按相机分组的内存环形缓冲区，限条数/时效；保存入站后的阶段 `received/matched/saved/duplicate/unmatched/rejected/heartbeat`，同秒按接收/处理顺序输出，不带姓名、`img_id`、抓拍地址、特征值或 Key。
- 可用 PDF 5.1 的 `516` 查询相机基本信息/`status` 作为节点侧诊断；但 BE04 的视频帧探测才是 `online/fps` 的根据。`previewUrl` 是后端鉴权代理的浏览器可播放地址，不能用数据库 `rtsp_addr` 原样拼返回；媒体未就绪或断流返回 `null`。
- 心跳/帧率/匿名框等均为短时状态，应用重启后清空可接受，但已落库签到/采样不受影响；重连后由新心跳/采样恢复。缓存读写必须线程安全。

### 4.6 断线补查：必须用 1036，不是 1037

PDF 核对结果：

| msg_id | 名称 | 返回能否确定到课学生？ | 后端用途 |
|---|---|---|---|
| 774 | HTTP 人脸人体布控结果推送 | 能，含 `img_id`、`camera_name`、`channel`、`snap_id`、`trigger` 等 | 实时主通道；统一入账服务 |
| 1036 | 告警图片条件查询（PDF 3.16） | 能，含 `img_id`、`person_*`、`camera_name`、`channel`、`snap_id`、`trigger` 等 | **断线补查身份的通道**；结果复用 774 的归一化/幂等/判定 |
| 1037 | 抓拍图片条件查询（PDF 3.13） | 不能；record 是抓拍属性、`snap_id`、`snap_path`、`similarity` 等，无 `img_id` 或人员身份 | 只能用于匿名抓拍/媒体/统计排查，不能补写签到 |
| 1046 | 人体抓拍图片条件查询（PDF 3.22） | 不能；只有人体属性、质量、抓拍信息，无身份 | 只能作为视觉采样/诊断辅助，不能补写签到 |

实现规则：

- 查询 `POST /api/json`，body 至少 `{"msg_id":"1036", ...}`；使用登录会话 header。可按 `channel`、`start_time`、`stop_time` 过滤，`start_no` 从 1 开始，`qry_len` 最多 50；响应 `data.record[]`、`result_num`、`total_num`。时间字符串按设备/教室本地时间发送并与实际固件确认。不要使用 1037 的 `lib_type` 结果当成已识别证据。
- 以 `edge_sync_cursor(camera_id, msg_id, window_end)` 记录已经完整拉完的时间边界；每个相机（当前一台）独立。失败不推进；至少 `window_end` 与新查询重叠一个可配置安全量，依赖 `event_key` 去重处理边界重复。
- 采用「按时间窗分页，直到完整覆盖」：固定上界，逐页拉完并处理。不要只看最后一页或假定 `total_num` 永远不变；达不到完整扫描就不更新 cursor。`trigger` 不在窗口内或无法解析的记录记诊断，不计数。
- 触发时机：短时断线恢复后的补齐；定期对最近关闭/进行中的课次做校验扫描；运维可手工触发受权限保护的重扫。不要只依赖心跳判断「断过线」，也不能用「最近一次抓拍总量」算到课。
- 若 1036 返回的某条记录和已经通过 774 入账的是同一 `snap_id`，直接命中去重；反之 1036 先到、774 后到也一样。
- 补查到的有效证据在人工覆盖之后到达：人工覆盖仍优先。若人工结论是 `pending`（即无覆盖行），新签到使状态变 `auto`；若是人工 `present`，`signed` 已计入但 `firstSeenAt` 应补成真实首次签到时间；若是人工 `absent`，仍维持缺勤，但保留真实证据和时间。绝不能因为人工已处理就丢弃新的签到事实。

### 4.7 SessionID 与网关

PDF 2.1/3.16/5.1 的登录与调用方式：

- `POST http://${ip}:${port}/api/json`，JSON body `msg_id="257"`、`user_name`、`user_pwd`；PDF 返回 `data.session_id` 对象，课程《Java-SpringBoot后端.md》示例把 `data` 当字符串使用；实现同时兼容两种形状。
- 后续所有 `/api/json` 请求在 HTTP header 放 **`sessionid`**，请求体带相应 `msg_id`（如 `1036`、`516`）。接口不是每个请求重新登录。
- 登录后 30 分钟无操作会话失效；课程教程进一步确认设备业务返回 `code=-141` 表示会话过期，实现同时把 HTTP 401/403 与业务 `code=-141` 当作会话失效。连续登录失败超过 3 次要验证码，3 分钟内连续 5 次失败账号锁 5 分钟。因此不能对认证失败做普通自动重试。

`EdgeSessionManager` 设计：

- 每个边缘节点（以及必要时的账号）一份服务端会话。凭证从环境变量/密钥配置读取，不落前端、日志、Git 或聊天记录。
- 首次使用才登录；缓存会话并跟踪最近成功使用时间。接近 30 分钟空闲且仍有补查任务时可主动保活/重登；具体保活是否影响其他操作按现场固件确认。
- 会话失效类错误（HTTP 401/403 或业务 `code=-141`）只清缓存，**单飞重登**，原业务请求最多重试一次。多个线程/任务同时失败时只允许一个线程执行登录，其余等待结果。
- 账密错误、验证码要求、账号锁定属于配置/人工处置问题：立即停止自动尝试、告警，不能循环登录把账号锁死。若验证码要介入，只记录需要人工处理，不自动破解。
- 日志只记录节点、msg_id、耗时、错误码；永远不要打印请求中的密码、响应 `session_id`、完整 RTSP URL（PDF 5.1 示例相机 URL 含账号密码）。
- 服务重启后会话失效可重新登录；若有多实例，用数据库行锁/Redis 锁保证只有一个实例做单飞登录，首轮单实例也要线程安全。

### 4.8 不允许进入普通日志/数据库的内容

- 不打印/落库 `snap_feat`、人脸特征模板、`img` 底库原图内容、完整场景大图 base64、`snap_frame`、密码、`sessionid`、Key、带凭证的 RTSP URL。
- `t_sign.picture`、异常留证、匿名框只使用受控私有位置/短时缓存；`snap` 仅在有复核或现成字段需要时保存，并走保留期清理。前端的 `overlay` 只有归一化匿名框，不含任何身份标记。

## 5. 公开接口实现说明

### 5.1 六个接口的共同约束

- 基础路径 `/api/v1`，沿用课程项目登录态，不另建登录/注册接口。当前教师只能看到/修改自己任课课次；按课次读取时检查 `teacher_id` 对应关系和课次范围。
- 成功响应直接返回 OpenAPI component `Sessions/Live/Roster/Review/Report/Device`，不是 `{code,data}`；失败体只返回 `{code,message}`。错误码和状态与 OpenAPI 一致：400/401/403/404/503。
- 时间输出为带偏移的 ISO-8601；segments 为当地 `HH:mm`，左闭右开。所有 DTO 序列化按 OpenAPI 必填/nullable 做测试；`lastSample`、`summary`、`overlay`、`previewUrl`、`lastHeartbeat`、`cameraId` 等允许为 `null`，不能用空字符串或默认值顶替。
- 空集合返回 `[]`（例如无课、无采样）；不应返回 `null` 数组或 404。

### 5.2 各接口落点

| 接口 | 实现要点 |
|---|---|
| `GET /sessions` | 由现有课表按当前教师联查课程 label、教室 label、摄像头 id、mode。`cameraId` 无绑定为 `null`；有绑定但画面离线时仍返回 id。响应按稳定规则排序，不串课次 |
| `GET /sessions/{sessionId}/live` | 聚合 attendance 统计 + 最近有效 sample + 全部有效 samples + segments + `lesson_summary` + 短期 overlay/媒体状态。统计与 Report 共用同一个 Service/查询组件。无样本时 `lastSample:null, samples:[]`；不沿用上次可见人数；断流保留 `lastSample` 和已有样本，`online:false`、`previewUrl:null`、`overlay:null` |
| `GET /sessions/{sessionId}/attendance` | 从全班名单左连接聚合签到/人工覆盖，返回全量名单数组。`status` 是最终四态之一，`firstSeenAt` 只来自真实有效签到，人工 `present` 不产生时间；无记录保持 `pending` |
| `PUT /sessions/{sessionId}/attendance/{studentId}` | 按 3.4；严格请求 schema、身份/归属校验、幂等、返回 `studentId/status/effectiveStatus`。成功后前端重取名单、live、report；服务端不缓存「旧人数」 |
| `GET /sessions/{sessionId}/report` | 全部有效样本按时间升序 + segments 升序 + 与 live 完全一致的最终考勤计数 + 最近成功摘要（或 null）。不因摘要失败抛 5xx；不因无样本丢考勤 |
| `GET /cameras/{cameraId}/health` | 按 4.5；可在视频离线/无心跳时返回 200。无此相机返回 404，无权限 403，后端不可用 503；不能用「重试按钮」触发重新处理签到 |

### 5.3 摘要和采样的接口缺口

公开 OpenAPI 没有「写入采样」、「写入/修改教学分段」、「触发生成摘要」的接口，但 BE05/BE06 必须能把数据送进后端、教师需要预设分段。本版不擅自更改六接口契约，建议采用以下服务端内部边界：

- 进程内由 `ObservationService.ingestSample(sessionId, sample)` 统一校验，BE05 通过内部服务调用；若视觉服务独立部署，再增加受服务账号/内网保护的 `/internal` 接口并单独写契约，不向浏览器公开。
- 教学分段由受控的后台初始化/教师配置命令写入 `lesson_segment`；首版如果不做编辑界面，至少准备可重复的种子/脚本。需要在线编辑时另补 `PUT /sessions/{id}/segments` 这样的契约变更，并同步 OpenAPI、样例与测试。
- 摘要生成由受控的内部任务/管理员触发（例如摘要服务手动生成一次），但公开读取接口不变。若产品要求前端按钮触发，应先新增公开写接口并走同样评审。默认关闭真实云端调用；mock 只允许在 demo 模式明确标识，不得在 live 中伪装真实摘要。

## 6. 数据模型与 SQL 口径

### 6.1 沿用但必须遵守的现有表语义

| 现有表 | 后端用法与限制 |
|---|---|
| `t_curriculum_schedule` | `id` 就是 API 的 `sessionId`。按 `course_id / teacher_id / class_id / classroom_id` 限定课程、可见教师、名单与教室。`startsAt/endsAt` 带偏移输出前，必须核对 `day` 与 `start_time/stop_time` 的实际日期来源及教室时区，不能拿服务启动日期猜 |
| `t_classroom` | `camera_id` 可空且唯一支持当前单摄；无绑定返回 `cameraId:null`，相关 live/device 查询不报错，人工复核仍可用 |
| `t_camera` | `cameraname` 唯一匹配回调；`channel` 核对；`direction` 按现场字典核对；`rtsp_addr` 只在服务端内部使用，绝不发客户端/日志 |
| `t_student` | `class_id` 决定应到；`img_id` 唯一匹配 774/1036 的 `img_id`，不以姓名映射。`label` 用演示化名/脱敏编号；若现有 `name` 是真实姓名，不能直接映射 `label` |
| `t_sign` | 只追加原始签到，可同学生多条；不得因人工覆盖去改、删或加唯一 `(session_id,student_id)` 约束。统计只对有效进向签到去重 |
| `t_signtype` | 方向字典。现场核对 1/2 对应方向，确认后通过配置/字典解析；未确认前不要靠字符串猜「进」 |

原始建表脚本中 `t_sign.id` 重复 `AUTO_INCREMENT` 的初始化问题由迁移脚本修正到独立测试库，不属于业务数据修复。补索引：`t_sign(curriculum_schedule_id, student_id, direction, ts)`，课表 `(classroom_id, day, start_time)`。

### 6.2 新增/扩展对象

保留《数据库与接口》的五个业务表及 `edge_sync_cursor`，建议做如下实现级补充：

| 表 | 变更/用途 |
|---|---|
| `attendance_review(session_id, student_id, status, updated_at)` | 保留；`status IN ('present','absent')`；`pending` 删除行。另用触发器核对学生属于课次班级并禁止修改主键（见 6.4） |
| `classroom_sample(session_id, sampled_at, visible, assessable, heads_up)` | 保留；联合主键幂等覆盖；CHECK `0 <= heads_up <= assessable <= visible`，服务层再校验并拒绝非法；时间 UTC `DATETIME(3)` |
| `lesson_segment(session_id, start_time, end_time, activity)` | 保留；`start_time` 为联合主键；`start < end`、同课次不重叠、按当地 `HH:mm` |
| `lesson_summary(session_id, summary, model, generated_at)` | 保留；只写最近成功摘要，不写空串覆盖；失败保留上次成功 |
| `event_receipt(camera_id, event_key, received_at, stage, sign_id)` | 主要幂等表。建议增量加 `msg_id SMALLINT`, `trigger_at DATETIME(3) NULL`, `reason_code VARCHAR(32) NULL`, `source VARCHAR(8) NULL`, `payload_digest CHAR(64) NULL`（扩展列需同步文档）；`stage` 保存最终 `saved/unmatched/rejected`，`duplicate`、`received`、`matched` 主要在短期事件时间线里 |
| `edge_sync_cursor(camera_id, msg_id, window_end)` | 用于 1036 已完成扫描边界，失败不推进；定期与推送共用 `event_receipt` 去重 |
| `camera_edge_binding(camera_id PK, device_id UQ, ...)` | **新增建议**：775 无 `camera_name`，需要明确映射 `device_id → camera_id`；否则无法给每台相机记 `lastHeartbeat` |
| `ingest_anomaly(id, received_at, source, camera_name_raw, channel, device_id, msg_id, event_key, reason_code, payload_digest, raw_meta, expires_at)` | **新增建议**：处理「Key 正确但相机未知、报文字段不完整、无稳定事件键」等无法满足 `event_receipt.camera_id` 外键的异常留证；脱敏、短期保留。不要把伪造/错 Key 请求批量入库 |

`event_receipt` 的 `sign_id` 可空关联 `t_sign.id`，仅 `saved` 时非空。业务拒绝和未匹配也保存回执；技术失败回滚，不保存半成品。不可给 `t_sign(curriculum_schedule_id, student_id)` 加唯一约束，因为同一学生可有多次有效抓拍。

`camera_edge_binding`、`ingest_anomaly` 和 `event_receipt` 扩展列目前不在《数据库与接口》正文中，落地迁移前应回写数据库文档并评审，不能让代码与文档各自演化。

### 6.3 更新与查询必须遵守的事务

**回调入账**（Spring `@Transactional`，InnoDB）：

```text
validateAtBoundary(payload)
tx {
  camera = resolveCamera(camera_name, channel)            // 找不到：写 anomaly，结束
  if receipt(camera.id, eventKey) exists: return original result
  insert receipt(camera.id, eventKey, stage='received', ...)
  student = lookupByImgId(data.img_id)                     // 无 → commit unmatched
  session = matchUniqueClassroomSession(camera, trigger)   // 无/多 → commit unmatched/rejected
  require student.classId == session.classId
  require direction is configured check-in and face evidence
  insert t_sign(...)
  update receipt set stage='saved', sign_id=:id
}
```

遇到重复键时，读取先提交的原始结果；唯一键并发冲突只允许一个事务写签到。不要先查再插而不依赖唯一约束。照片落盘在数据库事务外处理，不得因文件系统半成功把回执/签到留在不一致状态；若图片保存失败，按业务要求记录诊断但不阻断纯签到事实（或整个技术失败回滚，二选一并测试）。

**人工复核**：在一个事务里对目标学生完成 upsert/delete，再按同一套 effective 规则读回。并发评审最后写入的有效人工结论胜出，且始终以 `(session_id,student_id)` 唯一行为准，不产生重复计数。

**统计读取**：Live/Attendance/Report 通过同一 `AttendanceQueryService`/视图在同一时刻取数；如需多条 SQL 才能组装，应使用一致快照或单次查询，避免刚确认到课却页面出现 signed=36、pending=4 的撕裂。人工写后前端重取三接口，服务端不返回缓存的旧人数。

### 6.4 视图、函数和触发器

与课程数据库设计要求一致，沿用并实现以下口径：

| 对象 | 定义 |
|---|---|
| `v_attendance` | 从课次、本班名单出发，左连接按 `(curriculum_schedule_id, student_id)` 聚合的最早有效签到，再左连接 `attendance_review`；`effectiveStatus = COALESCE(review.status, 有签到?'auto':'pending')`。`firstSeenAt` 始终取真实最早签到，与人工 present 无关 |
| `v_session_stats` | 从 `v_attendance` 按课次聚合 expected、signed、pending、absent；`signed = auto + present`，`absent = absent`（仅人工确认），expected = signed + pending + absent |
| `v_head_rate` | 按课次 `SUM(heads_up)` 和 `SUM(assessable)`，不能对行级百分比做 AVG；分段对比另按区间汇总 |
| `fn_percent(n, d)` | `ROUND(100.0*n/NULLIF(d,0), 1)`，无数据返回 NULL；用于内部统计或视图，不强迫前端填 0 |
| `trg_review_bi` / `trg_review_bu` | 在插入人工覆盖前核对学生属于该课次班级；更新前再次核对且禁止更换 `session_id` 或 `student_id`；`updated_at` 用数据库时间。若业务层已校验，触发器仍作为数据完整性兜底 |

不在触发器里计算缺勤、修改 `t_sign` 或隐藏人工优先规则；核心业务规则由 BE03 服务层实现并单测，数据库约束只兜底完整性。

## 7. 实时、报告和摘要实现细节

### 7.1 实时/报告聚合

`Live` 和 `Report` 共用一份数据装配：

- `expected/signed/pending/absent` 来自同一 `v_session_stats` 快照；
- `samples` 来自 `classroom_sample WHERE session_id=? ORDER BY sampled_at ASC`；Report 返回全部，Live 当前样例虽展示近期点，但契约未定义截断长度，首版返回该课次全部有效样本，避免前后端截断口径不一致；
- `segments` 按开始时间升序，无分段返回 `[]`，不凭空生成「讲授/练习」；
- `lastSample` 是最近一条有效 sample 的同一四字段对象，无样本 `null`；`summary` 取 `lesson_summary` 最近成功值，无成功值 `null`；
- `Report` 不含 `online/previewUrl/overlay/lastSample`，`Live` 根据 BE04 缓存加这三类实时字段及 `summary`；
- 统计/曲线读取失败是可观察错误；摘要服务失败绝不能把整份 Report/Live 变 503。数据库/核心查询异常才按契约 503。

`Live` 的 `online` 与 `lastSample` 独立：可以 `online=true, lastSample=null`（连接正常但还没有效采样），也可以 `online=false, lastSample=旧值`（断流保留最后有效观测）。不能因为 `lastSample=null` 就把 `visible` 强制 34，也不能因为 `online=false` 清空考勤。

### 7.2 匿名框 overlay

- `overlay.sampledAt` 必须与 `lastSample.sampledAt` 完全相等，且 `online=true`、媒体帧与采样同刻；否则返回 `null`。断流/时间无法对齐/无框/采样缺失都隐藏。
- 每框 `x,y,width,height ∈ [0,1]`，以未裁剪原图左上为原点，且 `x+width <= 1`、`y+height <= 1`、宽高非负。它只表示匿名检测，不含身份、置信度、座位号或轨迹。
- 框/帧率/视频状态均为 BE04/BE05 的短时观测，存线程安全缓存（可加 TTL），不要落成持久身份数据。`fixtures` 的 34 个框只是布局几何示例，不是真实识别结果。

### 7.3 摘要（BE06）

- 默认不调用云端。只有服务端配置明确开启、使用获准的匿名样片、确认额度和地域端点时才发真实请求；模型名/端点/密钥从环境配置读取，**不把候选型号写死为已可用事实**。
- 输入只含允许的匿名示例帧、教学环节和群体计数；不传学生姓名/label、名单、设备密钥、原始人脸、内网地址。提示词限定「只描述画面可见的全班活动，用两句中文概括，不点名、不判定专注或走神；画面不足仅返回无法判断」。人数和比例始终由统计服务计算，模型输出中的数字/修改考勤的文本一律不采信。
- 调用有连接/读取超时、最大输入、总时长/成本上限；429/额度不足/认证或无效响应不无限重试，记录脱敏指标。失败不写 `lesson_summary`，保留原考勤和样本；读取时 `summary` 为 `null` 或上次成功值。
- 输出过滤：非空、合法 UTF-8、合理长度、至多两句中文；拒绝空字符串/纯空白/明显跑题或包含点名、专注力/心理评价的结果；无效结果按失败处理，不存空串。
- 保存仅在该 `sessionId` 下，记录实际模型标识和生成时间；只有本次生成开始时间晚于上次成功时间的写入才能覆盖，防慢请求/旧任务覆盖新成功摘要。切换课次的旧响应由前端丢弃，后端也必须以 `sessionId` 定位，不能写错课次。
- 所有摘要请求在服务端，浏览器和 Electron 请求中不得出现云端密钥。模拟摘要只能在 demo 模式或明确标识的测试中使用，不能伪装成 live 结果。

## 8. 安全、隐私与可观测性

### 8.1 隐私边界

- 人脸图片与识别结果属于敏感个人信息。首轮演示和测试使用虚构学号/匿名标签、授权匿名样片；不使用真实同学清晰人脸照做公开演示或写入日志。`img` 等底库原图按学校合规要求存放并限制访问，不能用 `person_name/person_idcard` 作为业务主键。
- 后端只向客户端返回 `label`、状态、真实首次签到时间、匿名框。`rtsp_addr`、相机账号密码、设备 Key、`sessionid`、模型密钥、原始特征串、`img`/`snap_frame` 内容一律不下发。
- 原始异常与抓拍只在必要范围内短期保留，设置 `expires_at`/清理任务；审计与计数可长期保留但去标识。日志用白名单字段，不记录完整回调 body、`json` 原串、请求头。
- 课件与仓库中不写真实设备 IP 密码、密钥、学号人脸；配置示例使用占位符，密钥只放本地未提交环境/部署配置。在对话中也无需提供凭证。

### 8.2 接口安全

- 沿用现有 Sa-plus/Sa-Token（按实际源码确认）会话；所有 `/api/v1` 业务接口显式鉴权并做行级/对象归属校验，不能只依赖前端菜单或通用登录拦截。
- 错误统一 `code,message`，不返回堆栈、SQL、硬件内部地址或原始凭证；写操作拒绝未知 JSON 属性（至少 PUT评审严格，`additionalProperties:false`）。
- 读取 `previewUrl`/媒体代理也需鉴权，签名 URL 短期有效；不能只隐藏 URL 的生成但留下公开 RTSP 端口。CORS 只允许实际 Web/Electron origin；如使用 Cookie，考虑 SameSite/CSRF 与现有会话机制。
- 对 `/receiver` 有请求大小/频率/并发限额，对 `/api/v1` 沿用框架限流。生产关闭调试接口和堆栈回显。

### 8.3 可观测性与运行

- 结构化日志字段：`requestId/traceId`, `sessionId`, `cameraId`, `msgId`, `eventKey`（截断或摘要）, `stage`, `reasonCode`, `duration`。绝不打印凭证/特征。异常留证只能存白名单元数据。
- 监控指标建议：回调总数及各 stage/原因分布、重复命中率、未匹配数、回执写入失败数、1036 最后成功窗口和延迟、会话重登次数、未知设备上报数、人工复核失败数、摘要失败/超时数、媒体在线/fps。指标不是业务人数。
- 调度器（补查/摘要清理）在多线程/多实例下防重：单实例用原子状态，多实例用数据库锁/唯一任务；单实例 Spring Boot 也要避免多个调度线程重复扫同一个窗口，重复扫描可被 `event_receipt` 吸收但会浪费资源。
- 数据库备份与恢复演练；live/demo schema 相互独立备份。迁移前后校验 seed 40 人、A301/CAM01 和课次 101 的参考快照。

## 9. 实现前必须处理的现有问题与缺口

### 9.1 文档已指出的源码问题

- `t_sign.id` 初始化脚本重复 `AUTO_INCREMENT`：只在新建/迁移测试库修正后验证。
- `SaveSnapshot` 当前接受结束时刻且重叠时后匹配覆盖前匹配：替换为 3.7 的「同教室+日期，开始含、结束不含，唯一匹配，检查班级」，并用 08:44:59 / 08:45:00 与重叠课次用例验收。
- `key` 校验未完成：见 4.2，列为 P0 阻断项，不能用开发模拟替代。
- 775 原逻辑只应答：必须接入心跳缓存/设备健康时间线；但不要误用成画面 online。

### 9.2 当前设计资料没有给出、需要确认后回写的实现点

| 编号 | 缺口 | 不确认的风险/建议处理 |
|---|---|---|
| Q1 | 实际 `sp-server` / Sa-plus 源码未随资料给出 | 需要在编码前取得源码，核对 ReceiverController 签名、返回 `AjaxJson` 字段、Sa-Token 鉴权、实体/列名、是否已有 event_receipt/全局异常处理。本稿的方法/类名为逻辑名 |
| Q2 | PDF 是 2021 年 v08，现场固件可能不同 | 用真实/测试盒抓取 257/774/775/1036/516 的脱敏报文，核对 `msg_id` 类型、字段、content-type、时间格式、错误码与 Key 校验；字段不符先改适配器/样例 |
| Q3 | 775 没有 `camera_name` | 增加 `camera_edge_binding` 并确认 `device_id` 值；否则无法可靠更新每台相机的 `lastHeartbeat` |
| Q4 | `online/fps/previewUrl` 不由 775/SenseNebula PDF 直接提供 | 需要 BE04 提供视频帧健康/媒体代理数据；无数据时如实返回 false/0/null，不能编造。`516` 的 `status` 可作诊断，不代替实际帧检测 |
| Q5 | demo/live 隔离未落到表结构 | 采用两套 schema/profile 或补全模式维度；绝不静默回退。`fixtures` 不得倒入 live |
| Q6 | `t_curriculum_schedule.day` 与 `startsAt/endsAt` 的实际日期来源待源码确认 | 若 `day` 只是周几而需要某一天发生日期，应确认课次实例/日期规则再输出 ISO 时间；不能把服务器今天当课次日期 |
| Q7 | `label` 的匿名化来源未明确 | 若 `t_student.name` 是真实姓名，应增加/配置脱敏显示映射，API 返回 `S001` 一类稳定别名，不泄露真实姓名 |
| Q8 | 公开 OpenAPI 缺采样写入、分段写入、摘要触发接口 | 由内部服务/受控种子/后台任务先完成并明确边界；若前端必须在线编辑/生成，先改 OpenAPI、样例、测试，不默默扩展响应 |
| Q9 | `event_receipt` 不能保存未知相机的非空 `camera_id` | 增加 `ingest_anomaly` 或评审主键/FK 改造；不能为了「留原因」把未知相机的回执强塞进某个假 camera_id |
| Q10 | `event_receipt` 缺少可定位拒绝原因的稳定列 | 建议补 `reason_code/trigger_at/msg_id/source` 等扩展列并同步文档；仅靠 `stage` 无法向管理员解释「为什么没入账」 |
| Q11 | 空班级样例在联调手册/测试中出现，`fixtures.json` 未单独提供 | 后端仍须自然支持 expected=0 返回零计数和空数组；测试或前端可另补空班样例，不能用除零/NaN |

## 10. 建议实施顺序与验收切片

### 10.1 顺序

1. **P0 契约与源码核对**：取得真实 `sp-server` 源码/最小工程；核对现有表结构、Controller、鉴权与返回值；逐项确认 9.2 中影响实现的 Q1–Q11。不要先写猜测的接收 DTO。
2. **BE01 数据层**：写迁移（原表修复 + 新增表 + 索引/视图）、测试库 seed（A301、CAM01、课次 101、40 匿名学生）、教师数据范围与 mode 隔离；先让 GET /sessions 正确。
3. **BE03 无设备考勤**：先实现 v_attendance/v_session_stats、名单查询、人工复核三态和幂等测试。seed 36 条有效签到验证 36/4/0、90%；确认 S037 后 37/3/0、92.5%；重复提交不变；撤销恢复；人工缺勤只减 signed/pending并增加 absent。此时不依赖真设备。
4. **BE02 回调模拟**：构造带正确 Key 的 774/775 回放样本，实现归一化、事件键、事务占位、同事务签到、重复结果、边界/班外/未知相机/冲突回执；再单独实现 Key 错误和并发重复用例。通过 TC06/TC07 的服务级版本后再接真盒。
5. **BE02 补查与网关**：实现 257 Session 单飞、1036 分页/水位、516 诊断，先用测试替身/脱敏响应验证过期重登和失败不推进，再接真机确认 774/1036 同 `snap_id` 去重。
6. **BE04、BE07、接口闭环**：接视频健康/预览代理，统一 Live/Report/Attendance/Device DTO，校验空值、排序、无样本、断流、503 语义、摘要失败不影响统计。
7. **BE05/BE06**：采样接入、匿名框短缓存、segments，最后接摘要默认 mock/受控真实调用；不要用模型阻塞或修改考勤主链路。

### 10.2 后端验收不变量

| 用例来源 | 后端必须保证 |
|---|---|
| TC06 | 同一 774 重发只登记一次；该学生另一 `snap_id` 的抓拍可再写 `t_sign`，但 signed 仍计 1，`firstSeenAt` 取最早有效时间不变 |
| TC07 | 08:44:59 → 前一节，08:45:00 → 后一节；非本班不写 t_sign；未知相机/重叠课次留下可查原因且不自动入账 |
| TC09–TC11 | 人工 present/absent/pending 的生效值、撤销恢复、重复提交、非法 auto、班外写入和失败回滚全部符合 3.4；人工 present 不产生假 firstSeenAt |
| TC01/TC04/TC07 零样本 | Live/Report/Attendance 的 DTO 必填/可空与 OpenAPI 完全一致；空班/零分母不出 NaN；无样本不伪造 0 可见人数 |
| TC05/TC08 | 775 可更新时间线但不会让断流视频显示在线；返回 200；断流保留最后有效采样和考勤；服务故障才是 503 |
| TC14/TC15 | 429/额度不足/超时返回 summary=null（或保留上次成功），不丢趋势和考勤；旧/错课次结果不能覆盖当前成功摘要；无云端密钥泄露 |
| TC12/TC13 | 仅接受合法计数和匿名框（0≤抬头≤可判定≤可见、坐标不越界）；摘要只描述群体活动，不能点名或影响签到 |

## 11. 结论

后端应把工作分成三条清晰链路：

```text
设备推送 774/775 + 1036 补查 → 归一化/去重/匹配 → t_sign/event_receipt
教师人工复核 → attendance_review → v_attendance/v_session_stats
视觉采样 + 教学分段 + 可选千问 → classroom_sample/lesson_segment/lesson_summary
```

三条链路在统计查询处汇合，但写入边界互不越权。只要坚持「原始签到可多条、统计按学生去重；人工优先；无证据是 pending 不是缺勤；未知/冲突不自动入账；demo/live 与设备/模型边界清楚」，就能同时满足项目用例、数据库作业要求和现有六接口契约。拿到 Q1/Q2 的源码与现场报文后，下一步可直接产出迁移 SQL、Controller/Service 代码骨架和 774/1036 模拟回放测试。
