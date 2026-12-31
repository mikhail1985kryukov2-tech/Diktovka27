"""Check explicit text handoff and absence of notification auto-reply in source/APKs."""
from pathlib import Path
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
RETIRED = ('MaxAi', 'MaxInbox', 'MaxListener', 'MaxNotification', 'MaxRules', 'MaxSecretary')
ACTIONS = ('PROCESS_TEXT', 'SEND', 'SEND_MULTIPLE')


def verify_manifest_dump(manifest):
    for value in ('SmartReply', 'text/plain', *('android.intent.action.' + a for a in ACTIONS)):
        assert value in manifest, value
    for value in (*RETIRED, 'NotificationListenerService', 'BIND_NOTIFICATION_LISTENER_SERVICE',
                  'android.permission.POST_NOTIFICATIONS'):
        assert value not in manifest, value


def verify_dex(dex):
    forbidden = tuple(('Ldev/diktovka27/' + name + ';').encode() for name in RETIRED)
    forbidden += (b'Landroid/app/RemoteInput;', b'Landroid/service/notification/NotificationListenerService;',
                  b'ru.oneme.app')
    assert all(value not in dex for value in forbidden), 'Notification auto-reply code in DEX'


def verify_source():
    source = ROOT / 'app/src/main'
    android = '{http://schemas.android.com/apk/res/android}'
    manifest = ET.parse(source / 'AndroidManifest.xml').getroot()
    app = manifest.find('application')
    reply = next(node for node in app.findall('activity')
                 if node.get(android + 'name') in ('.SmartReply', 'dev.diktovka27.SmartReply'))
    assert reply.get(android + 'exported') == 'true'
    for action in ACTIONS:
        assert any(
            any(node.get(android + 'name') == 'android.intent.action.' + action
                for node in group.findall('action'))
            and any(node.get(android + 'name') == 'android.intent.category.DEFAULT'
                    for node in group.findall('category'))
            and any(node.get(android + 'mimeType') == 'text/plain'
                    for node in group.findall('data'))
            for group in reply.findall('intent-filter')
        ), action
    verify_manifest_dump(ET.tostring(manifest, encoding='unicode'))
    for path in source.rglob('*.java'):
        assert not re.search(r'\b(?:RemoteInput|NotificationListenerService|' + '|'.join(RETIRED)
                             + r')\b', path.read_text()), path
    print('PASS: manual PROCESS_TEXT / SEND / SEND_MULTIPLE entries; no notification auto-reply')


def verify_apk(path):
    sdk = Path(os.environ.get('ANDROID_BUILD_TOOLS') or Path(os.environ['ANDROID_HOME']) / 'build-tools/36.0.0')
    manifest = subprocess.check_output([sdk / 'aapt2', 'dump', 'xmltree', path,
                                        '--file', 'AndroidManifest.xml'], text=True)
    verify_manifest_dump(manifest)
    with zipfile.ZipFile(path) as apk:
        dex_files = [name for name in apk.namelist() if re.fullmatch(r'classes[0-9]*\.dex', name)]
        assert dex_files, path
        for name in dex_files:
            verify_dex(apk.read(name))
    print('PASS:', Path(path).name, 'manual handoff; no listener or RemoteInput in shipped DEX')


if __name__ == '__main__':
    verify_source()
    for argument in sys.argv[1:]:
        verify_apk(argument)
