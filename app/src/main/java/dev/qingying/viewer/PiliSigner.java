package dev.qingying.viewer;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Calendar;

/**
 * Signs mobile API requests with the built-in Android HD profile.
 * Keeps the same device identifier across app launches.
 * APK release signing is handled separately at build time.
 */
final class PiliSigner implements PassportSigner {
    static final String CLIENT_ID = "pili.android_hd";
    static final String MOBILE_APP = "android_hd";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile String buvid;

    @Override public String clientId() { return CLIENT_ID; }

    @Override public String mobileApp() { return MOBILE_APP; }

    /** parameters are already sorted, encoded UTF-8 "k=v&..." bytes; sign is md5(text + appSec). */
    @Override public String sign(String operation, byte[] parameters) {
        if (parameters == null) throw new IllegalArgumentException("Missing parameters");
        return AppSign.sign(new String(parameters, StandardCharsets.UTF_8), Constants.appSec);
    }

    /** Restore the same device identifier across launches. */
    static void seedBuvid(String value) {
        if (value != null && value.matches("XY[0-9A-F]{35}")) buvid = value;
    }

    static String buvid() {
        String value = buvid;
        if (value == null) {
            synchronized (PiliSigner.class) {
                value = buvid;
                if (value == null) {
                    value = generateBuvid();
                    buvid = value;
                }
            }
        }
        return value;
    }

    /** The XY prefix is followed by three hex digits and the full uppercase digest. */
    static String generateBuvid() {
        byte[] seed = new byte[16];
        RANDOM.nextBytes(seed);
        String md5 = AppSign.md5Hex(seed).toUpperCase(java.util.Locale.ROOT);
        return "XY" + md5.charAt(2) + md5.charAt(12) + md5.charAt(22) + md5;
    }

    /** Random bytes, BCD local time, random tail and checksum. */
    static String genDeviceId() {
        Calendar now = Calendar.getInstance();
        byte[] bytes = new byte[31];
        RANDOM.nextBytes(bytes);
        bytes[16] = bcd(now.get(Calendar.YEAR) / 100);
        bytes[17] = bcd(now.get(Calendar.YEAR) % 100);
        bytes[18] = bcd(now.get(Calendar.MONTH) + 1);
        bytes[19] = bcd(now.get(Calendar.DAY_OF_MONTH));
        bytes[20] = bcd(now.get(Calendar.HOUR_OF_DAY));
        bytes[21] = bcd(now.get(Calendar.MINUTE));
        bytes[22] = bcd(now.get(Calendar.SECOND));
        int sum = 0;
        for (byte b : bytes) sum += b & 0xff;
        String check = Integer.toHexString(sum & 0xff);
        if (check.length() == 1) check = "0" + check;
        return AppSign.hex(bytes) + check;
    }

    /** Bind an SMS attempt to the device and request timestamp. */
    static String loginSessionId(String buvid, long millis) {
        return AppSign.md5Hex((buvid + millis).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte bcd(int value) {
        return (byte) (((value / 10) << 4) | (value % 10));
    }
}
