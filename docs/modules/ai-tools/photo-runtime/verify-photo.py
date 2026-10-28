"""Live local integration check, using only the upstream bundled sample.

Run with .tools/photo-venv/Scripts/python.exe from the repository root.
Creates and deletes only records belonging to this script's own sessions.
"""
from pathlib import Path
import hashlib
import io
import json
import requests
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
BASE = "http://127.0.0.1:5173/api/ai-tools/photos"
alice, bob = requests.Session(), requests.Session()
report = []
created = []


def connect(session):
    response = session.get(BASE + "/session", timeout=10)
    response.raise_for_status()
    data = response.json()["data"]
    session.headers[data["csrfHeader"]] = data["csrfToken"]
    return data


def mutate(method, path="", **kwargs):
    response = alice.request(method, BASE + path, timeout=140, **kwargs)
    response.raise_for_status()
    body = response.json()
    assert body["code"] == "OK", body["code"]
    return body["data"]


try:
    assert connect(alice)["engineAvailable"], "Image engine unavailable"
    connect(bob)
    sample = (ROOT / ".tools/HivisionIDPhotos/demo/images/test0.jpg").read_bytes()
    asset = mutate("POST", data=sample, headers={"Content-Type": "image/jpeg"})
    photo_id = asset["id"]
    created.append(photo_id)
    assert asset["preview"] is None and asset["saved"] is None
    assert bob.get(BASE + f"/{photo_id}/images/original", timeout=10).status_code == 404
    assert bob.delete(BASE + f"/{photo_id}", timeout=10).status_code == 404
    assert bob.post(BASE + f"/{photo_id}/save", timeout=10).status_code == 404
    unprotected = requests.Session()
    assert unprotected.post(BASE, data=sample, headers={"Content-Type": "image/jpeg"}, timeout=10).status_code == 403
    report.append({"check": "session isolation and CSRF", "passed": True})

    saved_bytes = None
    for size, expected in [("one-inch", (295, 413)), ("two-inch", (413, 579))]:
        for color in ["FFFFFF", "438EDB", "D93025"]:
            asset = mutate("POST", f"/{photo_id}/generate", json={"size": size, "background": color, "beauty": 1})
            preview_response = alice.get(BASE + f"/{photo_id}/images/preview", timeout=10)
            preview_response.raise_for_status()
            assert preview_response.headers["Content-Type"] == "image/png"
            preview = Image.open(io.BytesIO(preview_response.content))
            assert preview.format == "PNG" and preview.size == expected
            assert all(abs(dpi - 300) < 1 for dpi in preview.info["dpi"])
            expected_color = tuple(int(color[i:i + 2], 16) for i in (0, 2, 4))
            corners = [preview.convert("RGB").getpixel(point) for point in
                       [(0, 0), (expected[0] - 1, 0), (0, expected[1] - 1), (expected[0] - 1, expected[1] - 1)]]
            assert any(max(abs(a - b) for a, b in zip(pixel, expected_color)) <= 4 for pixel in corners), (color, corners)
            if saved_bytes is None:
                saved = mutate("POST", f"/{photo_id}/save")
                assert saved["saved"]["width"] == 295
                saved_response = alice.get(BASE + f"/{photo_id}/images/saved", timeout=10)
                saved_response.raise_for_status()
                saved_bytes = saved_response.content
            else:
                # New settings only replace preview; saved result remains independent.
                assert alice.get(BASE + f"/{photo_id}/images/saved", timeout=10).content == saved_bytes
            report.append({"size": size, "color": color, "pixels": list(preview.size), "dpi": 300, "passed": True})

    deleted = mutate("DELETE", f"/{photo_id}/original")
    assert not deleted["originalAvailable"] and deleted["saved"] is not None
    assert alice.get(BASE + f"/{photo_id}/images/original", timeout=10).status_code == 404
    download = alice.get(BASE + f"/{photo_id}/images/saved?download=true", timeout=10)
    assert download.content == saved_bytes and download.headers["Content-Disposition"].startswith("attachment;")
    assert alice.post(BASE + f"/{photo_id}/generate", json={"size": "one-inch", "background": "FFFFFF", "beauty": 0}, timeout=10).status_code == 409
    report.append({"check": "saved result survives original deletion", "sha256": hashlib.sha256(saved_bytes).hexdigest(), "passed": True})

    blank = io.BytesIO()
    Image.new("RGB", (500, 600), "white").save(blank, format="PNG")
    empty_asset = mutate("POST", data=blank.getvalue(), headers={"Content-Type": "image/png"})
    created.append(empty_asset["id"])
    failure = alice.post(BASE + f"/{empty_asset['id']}/generate", json={"size": "one-inch", "background": "FFFFFF", "beauty": 0}, timeout=140)
    assert failure.status_code == 422 and failure.json()["code"] == "FACE_NOT_FOUND", (failure.status_code, failure.text[:300])
    assert alice.get(BASE + f"/{empty_asset['id']}/images/original", timeout=10).status_code == 200
    report.append({"check": "no-face failure keeps original", "passed": True})
    (ROOT / ".cache/photo-live-verification.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
finally:
    for photo_id in created:
        response = alice.delete(BASE + f"/{photo_id}", timeout=15)
        if response.status_code != 200:
            print("Test record cleanup failed:", response.status_code)
