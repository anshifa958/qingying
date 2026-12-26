package dev.qingying.viewer;

import java.nio.charset.StandardCharsets;
import java.util.TreeMap;

/** Known-answer checks for mobile request signing. Runs on a plain JVM. */
public final class AppSignTest {
    private static int checks;
    private static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }
    private static boolean hex(String value, int length) {
        return value != null && value.length() == length && value.matches("[0-9a-f]+");
    }
    public static void main(String[] args) {
        check("a%20b%2Fc%2Bd~e!*'()_-.".equals(AppSign.encode("a b/c+d~e!*'()_-.")),
                "component encoding keeps the allowed characters");
        check("%E8%BD%BB%E6%98%A0".equals(AppSign.encode("轻映")), "UTF-8 percent encoding");
        check("%26%3D%25".equals(AppSign.encode("&=%")), "query separators encoded in values");
        check("a%2Bb%2Fc%3D".equals(AppSign.encode("a+b/c=")), "base64 reserved characters pre-encoded");

        TreeMap<String, String> params = new TreeMap<>();
        params.put("ts", "1700000000");
        params.put("platform", "android");
        params.put("mobi_app", "android_hd");
        params.put("c_locale", "zh_CN");
        params.put("build", "2001100");
        params.put("appkey", Constants.appKey);
        String canonical = "appkey=dfca71928277209b&build=2001100&c_locale=zh_CN"
                + "&mobi_app=android_hd&platform=android&ts=1700000000";
        check(canonical.equals(AppSign.canonical(params)), "sorted canonical query");
        check("b6b219be71b1de33af045949320fbe80".equals(AppSign.sign(canonical)),
                "md5(canonical + appSec) known answer");
        check("b6b219be71b1de33af045949320fbe80".equals(
                AppSign.sign(canonical, Constants.appSec)), "explicit appSec overload");

        PiliSigner signer = new PiliSigner();
        check("pili.android_hd".equals(signer.clientId()) && "android_hd".equals(signer.mobileApp()),
                "Android HD client identity");
        check("b6b219be71b1de33af045949320fbe80".equals(
                signer.sign("SEND", canonical.getBytes(StandardCharsets.UTF_8))), "signer delegates to AppSign");

        String buvid = PiliSigner.generateBuvid();
        check(buvid != null && buvid.matches("XY[0-9A-F]{35}"), "buvid layout");
        String device = PiliSigner.genDeviceId();
        check(hex(device, 64), "device id hex length");
        byte[] raw = new byte[31];
        for (int i = 0; i < raw.length; i++) raw[i] = (byte) Integer.parseInt(device.substring(i * 2, i * 2 + 2), 16);
        int sum = 0;
        for (byte b : raw) sum += b & 0xff;
        check(device.substring(62).equals(String.format("%02x", sum & 0xff)), "device id checksum");
        int month = ((raw[18] >> 4) & 15) * 10 + (raw[18] & 15);
        check(month >= 1 && month <= 12, "BCD month");
        check("c7aa30469f1eb3b09b3936b16fd28cc3".equals(
                PiliSigner.loginSessionId("XYQingYing", 1700000000000L)), "login_session_id known answer");
        System.out.println("PASS " + checks + " AppSign checks.");
    }
}
