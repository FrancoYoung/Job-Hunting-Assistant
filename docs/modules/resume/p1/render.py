"""D-owned P1 reference renderer. Pure text in, controlled TeX out; no HTTP API."""
from collections import Counter
from decimal import Decimal
import hashlib
import ipaddress
import json
from pathlib import Path
import re
import struct
import unicodedata
from urllib.parse import urlsplit
import zlib

TEMPLATE = Path(__file__).with_name('template.tex')
ID = re.compile(r'[A-Za-z0-9][A-Za-z0-9._:-]{0,127}\Z')
SHA = re.compile(r'[0-9a-f]{64}\Z')


class InputError(ValueError):
    def __init__(self, code, field):
        self.code = code
        super().__init__(f'{code}: {field}')  # Field name only; never echo private input.


def keys(value, fields, field):
    if not isinstance(value, dict) or set(value) != set(fields.split()):
        raise InputError('INVALID_INPUT', field)


def text(value, maximum, field, nullable=False):
    if nullable and value is None:
        return
    if not isinstance(value, str) or not value.strip() or len(value) > maximum:
        raise InputError('INVALID_INPUT', field)
    if any(unicodedata.category(c) in ('Cc', 'Cf', 'Cs') and c not in '\n\t' for c in value):
        raise InputError('INVALID_INPUT', field)


def identifier(value, field):
    if not isinstance(value, str) or not ID.fullmatch(value):
        raise InputError('INVALID_INPUT', field)


def array(value, minimum, maximum, field):
    if not isinstance(value, list) or not minimum <= len(value) <= maximum:
        raise InputError('INVALID_INPUT', field)


def validate_url(value):
    if value is None:
        return
    if (not isinstance(value, str) or len(value) > 2048
            or not value.startswith(('https://', 'mailto:'))
            or not re.fullmatch(r"[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]+", value)
            or re.search(r'%(?![0-9A-Fa-f]{2})', value)):
        raise InputError('INVALID_URL', 'url')
    try:
        uri = urlsplit(value)
        host = uri.hostname or ''
        if ':' in host:
            host_valid = bool(ipaddress.IPv6Address(host))
        else:
            labels = host.removesuffix('.').split('.')
            host_valid = bool(host) and all(re.fullmatch(
                r'[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?', label)
                for label in labels)
            if host_valid and '.' in host:
                # Match Java URI.getHost: dotted DNS ends with an alphabetic label;
                # a numeric dotted address must be a complete, valid IPv4 literal.
                ipv4 = (not host.endswith('.') and len(labels) == 4
                        and all(part.isdigit() and int(part) <= 255 for part in labels))
                host_valid = ipv4 or labels[-1][0].isalpha()
        valid = ((uri.scheme == 'https' and host_valid and '@' not in uri.netloc)
                 or (uri.scheme == 'mailto' and not uri.netloc and '?' not in value and '#' not in value
                     and re.fullmatch(r"[A-Za-z0-9.!#$%&'*+/=?^_`|~-]+@[A-Za-z0-9.-]+", uri.path)))
        _ = uri.port
    except ValueError:
        valid = False
    if not valid:
        raise InputError('INVALID_URL', 'url')


def validate(document):
    keys(document, 'schemaVersion language header sections layout photo', 'document')
    if document['schemaVersion'] != 'resume.v1' or document['language'] != 'zh-CN':
        raise InputError('INVALID_INPUT', 'schemaVersion/language')
    header = document['header']
    keys(header, 'name headline contacts', 'header')
    text(header['name'], 80, 'header.name')
    text(header['headline'], 160, 'header.headline')
    array(header['contacts'], 0, 6, 'contacts')
    for contact in header['contacts']:
        keys(contact, 'label value url', 'contact')
        text(contact['label'], 40, 'contact.label')
        text(contact['value'], 320, 'contact.value')
        validate_url(contact['url'])
    array(document['sections'], 1, 12, 'sections')
    section_ids, entry_ids = set(), set()
    for section in document['sections']:
        keys(section, 'sectionId title entries', 'section')
        identifier(section['sectionId'], 'sectionId')
        if section['sectionId'] in section_ids:
            raise InputError('INVALID_INPUT', 'duplicate sectionId')
        section_ids.add(section['sectionId'])
        text(section['title'], 80, 'section.title')
        array(section['entries'], 1, 30, 'entries')
        for entry in section['entries']:
            keys(entry, 'entryId title subtitle period bullets', 'entry')
            identifier(entry['entryId'], 'entryId')
            if entry['entryId'] in entry_ids:
                raise InputError('INVALID_INPUT', 'duplicate entryId')
            entry_ids.add(entry['entryId'])
            text(entry['title'], 160, 'entry.title')
            text(entry['subtitle'], 160, 'entry.subtitle', True)
            text(entry['period'], 80, 'entry.period', True)
            array(entry['bullets'], 1, 20, 'bullets')
            for bullet in entry['bullets']:
                keys(bullet, 'text factIds verification', 'bullet')
                text(bullet['text'], 1200, 'bullet.text')
                array(bullet['factIds'], 0, 32, 'factIds')
                for fact_id in bullet['factIds']:
                    identifier(fact_id, 'factId')
                if len(set(bullet['factIds'])) != len(bullet['factIds']):
                    raise InputError('INVALID_INPUT', 'duplicate factId')
                if (bullet['verification'] not in ('CONFIRMED', 'MANUAL_UNVERIFIED')
                        or (bullet['verification'] == 'CONFIRMED' and not bullet['factIds'])):
                    raise InputError('INVALID_INPUT', 'verification')
    layout = document['layout']
    keys(layout, 'templateId fontSizePt marginMm lineHeight sectionGapPt', 'layout')
    if layout['templateId'] != 'classic-cn-a4-v1':
        raise InputError('TEMPLATE_MISSING', 'templateId')
    for name, low, high in [('fontSizePt', 10.5, 11.5), ('marginMm', 16, 20),
                            ('lineHeight', 1.12, 1.22), ('sectionGapPt', 6, 10)]:
        value = layout[name]
        if type(value) not in (int, float) or not low <= value <= high:
            raise InputError('INVALID_INPUT', 'layout.' + name)
    photo = document['photo']
    if photo is not None:
        keys(photo, 'assetId sha256 mediaType widthPx heightPx', 'photo')
        identifier(photo['assetId'], 'photo.assetId')
        if (not isinstance(photo['sha256'], str) or not SHA.fullmatch(photo['sha256'])
                or photo['mediaType'] != 'image/png'):
            raise InputError('INVALID_INPUT', 'photo')
        for field in ('widthPx', 'heightPx'):
            if type(photo[field]) is not int or not 32 <= photo[field] <= 2048:
                raise InputError('INVALID_INPUT', 'photo.' + field)


def validate_photo(reference, data):
    """P1 accepts canonical, non-interlaced 8-bit RGB/RGBA PNG, with no metadata."""
    if reference is None:
        if data is not None:
            raise InputError('INVALID_PHOTO', 'unexpected photo bytes')
        return
    if data is None:
        raise InputError('PHOTO_MISSING', 'photo')
    if (len(data) > 2 * 1024 * 1024 or data[:8] != b'\x89PNG\r\n\x1a\n'
            or hashlib.sha256(data).hexdigest() != reference['sha256']):
        raise InputError('INVALID_PHOTO', 'photo identity')
    offset, chunks, compressed = 8, [], b''
    while offset + 12 <= len(data):
        length = struct.unpack('>I', data[offset:offset + 4])[0]
        kind, payload = data[offset + 4:offset + 8], data[offset + 8:offset + 8 + length]
        if offset + length + 12 > len(data):
            raise InputError('INVALID_PHOTO', 'PNG length')
        crc = struct.unpack('>I', data[offset + 8 + length:offset + 12 + length])[0]
        if zlib.crc32(kind + payload) & 0xffffffff != crc or kind not in (b'IHDR', b'IDAT', b'IEND'):
            raise InputError('INVALID_PHOTO', 'PNG chunk')
        chunks.append(kind)
        if kind == b'IHDR':
            if len(payload) != 13 or chunks != [b'IHDR']:
                raise InputError('INVALID_PHOTO', 'PNG header')
            w, h, depth, color, compression, filtering, interlace = struct.unpack('>IIBBBBB', payload)
            if ((w, h) != (reference['widthPx'], reference['heightPx']) or depth != 8
                    or color not in (2, 6) or compression or filtering or interlace):
                raise InputError('INVALID_PHOTO', 'PNG dimensions/format')
        if kind == b'IDAT':
            compressed += payload
        if kind == b'IEND' and (length or offset + 12 != len(data)):
            raise InputError('INVALID_PHOTO', 'PNG end')
        offset += 12 + length
    if offset != len(data) or not chunks or chunks[0] != b'IHDR' or chunks[-1] != b'IEND' or not compressed:
        raise InputError('INVALID_PHOTO', 'PNG structure')
    expected = h * (1 + w * (3 if color == 2 else 4))
    try:
        inflater = zlib.decompressobj()
        raw = inflater.decompress(compressed, expected + 1)
        stride = expected // h
        if (len(raw) != expected or not inflater.eof or inflater.unused_data
                or any(raw[i] > 4 for i in range(0, len(raw), stride))):
            raise ValueError()
    except (zlib.error, ValueError):
        raise InputError('INVALID_PHOTO', 'PNG pixel data') from None


ESCAPES = {'\\': r'\textbackslash{}', '{': r'\{', '}': r'\}', '%': r'\%',
           '&': r'\&', '_': r'\_', '#': r'\#', '$': r'\$', '^': r'\textasciicircum{}',
           '~': r'\textasciitilde{}', '\n': r'\newline{}', '\t': r'\quad{}'}


def escape(value, breakable=False):
    output, run = [], 0
    for char in value:
        output.append(ESCAPES.get(char, char))
        run = run + 1 if char.isascii() and char.isalnum() else 0
        if breakable and (char in './@_:-?&=' or run == 24):
            output.append(r'\allowbreak{}')
            run = 0
    return ''.join(output)


def render_document(document, template_path=TEMPLATE):
    validate(document)
    try:
        template = template_path.read_text(encoding='utf-8')
    except OSError:
        raise InputError('TEMPLATE_MISSING', 'controlled template') from None
    header = document['header']
    lines = [r'{\color{resumeink}\fontsize{23}{28}\selectfont\bfseries ' + escape(header['name']) + r'}\par',
             r'\vspace{4pt}' + escape(header['headline']) + r'\par\vspace{3pt}']
    for contact in header['contacts']:
        value = escape(contact['value'], breakable=True)
        if contact['url']:
            value = r'\href{' + escape(contact['url']) + '}{' + value + '}'
        lines.append(escape(contact['label']) + '：' + value + r'\par')
    header_tex = '\n'.join(lines)
    if document['photo']:
        header_tex = (r'\noindent\begin{minipage}[t]{\dimexpr\textwidth-32mm\relax}\vspace{0pt}'
                      + '\n' + header_tex + '\n' + r'\end{minipage}\hfill'
                      + r'\begin{minipage}[t]{26mm}\vspace{0pt}\centering'
                      + r'\includegraphics[width=26mm,height=32mm,keepaspectratio]{photo.png}\end{minipage}\par')
    sections = []
    for section in document['sections']:
        sections.append(r'\resumesection{' + escape(section['title']) + '}')
        for entry in section['entries']:
            sections.append(r'\Needspace{3\baselineskip}{\bfseries ' + escape(entry['title']) + '}')
            if entry['period']:
                sections.append(r'\hfill ' + escape(entry['period']))
            sections.append(r'\par')
            if entry['subtitle']:
                sections.append(escape(entry['subtitle']) + r'\par')
            sections.append(r'\begin{itemize}')
            sections.extend(r'\item ' + escape(b['text']) for b in entry['bullets'])
            sections.append(r'\end{itemize}')
    layout = document['layout']
    substitutions = {'MARGIN': str(layout['marginMm']), 'SECTION_GAP': str(layout['sectionGapPt']),
                     'FONT_SIZE': str(layout['fontSizePt']),
                     'BASELINE': str(Decimal(str(layout['fontSizePt'])) * Decimal(str(layout['lineHeight']))),
                     'HEADER': header_tex, 'SECTIONS': '\n'.join(sections)}
    # One substitution pass: user text containing placeholder syntax is never reinterpreted.
    if set(re.findall(r'@@([A-Z_]+)@@', template)) != set(substitutions):
        raise InputError('TEMPLATE_INVALID', 'controlled template placeholders')
    return re.sub(r'@@([A-Z_]+)@@', lambda m: substitutions[m[1]], template)


def visible_fields(document):
    header = document['header']
    fields = [header['name'], header['headline']]
    for contact in header['contacts']:
        fields.extend([contact['label'] + '：', contact['value']])
    for section in document['sections']:
        fields.append(section['title'])
        for entry in section['entries']:
            fields.extend(v for v in (entry['title'], entry['period'], entry['subtitle']) if v)
            fields.extend(b['text'] for b in entry['bullets'])
    return fields


def verify_text(document, extracted):
    compact = lambda value: ''.join(value.split())
    haystack = compact(extracted)
    counts = Counter(compact(value) for value in visible_fields(document))
    if any(haystack.count(needle) < count for needle, count in counts.items()):
        raise InputError('TEXT_MISMATCH', 'extracted PDF text')


def document_hash(document):
    validate(document)
    return hashlib.sha256(canonical_json(document).encode()).hexdigest()


def canonical_json(value):
    """resume-json-v1: sorted keys, unchanged arrays, plain decimal without trailing zeros."""
    if value is None:
        return 'null'
    if type(value) is bool:
        return 'true' if value else 'false'
    if type(value) in (int, float):
        number = Decimal(str(value))
        if not number.is_finite():
            raise InputError('INVALID_INPUT', 'non-finite number')
        return '0' if number == 0 else format(number.normalize(), 'f')
    if isinstance(value, str):
        return json.dumps(value, ensure_ascii=False)
    if isinstance(value, list):
        return '[' + ','.join(canonical_json(v) for v in value) + ']'
    if isinstance(value, dict):
        return '{' + ','.join(canonical_json(k) + ':' + canonical_json(value[k]) for k in sorted(value)) + '}'
    raise InputError('INVALID_INPUT', 'JSON type')
