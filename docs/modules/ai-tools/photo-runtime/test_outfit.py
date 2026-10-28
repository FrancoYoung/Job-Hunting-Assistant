"""Deterministic face protection tests; no user photos, downloads or model inference."""
import unittest
from unittest.mock import patch
import numpy as np
import outfit


class OutfitProtectionTest(unittest.TestCase):
    def setUp(self):
        self.base = np.random.default_rng(17).integers(0, 256, (413, 295, 3), dtype=np.uint8)
        self.labels = np.zeros((413, 295), np.uint8)
        self.labels[80:280, 75:220] = 1
        self.labels[280:335, 115:180] = 14
        self.labels[65:360, 60:75] = 17  # Long hair crossing the garment region.
        self.fabric = np.full((512, 676, 3), (18, 29, 45), np.uint8)
        self.alpha = np.full((512, 676), 255, np.uint8)

    def test_original_face_and_long_hair_survive_both_styles_and_extreme_adjustments(self):
        with patch('outfit.garment', return_value=(self.fabric, self.alpha)):
            for style in outfit.STYLES:
                for scale, x, y in [(100, 0, 0), (120, -8, -8), (80, 8, 8)]:
                    result, protected = outfit.composite(self.base, self.labels, '438EDB', style, scale, x, y)
                    self.assertTrue(np.array_equal(result[protected], self.base[protected]))
                    self.assertTrue(np.array_equal(result[:282], self.base[:282]))
                    self.assertGreater(np.count_nonzero(np.any(result[300:] != self.base[300:], axis=-1)), 1000)

    def test_invalid_and_traversal_style_never_load_assets(self):
        with patch('outfit.garment') as load:
            for style, scale, x in [('unknown', 100, 0), ('../../file', 100, 0), ('dark-suit', 200, 0), ('dark-suit', 100, 9)]:
                with self.assertRaises(outfit.OutfitError):
                    outfit.composite(self.base, self.labels, 'FFFFFF', style, scale, x, 0)
            load.assert_not_called()

    def test_occluded_neck_is_reported_instead_of_fabricating_skin(self):
        self.labels[self.labels == 14] = 16
        with self.assertRaises(outfit.OutfitError) as error:
            outfit.composite(self.base, self.labels, 'FFFFFF', 'dark-suit')
        self.assertEqual(error.exception.code, 'OUTFIT_UNSUITABLE')

    def test_white_old_collar_is_not_kept_as_dark_hair(self):
        base = np.full_like(self.base, 240)
        base[65:280, 60:75] = (25, 20, 18)
        base[280:355, 60:75] = (30, 23, 20)
        labels = self.labels.copy()
        labels[355:405, 60:75] = 17  # Deliberately incorrect hair label on a white shirt.
        mask = outfit.hair_mask(base, labels, 279)
        self.assertTrue(mask[300, 65])
        self.assertFalse(mask[380, 65])


if __name__ == '__main__':
    unittest.main()
