# <img src="frontend/src/shared/assets/falcon.svg" width="48" alt=""> 见机 JobHunting

面向大学生实习求职的 PC Web 项目。技术栈为 Vue 3、TypeScript、Spring Boot 和 MySQL；五名成员各自负责一个模块的前后端。

## 当前完成范围

已整合 A 的账号权限、游客写入保护和接续编排，B 的持久经历库、文字型 PDF 提取及独立登录迁移，C 的岗位/JD/匹配与腾讯音乐、网易、联想官方招聘采集，以及 main 原有 E 的对话、评分和照片服务实现。D 正式简历生成仍为骨架；完整目标接续、整站账号删除和外部 AI 效果仍需联合验收，不能把分支合并等同于全部业务已完成。各模块使用公开接口协作，持久化功能需要 MySQL。

2026-10-28 全分支整合及测试结果见 [main 整合记录](docs/modules/account/main-integration-20261028.md)。**已有数据库升级请先阅读其中的迁移限制：B 的两份早期迁移可能早于旧库已执行版本，不能直接套用全新数据库的启动流程，也不要改写旧迁移或强行启用乱序执行。**

账号页面为 `/account`，登录接续页面为 `/account/continuation`，管理员页面为 `/admin/users` 与 `/admin/deletion-jobs`。经历与岗位模块入口需要可信游客或登录身份，简历与 AI 对话入口需要登录，管理入口需要 ADMIN；各模块还需校验自身资源所有者。未登记的接口继续默认拒绝；诊断状态不等同于完整模块业务验收。账号接口与验证见 [A 模块说明](docs/modules/account/README.md)，跨模块接入见 [编排交接说明](docs/modules/account/orchestration-handoff.md)。

## 环境

- Node.js 22.12 或以上的兼容版本，建议使用 22.x LTS；npm 10 或以上。
- JDK 21，设置 `JAVA_HOME`；已提供 Maven Wrapper，无需全局安装 Maven。
- MySQL 8.4 用于业务开发。默认 `local` 模式不连接数据库，注册/登录明确返回 501；`mysql` 模式启用持久化账号。
- 前端依赖版本在 `frontend/package-lock.json` 固定；后端版本在 `backend/pom.xml` 固定。

## 一键启动和停止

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

## 分别启动

需要单独调试时，前端仍可运行 `npm --prefix frontend ci` 和 `npm --prefix frontend run dev`，Windows 后端仍可运行 `.\scripts\dev-backend.ps1`。这些手动启动的进程不由停止脚本管理。

macOS 或 Linux 的前端命令相同，后端在另一个终端运行：

```bash
cd backend
bash mvnw spring-boot:run
```

打开 [本地前端](http://127.0.0.1:5173)。页面会通过 Vite 的 `/api` 代理访问后端 8080 端口。每个模块应显示“已连接”，但仍标注为开发骨架。

诊断接口：`GET /api/health`、`GET /api/account/status`、`GET /api/profile/status`、`GET /api/jobs/status`、`GET /api/resume/status`、`GET /api/ai-tools/status`。`health` 只表示进程存活，不表示数据库就绪。

如果本机 npm 缓存目录不可写，可仅为当前 PowerShell 会话设置 `$env:npm_config_cache = Join-Path $PWD '.cache/npm'` 后重试，不需要修改全局 npm 配置。依赖源需可访问；锁文件使用 npm 官方源。

## MySQL 模式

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

## 第一个管理员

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

## 五人文件归属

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
