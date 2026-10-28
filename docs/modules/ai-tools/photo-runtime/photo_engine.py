"""Local compatibility wrapper; upstream source stays pinned and unmodified."""
from pathlib import Path
import sys

UPSTREAM = Path(__file__).resolve().parents[4] / ".tools/HivisionIDPhotos"
sys.path.insert(0, str(UPSTREAM))

import numpy as np
from hivision.creator import face_detector


class SafeMTCNN(face_detector.MTCNN):
    def detect(self, *args, **kwargs):
        try:
            return super().detect(*args, **kwargs)
        except ValueError as error:
            # mtcnn-runtime 1.0.0 calls np.vstack([]) when P-Net finds no face.
            # Return an empty detection; upstream raises its normal FaceError.
            if str(error) != "need at least one array to concatenate":
                raise
            return np.empty((0, 5), dtype=np.float32), np.empty((0, 10), dtype=np.float32)


face_detector.MTCNN = SafeMTCNN
from deploy_api import app  # noqa: E402, F401

# E-owned endpoint: reuse upstream matting/cropping, then composite fabric only.
from fastapi import UploadFile, File, Form
from hivision.creator.choose_handler import choose_handler
from hivision.error import FaceError
from hivision.utils import bytes_2_base64, save_image_dpi_to_bytes, add_background
from deploy_api import creator
import cv2
import outfit as outfit_engine


@app.get("/formal_photo/capabilities")
def formal_capabilities():
    return {"ready": outfit_engine.ready(), "styles": list(outfit_engine.STYLES)}


@app.post("/formal_photo")
async def formal_photo(
    input_image: UploadFile = File(...), width: int = Form(295), height: int = Form(413),
    color: str = Form("FFFFFF"), outfit: str = Form("dark-suit"),
    outfit_scale: int = Form(100), outfit_x: int = Form(0), outfit_y: int = Form(0),
    whitening_strength: int = Form(0),
):
    if (width, height) not in [(295, 413), (413, 579)] or color not in ["FFFFFF", "438EDB", "D93025"] or not 0 <= whitening_strength <= 3:
        return {"status": False, "code": "INVALID_OUTFIT"}
    if not outfit_engine.ready():
        return {"status": False, "code": "OUTFIT_ASSETS_MISSING"}
    data = await input_image.read(8 * 1024 * 1024 + 1)
    if len(data) > 8 * 1024 * 1024:
        return {"status": False, "code": "INVALID_OUTFIT"}
    image = cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR)
    if image is None:
        return {"status": False, "code": "INVALID_OUTFIT"}
    choose_handler(creator, "modnet_photographic_portrait_matting", "mtcnn")
    try:
        result = creator(cv2.cvtColor(image, cv2.COLOR_BGR2RGB), size=(height, width),
                         face_alignment=True, whitening_strength=whitening_strength)
        rgba = result.standard.astype(np.uint8)
        bg = tuple(int(color[i:i + 2], 16) for i in (0, 2, 4))
        # Reuse the exact upstream blend, including its rounding, so the face is
        # bit-for-bit the same as an otherwise identical no-outfit ID photo.
        base = add_background(rgba, bgr=bg, mode="pure_color").astype(np.uint8)
        labels = outfit_engine.parse(base)
        composed, protected = outfit_engine.composite(base, labels, color, outfit, outfit_scale, outfit_x, outfit_y)
        output = save_image_dpi_to_bytes(composed, None, dpi=300)
        return {"status": True, "image_base64": bytes_2_base64(output), "face_pixels_preserved": True}
    except FaceError:
        return {"status": False, "code": "FACE_NOT_FOUND"}
    except outfit_engine.OutfitError as error:
        return {"status": False, "code": error.code}
