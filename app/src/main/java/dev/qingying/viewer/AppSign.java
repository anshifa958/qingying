package dev.qingying.viewer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.SortedMap;
import java.util.StringJoiner;

/**
 * Canonical encoding and signing for Bilibili App requests.
 * Plain Java so the canonical query and MD5 digest can be verified on a JVM without Android.
 */
final class AppSign {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private AppSign() {}

    /** Only A-Z a-z 0-9 - _ . ! ~ * ' ( ) stay unencoded. */
    static String encode(String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length + 16);
        for (byte raw : bytes) {
            int c = raw & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '!' || c == '~' || c == '*'
                    || c == '\'' || c == '(' || c == ')') {
                out.append((char) c);
            } else {
                out.append('%').append(Character.toUpperCase(HEX[c >> 4]))
                        .append(Character.toUpperCase(HEX[c & 15]));
            }
        }
        return out.toString();
    }

    /** Sorted key=encodedValue pairs joined with '&', excluding sign itself. */
    static String canonical(SortedMap<String, String> params) {
        StringJoiner query = new StringJoiner("&");
        for (Map.Entry<String, String> entry : params.entrySet()) {
            query.add(entry.getKey() + "=" + encode(entry.getValue()));
        }
        return query.toString();
    }

    /** sign = md5(canonicalQuery + appSec), lowercase hex, as AppSign.appSign computes it. */
    static String sign(String canonicalQuery, String appSec) {
        return md5Hex((canonicalQuery + appSec).getBytes(StandardCharsets.UTF_8));
    }

    static String sign(String canonicalQuery) {
        return sign(canonicalQuery, Constants.appSec);
    }

    static String md5Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("MD5").digest(data));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("MD5 unavailable", missing);
        }
    }

    static String hex(byte[] data) {
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int b = data[i] & 0xff;
            out[i * 2] = HEX[b >> 4];
            out[i * 2 + 1] = HEX[b & 15];
        }
        return new String(out);
    }
}
