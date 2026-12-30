# <img src="frontend/src/shared/assets/falcon.svg" width="48" alt=""> 见机 JobHunting

**见机是面向大学生实习与校招的 AI 求职助手。** 你只需把课程项目、竞赛和实习经历整理一次，就能对照不同岗位的要求挑选素材，分别制作简历，跟进每次投递。

[项目亮点](#求职痛点与项目亮点) · [功能一览](#功能一览) · [本地运行](#本地运行) · [架构与协作](docs/architecture.md) · [提交前检查](#提交前检查)

## 求职痛点与项目亮点

**同一个校园项目，投两个岗位，简历该怎么写？**

假设你在校园活动报名系统中负责报名接口和数据统计。见机会对照岗位要求标出相关经历，帮你决定这一版简历该突出哪些细节。

- **后端开发实习生**｜开发活动报名接口，提交时校验学生是否已报名，防止重复提交。
- **数据分析实习生**｜用 SQL 按活动类型汇总报名人数，比较不同类型活动的报名情况。

| 求职时的困惑 | 见机怎么帮你 |
| --- | --- |
| 项目散落在多份旧简历里，每次都要重新整理 | **经历可复用。** 导入旧简历，对照原文核对每段经历。编辑某份简历时，经历库里的原始记录保持不变。 |
| 看完岗位描述，还是不知道自己够不够格 | **匹配有依据。** 对照核心要求和加分项，查看哪些经历能证明你的能力，哪些要求暂时缺少材料支持。 |
| AI 把“参与”写成了“主导”，还添了没统计过的数据 | **改写可以核对。** AI 对照已确认的经历检查修改建议，信息不足时会追问。默认由你逐项决定是否采纳。 |
| 收到面试通知，却想不起当时投了哪一版 | **投递有记录。** 把导出的简历版本加入对应岗位的投递备注，面试前可以回看当时的内容。 |

## 功能一览

首次使用可从首页进入 **四步求职向导**（`/journey`），依次整理经历、选择岗位、制作简历、导出 PDF。已有简历或目标职位时，也可以直接从对应入口开始。

| 功能 | 可以做什么 | 页面入口 |
| --- | --- | --- |
| [个人经历库](docs/modules/profile/README.md) | 手动录入、粘贴文本或导入文字型 PDF，拆分、核对和去重，按需恢复历史记录 | `/profile` |
| [职位与匹配](docs/modules/jobs/README.md) | 按城市和关键词找职位，或粘贴岗位描述（JD），核对要求、分析匹配情况并保存目标 | `/jobs` · `/jobs/jd` |
| [简历工作台](docs/modules/resume/README.md) | 按目标岗位推荐相关经历，手动调整取舍和顺序，切换模板、恢复版本、导出 PDF | `/resumes` |
| [AI 简历优化](docs/modules/ai-tools/README.md) | 围绕具体简历对话改写，查看评分和修改建议，也可使用中英互译与证件照工具 | `/ai-tools` |
| 投递追踪 | 按公司和岗位记录投递阶段，在日历中查看截止日期和面试安排 | `/applications` |
| 求职社区 | 分享求职经验，讨论简历写法和面试问题 | `/community` |

职位信息以企业官方招聘页为准。请在企业指定渠道完成投递，再回到见机更新进度。

## 本地运行

见机是一个基于 Vue 3、TypeScript、Spring Boot 和 MySQL 的 Web 应用。体验完整求职流程请先配置 [MySQL 模式](#mysql-模式)，再启动前后端。AI 对话和评分还需在本地配置 `DEEPSEEK_API_KEY`，详见 [AI 简历助手配置与授权](docs/modules/ai-tools/resume-agent-20261111.md)。

### 环境

- Node.js 22.12 或以上的兼容版本，建议使用 22.x LTS；npm 10 或以上。
- JDK 21，设置 `JAVA_HOME`；已提供 Maven Wrapper，无需全局安装 Maven。
- MySQL 8.4 用于业务开发。默认 `local` 模式不连接数据库，注册/登录明确返回 501；`mysql` 模式启用持久化账号。
- 前端依赖版本在 `frontend/package-lock.json` 固定；后端版本在 `backend/pom.xml` 固定。

### 一键启动和停止

Windows 下在仓库根目录运行，无需分别打开两个终端：

```powershell
.\scripts\start-dev.ps1
```

停止由该脚本启动的前后端：

```powershell
.\scripts\stop-dev.ps1
```

启动脚本会检查 Node.js 和 JDK；未设置 `JAVA_HOME` 时尝试从 PATH 中的 `javac.exe` 定位 JDK。Node.js、npm 和 JDK 本身需提前安装。首次使用、依赖文件变化或依赖缺失时自动执行 `npm ci`；每次使用 Maven Wrapper 增量构建后端并下载缺少的依赖。首次运行需要网络，Maven 构建使用本机配置的仓库。

两个服务在后台启动，健康检查通过后才提示成功，随后可以关闭启动终端。再次启动不会创建重复进程；部分启动失败会清理本次启动的服务。后端以构建好的 JAR 运行，修改 Java 代码后需先停止再启动；前端保留 Vite 热更新。自动构建不运行测试，提交前仍需执行下方检查命令。

进程记录与日志在 `.cache/dev-runtime/`，不会提交到 Git：

| 文件 | 用途 |
|---|---|
| `processes.json` | 本仓库启动的 PID、创建时间和进程身份 |
| `npm-install.log` | 前端自动依赖安装日志 |
| `maven-build.log` | 后端构建和依赖下载日志 |
| `Frontend.out.log` 与 `Frontend.err.log` | 前端运行日志 |
| `Backend.out.log` 与 `Backend.err.log` | 后端运行日志 |

停止脚本会核对 PID、创建时间、可执行文件和本仓库标识，再关闭对应进程树；不会按端口强杀其他程序，不删除日志、依赖或数据库。手动启动的服务请在原终端停止，否则一键启动会提示 5173 或 8080 端口被占用。服务运行期间不要删除或修改进程记录。启动和停止操作不能同时执行。

若 PowerShell 的执行策略阻止脚本，可仅对本次进程使用：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\start-dev.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\stop-dev.ps1
```

脚本为 Java 网络临时文件指定仓库内目录，避免部分 Windows JDK 在系统临时目录下启动时报 `Unable to establish loopback connection`。默认启动等待上限为每个服务 120 秒，可用 `-TimeoutSeconds 180` 调整；依赖下载和构建耗时不计入该上限。

### 分别启动

需要单独调试时，前端仍可运行 `npm --prefix frontend ci` 和 `npm --prefix frontend run dev`，Windows 后端仍可运行 `.\scripts\dev-backend.ps1`。这些手动启动的进程不由停止脚本管理。

macOS 或 Linux 的前端命令相同，后端在另一个终端运行：

```bash
cd backend
bash mvnw spring-boot:run
```

打开 [本地前端](http://127.0.0.1:5173)。页面会通过 Vite 的 `/api` 代理访问后端 8080 端口。游客可浏览职位，使用经历库、简历工作台和 AI 工具需先在 `/account` 登录。

诊断接口：`GET /api/health`、`GET /api/account/status`、`GET /api/profile/status`、`GET /api/jobs/status`、`GET /api/resume/status`、`GET /api/ai-tools/status`。`health` 只表示进程存活，不表示数据库就绪。

如果本机 npm 缓存目录不可写，可仅为当前 PowerShell 会话设置 `$env:npm_config_cache = Join-Path $PWD '.cache/npm'` 后重试，不需要修改全局 npm 配置。依赖源需可访问；锁文件使用 npm 官方源。

### MySQL 模式

> **已有数据库升级前**，请先阅读 [整合记录中的迁移限制](docs/modules/account/main-integration-20261028.md) 和 [旧库修复说明](docs/modules/account/startup-and-database-recovery-20261102.md)。经历库的两份早期迁移可能早于旧库已执行版本，请勿直接套用新库流程、改写旧迁移或强行启用乱序执行。

可用 Docker Compose 创建独立数据库，默认使用 **3307**，避免与已有 3306 服务冲突。不要覆盖已有 `.env`；首次复制后修改两个示例密码。

```powershell
Copy-Item .env.example .env
# 编辑 .env 中 MYSQL_ROOT_PASSWORD 和 DB_PASSWORD
docker compose up -d mysql
docker compose ps
```

`start-dev.ps1` 和 `dev-backend.ps1` 会读取根目录 `.env` 中的数据库/模型设置，且不覆盖终端已有的环境变量。运行模式优先级为显式 `-Profile`、终端 `SPRING_PROFILES_ACTIVE`、`.env` 中的 `SPRING_PROFILES_ACTIVE`，均未配置才使用 `local`。启用注册登录请在 `.env` 设置 `SPRING_PROFILES_ACTIVE=mysql` 和有效数据库配置。直接运行 Java/Maven 时，Spring Boot 本身仍不会自动读取根目录 `.env`，需在终端设置变量；`DB_PASSWORD` 应与数据库应用用户密码一致。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'mysql'
$env:DB_USER = 'job_assistant'
$env:DB_PASSWORD = '<你在 .env 中设置的应用密码>'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3307/job_assistant?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC'
.\scripts\start-dev.ps1 -Profile mysql
```

也可使用团队自己的空开发库，并自行设置 URL、账号与密码。不要指向生产库或他人的现有业务库。Flyway 会扫描五个模块的迁移目录，A 已提供账号表迁移；各负责人按需新增。一键脚本只管理前后端，不启动或停止 MySQL。停止数据库容器用 `docker compose stop`，保留数据卷。

macOS/Linux 使用 Bash 时，配置 JDK 21 和空开发库后可在仓库根目录运行：

```bash
export SPRING_PROFILES_ACTIVE=mysql
export DB_USER=job_assistant
export DB_URL='jdbc:mysql://127.0.0.1:3307/job_assistant?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC'
# 在本机输入应用数据库密码，不会回显或把密码写进命令历史。
read -r -s DB_PASSWORD
export DB_PASSWORD
bash backend/mvnw -f backend/pom.xml spring-boot:run
```

前端在另一个终端运行 `npm --prefix frontend run dev`，进入 `/account` 注册或登录。登录 Cookie 为 HttpOnly、SameSite=Lax，仅通过 Cookie 传输；开发 HTTP 默认不启用 Secure。部署 HTTPS 时设置 `SESSION_COOKIE_SECURE=true`。账号使用 Argon2id 散列保存，登录会话闲置 30 分钟或登录满 12 小时后过期；服务重启保留数据库账号，但需要重新登录。

### 第一个管理员

账号注册只创建学生；项目没有默认管理员或公共提权接口。需由维护者在本机为自己的开发库运行一次初始化，选择新的用户名。已有管理员时拒绝再次创建，已有学生账号不能通过该流程升级。

设置 JDK、DB_URL、DB_USER、DB_PASSWORD 后，在 Bash 中运行：

```bash
export SPRING_PROFILES_ACTIVE='mysql,account-admin-bootstrap'
export ACCOUNT_ADMIN_USERNAME='<新的管理员用户名>'
read -r -s ACCOUNT_ADMIN_PASSWORD
export ACCOUNT_ADMIN_PASSWORD
bash backend/mvnw -f backend/pom.xml spring-boot:run
unset ACCOUNT_ADMIN_PASSWORD ACCOUNT_ADMIN_USERNAME
export SPRING_PROFILES_ACTIVE=mysql
```

初始化采用非网页模式，成功或失败后关闭进程，不会留下初始化 HTTP 接口。用户名和密码沿用注册规则；凭据不会进入初始化日志。恢复正常 mysql 模式启动后，用管理员账号进入 `/admin/users`。普通管理员只能禁用/恢复学生，不能修改自己、其他管理员或删除中的账号。

## 开发与协作

五名成员各自负责一个业务模块的前后端。登录后资料接续入口为 `/account/continuation`，用户管理和账号删除任务入口为 `/admin/users` 与 `/admin/deletion-jobs`，仅管理员可访问后两者。接口与权限边界见 [账号模块说明](docs/modules/account/README.md) 和 [跨模块编排说明](docs/modules/account/orchestration-handoff.md)。

### 五人文件归属

| 成员 | 模块 | 精确到文件的职责与验收 |
|---|---|---|
| A | 账号权限与公共工程 | [A 分工](docs/team/A_账号权限与项目基础.md) |
| B | 个人经历与 PDF 解析 | [B 分工](docs/team/B_个人经历库与简历解析.md) |
| C | 岗位与招聘匹配 | [C 分工](docs/team/C_岗位分析与招聘匹配.md) |
| D | 简历生成编辑与版本 | [D 分工](docs/team/D_简历生成与编辑管理.md) |
| E | AI 优化评分与证件照 | [E 分工](docs/team/E_AI优化评分与证件照.md) |

每份分工文档末尾列出该成员的全部现有文件和用途。前端公开入口是模块 `index.ts`，Java 公开入口是模块 `api` 包。参见 [架构与协作说明](docs/architecture.md)。

新增本模块文件后运行：

```powershell
npm run docs:ownership
npm run check
```

检查自己的修改是否越界，例如 B 相对于主分支的改动：

```powershell
node scripts/ownership.mjs --member B --base main
```

该命令同时检查已提交差异、当前工作区变化和未跟踪文件，重命名检查原位置和新位置。全仓初始化尚未合并前会涉及五人的文件，因此不能用单一成员身份检查这次初始化提交。

## 提交前检查

```powershell
npm run check
npm --prefix frontend run build
npm --prefix frontend test
cd backend
.\mvnw.cmd -B verify
```

CI 执行相同类型的构建和检查。文件归属和静态导入检查可以发现常见越界，**不是 GitHub 权限控制**。还需填入真实 GitHub 用户名，将 `.github/CODEOWNERS.example` 配置为有效 `CODEOWNERS` 并启用分支保护；当前未修改远端权限。

检查记录及尚未验证事项见 [验证记录](docs/verification.md)。
