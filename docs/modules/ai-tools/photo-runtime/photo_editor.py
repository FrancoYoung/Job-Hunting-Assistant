"""Editable portrait layers and deterministic, face-locked server composition.

Uses the existing local MODNet/BiSeNet pipeline, not a generative face model.
All coordinates refer to the un-cropped, bounded working image.
"""
import base64
import math
import cv2
import numpy as np
import outfit


def png(image):
    if image.ndim == 3:
        image = cv2.cvtColor(image, cv2.COLOR_RGBA2BGRA if image.shape[2] == 4 else cv2.COLOR_RGB2BGR)
    ok, data = cv2.imencode('.png', image)
    if not ok:
        raise outfit.OutfitError('INVALID_OUTFIT', '无法编码图像。')
    return base64.b64encode(data).decode('ascii')


def layers(rgb, matte, labels):
    h, w = labels.shape
    face = np.isin(labels, range(1, 14)).astype(np.uint8)
    ys, xs = np.where(face)
    if len(xs) < w * h * .015:
        raise outfit.OutfitError('OUTFIT_UNSUITABLE', '无法识别完整面部。')
    # A convex hull protects gaps between semantic facial features as well.
    hull = cv2.convexHull(np.column_stack((xs, ys)).astype(np.int32))
    locked = np.zeros((h, w), np.uint8)
    cv2.fillConvexPoly(locked, hull, 255)
    locked = cv2.dilate(locked, np.ones((3, 3), np.uint8))
    left, right, chin = int(xs.min()), int(xs.max()), int(ys.max())
    fw = right - left
    if fw < w * .12 or chin > h * .9:
        raise outfit.OutfitError('OUTFIT_UNSUITABLE', '请使用包含头顶、颈部与双肩的正面照。')
    neck = np.isin(labels, [14, 15])
    hair = outfit.hair_mask(rgb, labels, chin)
    keep = np.isin(labels, list(range(1, 16)) + [18]) | hair
    alpha = np.minimum(keep.astype(np.uint8) * 255, matte)
    alpha[locked > 0] = 255
    anchor = ((left + right) / 2, chin + fw * .17)
    suits = {}
    for style, config in outfit.STYLES.items():
        fabric, a = outfit.garment(style)
        scale = fw * .45 / config['neck_width']
        # Keep original garment geometry; do not clip fabric before dragging.
        layer = np.dstack((fabric, a))
        ratio = min(1, 840 / max(layer.shape[:2]))
        if ratio < 1:
            layer = cv2.resize(layer, None, fx=ratio, fy=ratio, interpolation=cv2.INTER_AREA)
        suits[style] = dict(image=png(layer), x=anchor[0] - fabric.shape[1] / 2 * scale,
                           y=anchor[1] - 120 * scale, width=fabric.shape[1] * scale,
                           height=fabric.shape[0] * scale)
    return dict(width=w, height=h, source=png(rgb), mask=png(alpha), matte=png(matte),
                locked=png(locked), neck=png(neck.astype(np.uint8) * 255),
                anchorX=anchor[0], anchorY=anchor[1], chin=chin,
                neckBottom=int(np.where(neck)[0].max()) if neck.any() else chin + fw * .4,
                garments=suits), (rgb, alpha, matte, locked, neck)


def apply_edit(alpha, rgb, locked, edit):
    h, w = alpha.shape
    x, y, radius = int(edit['x']), int(edit['y']), int(edit['radius'])
    x0, x1, y0, y1 = max(0, x-radius), min(w, x+radius+1), max(0, y-radius), min(h, y+radius+1)
    yy, xx = np.ogrid[y0:y1, x0:x1]
    disk = (xx - x) ** 2 + (yy - y) ** 2 <= radius ** 2
    selected = disk
    if edit['kind'] == 'region':
        # Bounded colour-connected region; never flood the whole background.
        candidate = (np.max(np.abs(rgb[y0:y1, x0:x1].astype(np.int16) - rgb[y, x].astype(np.int16)), axis=2) <= 24) & disk
        _, components = cv2.connectedComponents(candidate.astype(np.uint8), connectivity=4)
        selected = (components == components[y-y0, x-x0]) & candidate
    alpha[y0:y1, x0:x1][selected & (locked[y0:y1, x0:x1] == 0)] = 255 if edit['mode'] == 'restore' else 0


def validate(options, w, h):
    def number(value, low, high):
        return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value) and low <= value <= high
    if not isinstance(options, dict):
        raise ValueError()
    if options.get('size') not in ['one-inch', 'two-inch'] or options.get('background') not in ['FFFFFF', '438EDB', 'D93025']:
        raise ValueError()
    if options.get('outfit') not in ['none', *outfit.STYLES]:
        raise ValueError()
    for key, low, high in [('scale', 60, 150), ('x', -30, 30), ('y', -30, 30), ('rotation', -10, 10), ('collar', 0, 100), ('feather', 0, 3)]:
        if not number(options.get(key), low, high):
            raise ValueError()
    edits = options.get('edits')
    if not isinstance(edits, list) or len(edits) > 1500:
        raise ValueError()
    for edit in edits:
        if not isinstance(edit, dict) or edit.get('kind') not in ['region', 'brush'] or edit.get('mode') not in ['erase', 'restore']:
            raise ValueError()
        if not all(number(edit.get(k), lo, hi) and int(edit[k]) == edit[k] for k, lo, hi in [('x', 0, w-1), ('y', 0, h-1), ('radius', 1, 120)]):
            raise ValueError()
    crop = options.get('crop', {})
    if not all(number(crop.get(k), 0 if k in ['x', 'y'] else 100, max(w, h)) and int(crop[k]) == crop[k] for k in ['x', 'y', 'width', 'height']):
        raise ValueError()
    if crop['x'] + crop['width'] > w or crop['y'] + crop['height'] > h:
        raise ValueError()
    ratio = 295 / 413 if options['size'] == 'one-inch' else 413 / 579
    if abs(crop['width'] - crop['height'] * ratio) > 1.1:
        raise ValueError()


def render(payload, arrays, options):
    rgb, initial, matte, locked, neck = arrays
    h, w = initial.shape
    validate(options, w, h)
    alpha = initial.copy() if options['outfit'] != 'none' else matte.copy()
    for edit in options['edits']:
        apply_edit(alpha, rgb, locked, edit)
    radius = round(options['feather'])
    if radius:
        alpha = np.floor(cv2.blur(alpha.astype(np.float32), (2*radius+1, 2*radius+1), borderType=cv2.BORDER_REPLICATE)+.5).astype(np.uint8)
    alpha[locked > 0] = 255
    bg = np.array([int(options['background'][i:i+2], 16) for i in (0, 2, 4)], np.float32)
    output = np.broadcast_to(bg, rgb.shape).copy()
    garment_rgb = np.zeros_like(output)
    garment_alpha = np.zeros((h, w), np.float32)
    if options['outfit'] != 'none':
        config = payload['garments'][options['outfit']]
        fabric = cv2.imdecode(np.frombuffer(base64.b64decode(config['image']), np.uint8), cv2.IMREAD_UNCHANGED)
        fabric = cv2.cvtColor(fabric, cv2.COLOR_BGRA2RGBA)
        angle = options['rotation'] * math.pi / 180
        scale = options['scale'] / 100
        c, s = math.cos(angle) * scale, math.sin(angle) * scale
        ax, ay = payload['anchorX'], payload['anchorY']
        dx, dy = config['x']-ax, config['y']-ay
        matrix = np.array([[c*config['width']/fabric.shape[1], -s*config['height']/fabric.shape[0], ax+w*options['x']/100+c*dx-s*dy],
                           [s*config['width']/fabric.shape[1], c*config['height']/fabric.shape[0], ay+h*options['y']/100+s*dx+c*dy]], np.float32)
        a = fabric[:, :, 3].astype(np.float32) / 255
        garment_rgb = cv2.warpAffine(fabric[:, :, :3].astype(np.float32)*a[:, :, None], matrix, (w, h), flags=cv2.INTER_LINEAR)
        garment_alpha = np.clip(cv2.warpAffine(a, matrix, (w, h), flags=cv2.INTER_LINEAR), 0, 1)
        output = garment_rgb + output * (1-garment_alpha[:, :, None])
    a = alpha.astype(np.float32)[:, :, None] / 255
    output = rgb * a + output * (1-a)
    threshold = payload['neckBottom'] - (payload['neckBottom']-payload['chin']) * options['collar']/100
    overlap = neck & (np.indices((h, w))[0] >= threshold) & (locked == 0)
    output[overlap] = (garment_rgb + output*(1-garment_alpha[:, :, None]))[overlap]
    output = np.clip(output, 0, 255).astype(np.uint8)
    output[locked > 0] = rgb[locked > 0]
    if not np.array_equal(output[locked > 0], rgb[locked > 0]):
        raise outfit.OutfitError('FACE_PROTECTION_FAILED', '面部保护校验失败。')
    crop = options['crop']
    # A crop must contain the complete locked face. No accidental face cuts.
    ys, xs = np.where(locked > 0)
    if xs.min() < crop['x'] or xs.max() >= crop['x']+crop['width'] or ys.min() < crop['y'] or ys.max() >= crop['y']+crop['height']:
        raise outfit.OutfitError('INVALID_CROP', '裁切范围需要包含完整面部。')
    output = output[crop['y']:crop['y']+crop['height'], crop['x']:crop['x']+crop['width']]
    size = (295, 413) if options['size'] == 'one-inch' else (413, 579)
    return cv2.resize(output, size, interpolation=cv2.INTER_AREA)
