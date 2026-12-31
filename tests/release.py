"""Verify the current ten-APK release matrix with the same SDK as the build."""
from hashlib import sha256
from pathlib import Path
import os
import subprocess
import zipfile
import xml.etree.ElementTree as ET
from manual_flow import verify_manifest_dump, verify_dex

ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / 'build'
MANIFEST = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml').getroot()
ANDROID = '{http://schemas.android.com/apk/res/android}'
VERSION = MANIFEST.get(ANDROID + 'versionName')
VERSION_CODE = MANIFEST.get(ANDROID + 'versionCode')
TOOLS = Path(os.environ.get('ANDROID_BUILD_TOOLS') or Path(os.environ['ANDROID_HOME']) / 'build-tools/36.0.0')
ABI = ('arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86')
CERT = '9b8c7647a7f7c9e1520168614797cb3cc7d0b46d66ed034e73049a69da9aea94'
MODELS = {'assets/models/gigaam-v4/'+x for x in ('encoder.int8.onnx', 'decoder.onnx', 'tokens.txt')}

def digest(file):
    h = sha256()
    for part in iter(lambda: file.read(1024 * 1024), b''):
        h.update(part)
    return h.hexdigest()

def sdk(command, *args):
    return subprocess.check_output([TOOLS / command, *args], text=True)

def main():
    checks = {}
    for line in (BUILD / 'SHA256SUMS').read_text().splitlines():
        checksum, name = line.split()
        assert name not in checks
        checks[name] = checksum
    assert len(checks) == 10
    common = None
    for abi in (*ABI, 'universal'):
        for suffix in ('-update', ''):
            name = f'Diktovka27-{VERSION}-{abi}{suffix}.apk'
            path = BUILD / name
            with path.open('rb') as f:
                assert digest(f) == checks[name], name
            report = sdk('apksigner', 'verify', '--verbose', '--print-certs', path)
            assert 'Number of signers: 1' in report and f'certificate SHA-256 digest: {CERT}' in report
            sdk('zipalign', '-c', '-P', '16', '4', path)
            badging = sdk('aapt2', 'dump', 'badging', path)
            assert f"package: name='dev.diktovka27' versionCode='{VERSION_CODE}' versionName='{VERSION}'" in badging
            assert "minSdkVersion:'33'" in badging and "targetSdkVersion:'36'" in badging
            manifest = sdk('aapt2', 'dump', 'xmltree', path, '--file', 'AndroidManifest.xml')
            verify_manifest_dump(manifest)
            with zipfile.ZipFile(path) as apk:
                files = set(apk.namelist())
                assert len(files) == len(apk.namelist()) and apk.testzip() is None
                assert not any(n.endswith(('.p12','.jks','.keystore','.part')) or '.local/' in n for n in files)
                libs = {n.split('/')[1] for n in files if n.startswith('lib/') and n.endswith('.so')}
                assert libs == (set(ABI) if abi == 'universal' else {abi})
                assert (MODELS & files) == (set() if suffix else MODELS)
                assert 'assets/silero_vad.onnx' in files and 'classes.dex' in files
                for dex_name in sorted(n for n in files if n.startswith('classes') and n.endswith('.dex')):
                    dex = apk.read(dex_name)
                    assert all(x not in dex for x in (b'ReplyDevice', b'Lunch tomorrow?', b'MaxDevice;', b'SIMULATED_REPLY'))
                    verify_dex(dex)
                for n in (MODELS & files) | {'assets/silero_vad.onnx'}:
                    with apk.open(n) as actual, (BUILD.parent / 'deps' / n).open('rb') as source:
                        assert digest(actual) == digest(source)
                # The JAR signatures cover the ABI-specific libraries and bundled model.
                signatures = {'META-INF/LOCAL.SF', 'META-INF/LOCAL.RSA', 'META-INF/MANIFEST.MF'}
                contents = {n:sha256(apk.read(n)).digest() for n in files - MODELS - signatures
                            if not n.startswith('lib/')}
                if common is None:
                    common = contents
                assert common == contents
            print('PASS', name, path.stat().st_size, flush=True)

if __name__ == '__main__':
    main()
