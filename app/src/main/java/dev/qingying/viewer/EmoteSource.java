package dev.qingying.viewer;

/** A service-provided token may have a static fallback, an animated asset, or both. */
record EmoteSource(String still,String motion) {
    String preview(){return still.isEmpty()?motion:still;}
}
