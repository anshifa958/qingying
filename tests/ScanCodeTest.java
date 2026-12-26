package dev.qingying.viewer;

/** Offline regression test. All QR payloads are made-up, never submitted. */
public final class ScanCodeTest {
    private static final String MARKER = "DO_NOT_SUBMIT_OFFLINE_FIXTURE_00";
    private static final String HOST = "passport.bilibili.com";
    private static final String WEB_PATH = "/h5-app/passport/login/scan";
    private static final String TV_PATH = "/x/passport-tv-login/h5/qrcode/auth";
    private static final String WEB = "https://" + HOST + WEB_PATH + "?qrcode_key=";
    private static final String TV = "https://" + HOST + TV_PATH + "?auth_code=";
    private static int checks;

    private static void accept(String input, boolean tv, String marker) {
        checks++;
        ScanCode code = ScanCode.parse(input);
        if (code == null || code.television != tv || !marker.equals(code.key))
            throw new AssertionError("Valid case " + checks);
    }

    private static void reject(String input) {
        checks++;
        if (ScanCode.parse(input) != null) throw new AssertionError("Invalid case " + checks);
    }

    public static void main(String[] args) {
        String scene = "https://account.bilibili.com/h5/account-h5/auth/scan-web?navhide=1&";
        String current = scene + "callback=close&qrcode_key=" + MARKER;
        accept(current, false, MARKER);
        accept(current + "&from=main-fe-header", false, MARKER);
        accept(current + "&from=", false, MARKER);
        accept(scene + "qrcode_key=" + MARKER + "&from=&callback=close", false, MARKER);
        accept(WEB + MARKER + "&from=", false, MARKER);
        reject(current + "&callback=close");
        reject(current + "&from=&from=main");
        reject(current + "&auth_code=" + MARKER);
        reject(current.replace("callback=close", "callback="));
        reject(current.replace("callback=close", "callback=https://example.invalid/"));
        reject(current.replace("callback=close", "callback=%63lose"));
        reject(current.replace("account.bilibili.com", "account.bilibili.com.example.invalid"));
        reject(TV + MARKER + "&callback=close");
        reject(TV + MARKER + "&from=");
        for (String host : new String[] {HOST, "account.bilibili.com", "app.bilibili.com"}) {
            for (String path : new String[] {"/h5/account-h5/auth/scan-web", "/qrcode/h5/login"}) {
                accept("https://" + host + path + "?navhide=1&qrcode_key=" + MARKER
                        + "&from=main-fe-header", false, MARKER);
            }
        }
        accept(WEB + MARKER, false, MARKER);
        accept(TV + MARKER, true, MARKER);
        accept(TV + MARKER + "&source=TV-test_1.0", true, MARKER);
        accept(WEB + MARKER + "&source=main&spm_id_from=12.34&navhide=0", false, MARKER);
        accept(WEB.replace(HOST, "PASSPORT.BILIBILI.COM") + MARKER, false, MARKER);
        String shortMarker = MARKER.substring(0, 16);
        String longMarker = new String(new char[128]).replace('\0', 'X');
        accept(TV + shortMarker, true, shortMarker);
        accept(WEB + longMarker, false, longMarker);
        reject(null);
        reject("");
        reject(MARKER);
        reject("qrcode_key=" + MARKER);
        reject("bilibili://login?qrcode_key=" + MARKER);
        reject("javascript:" + WEB + MARKER);
        reject(WEB + shortMarker.substring(1));
        reject(TV + longMarker + "X");
        reject(WEB + new String(new char[4096]).replace('\0', 'X'));
        reject(WEB + MARKER + "&navhide=1&navhide=0");
        reject(WEB + MARKER + "&qrcode%5Fkey=" + MARKER);
        reject(TV + MARKER + "&%61uth_code=" + MARKER);
        reject(WEB.replace(WEB_PATH, TV_PATH) + MARKER);
        reject(TV.replace(TV_PATH, WEB_PATH) + MARKER);
        reject(WEB.replace(HOST, "account.bilibili.com") + MARKER);
        reject(TV.replace(HOST, "app.bilibili.com") + MARKER);

        for (String base : new String[] {WEB, TV}) {
            String url = base + MARKER;
            String path = base.equals(WEB) ? WEB_PATH : TV_PATH;
            for (String badHost : new String[] {
                    "localhost", "127.0.0.1", "[::1]", "bilibili.com", "passport.bilibili.cn",
                    "evil." + HOST, HOST + ".example.org", HOST + ".", HOST + "@example.org",
                    "attacker@" + HOST, "@" + HOST, "a:b@" + HOST, HOST + ":443",
                    HOST + ":", HOST + ":8080", HOST + "%00", "passport%2ebilibili.com",
                    "passport\u3002bilibili.com", "passp\u043ert.bilibili.com"
            }) reject(url.replace(HOST, badHost));
            for (String badPath : new String[] {
                    "/", "//" + path, path + "/", path + "/other", path + "/..",
                    "/fake/.." + path, "/." + path, path.replace("/", "%2f"),
                    path + "%00", path + ";suffix", path + "\\other"
            }) reject(url.replace(path, badPath));
            accept(url + "-", base.equals(TV), MARKER + "-");
            for (String suffix : new String[] {
                    "#", "#frag", "&", "&&from=test", "?", "&other=1", "&source=",
                    "&qrcode_key=" + MARKER, "&auth_code=" + MARKER, "&AUTH_CODE=" + MARKER,
                    "&source=x&source=x", "&source=https://example.org", "&from=%2F%2Fexample.org",
                    "&source=x%26auth_code%3D" + MARKER, "&next=" + TV + MARKER,
                    ";qrcode_key=" + MARKER, "&navhide=2", "&navhide=1=0", "&x",
                    "\n" + TV + MARKER, "\r\n", "\0", " ", "%00", "%20", "%zz", "%2526",
                    "=", "+", ".", "/", "\\", "\u200b", "\uFF0F"
            }) reject(url + suffix);
            reject(base);
            reject(base.substring(0, base.length() - 1));
            reject(base.substring(0, base.indexOf('?')));
            reject(" " + url);
            reject("scan " + url);
            reject(url.replace("https:", "http:"));
            reject(url.replace("https:", ""));
            reject(url.replace("https://", "https:////"));
        }
        System.out.println("ScanCode checks passed: " + checks);
    }
}
