package dev.qingying.viewer;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Parse a login QR only. Never open the scanned URI or extract a key from free text. */
final class ScanCode {
    private static final String PASSPORT = "passport.bilibili.com";
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{16,128}");
    private static final Pattern SOURCE = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,127}");

    final boolean television;
    final String key;

    private ScanCode(boolean television, String key) {
        this.television = television;
        this.key = key;
    }

    static ScanCode parse(String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > 1024) return null;
        final URI uri;
        try {
            uri = new URI(raw);
        } catch (URISyntaxException badUri) {
            return null;
        }
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                || !host.equalsIgnoreCase(uri.getRawAuthority())
                || uri.getRawFragment() != null || uri.getRawQuery() == null) return null;

        // Exact raw paths exclude encoded separators, dot segments and URL prefixes.
        host = host.toLowerCase(Locale.ROOT);
        String path = uri.getRawPath();
        boolean tv = "/x/passport-tv-login/h5/qrcode/auth".equals(path);
        boolean webScene = "/h5/account-h5/auth/scan-web".equals(path);
        if (tv || "/h5-app/passport/login/scan".equals(path)) {
            if (!PASSPORT.equals(host)) return null;
        } else {
            if (!webScene && !"/qrcode/h5/login".equals(path)) return null;
            if (!PASSPORT.equals(host) && !"account.bilibili.com".equals(host)
                    && !"app.bilibili.com".equals(host)) return null;
        }

        // Parse once without URL-decoding. Only unambiguous ASCII keys and source labels
        // are accepted. A map of decoded parameters could hide duplicate credentials.
        String target = tv ? "auth_code" : "qrcode_key";
        String key = null;
        Set<String> seen = new HashSet<>();
        for (String item : uri.getRawQuery().split("&", -1)) {
            int split = item.indexOf('=');
            if (split <= 0) return null;
            String name = item.substring(0, split);
            String value = item.substring(split + 1);
            if (!seen.add(name)) return null;
            if (target.equals(name)) {
                if (!KEY.matcher(value).matches()) return null;
                key = value;
            } else if ("navhide".equals(name)) {
                if (!"0".equals(value) && !"1".equals(value)) return null;
            } else if (webScene && "callback".equals(name)) {
                // The website uses a literal close hint. Never follow a callback URL.
                if (!"close".equals(value)) return null;
            } else if (!tv && "from".equals(name) && value.isEmpty()) {
                // A direct visit to the login page may not have a referral source.
                continue;
            } else if ("from".equals(name) || "source".equals(name) || "spm_id_from".equals(name)) {
                if (!SOURCE.matcher(value).matches()) return null;
            } else {
                return null;
            }
        }
        return key == null ? null : new ScanCode(tv, key);
    }
}
