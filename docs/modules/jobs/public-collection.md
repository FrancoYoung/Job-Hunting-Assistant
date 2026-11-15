# 官方国内实习／校招一键采集

2026-10-28。实现、测试、页面和运行记录均属于 C，仅写 `jobs_document`；不修改其他成员的代码、配置、账号、依赖或已应用迁移。

## 使用方式

使用已有的 ADMIN 网站账号打开 `/admin/jobs`。页面顶部“官方实习与校招采集”默认选择三个来源，也可取消部分来源，点击“一键采集并更新”。任务在后端运行，页面每 2.5 秒刷新状态；离开后任务继续，重新进入可恢复查看。采集完成刷新后台列表，学生在 `/jobs/recruitment` 按公司名称、方向和城市筛选。

每个来源分别记录扫描、符合来源范围、新增、更新、保留人工记录、跳过、采集上限及错误码。更新包括来源核验时间和受管记录状态变化。某个来源失败不影响后续来源；部分失败显示 PARTIAL。接口结构变化、HTTP 拒绝、连接失败和重启中断均保留失败记录。仅“任务已启动”不表示采集已成功。

同一来源至少间隔 60 秒，同一实例只能运行一个官方采集任务。重新启动后，中断记录改为 FAILED。没有启用定时采集。

## 已验证官方来源

| 来源 | 接口与限定 | 官方详情 |
|---|---|---|
| 腾讯音乐 | `GET https://join.tencentmusic.com/api/uc-job/list?page=N`，再读 `/api/uc-job/info?id=ID`；列表和详情均检查 job_type=10/20/30 | [校园招聘](https://join.tencentmusic.com/campus/) |
| 网易 | `POST https://hr.163.com/api/hr163/position/queryPage`，参数 currentPage、pageSize=30、workType="1"、sortType=2；逐条复核 workType="1" | [实习列表](https://hr.163.com/job-list.html?workType=1) |
| 联想 | `GET https://talent.lenovo.com.cn/gateway/sysDict/all` 读取官方地点字典；`/gateway/jobBase/list?projectType=1&pageNum=N&pageSize=30`；逐条检查 projectType=1、publishFlag=1、activateFlag=1 | [应届生列表](https://talent.lenovo.com.cn/position?projectType=1) |

网易接口默认含社会招聘，不能把全职职位当作校招；当前只接入其明确的实习职位。联想当前接入应届生，不声称其已结束的实习项目仍开放。地点必须全部映射到支持的国内城市；海外、混合海外地点或未知地点跳过。

单次腾讯音乐最多 10 页、160 个详情，网易最多 3 页／90 条，联想最多 4 页／120 条。达到上限会显示提示，不能声称覆盖企业全量。未返回的职位不自动下架，避免分页、限量或来源故障导致误删。来源仅为代码固定的 HTTPS 地址，不接受用户自定义爬取 URL、Cookie 或账户；禁用重定向，连接超时 8 秒、请求超时 12 秒，接收响应时限制 2 MB。不绕过验证码或登录。

## 发布、摘要和人工保护

只将可归入现有方向且能从原始要求提取能力线索的职位发布为 ACTIVE。规则对无法确认的软件／硬件方向保持保守；无明确方向或无要求线索的记录跳过。受管记录失去可支持的方向或要求时退回 DRAFT，等待管理员审核。人工改过的记录优先保留。

摘要由规则整理，不复制整篇 JD，不冒充 AI 提取。能力列表保留短来源词；任选语言合并一个范围项，有明确“优先／加分”的句子记为 BONUS。具体职责、学历、毕业范围、薪资等须到企业原文核对，不推断成用户符合的条件。

保留官方链接、职位 ID、招聘类型、多城市、原始内容 SHA-256、核验时间及官网标注日期。腾讯音乐保留原始发布日期，网易使用官网更新时间，联想未披露日期则留空；页面统一显示“官网标注日期”，不会把采集日期冒充发布时间。当前公开招聘记录的 `validUntil` 统一为 `2027-02-10T23:59:59Z`；没有明确有效期的其他记录仍在核验后 7 天转为 RECHECK 并退出有效列表，这是本站复核期限，不是企业停止招聘日期。

受管职位稳定 ID 分别为 `public-tme-job-ID`、`public-netease-job-ID`、`public-lenovo-job-ID`，不按城市拆分。重复采集刷新同一记录与核验时间，不增加重复职位。`IMPORT/import-职位ID` 保存上次受管修订，与原腾讯音乐运维脚本兼容。只有标记修订等于当前职位修订时才可更新；缺少标记、人工编辑或人工归档均保留。保存职位和标记使用 MySQL 事务及乐观修订校验，不覆盖并发编辑。

优先复用现有已发布画像；空数据库可从真实要求建立 `public-campus-*` 参考方向。已存在但被人工取消发布的方向不会被自动重新发布。采集不会更改历史目标快照或写入学生经历。

## HTTP 与本地初始化

- `GET /api/jobs/admin/public-collection/sources`：固定来源目录。
- `GET /api/jobs/admin/public-collection/runs`：最近 30 次任务和分来源结果。
- `POST /api/jobs/admin/public-collection/runs`：`{"sources":["TME_CAMPUS","NETEASE_INTERNS","LENOVO_CAMPUS"]}`，立即返回 RUNNING 任务。

三个接口均通过 A 的公开身份接口校验 ADMIN，写请求继续使用 A 的会话及 CSRF 防护。原有 `/admin/collection-runs` 是可选的自定义 JSON 来源草稿导入，页面另列，不影响三个内置来源。

可信本地运维可临时设置进程环境变量 `JOBS_CAMPUS_BOOTSTRAP=TME_CAMPUS,NETEASE_INTERNS,LENOVO_CAMPUS` 后以已有 MySQL 配置启动；ApplicationReady 后运行完全相同的后台队列、导入器和修订保护。默认未设置，不开放匿名写入口。首次真实入库使用此方式，没有创建或提权网站账号；完成后清除临时变量并正常重启。网站管理员与 MySQL root 是不同身份。

## 验证范围

本机最终 MySQL 核对：158 条 ACTIVE（腾讯音乐 79、网易实习 48、联想应届生 31），13 条 DRAFT 退出前台（腾讯音乐 4、联想 9）。最新三来源任务均 SUCCEEDED，腾讯音乐扫描 128／符合来源范围 124，网易扫描 90／符合 90（达到分页上限），联想扫描 80／符合 79。重复采集更新稳定 ID，方向规则收紧时受管记录退草稿；C 原有公开画像与人工记录保持可用。核对摘要见 [collection-verification.json](data/collection-verification.json)，数量为本次快照，后续采集会变化。

最终检查：`npm run docs:ownership`、`npm run check`、C 归属检查、前端 build 与 103 项测试、Python 8 项测试、Maven Wrapper verify 共 266 项（1 项显式联网测试默认跳过）通过。此前已显式运行联网来源测试，三个来源均返回真实数据；最终版本又使用同一正式服务实际入库 MySQL。

后端覆盖解析、国内范围、实习／应届生限定、上下架标记、未知日期、分类规则、重复更新、人工编辑／归档保护、缺标记保护、来源 URL 限制、异步状态、分来源失败、限流、并发控制、重启恢复和非管理员拒绝。前端覆盖选择来源、CSRF 契约、恢复运行任务、轮询完成后刷新、失败提示、限流与网络重试。

真实接口探测与真实 MySQL 入库独立验证；浏览器核对学生端公司搜索及来源详情。没有可用的网站 ADMIN 登录凭据，因此不声称完成了真实管理员登录后的按钮点击验收；按钮到后端的契约、权限和任务流程有自动化测试，同一服务已完成实际采集。无需修改 A 来绕过登录。
