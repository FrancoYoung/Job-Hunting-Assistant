# C 岗位与匹配模块

负责人：C。初次交付日期：2026年10月14日；页面与流程修复：2026年10月28日，分支 `codex/c-flow-fixes`。

官方采集现已接入真实公开来源和 MySQL；本次修复和页面操作顺序、验证范围、需要 A/B/D 配合的工作见 [流程与协作清单](integration-handoff.md)。当前仍不能将规则测试通过理解为真实档案、AI 和简历生成已完成联调。

2026年10月28日已通过腾讯音乐官方公开接口采集并导入3个分类、12个参考画像和30个国内实习／校招职位，已在 MySQL 及前端核对展示。来源、重复导入保护、刷新命令与数据时效说明见 [公开数据接入](public-data.md)。此快照为首批基线；现已增加网易实习、联想应届生与后台一键采集更新，详见 [官方采集运行说明](public-collection.md)。内置官方来源无需额外配置账号或密钥，定时采集未启用。

本次交付岗位画像与招聘管理、JD 分析和人工核对、可复算匹配、目标快照、采集适配器、四个业务页面及测试。按照用户确认的边界，仅修改 C 的代码；A 接通身份和访问规则，AI 与采集服务在未配置时明确提示并保留人工流程。不能把本次代码交付解释为整个平台已完成端到端验收。

## 已实现功能

| 功能 | 行为 |
|---|---|
| 分类与画像 | 两级分类、重名与引用检查；草稿、发布、归档；修改需携带修订 |
| 初始岗位库 | 管理员一次添加12个常见实习方向草稿，幂等且不覆盖已有数据，审核后发布 |
| 招聘管理 | 手工录入、修改、归档，分页与关键词／方向／城市筛选；过期职位不进入有效列表 |
| JD 分析 | 原文保存；可配置 AI 提取；候选人工编辑确认；原文引用校验；失败记录与重试 |
| 匹配 | 读取 B 的确认档案；AI 提取证据，纯规则算分；检查事实引文、修订与冲突；输出补充提示或学习建议 |
| 推荐 | 在当前筛选下优先展示有已确认经历依据的有效职位及其原文。结果不足 5 条时，依次补充符合求职偏好的职位和近期更新的职位，并标明推荐依据。 |
| 快照 | 三种来源 CATALOG/JD/RECRUITMENT；选定时保存完整内容；同用户同来源修订幂等；来源变化不改旧快照 |
| 最近结果 | 每个用户每个目标来源覆盖保存最近结果；保存事实、规范化证据、目标、规则版本；读取时核对修订与职位过期状态 |
| 采集 | 腾讯音乐／网易／联想官方来源异步一键采集更新，分来源结果、限频、人工修订保护、7天复核；另保留自定义 JSON 草稿导入 |
| 用户数据清理 | 提供给 A 的管理员删除编排接口，只删除指定用户的 C 私有数据，允许重试 |
| 前端 | 岗位浏览和匹配、JD 核对、招聘浏览、分类／画像／招聘后台；展示真实请求错误、空状态和冲突 |

## 实现与设计草案的差异

原 [详细设计](design.md) 保留为需求草案。本次按以下实际实现对接：

- 数据库采用单张 C 专属表 `jobs_document`，按 CATEGORY、PROFILE、RECRUITMENT、JD、SNAPSHOT、MATCH、COLLECTION、IMPORT、PUBLIC_COLLECTION 区分记录，公共字段为 id、owner_id、revision、payload、updated_at。结构化内容保存为 JSON，关系及发布校验在 C 服务层完成。面向课程项目的小规模单实例使用；大量职位和多实例写入时需后续拆表、增加分类唯一约束及数据库筛选。
- local 模式使用内存仓库，明确返回 `LOCAL_VOLATILE`，重启后清空；mysql 模式使用 JDBC 与 Flyway，返回 `MYSQL`。内存测试不等于 MySQL 联调通过。
- JD 分析采用有超时的同步调用，先创建草稿，再显式解析和确认。FAILED 记录的 HTTP 响应表示已保存失败状态，不代表解析成功。
- 后台在线采集仍采用部署者配置的规范化 JSON 适配器；本次另提供 C 范围的腾讯音乐官方公开接口采集／本地导入脚本，并实际导入首批数据。未启用定时采集或跨站合并；采集摘要与人工修改的保护规则见公开数据接入文档。
- 已通过 A 的 `currentActor()` 区分登录用户和游客。游客可浏览公开岗位，私有 JD、快照与匹配暂要求登录；游客请求私有操作返回 403 `JOBS_LOGIN_REQUIRED`，不再用 401 触发全局“登录已过期”。游客持有和迁移 C 数据仍待 A/C 对齐所有者与编排契约，不从请求参数推断身份。
- 推荐读取 B 公开接口提供的已确认经历和求职偏好。页面筛选用于限定候选，已确认偏好用于排序。学历和年级缺少可核对的数据时显示待核对。
- 暂未自动清理游客数据或采集日志，不承诺设计草案中的保留期限已生效。

## 岗位选材（2026-12-16）

定向简历使用与岗位推荐相同的本地证据和判断规则，按核心与加分要求返回相关经历编号。仅保留匹配或部分匹配且无明确否定的引用。读取时检查目标归属和档案修订，不调用外部模型，不写入最近一次岗位分析。单岗分析排除档案基础联系字段。所有要求均待核对时，前端展示待补信息，并保留能够明确判断的真实零分。

## API 与权限

2026-11-02 新增公司目标公开详情 `JobsApi.getTargetDetails(targetId)` 与 `GET /api/jobs/target-snapshots/{id}/details`，返回原有 JobTarget、公司、职责、JD、来源 URL 和核验时间。继续校验目标所有者；原 JobTarget 字段不变。前端从 `@/modules/jobs` 导出 JobsTargetPicker 和 getTargetDetails，供 D/E 选择公司职位。保存目标后可直接进入定向简历或 AI 优化。

统一响应：`{ code, message, data }`。资源响应：`{ id, revision, updatedAt, value }`。修改体：`{ baseRevision, value }`。列表返回 `{ items, total, page, size }`，page 从1开始，size 为1～100。

以下均以 `/api/jobs` 为前缀。A 的安全配置已允许可信游客或登录用户访问 C 业务路径，后台仍要求 ADMIN；C 继续在服务层校验登录与所有者。认证及 CSRF 保持启用。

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
| GET /target-snapshots/{id}/materials?profileRevision=… | 返回目标与档案修订和各项要求的标签、分组、权重及 `factIds`，档案过期返回 409 |
| GET /profile-revision | 通过 B 取得当前用户档案修订 |
| GET /profile-readiness | 只读前置检查，区分 LOGIN_REQUIRED、NOT_READY、EMPTY、READY、UNAVAILABLE；不返回经历内容 |
| POST /matches | `{ snapshotId, expectedProfileRevision }`，从服务端读取档案并计算 |
| GET /matches/latest?sourceType=…&sourceId=… | `{ assessment, stale }` |
| POST /recommendations、/recruitment-recommendations | `{ expectedProfileRevision, city, directionId, keyword?, categoryId?, education?, includeAlternatives? }`，无需外部 AI。`includeAlternatives: true` 时可省略修订，由服务端读取当前资料。有经历依据的结果标为 `EXPERIENCE`。补充结果标为 `PREFERENCE` 或 `DISCOVERY`，`match` 为空。 |
| POST /admin/collection-runs | 对部署配置中的自定义 JSON 来源执行一次草稿采集 |
| GET /admin/public-collection/sources | 三个内置官方来源目录，ADMIN |
| GET /admin/public-collection/runs | 官方采集任务与分来源结果，ADMIN |
| POST /admin/public-collection/runs | 对选定官方来源启动后台采集更新，ADMIN；返回 RUNNING |
| GET /admin/collection-runs | 最近100条运行记录 |

私有接口验证所有者，管理操作在服务层再次检查 ADMIN。跨用户读取返回404。非法输入400，未登录401，无权限403，修订冲突409，无有效 JD 要求422，过频采集429，AI/来源不可用503；缺少 A/B 实现仍可能由公共异常处理返回501。JD 和采集已保存的失败记录包含 FAILED 及 errorCode。

## AI 配置与信任边界

在启动后端的进程环境中配置：

- `JOBS_AI_ENDPOINT`：完整 Chat Completions 兼容接口地址；HTTPS，或本机 HTTP 开发服务。
- `JOBS_AI_MODEL`：模型名称。
- `JOBS_AI_KEY`：密钥，仅放本地环境变量，不进入 Git。

JD AI 解析和单岗 AI 匹配使用模型提取结构化岗位要求或事实证据。未配置时返回 `JOBS_AI_NOT_CONFIGURED`。岗位列表的「根据我的经历推荐」在本地按规则匹配。登录后没有已确认经历也可以查看补充职位，保存并确认经历后可以查看更多有依据的匹配。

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

本次查阅 [Arbeitnow 官方 API 说明](https://www.arbeitnow.com/blog/job-board-api)，实际请求遇到站点验证拦截，因此未将其配置为可用来源，也未绕过验证。该来源主要面向欧洲职位，本身不能充当国内大学生实习岗位库。用户已确认先交付可配置接口和手工保底，该接口没有配置为来源；后续已验证的国内企业来源见 [官方采集说明](public-collection.md)。

## 与其他成员交接

### A 账号与访问规则

保持 A 文件不变。当前 main 已包含 A 的身份、CSRF 和 jobs 路由规则；C 在此基础上通过公开 API 校验用户。

1. 将身份接入 `JobsAccess` 使用的 `AccountApi.currentUser()`，角色值约定为 ADMIN/STUDENT。
2. 公开只读目录与详情可按产品需求允许游客；私有 JD、快照、匹配须可信身份；`/api/jobs/admin/**` 必须管理员。
3. C 的写请求通过公共 `request`，依赖 A 的 CSRF 获取和附加逻辑，不能在 C 中禁用 CSRF。
4. C 已识别 currentActor 的游客类型，但游客持有 C 私有数据及登录迁移仍需与 A 对齐；不使用请求参数替代身份。
5. C 保留旧的 `JobsDataLifecycleApi.deleteUserData(userId)` 管理员清理接口，但它不是 A 新版删除编排的参与者适配器；完整协作要求见流程与协作清单，不能宣称删除编排已接通。
6. 准备 MySQL 环境并核对 Flyway 全局顺序；C 不修改公共配置或其他模块迁移。

### B 个人经历与偏好

`ProfileApi.getConfirmedSnapshot(userId)` 提供事实 ID、原文、confirmed 和 revision。匹配前后检查修订，变更则拒绝保存过期结果。请提供稳定的结构化教育、年级、求职偏好契约，后续再实现准确的硬条件筛选；当前显示 UNKNOWN。C 不写 B 的事实。

### D 与 E 简历目标

现有 `JobsApi.getTarget(targetId)` 和 `JobTarget` 字段保持不变，targetId 使用 C 返回的 snapshotId，调用需保留用户上下文。完整快照可通过 HTTP 读取并由 D 保存副本；简历页面接入前，C 只显示已保存的目标编号，不宣称已生成简历。E 的整份简历评分独立于 C 的能力匹配。

## 验证与未验收项目

- 归属及边界检查：`npm run docs:ownership`、`npm run check`、`node scripts/ownership.mjs --member C --base main`。
- 2026年10月28日 C 测试：前端19项、后端42项通过，另有8项公开数据脚本测试；全仓前端98项、后端253项通过。覆盖筛选保留、JD 匹配、游客门槛、来源追溯、多城市、复核周期与快照结构；记录见流程与协作清单及公开数据接入文档。
- 测试中的账号、档案和招聘来源替身仅在测试目录；业务代码没有演示账号、假档案或假招聘数据。
- 本机 MySQL 已连接且 C 迁移执行成功；已成功采集并导入首批腾讯音乐官方数据，核对真实列表和详情。尚未完成：真实管理员岗位增改发布的浏览器验收、B 的真实档案匹配、真实 AI 调用、真实管理员登录后的采集按钮点击验收、游客数据迁移、D 目标接入。以上不能用内存仓库及测试替身代替。

文件归属的精确清单见 [C 分工文档](../../team/C_岗位分析与招聘匹配.md)。首次迁移位于 `backend/src/main/resources/db/migration/jobs/V202610141940003__create_jobs_document.sql`，已在本机 MySQL 应用，本次未修改迁移。


## 2026-11-03：岗位子导航

“职位 / 粘贴 JD 分析 / 公司”由 C 的公开 JobsNavigation 组件提供，A 在公共布局中将其放在主导航下方、main 内容之外。三个公开岗位页面均只显示这一处导航，当前页面单独高亮，游客也可使用。子导航 sticky top:0，滚动至主导航离开视口后继续吸顶；窄屏可横向滚动。管理员专属入口仍仅对管理员展示，后台原有页内导航保持不变。

## 2026-11-03：招聘职位列表与详情

- `/jobs` 现在读取具体公司的招聘职位（`recruitments`），不再将通用岗位方向作为招聘信息展示。采用上方搜索与筛选、左侧职位卡片、右侧岗位 AI 服务的布局；无有效记录时显示真实空列表，不植入模拟职位。
- 搜索支持公司或职位名称；筛选使用已有的岗位分类、城市和学历。服务端列表及招聘推荐新增可选 `education` 参数，先筛选再分页/推荐；旧调用不传参数时行为不变。学历筛选只筛选招聘原文，不推断用户学历或录用资格。
- 卡片进入 `/jobs/positions/:id` 独立详情页，展示职责、核心/加分要求、原始描述及来源。返回列表恢复网址中的筛选与页码。错误与空状态分别展示，过期/待复核职位提示核对来源。
- 保留招聘推荐、经历匹配、最近分析和保存岗位目标，继续使用原有公开 API、身份检查与 CSRF。D/E 接收的岗位快照接口未变化。游客可查看公开列表与详情，写入和私有分析仍需登录。
- 在职位详情或已确认的 JD 中点击“分析经历匹配”，页面会显示分析进度，完成后定位到匹配依据或错误提示。“查看匹配结果”返回页面上已有的结果。“查看最近分析”读取该岗位上次保存的结果，并标记已过期的分析。这两项查看操作都不会重新调用 AI。
- 不展示没有对应数据的薪资、公司规模、毕业年份、HR 在线或虚构品牌图标。本轮没有新增招聘记录、修改数据库迁移或更改 AI 配置。
- 浏览器 populated-card 验收使用 `.cache` 中独立的只读测试页面与虚构响应，不写入数据库，也不打包到生产页面。

## 2026-11-03：公司目录与公司详情弹窗

- `/jobs/recruitment` 改为公司卡片网格，按有效招聘记录中的公司名称聚合，支持公司名称搜索、刷新及加载/失败/空状态。公司资料会补充已核验的行业、上市信息、业务方向、官方介绍和招聘概览；未收录简介的公司仍显示真实职位并使用首字标识，不为填满网格添加虚构公司。
- 公司详情使用原生模态弹窗，包含公司标识、本站在招数量、简介、招聘城市/类型及招聘职位两个页签。支持关闭、Esc、点击遮罩、键盘切换页签，弹窗打开时限制背景交互和页面滚动。
- 公司职位直接复用 `RecruitmentCard` 和已有招聘详情接口，不复制一套职位数据。点击职位后，返回入口恢复原公司、页签和公司搜索条件；返回地址严格限定 `/jobs` 与 `/jobs/recruitment`。
- 聚合读取公开招聘接口的全部分页后再显示公司数量，去重职位与城市。遇到分页变化/后续页失败时显示可重试错误，不展示不完整统计；超过 5000 条时引导到职位搜索。无需新建后端接口、数据表或改变鉴权。
- 网易与联想简介为 2026-11-03 核验的官方资料摘要，腾讯音乐娱乐集团简介为 2026-11-15 核验的官方投资者关系资料；源码中的元数据不包含招聘数量。未来新增公司会自动进入目录，暂未收录简介时明确提示，不猜测融资、规模或 HR 状态。没有可核验的公司相册，因此未展示照片区。

### 公司资料与标识来源

- 网易公司介绍与上市信息：[公司官网](https://www.netease.com/)。标识使用该官网引用的[官方图片精灵](https://cms-bucket.ws.126.net/2019/12/19/cf143f1465dc403c86cb7dc5e86a2c90.png)，通过 CSS 背景定位显示原标识，不重绘 logo。
- 联想公司介绍：[官方招聘站公司介绍](https://talent.lenovo.com.cn/understand/introduce)；上市信息：[投资者关系公司资料](https://investor.lenovo.com/sc/about/profile.php)。标识来自该官方站的[图片资源](https://investor.lenovo.com/sc/images/global/logo.jpg)。
- 腾讯音乐娱乐集团公司介绍：[官方投资者关系页面](https://ir.tencentmusic.com/Overview)；上市信息为 NYSE: TME、HKEX: 1698。页面使用文字标识，避免引入未经核验的外部图片资产。
- 标识仅用于识别对应公司，版权与商标权属于各自权利人。资产随前端本地打包，不依赖运行时外链下载。
