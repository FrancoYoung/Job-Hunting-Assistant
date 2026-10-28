# 图像处理与正装素材来源

所有上游仓库和权重放在忽略目录 `.tools/`。用户照片不会发送到这些项目或任何外部 API。

| 依赖 | 来源及固定版本 | 许可与用途 |
|---|---|---|
| HivisionIDPhotos | https://github.com/Zeyi-Lin/HivisionIDPhotos · `5c191e2577f14755a69d9df6db415fab23aca484` | Apache-2.0；抠图、人脸检测、裁剪、基础美颜 |
| face-parsing | https://github.com/yakhyo/face-parsing · `8a4729d95118d0e97c44185f9bdef3d6bfeaaf99` | 项目 MIT；原样导入 `FaceParsingONNX`，使用其公开 BiSeNet ResNet18 ONNX 权重 |
| Goohaitools-comfyui | https://github.com/goohai/Goohaitools-comfyui · `8d9499f74f13764182634b02a2b390579491bd21` | GPL-3.0；仅复用 `image/marriage registration/74.jpg`、`72.jpg` 的服装区域，未导入其 ComfyUI 节点代码 |

安装脚本保留 `face-parsing/LICENSE`，并将正装素材来源仓库的完整 GPL 文本保存为 `.tools/photo-outfits/LICENSE.goohai`。源码及原始素材可由以上固定提交获取；如分发素材或相关衍生文件，须保留适用许可、来源和修改说明，不应将其重新标为独占素材。此说明不将整个求职助手工程改为第三方项目的许可证。

正装处理为本项目新增的模板合成逻辑：去除素材原背景和颈部，使用未遮挡的半边衣服镜像补齐，再按用户照片的面部尺寸定位；原脸及头发由上传照片保留。不会使用素材里的其他人的脸、颈部皮肤或头发。素材纹理存在左右镜像，复杂姿态及遮挡不等同于生成式虚拟试衣。

模型和两个素材的 SHA-256 固定于 `setup-outfit.ps1`；现有 Python 锁定依赖已满足推理要求，无需新增公共 npm/Maven 依赖。
