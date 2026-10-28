# B 模块 Demo

更新日期：2026-10-28。演示范围：真实 PDF 导入、经历核对、持久服务器游客草稿、A 登录后的 B 独立资料迁移，以及原件归属转移。真实 UI 已走通下列合并流程；A 完整岗位选择/简历生成接续尚未打通。

## 环境与启动

本轮环境为 Node 24.14.0、npm 11.9.0、JDK 21、PDFBox 3.0.8、MySQL 8.4.11。项目要求 Node >=22.12.0。请先由本机环境安全配置 `DB_URL`、`DB_USER`、`DB_PASSWORD`，指向隔离数据库；不要提交或在文档、命令输出中展示凭据。应用使用 `mysql` profile，由 Flyway 执行全部模块迁移，其中 B 为五份。

当前演示实例使用前端 `http://127.0.0.1:5174/profile`、后端 `http://127.0.0.1:8080`、MySQL `127.0.0.1:13307`。这些为本地验证端口；数据库默认配置不是 13307，重启时需通过已配置的 DB_URL 指向正确实例。已启动实例可直接访问，无需再开同端口进程。

重新启动时，在仓库根目录分别开两个终端（数据库需已启动）：

```powershell
.\backend\mvnw.cmd -f backend/pom.xml spring-boot:run '-Dspring-boot.run.profiles=mysql'
```

```powershell
npm --prefix frontend ci
npm --prefix frontend run dev -- --port 5174
```

前端 /api 代理到本机 8080。`local` profile 不能演示持久游客草稿、原件或账号迁移。浏览器需支持 Web Locks，使用 localhost/127.0.0.1 或 HTTPS。登录准备、登录与认领在同一标签页进行。

## 样本与预期

- [fixtures/fictional-course-project.pdf](fixtures/fictional-course-project.pdf)：单页虚构中文文字型 PDF，36660 字节，仅教育和课程项目。可用 [build_fixture.py](build_fixture.py) 重建；重建工具不是应用运行依赖。
- [fictional-profile.json](fictional-profile.json)：字段契约样例，不是浏览器完整备份格式，不能直接当作“恢复 JSON 备份”的文件。
- 实际导入应得到姓名、邮箱、教育、课程项目四个候选，电话空白；不推断技术栈、实习、量化成果。所有候选初始未确认。

损坏、加密、扫描、混合页、21 页等二进制由 `PdfBoxTextExtractorTest` 在测试中创建，不声称 fixtures 目录另有这些文件。部分页 I/O 故障由可控边界注入验证。

## 演示步骤

1. 从 `/account` 进入游客模式，再到 `/profile/import`。勾选上传授权，选择上述 PDF。核对提取结果及提示，选择要加入的基本字段与经历；未知电话保持空白。
2. 返回经历库 `/profile`，逐项核对基本信息、教育及课程项目，明确确认；在 `/profile/preferences` 填写并确认求职方向。点击“保存本机草稿”。刷新恢复仅说明本机保存成功。
3. 在“登录前保存到游客空间”点击“读取服务器草稿并预览”，核对后勾选确认并点击“确认保存到游客空间”。出现服务器草稿 ID/修订，才表示保存到服务器。
4. 点击“准备登录接续”，再点“准备完成，去登录”。10 分钟内通过 A 登录演示账号；引用有效期还受原游客期限限制。不要把接续引用放 URL、截图或日志。
5. 登录后进入 `/profile/continuation`，核对当前目标账号，勾选明确认领并点击“接续登录前的资料”。页面展示登录前草稿和账号现有资料，没有自动覆盖。
6. 为展示冲突，使用已有不同资料的虚构账号。选择“保留账号基本信息和偏好，合并新增经历”，勾选已核对，再点“确认方案并迁移”。也提供明确 REPLACE 选项；替换保留历史。
7. 应显示“资料迁移已完成”和保存修订。重新读取任务、重新打开已完成任务，修订和结果保持不变。未完成任务也可从当前账号任务列表继续，不依赖仍保有 receipt。
8. 打开导入页原件列表，确认原游客 PDF 已在当前账号下且 `importId` 不变。下载需当前所有者权限。单独删除原件后，经历及历史保留；该删除是可选展示动作。

本次 UI 实测：本机修订 2、服务器游客修订 1；游客与目标各两条经历，MERGE 后账号修订 2、四条经历，保留账号基本信息和偏好。重复打开仍是修订 2，任务列表显示完成，同一原件已归账号。最终 JAR 重启后，重新登录同一账号仍可恢复原已完成任务及修订 2；重启前的会话需要重新建立。截图在忽略目录 `.cache/browser-proof/pdf-demo.png`、`migration-completed.png`。

## 验证命令与边界

```powershell
npm run docs:ownership
npm run check
npm --prefix frontend run build
npm --prefix frontend test
.\backend\mvnw.cmd -f backend/pom.xml '-Dtest=*Test,ProfileMysqlIT' verify
```

`ProfileMysqlIT` 需按测试类约定在本机安全配置独立 `PROFILE_TEST_DB_URL` 及对应测试数据库配置；不能指向业务数据库。当前前端 173 项（B 66）、后端 339 项（B 77）通过，五份 B 迁移已在真实 MySQL 验证，详见 [acceptance.md](acceptance.md)。

没有 OCR，不支持加密文件。PDF 最大 10 MiB/20 页；最多提取 30000 字符，部分成功明确标注 partial 并要求补充。身份变化、失效预检、旧来源修订或目标被修改时需重新核对，不应反复点击绕过提示。

B 独立登录迁移已可演示。A 全流程仍缺 C 的 `TargetContinuationParticipant`，D 的正式生成尚未实现；本 Demo 不包含生成成品简历或整账号删除。服务器也不能远程清除本机草稿或导出备份，过期数据定时物理回收与生产恢复尚未联合验收。
