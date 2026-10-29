# P6 本机运行、故障演练与交付复现

本手册对应 D 的中文 A4 单页范围。当前支持真实登录/MySQL/手工编辑/版本/PDF；B 确认事实、E 完整 v1 协作与照片 provider、真实模型生成仍未验收。不能把本机验收环境当生产部署。最新结果见 [验收记录](../P6-真实联调与交付验收记录.md)和[依赖核查](dependencies.md)。

## 1. 启动前提

- Java 21、项目 Maven Wrapper、Node 22.12+ 与锁文件对应前端依赖。已有本机工具可 `source .tools/resume-p0/env.sh`；该忽略目录不是仓库交付物，新机器按 [P0 环境记录](../P0-环境与工程基线验收记录.md)配置。
- 独立 MySQL 8.4，五个模块的 Flyway 目录沿用 A 配置。`DB_URL`、`DB_USER`、`DB_PASSWORD` 从安全环境注入。当前验收使用 `127.0.0.1:3307/job_assistant_resume_p2`，SSL REQUIRED；不可把下面故障演练指向共享或生产库。
- 按 [P1 运行说明](../p1/runtime.md)准备并冻结 XeLaTeX、宏包、字体、Poppler 和 Python。当前验证为 macOS `sandbox-exec`；Linux/Windows 适配和 RSS/容器内存硬限制仍待 A/运维。
- 新增五条 D 迁移、累计十张 D 表，本轮 P6 不增加迁移。已有迁移不得编辑或清空数据库规避错误，详见 [待合并说明](merge-notes.md)。

生成模型配置只应放服务器环境，不能写进前端或提交真实密钥。当前常规验收不会设置模型密钥，不调用收费模型；未来接通时同时核对 E 外部数据处理同意与完整事实验证，不能只设置模型 key 就开放生成。

## 2. 构建和本机启动

在仓库根目录执行：

```bash
npm --prefix frontend ci
npm --prefix frontend run build
npm --prefix frontend test
(cd backend && bash mvnw -B verify)
npm run docs:ownership
npm run check
node scripts/ownership.mjs --member D --base main
```

上面的普通 Maven 调用可能跳过需要显式环境开关的真实 MySQL/PDF 测试，不能据此声称本手册完整验收通过。本机完整后端验收应先停止应用，避免协调器锁争用，再执行：

```bash
source .tools/resume-p0/env.sh
python3 .tools/resume-mysql/manage.py start
source .cache/resume-p2/mysql/backend.env
export RESUME_MYSQL_TEST=true
export RESUME_PDF_TEST=true
(cd backend && bash mvnw -B verify)
```

`.tools` 和 `.cache` 是既有本机准备结果。新机器应自行建立等价的隔离测试库、账号与冻结编译资源，真实持久化测试有库名/端口断言，不要通过删除断言改用业务库。

启动后端（当前根目录工作方式，日志仅写忽略目录）：

```bash
mkdir -p .cache/resume-p6
java -jar backend/target/backend-0.0.1-SNAPSHOT.jar \
  --spring.profiles.active=mysql --server.address=127.0.0.1 --server.port=18083 \
  --resume.pdf.python=/opt/homebrew/bin/python3 \
  --spring.datasource.hikari.connection-timeout=1000 \
  --spring.datasource.hikari.validation-timeout=500 \
  > .cache/resume-p6/backend.log 2>&1 &
P6_BACKEND_PID=$!
```

上述 Python 绝对路径仅对应本机；其他环境替换为已验证的解释器。D 会从根目录发现模板及桥；不同工作目录显式设置 `--resume.pdf.root=/absolute/repository/root`。PDF 运行配置与限额见 [P3 编译桥](../p3/runtime-bridge.md)，当前照片字节扩展以 [P5 集成](../p5/integration.md)为准。

前端本机启动无需改共享 `vite.config.ts`：

```bash
node docs/modules/resume/p6/start-vite.mjs
```

默认 `127.0.0.1:5175` 代理 `127.0.0.1:18083`，可通过 `RESUME_FRONTEND_PORT` 和 `RESUME_BACKEND_ORIGIN` 指定其他本机端口；拒绝外部地址。打开 `/resumes` 后真实注册/登录。进程存在或 `/api/health` 为 UP 只证明应用进程响应；还应以已登录的简历读取及一次真实 PDF 操作确认业务可用。

当前应观察到手工工作流可用，生成、候选、评分与照片的能力接口报告未就绪；不要开启默认成功 provider。详细请求样例见 [P2 API](../p2/persistence.md)、[P3 导出](../p3/exports.md)、[P4 生成](../p4/generation.md)、[P5 候选/评分/照片](../p5/integration.md)。

## 3. 真实验收顺序

所有脚本仅接受回环地址，使用虚构账号与简历。报告可归档，`state.json`、cookies、管理员凭据不能离开忽略目录。Python HTTP/PDF 脚本需要已有 `pypdf`；本轮使用 `/opt/anaconda3/bin/python`。

先执行浏览器和现有回归：

```bash
node docs/modules/resume/p6/verify-browser.mjs
python3 docs/modules/resume/p2/verify-http.py run --base-url http://127.0.0.1:18083
/opt/anaconda3/bin/python docs/modules/resume/p3/verify-http.py --base-url http://127.0.0.1:18083
python3 docs/modules/resume/p4/verify-http.py --base-url http://127.0.0.1:18083
python3 docs/modules/resume/p5/verify-http.py --base-url http://127.0.0.1:18083
```

浏览器脚本默认使用本机 Chrome 和现有 Playwright；可用 `CHROME_EXECUTABLE`、`RESUME_PLAYWRIGHT_MODULE`、`RESUME_BROWSER_BASE` 指定已安装工具。它在一处将真实服务器已经提交的保存响应断开，在另一处延迟真实响应，以验证网络不确定性；没有伪造业务成功或注入 E 替身。浏览器必须完成并关闭后再停止后端。

P2 第一阶段会打印私人 state 路径，保留到真实进程重启后用 `restart-check --state <该路径>` 验证并清理。P3/P4/P5 脚本自行删除各自测试简历。

P6 的 [verify-release.py](verify-release.py) 增加真实管理员隔离、两个 C 私有岗位快照、PDF 重启稳定性及数据库故障恢复。准备独立验收管理员：使用 A 的 `mysql,account-admin-bootstrap` 非 Web 初始化流程，仅在测试库没有管理员时创建新虚构管理员；已有管理员时使用授权凭据，禁止直接 SQL 提权。入口与规则见 [A 账号说明](../../account/README.md)。将 `{ "username": "…", "password": "…" }` 存为仓库 `.cache` 内权限 600 的 JSON，不在终端命令历史中明文传递密码。

```bash
/opt/anaconda3/bin/python docs/modules/resume/p6/verify-release.py prepare \
  --backend-pid "$P6_BACKEND_PID" --admin-credentials .cache/resume-p6/admin.json
```

记录脚本输出的 `state.json` 路径。停止并核实旧后端退出，按相同参数启动新后端并记录新的 PID；数据库保持运行。再执行：

```bash
/opt/anaconda3/bin/python docs/modules/resume/p6/verify-release.py restarted \
  --backend-pid "$P6_BACKEND_PID" --state <P6输出的state.json>
python3 docs/modules/resume/p2/verify-http.py restart-check --state <P2输出的state.json>
```

这里的 `<…>` 为需替换的路径，不是可直接执行的 shell 字面量。脚本检查真实 Java 命令及 PID 变化；只重新登录或重新创建 service 对象不算真实进程重启证据。

## 4. 独立测试库故障演练

仅在确认其他验收请求已结束、MySQL UUID/库名与专用实例一致时执行。为快速得到可观察错误，本轮后端额外使用 `--spring.datasource.hikari.connection-timeout=1000 --spring.datasource.hikari.validation-timeout=500`；这是本机演练参数，未修改共享配置，也不是生产默认建议。

```bash
python3 .tools/resume-mysql/manage.py stop
/opt/anaconda3/bin/python docs/modules/resume/p6/verify-release.py storage-down \
  --backend-pid "$P6_BACKEND_PID" --state <P6输出的state.json>
python3 .tools/resume-mysql/manage.py start
/opt/anaconda3/bin/python docs/modules/resume/p6/verify-release.py recovered \
  --backend-pid "$P6_BACKEND_PID" --state <P6输出的state.json>
```

数据库不可用时 A 在每次请求重新验证身份，真实响应为 `503 ACCOUNT_STORAGE_UNAVAILABLE`，D 尚未执行写入。恢复库后连接池可能仍短暂持有失效连接；脚本先做最长 30 秒的已鉴权只读探测，再执行保存。不要把端口恢复或进程 UP 当作已恢复业务。当前演练在同一后端 PID 下验证原内容/PDF不变、同 operation 重试一次保存、新修订 PDF 编译成功。

`recovered` 清理 D 测试简历/导出，随后禁用保留 C 测试数据的专用账号。C 无公开单项 JD/snapshot 删除 HTTP，A 的全账号清理参加者又未齐，因此 **两条虚构 JD 与两条目标快照保留**；不直写 C 表，也不创建 D 清理后门。A 测试账号、管理员以及最小操作回执/墓碑可能保留。全账号删除预检明确为 DEPENDENCY_NOT_READY，不能声称账号级清理已完成。

中途失败时先按私人 state 核对已创建资源，使用所属账号与正常 HTTP 删除对应 D 简历；不清空整库，不删除其他测试或用户资源。报告仅写错误码，不输出响应中的凭据或个人内容。

## 5. 样例与交付判定

PDF 应同时检查 A4 单页、中文/英文/特殊字符完整、嵌入字体、图片和页面边界，并用 Poppler 渲染目视检查。样例与截图见 [artifacts](artifacts/)，验收矩阵区分本轮真实结果、模块替身及暂缓项。旧阶段的历史报告保留原日期与数字，不覆盖成当前结果。

单独复跑固定模板的容量边界（不需要运行后端，但需要 P1 冻结编译资源）：

```bash
/opt/homebrew/bin/python3 docs/modules/resume/p6/verify-layout.py
```

脚本只更新 P6 的样例与 `layout-verification.json`，验证临界样例仍为一页、再增加一条描述返回 OVERFLOW 且旧 PDF 不变；随后必须目视检查新生成的 `artifacts/near-capacity.png`。本次容量仅对应冻结模板、字号与内容，不能当作所有简历的统一字数上限。

本轮只关闭已核对 PID 的验收 Java/Vite 和同 UUID 的独立 MySQL，确认临时任务目录为空。交付前再运行 ownership、模块边界、diff 空白、文档链接和产物摘要检查。提交/推送/合并尚未授权，不在本手册自动执行；跨成员协议和目标部署仍需提供方核对。
