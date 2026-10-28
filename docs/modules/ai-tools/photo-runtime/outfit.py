"""Face-preserving garment compositing using open-source parsing and outfit assets.

FaceParsingONNX is imported unmodified from yakhyo/face-parsing (MIT).
Garment reference images are from Goohaitools-comfyui (GPL-3.0); see SOURCES.md.
No face generation, face swap, or external image API is used.
"""
from functools import lru_cache
from pathlib import Path
import sys
import cv2
import numpy as np
import onnxruntime as ort
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
MODEL = ROOT / ".tools/photo-models/face-parsing-resnet18.onnx"
PARSER_SOURCE = ROOT / ".tools/face-parsing"
ASSETS = ROOT / ".tools/photo-outfits"
STYLES = {
    "dark-suit": {"center": 686, "neck_width": 160, "neck_bottom": 144, "label": "深色领带西装"},
    "gray-suit": {"center": 686, "neck_width": 144, "neck_bottom": 128, "label": "灰色领带西装"},
}


class OutfitError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code


def ready():
    return MODEL.is_file() and (PARSER_SOURCE / "onnx_inference.py").is_file() and all(
        (ASSETS / (style + ".jpg")).is_file() for style in STYLES
    )


@lru_cache(maxsize=1)
def parser():
    if not ready():
        raise OutfitError("OUTFIT_ASSETS_MISSING", "换装模型或素材未准备好。")
    sys.path.insert(0, str(PARSER_SOURCE))
    from onnx_inference import FaceParsingONNX
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(str(MODEL), sess_options=options, providers=["CPUExecutionProvider"])
    return FaceParsingONNX(str(MODEL), session=session)


def parse(rgb):
    return parser().predict(cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR))


def hair_mask(base, labels, chin):
    """Reject old collar pixels accidentally labeled as hair below the jaw.

    Learn the color envelope from this photo's upper hair, so this does not
    assume dark hair. Only the lower garment-boundary region is refined.
    """
    hair = labels == 17
    rows = np.indices(labels.shape)[0]
    upper = hair & (rows < chin - 8)
    if upper.sum() < 20:
        return hair & (rows <= chin)
    lab = cv2.cvtColor(base, cv2.COLOR_RGB2LAB).astype(np.float32)
    colors = lab[upper]
    margin = np.array([18, 12, 12], np.float32)
    low = np.percentile(colors, 2, axis=0) - margin
    high = np.percentile(colors, 98, axis=0) + margin
    similar = np.all((lab >= low) & (lab <= high), axis=2)
    return hair & ((rows <= chin) | similar)


@lru_cache(maxsize=2)
def garment(style):
    """Extract only fabric. Reconstruct the occluded side from the unobstructed half.

    The supplied couple reference has a red background and an adjacent person.
    Mirroring the unobstructed jacket half excludes that person completely.
    Neck skin and the head opening are explicitly cut out, never composited.
    """
    config = STYLES[style]
    reference = np.asarray(Image.open(ASSETS / (style + ".jpg")).convert("RGB"))
    half = reference[:, config["center"]:]
    rgb = np.concatenate([half[:, ::-1], half], axis=1).copy()
    red = (rgb[:, :, 0] > rgb[:, :, 1] * 1.35) & (rgb[:, :, 0] > rgb[:, :, 2] * 1.3) & (rgb[:, :, 0] > 70)
    _, components = cv2.connectedComponents(red.astype(np.uint8), connectivity=8)
    border = set(np.unique(np.concatenate([components[0], components[:, 0], components[:, -1]]))) - {0}
    alpha = (~np.isin(components, list(border))).astype(np.uint8) * 255
    center = rgb.shape[1] // 2
    bottom = config["neck_bottom"]
    # The polygon follows the INNER collar and removes all reference neck skin.
    opening = np.array([
        (center - 90, 0), (center + 90, 0), (center + 80, bottom * .42),
        (center + 70, bottom * .64), (center + 46, bottom * .85), (center, bottom),
        (center - 46, bottom * .85), (center - 70, bottom * .64), (center - 80, bottom * .42),
    ], dtype=np.int32)
    cv2.fillPoly(alpha, [opening], 0)
    return rgb, alpha


def composite(base, labels, background, style, scale_percent=100, offset_x=0, offset_y=0):
    """Change the torso while locking original pixels in/above the face and hair.

    Returns output and the exact protected-pixel mask for invariant tests.
    The base is the same cropped/beautified ID photo shown without an outfit.
    """
    if style not in STYLES or not 80 <= scale_percent <= 120 or not -8 <= offset_x <= 8 or not -8 <= offset_y <= 8:
        raise OutfitError("INVALID_OUTFIT", "换装样式或位置参数无效。")
    face = np.isin(labels, np.arange(1, 14))
    ys, xs = np.where(face)
    h, w = base.shape[:2]
    if len(xs) < h * w * .025:
        raise OutfitError("OUTFIT_UNSUITABLE", "无法可靠识别面部，请使用清晰的单人正面照。")
    left, right, chin = int(xs.min()), int(xs.max()), int(ys.max())
    face_width = right - left
    if face_width < w * .2 or chin > h * .86:
        raise OutfitError("OUTFIT_UNSUITABLE", "照片缺少颈肩空间，请换一张包含头顶、颈部和双肩的正面照。")
    neck = labels == 14
    if np.count_nonzero(neck) < h * w * .003:
        raise OutfitError("OUTFIT_UNSUITABLE", "颈部被遮挡，无法自然衔接领口，请使用露出颈部的正面照。")
    # Avoid a sliver of the old garment at the neck/hair boundary.
    hair = hair_mask(base, labels, chin)
    keep = np.isin(labels, list(range(1, 16)) + [18]).astype(np.uint8)
    keep = cv2.dilate(keep, np.ones((3, 3), np.uint8)) | hair.astype(np.uint8)
    keep = cv2.GaussianBlur(keep.astype(np.float32), (3, 3), .5)[:, :, None]
    bg = np.array([int(background[i:i + 2], 16) for i in (0, 2, 4)], dtype=np.float32)
    result = (base * keep + bg * (1 - keep)).astype(np.uint8)
    rgb, alpha = garment(style)
    config = STYLES[style]
    scale = face_width * .45 / config["neck_width"] * scale_percent / 100
    center_x = (left + right) / 2 + w * offset_x / 100
    collar_y = chin + face_width * .17 + h * offset_y / 100
    matrix = np.array([[scale, 0, center_x - rgb.shape[1] / 2 * scale],
                       [0, scale, collar_y - 120 * scale]], dtype=np.float32)
    # Premultiply before resampling to avoid colored background fringes.
    a = alpha.astype(np.float32) / 255
    warped_rgb = cv2.warpAffine(rgb.astype(np.float32) * a[:, :, None], matrix, (w, h), flags=cv2.INTER_CUBIC)
    warped_alpha = np.clip(cv2.warpAffine(a, matrix, (w, h), flags=cv2.INTER_LINEAR), 0, 1)
    protected = (np.indices((h, w))[0] <= chin + 2) | hair | (labels == 18)
    warped_alpha[protected] = 0
    warped_rgb[protected] = 0
    result = np.clip(warped_rgb + result * (1 - warped_alpha[:, :, None]), 0, 255).astype(np.uint8)
    result[protected] = base[protected]
    # An actual invariant, not a face-similarity score or an identity claim.
    if not np.array_equal(result[protected], base[protected]):
        raise OutfitError("OUTFIT_UNSUITABLE", "面部保护检查未通过，请保留原服装。")
    return result, protected
