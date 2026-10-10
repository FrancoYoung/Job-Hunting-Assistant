# 大学生智能求职助手

面向大学生实习求职的 PC Web 项目。技术栈为 Vue 3、TypeScript、Spring Boot 和 MySQL；五名成员各自负责一个模块的前后端。

## 当前完成范围

已搭建可运行的前后端骨架、五模块页面入口、状态接口、公开类型与服务接口、独立迁移目录、文件归属清单及 CI。**注册、解析、匹配、简历生成和 AI 服务仍待各成员实现**，页面会明确显示开发状态。默认只开放六个诊断接口，其他业务路径默认拒绝访问；A 实现认证时逐条配置访问规则。

## 环境

- Node.js 22.12 或更高的 22.x 版本，npm 10 或以上。
- JDK 21，设置 `JAVA_HOME`；已提供 Maven Wrapper，无需全局安装 Maven。
- 可选 MySQL 8.4。默认 `local` 模式不需要数据库、不持久化数据；`mysql` 模式用于后续开发数据库功能。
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

在运行后端的终端设置环境变量。**Spring Boot 不会自动读取根目录 `.env`**；`DB_PASSWORD` 应与 `.env` 中应用用户密码一致。

```powershell
$env:SPRING_PROFILES_ACTIVE = 'mysql'
$env:DB_USER = 'job_assistant'
$env:DB_PASSWORD = '<你在 .env 中设置的应用密码>'
$env:DB_URL = 'jdbc:mysql://127.0.0.1:3307/job_assistant?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC'
.\scripts\start-dev.ps1 -Profile mysql
```

也可使用团队自己的空开发库，并自行设置 URL、账号与密码。不要指向生产库或他人的现有业务库。Flyway 会扫描五个模块的迁移目录，目前没有业务建表脚本；各负责人按需新增。一键脚本只管理前后端，不启动或停止 MySQL。停止数据库容器用 `docker compose stop`，保留数据卷。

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
