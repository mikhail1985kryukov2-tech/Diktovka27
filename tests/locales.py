"""Run before a release. Every language Android offers must be usable offline."""
from pathlib import Path
import xml.etree.ElementTree as ET

res = Path('app/src/main/res')
tags = [e.attrib['{http://schemas.android.com/apk/res/android}name']
        for e in ET.parse(res / 'xml/locale_config.xml').findall('locale')]
assert len(tags) == len(set(tags)) == 60 and tags[:2] == ['ru', 'en']

def strings(folder):
    nodes = ET.parse(res / folder / 'strings.xml').findall('string')
    labels = {n.attrib['name']: (n.text or '').strip('" ').strip() for n in nodes}
    assert len(labels) == len(nodes) and all(labels.values()), folder
    return labels

default = strings('values')
for tag in tags:
    title = {'id': 'in', 'fil': 'b+fil'}.get(tag, tag)
    labels = strings('values-' + title)
    assert labels.keys() == default.keys(), tag
    assert (labels == default) == (tag == 'ru'), tag
    for group in ('original_style friendly business technical brief gen_z',
                  'original_style no_swearing swearing', 'dictation conversation',
                  'no_edit with_chatgpt', 'pause_short pause_long manual'):
        ids = group.split()
        assert len({labels[k] for k in ids}) == len(ids), (tag, group)
print(f'{len(tags)} locales × {len(default)} strings, complete and distinct choices')
