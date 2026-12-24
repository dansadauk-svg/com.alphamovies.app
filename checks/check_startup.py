"""Smoke test the signed direct APK on a fresh Android device, with no login."""
import subprocess
import time
import xml.etree.ElementTree as ET

package = 'com.alphamovies.app'


def shell(*args):
    return subprocess.check_output(['adb', 'shell', *args], timeout=18, text=True)


def inspect_page():
    shell('uiautomator', 'dump', '/sdcard/alpha.xml')
    tree = ET.fromstring(shell('cat', '/sdcard/alpha.xml'))
    packages = {n.get('package','') for n in tree.iter('node')}
    print('Foreground packages:', sorted(packages), flush=True)
    nodes = [n for n in tree.iter('node') if n.get('package') == package]
    labels = ' '.join(n.get('text', '') + ' ' + n.get('content-desc', '') for n in nodes).lower()
    if 'unable to load alpha movies' in labels:
        raise RuntimeError('Startup reached Retry: ' + labels.strip()[:165])
    if 'verify you are human' in labels or 'just a moment' in labels:
        raise RuntimeError('A site verification screen is visible in WebView')
    if any(n.get('resource-id', '').endswith(':id/splashLayout') for n in nodes):
        return 'splash'
    sections = [s for s in ['latest movies', 'featured on alpha movies', 'free movies',
                           'watch now', 'browse movies', 'most popular movies'] if s in labels]
    if len(sections) >= 2:
        print('PASS: signed direct app displayed: ' + ', '.join(sections))
        return 'loaded'
    if not any(n.get('class') == 'android.webkit.WebView' for n in nodes):
        return 'waiting for the WebView'
    return 'waiting for movie content'


shell('input', 'keyevent', 'KEYCODE_WAKEUP')
shell('wm', 'dismiss-keyguard')
shell('logcat', '-c')
print(shell('am', 'start', '-W', '-n', package + '/.MainActivity'), flush=True)
deadline = time.monotonic() + 40
while time.monotonic() < deadline:
    try:
        state = inspect_page()
    except (ET.ParseError, subprocess.CalledProcessError, subprocess.TimeoutExpired):
        state = 'accessibility tree not ready'
    if state == 'loaded':
        break
    if 'Process: ' + package in shell('logcat', '-b', 'crash', '-d'):
        raise RuntimeError('Alpha Movies crashed during launch')
    print(state, flush=True)
    time.sleep(1)
else:
    raise RuntimeError('The signed app did not display two identifiable Alpha Movies home sections')
