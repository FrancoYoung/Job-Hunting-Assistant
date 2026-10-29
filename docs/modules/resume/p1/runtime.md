# P1 XeLaTeX 本机运行与隔离说明

状态：P1 的本机可行性参考实现。`compiler.py` 不注册 Spring Bean、不提供 HTTP 导出、不持久化正式简历，也不接入任何用户上传的 TeX。P3 再将这些经过验证的约束接入正式任务与受保护下载。

## 调用与版本冻结

需要 Python 3.10+ 标准库、macOS `sandbox-exec`、XeLaTeX/CTeX/fontspec 和 Poppler。使用当前已安装工具，不安装全局包、不修改系统 TeX 配置或公共 POM。

```python
from pathlib import Path
from compiler import RuntimeConfig, freeze_runtime, compile_pdf
from render import render_document
import json

folder = Path("docs/modules/resume/p1")
runtime = RuntimeConfig.discover()
document = json.loads((folder / "examples/with-photo.json").read_text())
tex = render_document(document)
photo = (folder / "examples/synthetic-photo.png").read_bytes()

# 环境准备时明确执行一次；资源变化后须重新验证，不能自动接受漂移。
freeze_runtime(runtime, tex, photo)
metadata = compile_pdf(tex, photo, Path(".cache/resume-p1/staged.pdf"), runtime)
```

`compile_pdf(tex, photo, output_path, runtime=None)` 成功返回元数据，失败抛出带 `code` 的 `CompileError`。`tex` 必须来自 D 的受控渲染器；这个 Python 内部函数不是接受用户任意 TeX 的安全接口。调用方只提供已经完成所有者、格式和内容标识检查的 PNG 字节，不提供图片路径或远程 URL。

冻结清单为 `.cache/resume-p1/runtime/manifest.json`，权限 600。`freeze_runtime` 用受控照片样例真实编译，收集 `.fls` 中实际读取的外部 TeX 资源，加上编译器、PDF 工具与四个字体的 SHA-256。后续编译前逐一核对，编译后检查没有新增未冻结输入。此操作会明确创建新 `runtimeId`，不能在普通编译失败后自动重做。

本机已核实：XeTeX `0.999996`、TeX Live 2024，Poppler 26.04.0；CTeX/fontspec 等具体版本由资源清单中的字节哈希冻结。字体固定为 Noto Serif CJK SC 2.003 Regular/Bold 与 TeX Gyre Heros Regular/Bold，并复制为任务内四个固定文件名，不按操作系统字体名称自动寻找替代字体。Noto 两份 OTF 位于忽略的 `.tools/resume-p1/fonts/`，缺失时直接失败，不回退到 Fandol。字体内部版本由 `otfinfo` 核对，实际字节由 SHA-256 冻结；官方来源为 [Noto CJK 字体项目](https://github.com/notofonts/noto-cjk)，许可证为 SIL OFL。模板对中文字体显式指定 `Script=CustomDefault`，仍严格拒绝任何缺字或字体替代警告。

最初测试的 Fandol 可以被 Poppler 借助内置 CMap 提取中文，但 PDF 的中文字体 `uni=no`，独立阅读器提取出现乱码，因此不能验收。已换用能输出显式 ToUnicode 映射的 Noto，运行器额外检查 `pdffonts` 中所有字体必须 `emb=yes` 且 `uni=yes`；仅“pdftotext 看起来正确”不再足以通过。

返回值包括 `pdfSha256`、`pages`、`pageSizePt`、`text`、`sourceSha256`、`runtimeId`、`fontHashes`、实际资源数量与耗时。`sourceSha256` 是本次填入内容后的 TeX 哈希，不是模板版本；模板文件哈希与结构化输入哈希由上层验收工具记录。`text` 供调用方核对文字完整性，不应写入生产持续日志。

## 本机执行限制

| 项目 | P1 已实现值或行为 |
|---|---|
| 工作目录 | 每次新建 `.cache/resume-p1/runtime/jobs/job-*`，目录权限 700；成功、失败、超时都在 `finally`/上下文清理 |
| 并发 / 等待队列 | 每个 Python 进程最多 2 个编译调用；队列长度 0，满载返回 `BUSY`，不无界积压 |
| 编译参数 | `-no-shell-escape -halt-on-error -interaction=nonstopmode -file-line-error -recorder`，固定 `main.tex` |
| 进程调用 | 参数数组启动，不把输入拼成 shell 命令；TeX 外部命令执行关闭 |
| 环境 | 创建最小环境，不继承模型密钥、代理、`TEXINPUTS` 或用户的 TeX 配置；临时 HOME/TEXMF 指向任务目录 |
| 文件读 | 沙箱仅允许固定 TeX 树、系统/工具运行目录及当前任务；不允许读取用户目录或其他任务正文。根目录本身仅允许读取目录项，以满足 XeTeX 启动；不递归授予其子目录权限 |
| 文件写 | 沙箱只允许当前任务目录及 `/dev/null`；`openout_any=p` 是附加措施 |
| 网络 | `deny network*`；没有网络许可或在线下载回退 |
| 时间 | 每个外部工具壁钟上限 15 秒；CPU soft/hard limit 10/11 秒；超时杀死整个进程组并等待退出 |
| 输出资源 | 子进程单文件上限 16 MiB，最多 128 个 FD，禁用 core dump；诊断写入受限任务文件，超过 2 MiB 不读入内存且拒绝；输入 TeX 最多 128 KiB，标准化 PNG 最多 2 MiB |
| 内存 | **未实现可靠的 RSS/容器内存硬限制**。macOS 本机验证不替代 A 部署时的 cgroup/容器限额 |
| 发布 | 页数、A4、字体与越界检查通过后才原子替换调用方指定的 staging PDF；失败不动旧文件。上层还须核对文字、几何和视觉结果后才发布最终样例 |

P1 的 macOS 沙箱是本机验证适配器，缺少可用沙箱则失败，不降级为无隔离执行。Linux/Windows 的正式部署隔离、操作系统用户权限、容器只读挂载、系统级并发/队列和内存限额仍交由 A 接入并在目标部署环境验收。当前 2 个槽位仅是单进程约束，不能当作多实例集群限流。

## 验收与错误分类

每次编译检查 TeX 日志中的 `Overfull hbox/vbox`、`Missing character`、LaTeX 字体警告和 fontspec 警告。正常 PDF 要求一页、竖向 A4（595.276 × 841.89 pt，元数据容差 1 pt）、所有字体嵌入且有显式 Unicode 映射，并有可提取文字。日志、aux、fls、原 TeX、临时照片均不作为持续诊断返回。

| code | 含义 / 调用方行为 |
|---|---|
| `INVALID_INPUT` / `INVALID_PHOTO` | 内部渲染输入或标准化图片不符合长度/格式要求；保留用户原输入并修正 |
| `RUNTIME_MISSING` / `ISOLATION_UNAVAILABLE` | 运行工具或系统隔离不可用；不可假成功 |
| `RUNTIME_NOT_FROZEN` / `RESOURCE_CHANGED` | 未冻结环境或运行资源变化；由维护者核对、重新冻结并执行完整样例验收 |
| `FONT_MISSING` | 缺少固定字体、缺字或请求了字体替代；修复字体/输入，不能静默回退 |
| `OVERFLOW` | 越界或超过一页；精简内容后重试，不裁切或自动缩小到字号下限以下 |
| `TIMEOUT` / `RESOURCE_LIMIT` | 进程组已终止或触发资源上限；清理临时任务，旧结果保留 |
| `COMPILE_FAILED` / `PDF_INVALID` | 编译失败或 PDF 元数据不合格；返回安全摘要，不回显正文和工具原始日志 |
| `BUSY` | 两个本地编译槽位已占满；由调用方显式重试 |

`TEMPLATE_MISSING`、照片内容标识错误和正文完整性错误由上层渲染/验收入口处理，不能仅凭本运行器退出成功就宣称纸面内容完整。

测试入口：

```bash
PYTHONDONTWRITEBYTECODE=1 python3 docs/modules/resume/p1/test_compiler.py
```

这些测试使用真实 XeLaTeX、Poppler 和沙箱，不在工具缺失时用模拟结果代替。包含中文照片单页、超量、缺字、缺字体、无显式 Unicode 映射的 Fandol 回归、环境漂移、编译错误、无沙箱失败关闭、超时、子进程组终止、临时清理、满载拒绝、敏感环境剥离、shell escape 关闭、OS 文件限额，以及有正对照的外部文件读写/网络拒绝。测试的网络正对照是临时本机服务，不依赖公网或泄露内容。

安全背景：[Web2c 的 shell escape 说明](https://tug.org/texinfohtml/web2c.html)、[TeX Live 2026 说明](https://tug.org/texlive/doc/texlive-en/texlive-en.html)。本机仍是 TeX Live 2024；`openin_any=p` 仅属这一版本的附加配置，不能替代 OS 文件沙箱，也不能假定未来版本仍保持相同行为。
