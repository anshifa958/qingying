package dev.qingying.viewer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 轻映的移动端请求参数。
 * 内置请求签名使用 appKey 和 appSec。
 * 客户端源码和 APK 都不能保密这些常量。
 */
public final class Constants {
    private Constants() {}

    // 应用信息
    public static final String appName = "轻映";
    public static final String sourceCodeUrl = "https://github.com/anshifa958/qingying";

    // 应用配置
    public static final String appKey = "dfca71928277209b";
    public static final String appSec = "b5475a8825547a4fc26c7d518eaaa02e";

    // 这些公开参数仅用于组装移动端请求。
    // APK 发布签名由构建环境单独管理。
    // 通用参数
    public static final String traceId = "11111111111111111111111111111111:1111111111111111:0:0";
    public static final String userAgent =
            "Mozilla/5.0 BiliDroid/2.0.1 (bbcallen@gmail.com) os/android model/android_hd mobi_app/android_hd build/2001100 channel/master innerVer/2001100 osVer/15 network/2";
    public static final String statistics =
            "{\"appId\":5,\"platform\":3,\"version\":\"2.0.1\",\"abtest\":\"\"}";

    // App content requests share a build. Only the home feed uses the international identifier.
    static final String APP_MOBILE="android", APP_BUILD="8430300", APP_VERSION="8.43.0";
    static String appAgent(String mobile){
        return "Mozilla/5.0 BiliDroid/"+APP_VERSION+" (bbcallen@gmail.com) os/android model/android mobi_app/"+mobile
            +" build/"+APP_BUILD+" channel/master innerVer/"+APP_BUILD+" osVer/15 network/2";
    }
    public static final String userAgentApp = appAgent(APP_MOBILE);
    public static final String statisticsApp =
            "{\"appId\":1,\"platform\":3,\"version\":\""+APP_VERSION+"\",\"abtest\":\"\"}";

    // 请求头模板。此处不执行网络请求。
    public static final Map<String, String> baseHeaders;
    static {
        Map<String, String> headers = new LinkedHashMap<>();
        // headers.put("referer", "");
        headers.put("env", "prod");
        headers.put("app-key", "android64");
        headers.put("x-bili-aurora-zone", "sh001");
        baseHeaders = Collections.unmodifiableMap(headers);
    }

    // 空正则会匹配空字符串，配置前不要用它判断链接是否合法。
    public static final Pattern urlRegex =
            Pattern.compile("https?://[-A-Za-z0-9+&@#/%?=~_|!:,.;]+[-A-Za-z0-9+&@#/%=~_|]");
    public static final String goodsUrlPrefix = "https://gaoneng.bilibili.com/tetris";

    // 动态与图文
    public static final String dynFeatures =
            "itemOpusStyle,listOnlyfans,opusBigCover,onlyfansVote,decorationCard,onlyfansAssetsV2,forwardListHidden,ugcDelete,onlyfansQaCard,commentsNewVersion,avatarAutoTheme,sunflowerStyle,cardsEnhance,eva3CardOpus,eva3CardVideo,eva3CardComment,eva3CardVote,eva3CardUser";
    public static final String dynDetailFeatures =
            "itemOpusStyle,opusBigCover,onlyfansVote,endFooterHidden,decorationCard,onlyfansAssetsV2,ugcDelete,onlyfansQaCard,editable,opusPrivateVisible,avatarAutoTheme,sunflowerStyle,cardsEnhance,eva3CardOpus,eva3CardVideo,eva3CardComment,eva3CardVote,eva3CardUser";
    public static final String opusDetailFeatures =
            "onlyfansVote,onlyfansAssetsV2,onlyfansOpusCard,decorationCard,htmlNewStyle,ugcDelete,editable,opusPrivateVisible,opusTribeeApprovedThread,opusTribeeRejectThread,opusTribeeFeatured,opusTribeeModifyCategory,opusTribeeRemoveThread,opusTribeeCoin,tribeeEdit,avatarAutoTheme,avatarTypeOpus,sunflowerStyle,articleEnhance,cardsEnhance,eva3CardOpus,eva3CardVideo,eva3CardComment,eva3CardVote,eva3CardUser";
}
