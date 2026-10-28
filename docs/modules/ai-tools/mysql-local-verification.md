# MySQL 本地配置与 E 联调（2026-10-28）

> 本页记录初次切换 MySQL 时的验收。后续 E 的对话/评分/候选持久化已完成，当前行为以 [持久化说明](persistence.md) 为准；下文“会话仍在内存”描述属于该次验收的历史状态。

本次只新增 E 的验证脚本和说明；数据库、凭据及启停辅助脚本保存在 Git 忽略目录。未修改 A 的安全配置、公共启动脚本、数据库迁移或业务接口，未提交或推送。

## 本机配置

- 官方 MySQL Community Server 8.4.13 Windows ZIP：[官方下载页](https://dev.mysql.com/downloads/mysql/8.4.html?os=3)。ZIP 官方 MD5 已校验；安装目录 `.tools/mysql-8.4.13-winx64/`。
- 仅监听 `127.0.0.1:3307`，数据库 `job_assistant`，字符集 `utf8mb4`，禁用 MySQL X 端口；服务端要求加密连接，JDBC 使用 `sslMode=REQUIRED`。
- 应用账号 `job_assistant` 只有 `job_assistant.*` 权限。root 和应用账号均为随机密码，保存于忽略的 `.env`，该文件仅当前 Windows 用户有读取权限。DeepSeek API 密钥为空。
- 数据目录 `storage/mysql/data/`；配置、日志和进程身份记录在 `.cache/mysql-runtime/`。以隐藏进程运行，不注册 Windows 系统服务，不开机自启。
- `mysql` 模式已运行 Flyway 的 6 个现有迁移；重启后再次校验通过，无迁移重复执行。

## 启停

在仓库根目录的 PowerShell 执行：

```powershell
& .\.tools\start-mysql-app.ps1
# 关闭前后端、图像服务和数据库，保留数据：
& .\.tools\stop-mysql-app.ps1
```

启动脚本读取本地 `.env`，设置数据库环境变量并调用 A 的 `scripts/start-dev.ps1 -Profile mysql`，同时启动 E 的本地图像引擎。DeepSeek 密钥强制保持空值。若旧的 local 模式仍在运行，先执行 `scripts/stop-dev.ps1`。启停脚本校验 PID、启动时间、程序路径和配置路径，拒绝终止非本项目进程。构建或执行 Maven verify 前应先停止前后端，避免 Windows 锁定正在运行的 JAR。

前端 `http://127.0.0.1:5173`，后端 `http://127.0.0.1:8080`，本地图像引擎 `http://127.0.0.1:8081`。当前为本地开发环境。

## 已验证范围

真实 HTTP 联调共 43 项通过；另在网页上确认登录、会话开启、空密钥错误提示和已保存照片展示。

使用两名虚构 STUDENT 账号及 HivisionIDPhotos 自带的公开样例 `test0.jpg`，凭据在忽略的 `.cache/mysql-runtime/test-accounts.json`。这些账号可用于本机复验，不使用真实个人资料，不通过 SQL 删除账号。

- 注册 201、注册后身份、退出、正确密码登录、错误密码拒绝、重复用户名拒绝、缺少 CSRF 拒绝均符合预期。
- E 只接受已登录账号；账号 A 创建的对话和照片，账号 B 查询、生成和删除均被拒绝，未登录访问返回 401。
- 真实图像引擎可完成证件照生成、两种尺寸与白/蓝/红底共六组、轻度美颜、正装预览/保存/下载；深色和灰色正装在同参数下受保护面部像素最大差异为 0。重新生成预览不替换已保存结果；删除原图后已保存结果可继续下载。
- 数据库和后端均正常关闭再启动后，原测试账号仍能登录，重新登录仍能访问原已保存照片。
- E 手动核对资料可开启账号隔离的会话；DeepSeek 配置查询为未配置，发送消息和请求评分明确返回 `503 AI_NOT_CONFIGURED`，失败后没有假回复、假分数或候选，基准简历保持不变。

完整对话、需求提取、事实校验、评分与建议转对话的真实 DeepSeek 推理仍需有效密钥，本次没有真实调用。B 的事实库和 D 的正式简历快照仍未就绪，因此当前通过手动核对资料验证 E，不能据此声称正式简历全链路已完成。会话和评分仍保存在后端内存，重启失效；照片保存在 E 的本地文件目录，并非 MySQL BLOB，沿用 24 小时保留规则。

## 复验

三个应用服务和数据库均启动后：

```powershell
& .\.tools\photo-venv\Scripts\python.exe .\docs\modules\ai-tools\verify-mysql.py
```

脚本每次创建两个专用测试账号，凭据、报告及公开样例生成图均保存在忽略目录。只访问公开 HTTP 接口，不绕过模块权限，不清空已有数据。需要 E 图像环境中的 Pillow、requests、OpenCV 和 outfit 模型。实际报告为 `.cache/mysql-runtime/verification-report.json`，数据库核对记录为 `.cache/mysql-runtime/database-audit.txt`。

工程验证：`npm run check`、前端 build 和 89 项测试通过；Maven Wrapper verify 完整通过，236 项后端测试无失败。
