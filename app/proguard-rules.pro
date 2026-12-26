# Android UI is created directly. Keep enough context in crash traces for diagnostics.
-keepattributes SourceFile,LineNumberTable
-keepnames class dev.qingying.viewer.**

# Keep public project metadata available for diagnostics.
-keep class dev.qingying.viewer.Constants {
    public static final java.lang.String appName;
    public static final java.lang.String sourceCodeUrl;
    public static final java.lang.String goodsUrlPrefix;
    public static final java.lang.String dynFeatures;
    public static final java.lang.String dynDetailFeatures;
    public static final java.lang.String opusDetailFeatures;
}

# The vendor AAR is already obfuscated. It resolves its views and IDs by name.
-keep class com.geetest.sdk.** { *; }
-keep interface com.geetest.sdk.** { *; }

# Only providers packaged by the application at build time participate in authentication.
-keep interface dev.qingying.viewer.AppPassport$Client { *; }
-keep class * implements dev.qingying.viewer.AppPassport$Client { *; }
-keep interface dev.qingying.viewer.PassportSigner { *; }
-keep class * implements dev.qingying.viewer.PassportSigner { *; }
