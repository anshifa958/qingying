package dev.qingying.viewer;

import java.net.URI;
import java.util.*;

/** Per playback only. Refreshed addresses can have new signatures and a different order. */
final class PlaybackRoutes {
    private final Set<String> hosts=new HashSet<>(),paths=new HashSet<>(),urls=new HashSet<>();
    void leave(String previous,String next){
        if(previous.equals(next))return;
        URI old=URI.create(previous),to=URI.create(next);
        String host=old.getRawAuthority().toLowerCase(Locale.ROOT);
        if(!host.equalsIgnoreCase(to.getRawAuthority()))hosts.add(host);
        else if(!old.getRawPath().equals(to.getRawPath()))paths.add(host+old.getRawPath());
        else urls.add(previous);
    }
    boolean allows(String url){
        if(hosts.isEmpty()&&paths.isEmpty()&&urls.isEmpty())return true;
        URI uri=URI.create(url);
        String host=uri.getRawAuthority().toLowerCase(Locale.ROOT);
        return !hosts.contains(host)&&!paths.contains(host+uri.getRawPath())&&!urls.contains(url);
    }
    // DASH audio and video CDN arrays can be returned in different orders on renewal.
    void preferRemaining(List<String> urls){
        if(urls.size()>1&&urls.stream().anyMatch(this::allows))urls.removeIf(url->!allows(url));
    }
    void clear(){hosts.clear();paths.clear();urls.clear();}
}
