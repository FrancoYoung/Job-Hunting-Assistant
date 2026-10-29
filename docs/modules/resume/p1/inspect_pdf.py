"""Independent P1 PDF acceptance using pypdf, separate from Poppler's CMap handling."""
import json
from pathlib import Path
import pypdf

from render import verify_text

HERE = Path(__file__).resolve().parent


def main():
    results = []
    for name in ['standard', 'mixed-long-links', 'with-photo', 'special-characters', 'near-capacity']:
        document = json.loads((HERE / 'examples' / (name + '.json')).read_text())
        reader = pypdf.PdfReader(HERE / 'artifacts' / (name + '.pdf'))
        assert len(reader.pages) == 1, 'Expected one page'
        page = reader.pages[0]
        verify_text(document, page.extract_text())
        for font in page['/Resources']['/Font'].values():
            assert '/ToUnicode' in font.get_object(), 'Explicit Unicode map is required'
        actual_links = set()
        for reference in page.get('/Annots', []):
            annotation = reference.get_object()
            action = annotation.get('/A')
            if action and action.get('/S') == '/URI':
                actual_links.add(str(action['/URI']))
        expected_links = {contact['url'] for contact in document['header']['contacts'] if contact['url']}
        assert actual_links == expected_links, 'PDF hyperlinks differ from validated source'
        results.append({'sample': name, 'pages': 1, 'textMatches': True,
                        'allFontsHaveToUnicode': True, 'linksMatch': True})
        print('PASS', name)
    (HERE / 'secondary-parser.json').write_text(json.dumps({
        'parser': 'pypdf', 'version': pypdf.__version__, 'passed': True, 'results': results,
    }, ensure_ascii=False, indent=2) + '\n')


if __name__ == '__main__': main()
