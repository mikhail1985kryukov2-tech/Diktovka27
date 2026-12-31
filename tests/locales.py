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

def reply_strings(folder):
    nodes=ET.parse(res / folder / 'replies.xml').findall('string')
    messages={n.attrib['name']:(n.text or '').strip('" ').strip() for n in nodes}
    assert len(messages)==len(nodes) and all(messages.values())
    assert not messages.keys() & default.keys()
    return messages

ru=reply_strings('values-ru')
en=reply_strings('values')
assert ru.keys()==en.keys() and ru['smart_reply']=='Умный ответ' and en['smart_reply']=='Smart reply'
print(f'{len(ru)} smart reply strings in Russian and English fallback')

def max_strings(folder):
    nodes=ET.parse(res / folder / 'max.xml').findall('string')
    result={n.attrib['name']:(n.text or '').strip() for n in nodes}
    assert len(result)==len(nodes) and all(result.values())
    assert all(key.startswith('mx_') for key in result)
    assert not result.keys() & (default.keys() | en.keys())
    assert len({result['mx_'+k] for k in ('none','auto','confirm')})==3
    return result

mx=max_strings('values-ru')
assert mx.keys()==max_strings('values').keys()
assert mx['mx_title']=='ИИ-секретарь MAX'
print(f'{len(mx)} MAX strings in Russian and English fallback')
