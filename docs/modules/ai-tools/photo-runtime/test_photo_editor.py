import unittest
from unittest.mock import patch
import base64
import cv2
import numpy as np
import photo_editor as editor
import outfit


class PhotoEditorTest(unittest.TestCase):
    def setUp(self):
        self.rgb = np.random.default_rng(42).integers(10, 245, (420, 300, 3), dtype=np.uint8)
        self.labels = np.zeros((420, 300), np.uint8)
        self.labels[80:250, 90:210] = 1
        self.labels[250:305, 125:175] = 14
        self.labels[65:265, 75:90] = 17
        fabric = np.full((512, 676, 3), (20, 30, 40), np.uint8)
        with patch('outfit.garment', return_value=(fabric, np.full((512, 676), 255, np.uint8))):
            self.payload, self.arrays = editor.layers(self.rgb, np.full((420, 300), 255, np.uint8), self.labels)
        self.options = dict(size='one-inch', background='438EDB', outfit='dark-suit', scale=100,
                            x=0, y=0, rotation=0, collar=50, feather=1, edits=[],
                            crop=dict(x=0, y=0, width=300, height=420))

    def test_face_remains_exact_with_erasure_rotation_and_extreme_collar(self):
        self.options.update(scale=150, rotation=10, x=-30, y=-30, collar=100,
                            edits=[dict(kind='brush', mode='erase', x=150, y=170, radius=120)])
        output = editor.render(self.payload, self.arrays, self.options)
        locked = self.arrays[3] > 0
        # Face is restored before the final resampling; compare the same crop/resize.
        reference = cv2.resize(self.rgb, (295, 413), interpolation=cv2.INTER_AREA)
        interior = cv2.resize(cv2.erode(locked.astype(np.uint8), np.ones((5, 5), np.uint8)), (295, 413), interpolation=cv2.INTER_NEAREST)>0
        self.assertTrue(np.array_equal(output[interior], reference[interior]))
        self.assertTrue(np.any(output[320:] != reference[320:]))

    def test_bounded_region_and_brush_lock(self):
        rgb = np.zeros((10, 10, 3), np.uint8)
        rgb[:, 6] = 255
        alpha = np.full((10, 10), 255, np.uint8); locked = np.zeros_like(alpha);locked[5, 5] = 255
        editor.apply_edit(alpha, rgb, locked, dict(kind='region', mode='erase', x=4, y=5, radius=4))
        self.assertEqual(alpha[5, 4], 0);self.assertEqual(alpha[5, 5], 255);self.assertEqual(alpha[5, 7], 255)

    def test_rejects_face_cut_and_invalid_transforms_without_output(self):
        for changes in [dict(rotation=float('nan')), dict(scale=300), dict(outfit='../../file'), dict(edits=[dict(kind='brush', mode='erase', x=840, y=0, radius=4)])]:
            with self.assertRaises(ValueError): editor.render(self.payload, self.arrays, {**self.options, **changes})
        with self.assertRaises(outfit.OutfitError) as caught:
            editor.render(self.payload, self.arrays, {**self.options, 'crop':dict(x=0,y=0,width=100,height=140)})
        self.assertEqual(caught.exception.code, 'INVALID_CROP')

    def test_collar_does_not_cover_hair_and_original_mode_keeps_torso(self):
        first=editor.render(self.payload,self.arrays,{**self.options,'collar':0})
        second=editor.render(self.payload,self.arrays,{**self.options,'collar':100})
        self.assertGreater(np.count_nonzero(first!=second),100)
        plain=editor.render(self.payload,self.arrays,{**self.options,'outfit':'none','feather':0})
        self.assertTrue(np.array_equal(plain,cv2.resize(self.rgb,(295,413),interpolation=cv2.INTER_AREA)))


if __name__ == '__main__': unittest.main()
