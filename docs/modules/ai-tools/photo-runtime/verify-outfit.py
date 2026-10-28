"""Live suit verification using the upstream sample; only cleans its own records."""
from pathlib import Path
import io
import json
import requests
import cv2
import numpy as np
from PIL import Image
import outfit

ROOT = Path(__file__).resolve().parents[4]
BASE = 'http://127.0.0.1:5173/api/ai-tools/photos'
session = requests.Session()
created = []
report = []


def mutate(method, path='', **kwargs):
    response = session.request(method, BASE + path, timeout=140, **kwargs)
    response.raise_for_status()
    assert response.json()['code'] == 'OK'
    return response.json()['data']


def preview(photo_id):
    response = session.get(BASE + f'/{photo_id}/images/preview', timeout=10)
    response.raise_for_status()
    image = Image.open(io.BytesIO(response.content))
    assert image.format == 'PNG' and all(abs(value - 300) < 1 for value in image.info['dpi'])
    return image.convert('RGB')


try:
    response = session.get(BASE + '/session', timeout=10)
    response.raise_for_status()
    info = response.json()['data']
    assert info['engineAvailable'] and info['outfitAvailable']
    session.headers[info['csrfHeader']] = info['csrfToken']
    source = (ROOT / '.tools/HivisionIDPhotos/demo/images/test0.jpg').read_bytes()
    asset = mutate('POST', data=source, headers={'Content-Type': 'image/jpeg'})
    photo_id = asset['id']
    created.append(photo_id)
    saved_image = None
    for size, dimensions in [('one-inch', (295, 413)), ('two-inch', (413, 579))]:
        options = {'size': size, 'background': '438EDB', 'beauty': 0, 'outfit': 'none'}
        mutate('POST', f'/{photo_id}/generate', json=options)
        baseline = np.array(preview(photo_id))
        labels = outfit.parse(baseline)
        face = np.isin(labels, np.arange(1, 14)).astype(np.uint8)
        face = cv2.erode(face, np.ones((5, 5), np.uint8)).astype(bool)
        assert face.sum() > 500
        for style in ['dark-suit', 'gray-suit']:
            options.update({'outfit': style, 'outfitScale': 100, 'outfitX': 0, 'outfitY': 0})
            result = mutate('POST', f'/{photo_id}/generate', json=options)
            image = preview(photo_id)
            assert image.size == dimensions
            difference = int(np.abs(np.array(image).astype(int)[face] - baseline.astype(int)[face]).max())
            assert difference == 0, ('Face changed', difference)
            assert result['preview']['outfit'] == style
            if saved_image is None:
                mutate('POST', f'/{photo_id}/save')
                saved_image = session.get(BASE + f'/{photo_id}/images/saved', timeout=10).content
            else:
                assert session.get(BASE + f'/{photo_id}/images/saved', timeout=10).content == saved_image
                assert result['saved']['outfit'] == 'dark-suit'
            report.append({'size': size, 'outfit': style, 'facePixelsChecked': int(face.sum()),
                           'maximumFacePixelDifference': difference, 'passed': True})
    bad = session.post(BASE + f'/{photo_id}/generate', json={**options, 'outfit': '../../outside'}, timeout=10)
    assert bad.status_code == 400
    mutate('DELETE', f'/{photo_id}/original')
    assert session.get(BASE + f'/{photo_id}/images/saved', timeout=10).content == saved_image
    report.append({'check': 'saved outfit remains downloadable after original deletion', 'passed': True})
    (ROOT / '.cache/outfit-live-verification.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
    print(json.dumps(report, indent=2))
finally:
    for photo_id in created:
        response = session.delete(BASE + f'/{photo_id}', timeout=15)
        if response.status_code != 200:
            print('Test record cleanup failed:', response.status_code)
