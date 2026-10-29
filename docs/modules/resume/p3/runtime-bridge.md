# P3 Java / XeLaTeX 编译桥

`ResumePdfRenderer` 接受已固定的 `ResumeDocument` 和 `RenderIdentity`，返回合格 PDF 字节及 SHA-256。它不接收 TeX、浏览器文件路径或远程图片 URL。P3 业务层在数据库短事务之外执行编译，最终再次检查账号、资源及任务状态，再把 PDF 保存到受保护的数据库产物行。

## 资源与内容绑定

`RenderIdentity` 包含：

- `templateSha256`：受控模板的实际文件摘要。
- `runtimeId`：P1 已冻结的编译器、宏包、工具和字体资源清单摘要。
- `fontHashes`：四个固定字体文件的摘要。
- `rendererSha256`：Python 桥及 P1 渲染、编译和验收逻辑的源码摘要。

Java 先调用 `identity()` 获取资源标识，再把它和已保存修订一起固定。Worker 调用 `render(document, expectedIdentity)`；桥在编译前、编译后核对相同标识，模板也先复制为私有目录中的固定字节。资源缺失或变化返回明确错误，不能自动重新冻结、下载或换字体。历史快照指定了不可恢复的资源时只能失败，不能偷偷按最新资源编译。

桥复用 P1 的转义、链接规则、布局下限、缺字/字体替代/越界检查，另执行正文完整性和 PDF 文字边界检查。合格输出必须是一页竖向 A4、所有字体嵌入且含 ToUnicode、可提取文字与输入相符。预览和下载的授权、缓存范围、迟到结果处理由 P3 导出服务完成。

P2 尚未接入 E 的照片所有者和不可变字节解析协议。P3 桥收到非空 `photo` 时返回 `PHOTO_MISSING`，不省略照片后假报成功，也不读取客户端指定路径。将来照片接入必须先按可信 owner/assetId 取得固定字节，并核对摘要、格式及尺寸。

## 配置与运行

不修改公共 application.yml 或 POM，仅使用 D 的配置前缀：

| 属性 | 默认与含义 |
|---|---|
| `resume.pdf.root` | 自动从仓库根目录或 backend 当前目录发现；部署时显式提供包含 D 受控运行脚本的目录 |
| `resume.pdf.python` | `python3`；本机使用 `/opt/homebrew/bin/python3` 3.13.5，可显式配置绝对路径 |
| `resume.pdf.timeout-seconds` | 50，允许 1–60；包含进程终止等待的截止预算 |

示例启动参数：`--resume.pdf.root=/absolute/project/path --resume.pdf.python=/opt/homebrew/bin/python3`。基础 TeX/字体/Poppler 和冻结清单仍按 [P1 运行说明](../p1/runtime.md)显式准备；普通用户请求不会触发准备动作。缺环境不影响手动 CRUD 启动，只有 PDF 操作返回 `RENDERER_UNAVAILABLE` 或具体资源错误。

每次桥调用新建 `.cache/resume-p3/bridge/job-*`，权限 700。仅以参数数组启动 Python，清空继承环境后设置最小 PATH/HOME/TMPDIR/locale；数据库密码、模型密钥、代理、TEXINPUTS 不进入进程。标准输出只含有限 JSON，标准错误不会回传用户。原始请求、模板副本、TeX、字体副本、PDF 和诊断均只存在本任务目录，成功/失败后删除；清理异常返回 `CLEANUP_FAILED`。

Java 限制输入 512 KiB、协议输出 32 KiB、诊断 128 KiB、PDF 16 MiB，检测超限立即终止进程树；超时或任务线程中断时同样终止跟踪到的子进程并清理。P1 的编译工具仍使用网络拒绝沙箱、CPU/文件/FD 限制、每工具壁钟 15 秒及进程组终止。父 Python 为复制约 25 MiB 的 Noto 字体，单文件上限为 64 MiB；这不放宽 XeLaTeX 子进程与 PDF 的 16 MiB 上限。

当前运行适配器限定 macOS `sandbox-exec`。没有 Linux/Windows 隔离适配，也没有可靠 RSS/容器内存硬限制；正式部署仍由 A 落地这些限制。Java 有界工作队列负责业务并发；P1 的 Python semaphore 仅限单进程，不当作跨进程/多实例限流。

资源身份查询另有 2 个独立并发名额，超过时立即返回 `BUSY`，避免状态轮询无限启动 Python 和字体校验。它不缓存旧身份，也不占用后台渲染的 2 个执行名额；编译前后的资源核对仍执行。

## 测试

`PythonResumePdfRendererTest` 使用明确的测试脚本验证协议绑定、错误脱敏、大小限制、超时子进程终止、目录清理、缺环境及字节防御复制；其中的伪 PDF 只测试进程协议，不能当排版验收。

`ResumeRealPdfRendererTest` 显式以 `RESUME_PDF_TEST=true` 启用，真实执行固定中文单页、超量、缺字、缺照片和资源标识变化的拒绝；没有模拟成功替代 XeLaTeX。命令在仓库根目录执行：

```bash
source .tools/resume-p0/env.sh
export RESUME_PDF_TEST=true
(cd backend && bash mvnw -B -Dtest=PythonResumePdfRendererTest,ResumeRealPdfRendererTest test)
```

正常编译产物还须在完整 P3 HTTP/页面流程中逐页目视确认，不能仅凭这两个测试类宣称编辑器或真实下载已通过。
