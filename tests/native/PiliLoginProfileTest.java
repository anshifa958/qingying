package dev.qingying.viewer;

import java.nio.charset.StandardCharsets;
import java.util.TreeMap;
import okhttp3.FormBody;
import okhttp3.Headers;
import okhttp3.HttpUrl;

/** Built-in mobile signing profile checks. Uses Android SDK stubs and cached lab BuildConfig only. */
public final class PiliLoginProfileTest {
    private static int checks;
    private static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }
    private static TreeMap<String, String> fields(FormBody body) {
        TreeMap<String, String> map = new TreeMap<>();
        for (int i = 0; i < body.size(); i++) map.put(body.name(i), body.value(i));
        return map;
    }
    private static String recompute(TreeMap<String, String> values) {
        TreeMap<String, String> copy = new TreeMap<>(values);
        copy.remove("sign");
        return AppSign.sign(AppSign.canonical(copy), Constants.appSec);
    }
    public static void main(String[] args) throws Exception {
        AppPassport.Client client = AppPassport.installed;
        check(client instanceof AppPassport.QingYing, "installed client");
        check(client.loginUnavailable().isEmpty(), "built-in signer enables login");
        check("qy.pili.android_hd".equals(client.id()), "built-in client id");
        check(!((AppPassport.QingYing) client).missingSigner(), "built-in signer present");

        AppPassport.Attempt attempt = new AppPassport.Attempt();
        AppPassport.Prepared send = client.authorize(AppPassport.Action.SEND,
                new FormBody.Builder().add("cid", "86").add("tel", "13000000000").build(), attempt);
        TreeMap<String, String> s = fields(send.fields);
        check("android_hd".equals(s.get("mobi_app")) && "android".equals(s.get("platform"))
                && "2001100".equals(s.get("build")), "Android HD identity");
        check(Constants.appKey.equals(s.get("appkey")) && "master".equals(s.get("channel"))
                && "zh_CN".equals(s.get("c_locale")) && "zh_CN".equals(s.get("s_locale"))
                && Constants.statistics.equals(s.get("statistics")), "mobile login parameters");
        check(s.get("buvid") != null && s.get("buvid").matches("XY[0-9A-F]{35}")
                && s.get("buvid").equals(s.get("local_id")), "buvid and local_id");
        check(attempt.session.equals(s.get("login_session_id")) && s.get("login_session_id").matches("[0-9a-f]{32}"),
                "login_session_id");
        check(s.get("sign") != null && s.get("sign").matches("[0-9a-f]{32}"), "md5 signature");
        check(s.get("sign").equals(recompute(s)), "signature matches sorted canonical query + appSec");
        check(Math.abs(Long.parseLong(s.get("ts")) - AppGrant.now()) < 15, "seconds timestamp");
        check("86".equals(s.get("cid")) && "13000000000".equals(s.get("tel")), "business fields preserved");

        Headers h = send.headers;
        check(Constants.userAgent.equals(h.get("User-Agent")), "BiliDroid user agent");
        check("prod".equals(h.get("env")) && "android_hd".equals(h.get("app-key"))
                && Constants.traceId.equals(h.get("x-bili-trace-id"))
                && "".equals(h.get("x-bili-aurora-eid")) && "".equals(h.get("x-bili-aurora-zone"))
                && "cronet".equals(h.get("bili-http-engine")), "mobile headers");
        check(PiliSigner.buvid().equals(h.get("buvid")), "buvid header");

        AppPassport.Prepared sms = client.authorize(AppPassport.Action.SMS,
                new FormBody.Builder().add("cid", "86").add("tel", "13000000000")
                        .add("code", "000042").add("captcha_key", "ticket").add("dt", "nonce").build(), attempt);
        TreeMap<String, String> m = fields(sms.fields);
        check(m.get("device_id") != null && m.get("device_id").matches("[0-9a-f]{64}")
                && m.get("device_id").equals(m.get("bili_local_id")), "device identifiers");
        check("phone".equals(m.get("device")) && m.get("device_name") != null
                && m.get("device_platform") != null && m.get("device_platform").startsWith("Android"), "device context");
        check("bilibili%3A%2F%2Fuser_center%2Fmine".equals(m.get("from_url"))
                && !m.containsKey("permission") && m.get("sign").equals(recompute(m)), "SMS profile");

        AppPassport.Prepared pwd = client.authorize(AppPassport.Action.PASSWORD,
                new FormBody.Builder().add("username", "user").add("password", "cipher")
                        .add("dt", "nonce").build(), attempt);
        TreeMap<String, String> p = fields(pwd.fields);
        check("ALL".equals(p.get("permission")) && "bilibili%3A%2F%2Fpegasus%2Fpromo".equals(p.get("from_url"))
                && p.get("sign").equals(recompute(p)), "password profile");

        AppPassport.Prepared exchange = client.authorize(AppPassport.Action.EXCHANGE,
                new FormBody.Builder().add("code", "oauth-code").add("grant_type", "authorization_code").build(), attempt);
        TreeMap<String, String> e = fields(exchange.fields);
        check(e.containsKey("buvid") && e.containsKey("local_id") && "0".equals(e.get("disable_rcmd"))
                && !e.containsKey("channel") && !e.containsKey("statistics")
                && e.get("sign").equals(recompute(e)), "token exchange profile");

        AppPassport.Prepared info = client.authorize(AppPassport.Action.INFO,
                new FormBody.Builder().add("access_key", "fixture-access").build(), attempt);
        TreeMap<String, String> i = fields(info.fields);
        check("fixture-access".equals(i.get("access_key")) && i.get("sign").equals(recompute(i))
                && !i.containsKey("buvid") && !i.containsKey("mobi_app")
                && Constants.appKey.equals(i.get("appkey")), "token info profile");

        AppPassport.Prepared coin = client.authorize(AppPassport.Action.COIN,
                new FormBody.Builder().add("access_key","fixture-access").add("aid","1000012345678")
                        .add("multiply","1").add("select_like","0").build(),attempt);
        TreeMap<String,String> c = fields(coin.fields);
        check("/x/v2/view/coin/add".equals(AppPassport.Action.COIN.path)
                && "1000012345678".equals(c.get("aid")) && "1".equals(c.get("multiply"))
                && "0".equals(c.get("select_like")) && "fixture-access".equals(c.get("access_key"))
                && c.size()==7 && c.containsKey("ts") && Constants.appKey.equals(c.get("appkey"))
                && c.get("sign").equals(recompute(c)), "App coin form and signing profile");

        AppPassport.Prepared like = client.authorize(AppPassport.Action.LIKE,
                new FormBody.Builder().add("access_key","fixture-access").add("aid","1000012345678")
                        .add("like","0").build(),attempt);
        TreeMap<String,String> l = fields(like.fields);
        check("/x/v2/view/like".equals(AppPassport.Action.LIKE.path)
                && "1000012345678".equals(l.get("aid")) && "0".equals(l.get("like"))
                && "fixture-access".equals(l.get("access_key")) && l.size()==6 && l.containsKey("ts")
                && l.get("sign").equals(recompute(l)),"App like form and signing profile");

        HttpUrl target=HttpUrl.get(FeedSource.APP.request(new FeedSource.Sequence().prepare(true,0,"wifi",2,1),webFields->{throw new AssertionError("Unexpected Web feed");}));
        FormBody.Builder requestFields=new FormBody.Builder().add("access_key","fixture-access");
        for(String name:target.queryParameterNames())requestFields.add(name,target.queryParameter(name));
        AppPassport.Prepared rec=client.authorize(AppPassport.Action.FEED,requestFields.build(),attempt);
        TreeMap<String,String> feed=fields(rec.fields);
        HttpUrl authorized=AppPassport.query(target,rec.fields);
        check("master".equals(authorized.queryParameter("channel"))&&"0".equals(authorized.queryParameter("disable_rcmd"))
                &&FeedSource.STATISTICS.equals(authorized.queryParameter("statistics"))
                &&authorized.queryParameterValues("statistics").size()==1,"Authorized feed preserves App metadata");
        check(h.get("buvid").equals(rec.headers.get("buvid")) && !feed.containsKey("buvid")
                && "android".equals(feed.get("device_name")), "Feed reuses login buvid in header only");
        check("android_i".equals(feed.get("mobi_app"))&&"8230800".equals(feed.get("build"))
                &&"android_i".equals(rec.headers.get("app-key"))&&FeedSource.agent().equals(rec.headers.get("User-Agent"))
                &&"fixture-access".equals(feed.get("access_key"))&&feed.get("sign").equals(recompute(feed)),
                "Recommendation profile independent from login");
        for(AppPassport.Action action:new AppPassport.Action[]{AppPassport.Action.CAST,AppPassport.Action.LIVE_FEED,AppPassport.Action.LIVE_AREA,
                AppPassport.Action.LIVE_TAGS,AppPassport.Action.SAVE_LIVE_TAGS}){
            AppPassport.Prepared request=client.authorize(action,
                    new FormBody.Builder().add("access_key","fixture-access").add("page","1").build(),attempt);
            TreeMap<String,String> live=fields(request.fields);
            check("android".equals(live.get("mobi_app")) && "8430300".equals(live.get("build"))
                    && "android".equals(request.headers.get("app-key")) && Constants.userAgentApp.equals(request.headers.get("User-Agent"))
                    && "fixture-access".equals(live.get("access_key")) && live.get("sign").equals(recompute(live)),
                    "Authorized Android content profile "+action);
            String expected=action==AppPassport.Action.LIVE_FEED?h.get("buvid"):null;
            check(java.util.Objects.equals(expected,request.headers.get("buvid"))&&!live.containsKey("buvid"),
                    "Only the live homepage reuses the login buvid in a header "+action);
        }
        AppPassport.Prepared more=client.authorize(AppPassport.Action.LIVE_FEED,
                new FormBody.Builder().add("access_key","fixture-access").add("page","2").build(),attempt);
        check(rec.headers.get("buvid").equals(more.headers.get("buvid"))&&!fields(more.fields).containsKey("buvid"),
                "Live pagination reuses the same device header as App recommendations");
        AppPassport.Prepared scan = client.authorize(AppPassport.Action.QR_CHECK,
                new FormBody.Builder().add("access_key", "fixture-access").add("csrf", "fixture-csrf")
                        .add("disable_rcmd", "0").add("qrcode_key", "fixture-qr-key").build(), attempt);
        TreeMap<String, String> q = fields(scan.fields);
        check("2001100".equals(q.get("build")) && Constants.statistics.equals(q.get("statistics"))
                && !q.containsKey("mobi_app") && !q.containsKey("platform")
                && "fixture-csrf".equals(q.get("csrf")) && q.get("sign").equals(recompute(q)), "scan approval profile");

        System.out.println("PASS " + checks + " built-in mobile signing profile checks.");
    }
}
