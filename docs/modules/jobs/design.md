# C 模块详细设计草案

负责人：C。版本：0.1。日期：2026年10月10日。

C 接收个人经历库中的已确认事实，帮助学生理解岗位、比较自身能力与岗位要求，并向简历模块提供可追溯的岗位目标。第一步先完成“选择岗位画像 → 查看匹配依据 → 确定简历目标”，随后接入 JD 解析、真实职位和采集。

本文中的权重、数量、保留期限和接口扩展均为设计提案，供团队评审。当前工程仍是骨架；本文不代表业务已经实现，也不改变其他成员已有接口。依据为 [C 分工与验收](../../team/C_岗位分析与招聘匹配.md) 和 [项目架构](../../architecture.md)。

2026年10月14日实施进度：已实现 C 服务层、HTTP 接口、四个页面、local/MySQL 存储适配器、可配置 AI 与采集接口。用户确认保持分工边界，由 A 接通身份和访问规则；AI 与招聘来源未指定，先提供配置接口和手工保底。实际实现与本草案的差异、已验证范围和外部依赖见 [模块说明](README.md)。本草案的八表设计、游客迁移和完整条件筛选等不代表已经实现。

## 1 业务入口与交付结果

```mermaid
flowchart TD
  B[B 提供已确认事实与求职偏好] --> M[C 匹配分析]
  P[管理员维护岗位画像] --> T[统一岗位目标]
  J[用户粘贴 JD 并确认解析结果] --> T
  R[采集或人工录入真实职位] --> T
  T --> M
  M --> V[分值与证据 缺口 学习建议 条件核对]
  V --> S[用户选择目标并生成不可变快照]
  T --> S
  S --> D[D 生成岗位定制简历]
  S --> E[E 使用同一目标进行评分与修改]
```

三个目标来源统一为 `CATALOG`、`JD`、`RECRUITMENT`。岗位方向与招聘职位分别建模：一个“Java 后端开发”方向可以关联多个公司的实习职位。用户可以直接选择目标，不必先完成推荐或接受推荐排序。

经历不足时仍可查看岗位、核对条件和获取学习建议。匹配失败或不可计算不阻止用户选定目标，但生成简历的事实完整性与登录条件由 B、D、A 各自负责。

## 2 页面和操作顺序

沿用现有四个路由。页面内部组件全部放在 `frontend/src/modules/jobs/components/`，样式使用 scoped，不改公共布局。

| 页面与文件 | 信息布局 | 主要操作 | 必须呈现的状态 |
|---|---|---|---|
| `/jobs` · `JobsPage.vue` | 顶部分类与搜索；左侧岗位方向列表；右侧要求及匹配结果 | 选择方向、开始匹配、查看证据、选为简历目标 | 未分析、加载、成功、无证据、不可计算、资料更新后需重算 |
| `/jobs/jd` · `JdAnalysisPage.vue` | JD 输入；核心要求、加分项和约束的核对表；原文定位 | 解析、修改候选、确认、匹配、选为目标 | 无效文本、解析中、解析失败、待确认、已确认、版本冲突 |
| `/jobs/recruitment` · `RecruitmentPage.vue` | 城市、方向、学历／年级筛选；职位列表；详情抽屉 | 筛选、查看来源、核对条件、选为目标 | 无职位、条件待核对、已过期、来源暂不可用 |
| `/admin/jobs` · `JobAdminPage.vue` | 分类与画像、招聘职位、采集记录三个页签 | 草稿编辑、发布、下架、手工录入、查看采集失败 | 未授权、表单错误、冲突、失败记录、无数据 |

匹配结果按以下顺序展示：

1. “已提供证据支持的岗位能力匹配度”，同时显示档案修订、目标修订与计算时间；注明该数值不是录用概率。
2. 学历、年级、城市等条件的“满足／不满足／待核对／不限”状态。
3. 核心与加分要求逐项对照，点击已匹配项可查看对应事实原文。
4. 能力缺口与学习建议。“未提供证据”和“已明确不满足”分开表述。
5. “选为简历目标”按钮，将快照引用交给 D；D 接入前显示待接入状态，不模拟简历创建成功。

岗位画像示例布局：

```text
分类 [软件开发 v]  搜索 [Java 后端              ]
┌ 岗位方向列表 ───────┬ 当前目标 Java 后端开发 ─────────┐
│ Java 后端开发      │ 核心 Java / Spring Boot / MySQL │
│ 前端开发           │ 加分 Redis / Docker             │
│ 测试开发           │ [开始匹配]                      │
│ …                  │ 匹配度 80.0  条件 待核对         │
│                    │ Java     已匹配 → 查看事实      │
│                    │ Redis    未提供证据 → 学习建议  │
│                    │ [选为简历目标]                  │
└────────────────────┴─────────────────────────────────┘
```

该图是布局说明，数值来自第 5 节的虚构计算样例，不是实际学生结果。

## 3 模块内对象与状态

| 对象 | 关键字段 | 约束与状态 |
|---|---|---|
| 岗位分类 Category | id、name、parentId、sortOrder、status | 第一版最多两层；同级名称唯一；有有效子分类或画像时禁止删除 |
| 岗位画像 JobProfile | id、categoryId、title、responsibilities、requirements、constraints、revision | `DRAFT → PUBLISHED → ARCHIVED`；发布前至少有一个有效能力要求 |
| 能力要求 Requirement | id、skillKey、label、group、weight、requiredLevel、sourceQuote、learningAdvice | group 为 CORE 或 BONUS；weight 默认 1 且大于 0；同技能合并，核心优先 |
| 条件 Constraint | kind、operator、value、sourceQuote、explicit | 城市、学历、年级等；未写明保持未知，不推断成硬条件 |
| 招聘职位 Recruitment | id、directionId、company、title、location、rawJd、source、sourceJobId、sourceUrl、requirements、constraints、validUntil、lastSeenAt、revision | `DRAFT / ACTIVE / EXPIRED / ARCHIVED`；过期不得继续推荐 |
| JD 分析 JdAnalysis | id、ownerRef、rawText、candidate、confirmedTarget、revision、extractorVersion、errorCode | `PENDING → RUNNING → NEEDS_CONFIRMATION → CONFIRMED`；失败为 FAILED；改原文须重新解析 |
| 技能证据 SkillEvidence | skillKey、factId、quote、level、confirmed、extractionVersion | 只引用 B 的已确认事实；证据引文必须在该事实内；提取不回写事实 |
| 目标快照 TargetSnapshot | snapshotId、sourceType、sourceId、sourceRevision、title、requirements、constraints、rawJd、schemaVersion、ownerRef | 创建后不可变；来源被修改、下架或删除后仍可解释旧简历 |
| 匹配结果 MatchResult | profileId、profileRevision、targetSnapshotId、ruleVersion、normalizationVersion、score、items、constraintChecks、inputDigest、createdAt | 保存计算依据；档案变化后标记过期，不继续显示为最新结论 |

`ownerRef` 由可信登录身份或服务端游客会话建立，不接受客户端随意指定所有者。公开画像、公开职位与用户私有 JD、匹配结果采用不同访问范围。私有快照仅本人及代表该用户执行任务的模块可读。

技能词表放在 C 模块，维护标准键和明确别名，例如 `java`、`spring_boot`。Java 与 JavaScript 必须独立；未知词保留待核对，不能靠包含关系随意匹配。岗位分类以可扩展方式设计，首批拟用后端、前端、测试、数据分析、产品、运营、设计等 12 个方向验证流程，数量与具体清单待评审，不宣称已覆盖绝大多数岗位。

## 4 数据库草案

全部表使用 `jobs_` 前缀。采用现有 JDBC 依赖，不为本次设计引入 ORM 或更改公共依赖。ID 在服务端生成；时间统一保存 UTC；可编辑记录带 revision，更新时使用旧修订做并发条件，冲突返回 409。

| 表 | 主要字段与索引 | 保存策略 |
|---|---|---|
| `jobs_category` | id PK、parent_id、name、status；同级名称唯一 | 被引用时禁止物理删除；根分类使用确定的 parent_id 值保证唯一性 |
| `jobs_profile` | id PK、category_id、title、responsibilities_json、requirements_json、constraints_json、status、revision；索引 category_id/status | 草稿修改后发布；删除已发布画像采用归档 |
| `jobs_skill` | skill_key PK、display_name、aliases_json、learning_advice、dictionary_version | 词表变更产生新版本；算分输入保留当时归一化结果 |
| `jobs_recruitment` | id PK、direction_id、source、source_job_key、content_hash、company、title、city_code、raw_jd、requirements_json、constraints_json、status、valid_until、last_seen_at、revision | 唯一键 source/source_job_key；索引 status/city_code/direction_id |
| `jobs_jd_analysis` | id PK、owner_type、owner_id、raw_text、candidate_json、confirmed_json、status、revision、extractor_version、error_code、created_at | 用户私有；不进入公开岗位库；原文不写入普通日志 |
| `jobs_target_snapshot` | id PK、owner_type、owner_id、source_type、source_id、source_revision、schema_version、payload_json、created_at | 不随来源变更；正式简历由 D 同时保存完整快照副本 |
| `jobs_match_result` | id PK、owner_type、owner_id、profile_id、profile_revision、target_source_key、snapshot_id、input_json、result_json、rule_version、input_digest、created_at | 每人每目标来源仅保留最近一次；唯一键 owner_type/owner_id/target_source_key；不提供历史列表 |
| `jobs_collection_run` | id PK、source、status、started_at、finished_at、seen_count、created_count、updated_count、failed_count、error_code | 记录真实运行；不保存 Cookie、令牌和整页敏感内容 |

requirements 等结构作为经校验的 JSON 保存，画像数较小时在业务层匹配；分类、状态、城市等筛选字段独立建列。需要大量技能检索时再迁移为明细表，不提前引入复杂搜索系统。

关系为“分类 → 多个画像 → 多个职位”；匹配结果引用快照。C 表之间可以使用外键；其他模块 ID 只作为引用信息，不对其表建立写入依赖。画像下架不级联删除职位或快照，职位保留原有目标内容，并标记方向不可选。

提议游客私有数据闲置 24 小时后清理，匹配结果覆盖更新，采集日志保留 30 天；期限待团队确认。登录迁移由 A 编排，C 提供按游客身份幂等迁移的能力；若账号已有同目标结果，保留较新的记录并重新校验档案依据。账号删除时 A 调用 C 清理用户 JD、匹配和私有快照，D 自行清理其简历副本。

首个迁移在实现时按 `VYYYYMMDDHHmmss3__create_jobs_tables.sql` 新建，提交前与其他成员确认全局迁移顺序。本文不创建占位迁移，也不修改已应用迁移。

## 5 可复算的匹配规则

### 5.1 两个阶段分别处理

阶段一读取 B 的确认事实，提取技能与证据，并把岗位要求转成结构化输入。AI 仅参与提取，输出必须包含事实 ID、引文及版本；无引用、引用不符或有歧义的候选按未知处理。保存提取结果后，复算阶段不再调用模型。

阶段二使用纯规则计算。规则只依赖结构化技能证据、目标要求和版本化配置；相同输入产生相同输出。模型自报置信度不能直接变成匹配分。

### 5.2 能力要求的状态和计分

| 状态 | 数值 | 判定 |
|---|---|---|
| MATCHED | 1 | 技能对应，事实证据充分且达到明确要求的等级 |
| PARTIAL | 0.5 | 双方都有可比较的明确等级，证据等级恰好低一个级别 |
| UNMET | 0 | 用户已确认不具备该技能，或明确等级低两个及以上级别 |
| UNKNOWN | 0 | 未提供证据、等级未知或候选有歧义；展示为待补充，不解释为不会 |

提议等级为了解 1、使用过 2、熟练 3；仅在事实或用户确认明确支持时赋值。出现技能名称不自动代表熟练。目标无等级要求时，有可靠使用证据即可 MATCHED；目标要求明确而证据等级未知时为 UNKNOWN。

非技能职责先作为解释信息，不从“负责后端开发”推断全部后端技能。沟通等非技能能力若未建立结构化证据规则，标记 `UNASSESSED` 并单列，不进入技能分母。没有任何可计算技能要求时返回 `NOT_COMPUTABLE` 与 `score=null`。

### 5.3 权重和公式

第一版提议核心技能 80%，加分技能 20%，组内默认等权，管理员可以在画像中明确配置正权重。JD 提取不得让模型自行决定权重。规则版本暂命名 `jobs-match-v1-draft`，评审后冻结正式版本。

```text
C = Σ(核心要求权重 × 对应状态数值) / Σ核心要求权重
B = Σ(加分要求权重 × 对应状态数值) / Σ加分要求权重
两组均有要求：score = 100 × (0.8 × C + 0.2 × B)
只有核心要求：score = 100 × C
只有加分要求：score = 100 × B
两组均无可计算要求：score = null
```

只在整组要求不存在时重新分配权重；不能剔除 UNKNOWN 项后再算分，否则资料越少反而分数越高。中间值不取整，最终四舍五入到一位小数。约束条件另行核对，不混入该技能分数。另展示证据覆盖率：存在可核对事实的要求数／可计算技能要求总数；有证据的明确不满足也计入覆盖率。

以下均为虚构结构化样例，核心 Java、Spring Boot、MySQL，加分 Redis、Docker，每项权重 1，目标无等级要求：

| 输入 | 核心比例 | 加分比例 | 结果与解释 |
|---|---|---|---|
| 三项核心有证据，加分未提供 | 1 | 0 | 80.0；Redis、Docker 为 UNKNOWN，证据覆盖率 60% |
| Java、MySQL、Redis 有证据，其余未知 | 2/3 | 1/2 | 63.3；逐项展示三个事实 ID |
| 五项均有证据 | 1 | 1 | 100.0；仍须单独检查学历等条件 |
| 所有技能均未提供证据 | 0 | 0 | 0.0；说明“暂无支持这些要求的证据”，不显示“完全不适合” |
| JD 只有福利或公司介绍 | 不适用 | 不适用 | 不可计算；提示补充有效岗位要求 |
| 仅一项核心，目标等级 3，明确证据等级 2 | 0.5 | 不适用 | 50.0；PARTIAL，并展示等级依据 |

学习建议优先取词表模板，如 Redis 的缓存、数据结构、持久化。AI 可补充说明，但不能写入 B 的技能或 D 的简历；用户完成学习后仍需回到 B 补充真实事实。

### 5.4 诊断与下一步动作

借鉴清单式检查，将结果落到“要求—事实—判断—下一步”。能力键应表达可独立核对的要求，例如 MySQL 使用与索引优化分别核对；只出现 MySQL 不能支持优化能力。不能因为简历重复关键词、补写 STAR 句式或出现数字成果就提高能力匹配分。

未知项优先提示补充本人职责、实际操作与真实结果；已确认程度不足或明确没有相关能力时给学习建议；相互矛盾的事实要求先核对。C 输出提示，B 保存用户补充的事实，D/E 负责后续表达与简历评分。不得根据课堂自检量表推断录用概率，也不把缺少量化结果直接视为能力不足。

## 6 推荐与筛选

岗位方向推荐先对已发布画像计算匹配度，再以分数降序排列；同分按证据覆盖率降序、岗位 ID 升序，保证稳定。分值不可计算的画像单列；无证据时提示先补充资料，不包装成高置信度推荐。

真实职位先排除 EXPIRED、ARCHIVED 和非 ACTIVE 项，再执行用户主动选择的方向与城市筛选。城市“不限”表示不筛选；选择城市后，地点未知的职位放入“地点待确认”，不混入符合筛选的列表。

职位有明确学历／年级限制且用户明确不满足时，从默认推荐中排除，可在“查看条件不符职位”中查看。用户资料或职位要求缺失时，标记待核对，放在已满足条件之后；职位明确写“不限”才显示无限制。学历类型、在读学历与毕业学历分别处理，不能用“本科在读”自动满足“已取得本科学位”。具体映射词表与 B 联调确认。

默认排序为：条件已满足优先 → 技能分降序（null 最后）→ 职位更新时间降序 → 职位 ID。方向由用户选择时作筛选条件，无选择时展示多个方向。专业、实习时长与到岗时间保留字段并展示；是否纳入第一版硬筛选待团队确认，不默默过滤。

## 7 JD 解析和职位采集

JD 第一版提议限制为 50～15000 个字符，空白输入直接拒绝。用户粘贴的内容作为待提取文本，不能被当作系统指令。提取输出经过结构校验、长度限制、重复项合并和原文引文校验；没有写明的学历、经验、技能保持未知。

采用异步分析记录，前端根据分析 ID 查询状态；服务超时转 FAILED，保留原文可重试。分析候选必须经用户核对后才能创建正式目标。确认请求携带 baseRevision，原文已变化则返回冲突。模型接口未配置时明确返回服务不可用，不返回硬编码“解析成功”。

采集由管理员配置的固定来源适配器执行。第一阶段即验证一个公开来源是否能取得标题、公司、JD 和来源链接，再决定适配器；目前未选定网站，不能承诺采集已可用。链接仅用于显示来源，第一版不开放任意 URL 抓取接口。

优先用来源原生职位 ID 去重，缺失时用规范化来源 URL 的摘要作为 source_job_key。来源内重复更新同一职位；跨来源仅标记疑似重复，保留各自来源。内容摘要变化才更新内容修订；单次失败不把所有职位设为过期。

来源明确下架或 validUntil 已到则过期。来源没有有效期时，重新核验期限作为该适配器的配置，经过验证后启用；手工职位发布时必须填写有效期，可由管理员延长。采集不覆盖管理员锁定的字段，也不能自动重新激活管理员归档的职位。

网络超时、页面结构变化、限流和无有效职位分别记录错误原因。失败时可手工新增职位并发布，采集验收仍需真实成功记录。初始提议管理员手动触发采集；频率、并发上限与定时任务在来源验证后确定，不依赖账号 Cookie 或绕过验证码。

## 8 HTTP 接口提案

沿用 `{ code, message, data }` 响应。下表均为待实现接口；当前实际仅有 `GET /api/jobs/status`。列表统一 page 从 1 开始，size 默认 20、最大 100；不支持未声明的排序字段。

| 方法与路径 | 输入和输出 | 权限 |
|---|---|---|
| `GET /api/jobs/categories` | 分类列表 | 游客可读公开分类 |
| `GET /api/jobs/profiles` | categoryId、keyword、page、size → 已发布画像摘要 | 公开 |
| `GET /api/jobs/profiles/{id}` | 完整画像、revision | 公开，只返回已发布画像 |
| `POST /api/jobs/jd-analyses` | rawText → analysisId、status | 登录用户或可信游客会话 |
| `GET /api/jobs/jd-analyses/{id}` | 候选、revision、状态或失败原因 | 仅所有者 |
| `POST /api/jobs/jd-analyses/{id}/confirm` | baseRevision、核对后的字段 → 已确认来源引用 | 仅所有者 |
| `POST /api/jobs/target-snapshots` | sourceType、sourceId、sourceRevision → snapshotId、完整快照 | 校验来源可见性与所有者；幂等请求键 |
| `GET /api/jobs/target-snapshots/{id}` | 已保存的不可变目标 | 仅所有者；模块调用需携带可信用户上下文 |
| `POST /api/jobs/matches` | snapshotId、expectedProfileRevision → MatchResult | 从上下文解析用户／游客，服务端读取 B 的事实 |
| `POST /api/jobs/recommendations` | 分类筛选、expectedProfileRevision → 有依据的方向排序 | 同上；分页返回，首版可限制候选数量 |
| `GET /api/jobs/matches/latest` | sourceType、sourceId → 最近结果及 stale 标记 | 仅所有者 |
| `GET /api/jobs/recruitments` | directionId、cityCode、page、size → 有效职位 | 公开列表；个性化推荐需身份和 B 的资料 |
| `GET /api/jobs/recruitments/{id}` | 详情、来源、有效状态、更新时间 | 已发布职位公开；过期详情保留提示 |
| `POST /api/jobs/recruitment-recommendations` | 筛选与 expectedProfileRevision → 个性化职位排序 | 登录用户或可信游客会话 |
| `POST/PATCH/DELETE /api/jobs/admin/categories[/{id}]` | 新增／修改／删除分类 | 管理员 |
| `POST/PATCH/DELETE /api/jobs/admin/profiles[/{id}]` | 新增／修改／归档画像；发布由 status 受控转换 | 管理员 |
| `POST/PATCH/DELETE /api/jobs/admin/recruitments[/{id}]` | 人工新增／修改／归档职位 | 管理员 |
| `POST /api/jobs/admin/collection-runs` | source → 采集任务 ID | 管理员，同一来源避免并发重复任务 |
| `GET /api/jobs/admin/collection-runs` | 分页任务摘要与错误原因 | 管理员 |

管理行中的方括号仅是文档简写：POST 使用集合路径，PATCH/DELETE 必须携带 id；后台另提供对应资源的 GET 列表及详情，能查看草稿和归档内容。

非法输入 400，未认证 401，无权限 403，资源不存在或私有资源不可见 404，修订冲突 409，无法形成有效岗位要求 422，AI 或依赖不可用 503。可正常处理但没有可计分技能时返回 200 与 NOT_COMPUTABLE 结果，不返回虚假 0 分。A 负责安全配置接入，C 在服务入口再次验证管理权限和资源所有者。

## 9 跨模块交接与兼容

| 成员 | 当前已存在 | C 的对接需求 | C 可先独立完成 |
|---|---|---|---|
| A | `AccountApi.currentUser()` 和角色字符串；业务路由默认拒绝 | 可信游客标识、学生／管理员角色约定、私有资源权限、CSRF 接入、AI 配置及限流、登录迁移和删除编排 | 服务层权限测试、拒绝访问测试；不改 SecurityConfig |
| B | `ProfileApi.getConfirmedSnapshot(userId)`；factId、originalText、confirmed、revision | 偏好、城市、学历／年级、已确认技能及等级、游客档案读取、有效修订校验 | 使用虚构 ProfileSnapshot 做纯规则测试；缺失字段保持未知 |
| D | 消费 C 的 JobTarget | 选定目标时保存完整不可变快照与 schemaVersion，约定进入简历工作台的路由参数 | 输出快照样例；不修改 D 的页面和简历保存 |
| E | 消费岗位目标用于评分 | 复用相同快照与规则版本；若使用 C 算法，传入归一化证据并明确评分维度 | 提供纯规则说明，不把 C 的人岗匹配冒充 E 的整份简历评分 |

现有 `JobTarget` 只有 targetId、revision、title、sourceType、coreRequirements、bonusRequirements，`JobsApi` 只有 `getTarget(targetId)`。保留这些字段和方法；拟新增 `TargetSnapshot`、`Requirement`、`Constraint` DTO 以及独立快照接口，先在本设计中对齐，评审前不更改公开 Java／TypeScript 契约。旧类型作为摘要映射保留，不作为完整审计依据。

当前 B 的事实结构不含求职偏好和教育字段，A 的接口也未表达游客身份，因此游客匹配和条件筛选的端到端验收依赖协作接口补齐。C 的测试替身只存在于测试目录；生产接口未接入时返回明确错误，不能拿样例档案代替真实用户资料。

## 10 文件落点与开发顺序

下表中目录与文件均为 C 所有。新增项为计划，不表示已经创建。后端路径前缀为 `backend/src/main/java/com/jobassistant/modules/jobs/`；前端前缀为 `frontend/src/modules/jobs/`。

| 阶段 | 精确文件落点 | 本阶段验收结果 |
|---|---|---|
| 1 规则与样例 | 后端新增 `domain/Requirement.java`、`domain/SkillEvidence.java`、`domain/MatchResult.java`、`domain/MatchingRule.java`；实现 `service/MatchingService.java`；新增测试 `backend/src/test/java/com/jobassistant/modules/jobs/MatchingServiceTest.java` | 第 5 节样例和边界全部通过；不依赖 AI、数据库或其他成员运行中的服务 |
| 2 画像与目标 | 后端新增 `repository/JobProfileRepository.java`、`repository/TargetSnapshotRepository.java`、`web/JobProfileController.java`；实现 `service/JobsService.java`；契约评审后扩展 `api/`；新增 C 的迁移 | 管理员可维护画像；学生可查看；更新源岗位不破坏旧快照 |
| 3 匹配页面 | 修改 `pages/JobsPage.vue`、`api/client.ts`、`api/types.ts`；新增 `components/MatchResultPanel.vue`、`components/RequirementEvidenceList.vue` | 真实接口可显示证据、缺口和失败状态；不改 B 的档案 |
| 4 JD 分析 | 实现 `service/JdParserService.java`；新增 `integration/JdExtractionClient.java`、`web/JdAnalysisController.java`、`repository/JdAnalysisRepository.java`；修改 `pages/JdAnalysisPage.vue` | 核心与加分项区分、未知字段、失败重试、确认和冲突检查通过 |
| 5 招聘与后台 | 实现 `service/RecruitmentService.java`；新增 `repository/RecruitmentRepository.java`、`web/RecruitmentController.java`、`web/JobAdminController.java`；修改 `pages/RecruitmentPage.vue`、`pages/JobAdminPage.vue` | 手工发布、筛选推荐、过期和越权检查通过 |
| 6 采集与联调 | 新增 `integration/RecruitmentSource.java`、选定来源的适配器、`service/CollectionService.java`、`repository/CollectionRunRepository.java`；测试位于 C 的测试目录 | 真实来源采集成功和失败均可追踪；去重、人工保底、D/E 目标交接通过 |

采集来源验证从阶段 1 同时开始，阶段 6 完成接入；若来源不可用，及时换可验证来源，不到最后才发现阻塞。所有源码修改在 C 功能分支上进行，按阶段提出小型 PR。

## 11 验收用例与评审事项

| 对应验收 | 必测场景 | 通过条件 |
|---|---|---|
| C-01、C-09 | 普通学生调用管理接口；管理员创建画像和手工职位 | 学生被拒绝；管理员操作可读回；并发更新不会覆盖较新内容 |
| C-02、C-10 | 三种来源选目标；选定后源画像修改或下架 | 来源标识准确，旧快照内容不变；D/E 可取得同一目标依据 |
| C-03 | Java 必需、Redis 优先、未写学历；纯福利文本；原文含诱导指令 | 正确分组、学历未知；无有效要求不虚构分值；文本不能改变解析规则 |
| C-04 | 表中六个算分样例；重复技能；仅加分项；非法负权重；固定输入重算 | 分值可复算；重复项不双计；非法配置拒绝；空分母为 null |
| C-05 | 未确认事实、伪造 factId、引文不符、JavaScript 混同 Java | 不增加匹配分；每个有效匹配可回查事实；不回写用户技能 |
| C-06、C-07 | 城市不符、学历不符、学历未知、无有效职位、过期职位 | 分组和筛选符合规则；未知不显示满足；空列表有说明 |
| C-08、C-09 | 同源重复、来源超时、页面结构变化、人工锁定、管理员归档 | 不重复新增；错误可追踪；失败不批量过期；采集不覆盖人工决定 |
| C-10、C-11 | 另一用户读取私有 JD／快照；资料更新后读旧结果；游客登录迁移 | 禁止越权；标记待重算；不丢失或误合并所有者数据 |

本次评审建议先确认四项：核心／加分采用 80/20 是否合适；只保留最近匹配结果是否满足需求；首批岗位方向的范围；第一个可验证的招聘来源。未确认前可以开始阶段 1 的可替换规则实现与虚构样例测试，公开契约、数据库迁移和实际采集配置在相应阶段确认后再冻结。

文档修改后运行归属与边界检查；实施代码时按仓库规则执行前端构建及测试、后端 Maven verify，并补充真实 MySQL 和跨模块联调记录。内存样例测试不能替代持久化、身份和真实采集验收。
