# C 岗位与匹配模块

负责人：C。交付日期：2026年10月14日。分支：`feat/c-jobs-module`。

本次交付岗位画像与招聘管理、JD 分析和人工核对、可复算匹配、目标快照、采集适配器、四个业务页面及测试。按照用户确认的边界，仅修改 C 的代码；A 接通身份和访问规则，AI 与采集服务在未配置时明确提示并保留人工流程。不能把本次代码交付解释为整个平台已完成端到端验收。

## 已实现功能

| 功能 | 行为 |
|---|---|
| 分类与画像 | 两级分类、重名与引用检查；草稿、发布、归档；修改需携带修订 |
| 初始岗位库 | 管理员一次添加12个常见实习方向草稿，幂等且不覆盖已有数据，审核后发布 |
| 招聘管理 | 手工录入、修改、归档，分页与关键词／方向／城市筛选；过期职位不进入有效列表 |
| JD 分析 | 原文保存；可配置 AI 提取；候选人工编辑确认；原文引用校验；失败记录与重试 |
| 匹配 | 读取 B 的确认档案；AI 提取证据，纯规则算分；检查事实引文、修订与冲突；输出补充提示或学习建议 |
| 推荐 | 对当前筛选后的最多100个候选算分并稳定排序；缺失学历和年级事实保持 UNKNOWN |
| 快照 | 三种来源 CATALOG/JD/RECRUITMENT；选定时保存完整内容；同用户同来源修订幂等；来源变化不改旧快照 |
| 最近结果 | 每个用户每个目标来源覆盖保存最近结果；保存事实、规范化证据、目标、规则版本；读取时核对修订与职位过期状态 |
| 采集 | 可配置规范化 JSON 来源；运行记录、来源内去重、限频、部分失败；新数据进入草稿，不覆盖人工记录 |
| 用户数据清理 | 提供给 A 的管理员删除编排接口，只删除指定用户的 C 私有数据，允许重试 |
| 前端 | 岗位浏览和匹配、JD 核对、招聘浏览、分类／画像／招聘后台；展示真实请求错误、空状态和冲突 |

## 实现与设计草案的差异

原 [详细设计](design.md) 保留为需求草案。本次按以下实际实现对接：

- 数据库采用单张 C 专属表 `jobs_document`，按 CATEGORY、PROFILE、RECRUITMENT、JD、SNAPSHOT、MATCH、COLLECTION 区分记录，公共字段为 id、owner_id、revision、payload、updated_at。结构化内容保存为 JSON，关系及发布校验在 C 服务层完成。面向课程项目的小规模单实例使用；大量职位和多实例写入时需后续拆表、增加分类唯一约束及数据库筛选。
- local 模式使用内存仓库，明确返回 `LOCAL_VOLATILE`，重启后清空；mysql 模式使用 JDBC 与 Flyway，返回 `MYSQL`。内存测试不等于 MySQL 联调通过。
- JD 分析采用有超时的同步调用，先创建草稿，再显式解析和确认。FAILED 记录的 HTTP 响应表示已保存失败状态，不代表解析成功。
- 采集来源尚未指定；提供规范化 JSON 适配器，未实现某个国内招聘网站的专属解析。重复源职位保留已有记录，不自动覆盖；未实现定时采集、自动内容更新或跨站合并。
- 当前 A 公共 API 在 main 基线仅支持 `currentUser()`，因此私有操作要求可信登录用户。游客身份及登录迁移需在 A 的新身份契约合入后联调，当前不从请求中的 guestId/userId 推断身份。
- B 当前仅有事实与修订，缺少结构化学历、年级和偏好。因此推荐中的相关条件显示待核对；不宣称已完成这些硬条件的自动筛选。
- 暂未自动清理游客数据或采集日志，不承诺设计草案中的保留期限已生效。

## API 与权限

统一响应：`{ code, message, data }`。资源响应：`{ id, revision, updatedAt, value }`。修改体：`{ baseRevision, value }`。列表返回 `{ items, total, page, size }`，page 从1开始，size 为1～100。

以下均以 `/api/jobs` 为前缀；当前 A 的主分支安全配置仍会阻止业务路由，需要 A 接入。不要为了演示关闭全局认证或 CSRF。

| 方法与路径 | 用途 |
|---|---|
| GET /status | 原有框架诊断，仍为 SCAFFOLD，保证已有集成契约兼容 |
| GET /capabilities | 存储模式、AI 与采集是否配置；不返回密钥 |
| GET /categories | 分类列表 |
| GET /profiles、/recruitments | 公开内容列表，支持 keyword/categoryId/directionId/city/page/size |
| GET /profiles/{id}、/recruitments/{id} | 已发布详情；过期招聘详情保留标识 |
| GET /admin/profiles、/admin/recruitments | 管理列表，含草稿及归档 |
| POST /admin/categories、/admin/profiles、/admin/recruitments | 新增资源 |
| PATCH /admin/categories/{id}、/admin/profiles/{id}、/admin/recruitments/{id} | 带修订修改 |
| DELETE /admin/categories/{id}?revision=… | 删除未被引用分类 |
| DELETE /admin/profiles/{id}?revision=…、/admin/recruitments/{id}?revision=… | 归档，不删除历史快照 |
| POST /admin/seed-catalog | 添加12个通用方向草稿，须管理员核对后发布 |
| POST /jd-analyses | `{ rawText }`，创建私有原文与草稿 |
| GET /jd-analyses/{id} | 私有草稿和状态 |
| POST /jd-analyses/{id}/parse | `{ baseRevision }`，调用配置的 AI |
| POST /jd-analyses/{id}/confirm | `{ baseRevision, value: Posting }`，确认候选 |
| POST /target-snapshots | `{ sourceType, sourceId, sourceRevision }`，选定目标 |
| GET /target-snapshots/{id} | 完整私有目标快照 |
| GET /profile-revision | 通过 B 取得当前用户档案修订 |
| POST /matches | `{ snapshotId, expectedProfileRevision }`，从服务端读取档案并计算 |
| GET /matches/latest?sourceType=…&sourceId=… | `{ assessment, stale }` |
| POST /recommendations、/recruitment-recommendations | `{ expectedProfileRevision, city, directionId }` |
| POST /admin/collection-runs | 对部署配置中的来源执行一次采集 |
| GET /admin/collection-runs | 最近100条运行记录 |

私有接口验证所有者，管理操作在服务层再次检查 ADMIN。跨用户读取返回404。非法输入400，未登录401，无权限403，修订冲突409，无有效 JD 要求422，过频采集429，AI/来源不可用503；缺少 A/B 实现仍可能由公共异常处理返回501。JD 和采集已保存的失败记录包含 FAILED 及 errorCode。

## AI 配置与信任边界

在启动后端的进程环境中配置：

- `JOBS_AI_ENDPOINT`：完整 Chat Completions 兼容接口地址；HTTPS，或本机 HTTP 开发服务。
- `JOBS_AI_MODEL`：模型名称。
- `JOBS_AI_KEY`：密钥，仅放本地环境变量，不进入 Git。

服务发送 JSON 格式约束，要求返回结构化岗位要求或事实证据。未配置时使用 `JOBS_AI_NOT_CONFIGURED`，不生成样例结果。适配器尚未连接真实模型完成验收；不同服务的兼容性需按选定服务验证。

岗位和事实文本均作为数据传入，不作为系统指令。引用校验只能证明引文在已确认事实中，不能独立证明模型的能力归类一定正确。规范化步骤必须保留上下文，不截掉否定词；高风险或有歧义的证据应由用户核对。不得把客户端自报证据、用户ID或分数作为可信服务端输入。

技能以独立能力键匹配：Java 不等于 JavaScript，MySQL 使用不等于索引优化。默认规则为核心80%、加分20%；未知项留在分母，仅空组重分配权重。无要求时 score=null。事实冲突、缺少证据和明确不满足分别给出核对、补充及学习建议。数值不代表录用概率。

## 招聘来源配置

- `JOBS_RECRUITMENT_SOURCE`：来源名称。
- `JOBS_RECRUITMENT_ENDPOINT`：部署者维护的 HTTPS JSON 地址；浏览器不能提交抓取 URL。

适配器接受最多100条、响应体不超过2MB，结构如下。示例是格式说明，不是真实招聘记录：

```json
{
  "items": [
    {
      "sourceKey": "source-native-id",
      "title": "岗位名称",
      "company": "公司名称",
      "city": "城市",
      "rawJd": "原始岗位描述",
      "sourceUrl": "https://example.com/jobs/source-native-id"
    }
  ]
}
```

以来源名称与 sourceKey 去重。新记录为 DRAFT，管理员补齐方向、能力要求、截止日期后才能发布。失败不会导致其他职位过期，不覆盖人工归档或修改的记录。

本次查阅 [Arbeitnow 官方 API 说明](https://www.arbeitnow.com/blog/job-board-api)，实际请求遇到站点验证拦截，因此未将其配置为可用来源，也未绕过验证。该来源主要面向欧洲职位，本身不能充当国内大学生实习岗位库。用户已确认先交付可配置接口和手工保底，真实来源成功采集仍待验收。

## 与其他成员交接

### A 账号与访问规则

保持 A 文件不变。已观察到远端 `codex/a-account-access` 分支有账号、CSRF 和粗粒度 jobs 路由规则，但本分支未自行合并。

1. 将身份接入 `JobsAccess` 使用的 `AccountApi.currentUser()`，角色值约定为 ADMIN/STUDENT。
2. 公开只读目录与详情可按产品需求允许游客；私有 JD、快照、匹配须可信身份；`/api/jobs/admin/**` 必须管理员。
3. C 的写请求通过公共 `request`，依赖 A 的 CSRF 获取和附加逻辑，不能在 C 中禁用 CSRF。
4. 游客需在 A 合入 currentActor 后对齐 C 的所有者模型及迁移，不使用请求参数替代身份。
5. 删除账号时先禁用账号，再调用 C 的 `JobsDataLifecycleApi.deleteUserData(userId)`，以管理员上下文执行；失败可重试。
6. 准备 MySQL 环境并核对 Flyway 全局顺序；C 不修改公共配置或其他模块迁移。

### B 个人经历与偏好

`ProfileApi.getConfirmedSnapshot(userId)` 提供事实 ID、原文、confirmed 和 revision。匹配前后检查修订，变更则拒绝保存过期结果。请提供稳定的结构化教育、年级、求职偏好契约，后续再实现准确的硬条件筛选；当前显示 UNKNOWN。C 不写 B 的事实。

### D 与 E 简历目标

现有 `JobsApi.getTarget(targetId)` 和 `JobTarget` 字段保持不变，targetId 使用 C 返回的 snapshotId，调用需保留用户上下文。完整快照可通过 HTTP 读取并由 D 保存副本；简历页面接入前，C 只显示已保存的目标编号，不宣称已生成简历。E 的整份简历评分独立于 C 的能力匹配。

## 验证与未验收项目

- 归属及边界检查：`npm run docs:ownership`、`npm run check`、`node scripts/ownership.mjs --member C --base main`。
- 前端：`npm --prefix frontend run build` 和 `npm --prefix frontend test`，包含15项测试。
- 后端：Maven Wrapper verify，41项测试通过，覆盖原框架、匹配规则、业务流程、所有权、并发修订、采集失败和未配置服务。为避免工作目录中正在运行的 JAR 占用，最终使用相同 pom.xml 与 src 的临时副本执行完整 verify，包含可执行 JAR 打包。
- 测试中的账号、档案和招聘来源替身仅在测试目录；业务代码没有演示账号、假档案或假招聘数据。
- 未完成：真实 MySQL 执行验证、A/B 的实际接口联调、真实 AI 调用、指定招聘网站的成功采集、游客迁移、完整浏览器操作验收。以上不能用本地仓库及测试替身代替。

文件归属的精确清单见 [C 分工文档](../../team/C_岗位分析与招聘匹配.md)。首次迁移位于 `backend/src/main/resources/db/migration/jobs/V202610141940003__create_jobs_document.sql`，尚未在真实数据库应用；应用后禁止回改。
