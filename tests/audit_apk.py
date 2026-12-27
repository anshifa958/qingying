"""Audit one locally built release APK with the Android SDK. No device or network is needed."""
from collections import Counter
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile


def sdk_dexdump() -> Path:
    name = 'dexdump.exe' if os.name == 'nt' else 'dexdump'
    for env in ('ANDROID_HOME', 'ANDROID_SDK_ROOT'):
        if not os.environ.get(env):
            continue
        tools = Path(os.environ[env]) / 'build-tools'
        preferred = tools / '36.0.0' / name
        if preferred.is_file():
            return preferred
        for candidate in sorted(tools.glob('*/'+name), reverse=True):
            if candidate.is_file():
                return candidate
    candidate = shutil.which(name)
    if candidate:
        return Path(candidate)
    raise RuntimeError("Set ANDROID_HOME to an Android SDK with Build Tools installed.")


def renderers(dex: bytes) -> Counter:
    # dexdump prints annotations BEFORE each class descriptor. Associate them by class
    # index rather than attributing a script bridge annotation to the previous class.
    owners, counts = {}, Counter()
    patterns = (b'Landroid/webkit/', b'android.webkit.WebView', b'android.intent.action.VIEW',
                b'Lcom/geetest/sdk/dialog/views/GtWebView', b'addJavascriptInterface')
    with tempfile.TemporaryDirectory(prefix="qingying-audit-") as tmp:
        # Windows dexdump needs a standalone .dex, not an APK descriptor.
        file = Path(tmp) / 'classes.dex'
        file.write_bytes(dex)
        with subprocess.Popen([str(sdk_dexdump()), '-a', '-d', str(file)], stdout=subprocess.PIPE) as process:
            index = None
            for line in process.stdout:
                if line.startswith(b'Class #'):
                    index = int(re.match(rb'Class #(\d+)', line)[1])
                elif line.startswith(b'  Class descriptor '):
                    owners[index] = line.split(b"'")[1]
                elif any(needle in line for needle in patterns):
                    counts[index] += 1
            if process.wait():
                raise RuntimeError('Android dexdump could not inspect the release code.')
    assert owners and all(i in owners for i in counts), 'Unknown DEX owner'
    if any(p in dex for p in patterns):
        assert counts, 'Unattributed renderer reference'
    return Counter({owners[i]: n for i, n in counts.items()})


def audit(artifact: Path) -> None:
    with zipfile.ZipFile(artifact) as archive:
        entries = archive.namelist()
        assert 'AndroidManifest.xml' in entries, 'Expected APK, not an APK set'
        assert not any(s.lower().endswith(('.html', '.htm', '.mp4', '.js', '.so', '.apks', '.apk', '.jks', '.p12', '.keystore', '.dpapi')) for s in entries)
        blobs = [archive.read(name) for name in entries if name.endswith('.dex')]
        assert blobs, 'No dex classes'
        combined = b''.join(blobs)
        for signature in (b'androidx/webkit/', b'android/webkit/CookieManager', b'player.bilibili.com',
                          b'Ldev/qingying/viewer/Lab;', b'Ldev/qingying/viewer/LoginLab', b'QYLab',
                          b'FeedLab', b'CatalogLab', b'ignored-tracking', b'invalid.example/unused.jpg',
                          b'dev.qingying.viewer.lab.fixtures', b'fake-session', b'offline-test',
                          b'dev.qingying.viewer.lab', b'/x/passport-login/web/qrcode/generate', b'/x/passport-login/web/qrcode/poll',
                          b'QyMotion', b'QyFrame', b'FrameProbe', b'ReadSettings', b'DanmakuRenderLab', b'SettingsLab',
                          b'LoginQr', b'/x/passport-login/captcha', b'/x/passport-login/web/login', b'/x/passport-login/web/sms/send', b'Probe23', b'AppGrantLab', b'-----BEGIN PRIVATE KEY-----',
                          b'PassportProtocolLab', b'OfflinePassportTest', b'fixture-app-access', b'fixture-app-refresh', b'fixture-new-cookie',
                          b'qy-test-issuer', b'offline-test-signature', b'PRIVATE_SDK_FAILURE',
                          b'/x/space/wbi/arc/search', b'/x/v2/dm/web/seg.so', b'/x/v2/reply/wbi/main',
                          b'/x/web-interface/archive/like', b'/web_im/v1/web_im/send_msg',
                          b'/x/web-interface/archive/has/like', b'/x/web-interface/archive/coins',
                          b'/x/web-interface/popular', b'/x/v2/reply/count', b'/x/space/fav/season/list',
                          b'/x/player/pagelist', b'/x/player/playurl', b'/x/player/v2?', b'QYWebSmoke', b'QYQualityTest'):
            assert signature not in combined, signature
        for marker in (b'ExoPlayer', b'NativePlayer', b'SignInPanel', b'/x/click-interface/web/heartbeat',
                       b'/xlive/web-room/v1/index/roomEntryAction',
                       b'/x/web-interface/history/cursor', b'AndroidKeyStore', b'android/view/SurfaceView', b'/x/player/videoshot', b'VideoQueue',
                       b'android/media/session/MediaSession', b'/x/v2/history/shadow', b'/x/player/wbi/playurl',
                       b'/x/player/wbi/v2', b'/x/web-interface/wbi/view', b'/x/v2/history/toview/web', b'w_rid',
                       b'LoginFields', b'PassportForms', b'HumanCheck', b'Lcom/geetest/sdk/GT3GeetestUtils;',
                       b'ScanPage', b'android/hardware/camera2', b'/x/passport-login/web/qrcode/confirm',
                       b'/x/passport-tv-login/h5/qrcode/confirm', b'/x/passport-login/web/qrcode/scene',
                       b'/x/passport-login/sms/send', b'/x/passport-login/login/sms', b'/x/passport-login/web/key',
                       b'/x/passport-login/oauth2/login', b'token_info', b'cookie_info', b'app_box_v1',
                       b'/x/passport-login/oauth2/info', b'/x/passport-login/oauth2/refresh_token',
                       b'/x/passport-login/confirm/refresh', b'/x/safecenter/user/info',
                       b'/x/safecenter/common/sms/send', b'/x/safecenter/login/tel/verify',
                       b'/x/passport-login/oauth2/access_token', b'login_session_id', b'PassportSigner',
                       b'/x/safecenter/captcha/pre', b'recaptcha_url', '验证码登录'.encode(), '密码登录'.encode(),
                       b'home.feed.source', b'/x/v2/feed/index', b'/x/web-interface/wbi/index/top/feed/rcmd',
                       b'/bilibili.community.service.dm.v1.DM/DmSegMobile',
                       b'/bilibili.community.service.dm.v1.DM/DmView',
                       b'/bilibili.app.interface.v1.Space/SearchArchive', b'/bilibili.app.viewunite.v1.View/View',
                       b'/bilibili.im.interface.v1.ImInterface/SyncFetchSessionMsgs',
                       b'/bilibili.im.interface.v1.ImInterface/SendMsg', b'/bilibili.app.im.v1.im/PinSession',
                       b'/bilibili.app.im.v1.im/UnpinSession', b'/x/v2/view/like',
                       b'/bilibili.main.community.reply.v1.Reply/MainList',
                       b'/bilibili.main.community.reply.v1.Reply/DetailList',
                       b'/x/v2/space/season/videos', b'/x/v2/dm/post', b'/x/v2/reply/add',
                       b'/ogv/page/v2/', b'bangumi', b'cinema', b'/pgc/web/timeline',
                       b'/pgc/season/index/condition', b'/pgc/season/index/result', b'/pgc/season/rank/v2/list',
                       '动画'.encode(), '影视'.encode(), '时间表'.encode(), '片单广场'.encode()):
            assert marker in combined, marker
        refs = Counter()
        for dex in blobs:
            refs.update(renderers(dex))
        assert refs, 'Expected the human-verification SDK'
        for owner in refs:
            assert owner.startswith(b'Lcom/geetest/sdk/'), ('Renderer or external VIEW outside verification SDK', owner)
    print(f'PASS {artifact.name} contains {len(blobs)} DEX, native playback, App SMS/password sign-in, web and TV device approval, App/Web feeds, native channels and history transport.')
    print(f'WebKit, script-bridge and external VIEW references are limited to {len(refs)} GeeTest SDK classes.')
    print('No web page assets, native binaries, signing files or lab code found.')


if __name__ == '__main__':
    default = Path(__file__).resolve().parents[1]/'build'/'QingYing-release.apk'
    audit(Path(sys.argv[1]) if len(sys.argv)>1 else default)
