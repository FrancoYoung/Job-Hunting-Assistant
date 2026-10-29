import copy
import hashlib
import json
from pathlib import Path
import unittest

from render import InputError, canonical_json, document_hash, escape, render_document, validate, validate_photo, verify_text

EXAMPLES = Path(__file__).with_name('examples')


class RendererTest(unittest.TestCase):
    def setUp(self):
        self.document = json.loads((EXAMPLES / 'standard.json').read_text())

    def test_special_characters_are_never_tex_commands(self):
        source = r'\input{secret.txt} % & _ # $ ^ ~'
        result = escape(source)
        self.assertNotIn(r'\input{', result)
        for escaped in [r'\textbackslash{}', r'\{', r'\}', r'\%', r'\&', r'\_', r'\#', r'\$']:
            self.assertIn(escaped, result)

    def test_substitution_is_single_pass_and_does_not_mutate_input(self):
        before = copy.deepcopy(self.document)
        self.document['header']['name'] = '@@SECTIONS@@'
        rendered = render_document(self.document)
        self.assertIn('@@SECTIONS@@', rendered)
        self.document['header']['name'] = before['header']['name']
        self.assertEqual(before, self.document)

    def test_invalid_and_executable_links_are_rejected(self):
        for url in ['javascript:alert(1)', 'file:///etc/passwd', 'http://example.invalid',
                    'https://user:password@example.invalid', 'https://example.invalid/{x}',
                    'https://example.invalid/\\input', 'https://example.invalid/\n', 'https://例子.invalid',
                    'HTTPS://example.invalid', 'https://a..b/', 'https://a.-b.example/',
                    'https://a.1/', 'https://1.2/', 'https://999.999.999.999/',
                    'mailto:a?b@example.invalid', 'mailto:a@example.invalid?', 'mailto:a@example.invalid#']:
            with self.subTest(url=url):
                self.document['header']['contacts'][0]['url'] = url
                with self.assertRaises(InputError):
                    render_document(self.document)

    def test_duplicate_ids_and_unfounded_confirmation_are_rejected(self):
        self.document['sections'][0]['entries'][0]['entryId'] = 'project-1'
        with self.assertRaises(InputError): validate(self.document)
        self.setUp()
        self.document['sections'][0]['entries'][0]['bullets'][0]['verification'] = 'CONFIRMED'
        with self.assertRaises(InputError): validate(self.document)

    def test_missing_fields_controls_and_unbounded_layout_fail(self):
        for change in [lambda d: d.pop('photo'), lambda d: d['layout'].update(fontSizePt=6),
                       lambda d: d['header'].update(name='隐藏\u202e文字'),
                       lambda d: d['header'].update(name='\u00a0'),
                       lambda d: d['layout'].update(lineHeight=float('nan'))]:
            doc = copy.deepcopy(self.document)
            change(doc)
            with self.assertRaises(InputError): render_document(doc)

    def test_photo_identity_dimensions_and_format_checked(self):
        doc = json.loads((EXAMPLES / 'with-photo.json').read_text())
        photo = (EXAMPLES / 'synthetic-photo.png').read_bytes()
        validate_photo(doc['photo'], photo)
        with self.assertRaises(InputError) as raised: validate_photo(doc['photo'], None)
        self.assertEqual('PHOTO_MISSING', raised.exception.code)
        with self.assertRaises(InputError): validate_photo(doc['photo'], photo + b'changed')
        doc['photo']['widthPx'] += 1
        with self.assertRaises(InputError): validate_photo(doc['photo'], photo)
        with self.assertRaises(InputError): validate_photo(None, photo)

    def test_missing_template_and_content_drift_are_explicit(self):
        with self.assertRaises(InputError) as raised:
            render_document(self.document, EXAMPLES / 'does-not-exist.tex')
        self.assertEqual('TEMPLATE_MISSING', raised.exception.code)
        with self.assertRaises(InputError) as raised: verify_text(self.document, '仅仅一个标题')
        self.assertEqual('TEXT_MISMATCH', raised.exception.code)

    def test_canonical_hash_is_order_independent_but_content_sensitive(self):
        self.assertEqual('{"a":1.15,"b":6,"c":0}', canonical_json({'b':6.0,'c':-0.0,'a':1.15}))
        self.assertEqual(document_hash(self.document), document_hash(dict(reversed(list(self.document.items())))))
        changed = copy.deepcopy(self.document)
        changed['layout']['marginMm'] = 17
        self.assertNotEqual(document_hash(self.document), document_hash(changed))

    def test_renderer_samples_match_shared_java_digests(self):
        fixtures = json.loads((EXAMPLES / 'renderer-digests.json').read_text())
        for fixture, expected in fixtures.items():
            with self.subTest(fixture=fixture):
                document = json.loads((EXAMPLES / fixture).read_text())
                validate(document)
                self.assertEqual(expected, document_hash(document))


if __name__ == '__main__': unittest.main()
