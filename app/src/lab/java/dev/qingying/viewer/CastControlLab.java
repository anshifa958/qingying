package dev.qingying.viewer;

import java.io.*;
import java.net.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Runs the Android XML parser and transport code against memory streams. No real sockets connect. */
final class CastControlLab {
    private static final String IP="192.168.42.6",SERVICE=Renderer.AV+"1";
    private static final String PATH="_urn:schemas-upnp-org:service:AVTransport:1_control";
    private static final String MEDIA="https://fixture.bilivideo.com/test.mp4?x=1%2B2&y=3";
    private final Lab lab;
    CastControlLab(Lab lab){this.lab=lab;}

    private final class Receiver implements Renderer.Wire {
        String action,reply,request;
        int opened,closed;
        void expect(String next,String payload){
            action=next;
            reply=next==null?payload:"<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\">"+
                "<s:Body><u:"+next+"Response xmlns:u=\""+SERVICE+"\">"+payload+"</u:"+next+"Response></s:Body></s:Envelope>";
        }
        void position(String url){
            expect("GetPositionInfo","<TrackURI>"+Renderer.escape(url)+"</TrackURI><RelTime>00:01:23.600</RelTime>");
        }
        @Override public Socket open(){
            opened++;
            return new Socket(){
                final ByteArrayOutputStream sent=new ByteArrayOutputStream();
                @Override public void connect(SocketAddress target,int timeout){
                    InetSocketAddress peer=(InetSocketAddress)target;
                    lab.check(IP.equals(peer.getAddress().getHostAddress())&&peer.getPort()==1400&&timeout>0,"Only selected mock endpoint");
                }
                @Override public void setSoTimeout(int timeout){lab.check(timeout>0,"TV read timeout");}
                @Override public OutputStream getOutputStream(){return sent;}
                @Override public InputStream getInputStream(){
                    request=new String(sent.toByteArray(),UTF_8);
                    if(action==null)lab.check(request.startsWith("GET /api/tv.xml HTTP/1.1"),"Device description");
                    else if(action.equals("GetProtocolInfo"))lab.check(request.startsWith("POST /caps HTTP/1.1")&&
                        !request.contains("InstanceID")&&request.contains("ConnectionManager:1#GetProtocolInfo"),"Optional capability request");
                    else lab.check(request.startsWith("POST /api/"+PATH+" HTTP/1.1")&&
                        request.contains("SOAPAction: \""+SERVICE+"#"+action+"\""),"TV action "+action);
                    lab.check(!request.contains("Cookie:")&&!request.contains("Authorization:"),"No account headers");
                    String packet="HTTP/1.1 200 OK\r\nContent-Length: "+reply.getBytes(UTF_8).length+"\r\n\r\n"+reply;
                    return new ByteArrayInputStream(packet.getBytes(UTF_8));
                }
                @Override public void close()throws IOException{closed++;super.close();}
            };
        }
    }
    private void run()throws Exception{
        Receiver receiver=new Receiver();
        URI description=Renderer.location("HTTP/1.1 200 OK\r\nLocation: http://"+IP+":1400/api/tv.xml\r\n\r\n",IP);
        lab.check(description!=null,"Synthetic discovery reply");
        receiver.expect(null,"<root xmlns=\"urn:schemas-upnp-org:device-1-0\"><device><deviceType>"+Renderer.DEVICE+
            "</deviceType><friendlyName>客厅 &amp; 电视</friendlyName><serviceList><service><serviceType>"+SERVICE+
            "</serviceType><controlURL>"+PATH+"</controlURL></service><service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1"+
            "</serviceType><controlURL>/caps</controlURL></service></serviceList></device></root>");
        Renderer tv=Renderer.load(description,receiver);
        lab.check("客厅 & 电视".equals(tv.name),"Android parses legacy receiver description");
        try{tv.open(MEDIA+";%73essdata=x","测试","video/mp4");throw new AssertionError("Session in cast URI");}
        catch(IOException denied){lab.check(receiver.opened==1,"Private URL rejected before a request");}
        receiver.expect("GetProtocolInfo","<Sink>http-get:*:video/hevc:*,http-get:*:video/av01:*</Sink>");
        tv.readCapabilities();tv.readCapabilities();
        lab.check(receiver.opened==2&&tv.advertises("hevc")&&tv.advertises("av1")&&!tv.advertises("avc"),"Read TV profile once");
        receiver.expect("SetAVTransportURI","");tv.open(MEDIA,"A & B","video/mp4");
        lab.check(receiver.request.contains("<CurrentURI>"+Renderer.escape(MEDIA)+"</CurrentURI>")&&
            receiver.request.contains("A &amp;amp; B"),"URI and nested DIDL title escaped");
        receiver.expect("Play","");tv.play();
        receiver.expect("Seek","");tv.seek(83);
        lab.check(receiver.request.contains("<Target>00:01:23</Target>"),"Seek to local playback position");
        receiver.position(MEDIA);lab.check(tv.position(MEDIA)==83,"Position for the selected video");
        receiver.position("NOT_IMPLEMENTED");lab.check(tv.position(MEDIA)==83,"Receiver cannot report track");
        receiver.expect("Pause","");tv.pause();
        receiver.expect("GetTransportInfo","<CurrentTransportState>PAUSED_PLAYBACK</CurrentTransportState>");
        lab.check("PAUSED_PLAYBACK".equals(tv.state()),"Receiver pause status");
        receiver.expect("Stop","");tv.stop();
        receiver.position(MEDIA+"0");lab.check(tv.position(MEDIA)==-2,"Other sender owns the TV");
        Renderer.Control control=tv.new Control(MEDIA,()->true);
        receiver.expect("SetAVTransportURI","");control.open("测试");
        receiver.position(MEDIA);
        Renderer.Position matched=control.position();
        lab.check(matched.matches&&matched.seconds==83&&control.matched(),"Track and time from one reply");
        receiver.position("NOT_IMPLEMENTED");
        lab.check(!control.position().matches&&!control.matched(),"Receiver without TrackURI invalidates previous match");
        receiver.position(MEDIA+"0");
        try{control.pause();throw new AssertionError("Pause after takeover");}
        catch(IOException changed){lab.check(control.taken(),"Stop controlling replacement content");}
        int before=receiver.opened;control.stop();
        lab.check(receiver.opened==before,"No stop after takeover");
        lab.check(receiver.opened==receiver.closed,"All mock transports released");
    }
    private void history(){
        CastController.Progress p=new CastController.Progress();
        p.observe(new Renderer.Position(0,true),"PLAYING",60,1000);
        p.observe(new Renderer.Position(0,true),"PLAYING",60,4000);
        lab.check(p.eligible<0,"No watch from loading or stationary playback");
        p.observe(new Renderer.Position(32,true),"PLAYING",60,7000);
        lab.check(p.eligible<0,"Remote seek alone does not earn history");
        p.observe(new Renderer.Position(34,true),"PAUSED_PLAYBACK",60,10000);
        p.observe(new Renderer.Position(36,true),"PAUSED_PLAYBACK",60,13000);
        lab.check(p.eligible<0,"No history while paused");
        p.observe(new Renderer.Position(39,false),"PLAYING",60,16000);
        p.observe(new Renderer.Position(42,false),"PLAYING",60,19000);
        lab.check(p.eligible<0&&p.watched<0,"No history when TrackURI is unknown");
        p.observe(new Renderer.Position(45,true),"PLAYING",60,22000);
        lab.check(p.eligible<0,"One matched position cannot prove playback");
        p.observe(new Renderer.Position(48,true),"PLAYING",60,25000);
        lab.check(p.eligible==48&&p.watched==48,"Matching, advancing playback earns history");
        p.observe(new Renderer.Position(51,false),"PLAYING",60,28000);
        lab.check(p.eligible<0&&p.watched==48,"No uploads without TrackURI, preserve the last trusted position");
        p.observe(new Renderer.Position(54,true),"PLAYING",60,31000);
        p.gap();
        p.observe(new Renderer.Position(57,true),"PLAYING",60,34000);
        lab.check(!p.complete(60),"A seek or return from background breaks the sample pair");
        p.observe(new Renderer.Position(59,true),"PLAYING",60,37000);
        p.observe(new Renderer.Position(59,true),"TRANSITIONING",60,38000);
        lab.check(p.complete(60),"An end-of-track transition preserves confirmed playback");
        p.observe(new Renderer.Position(0,true),"STOPPED",60,40000);
        lab.check(p.complete(60),"Completed from confirmed playback near end");
        p.observe(Renderer.Position.OTHER,"STOPPED",60,43000);
        lab.check(!p.complete(60)&&p.eligible<0,"Replacement never completes our clip");
    }
    void verify(){
        try{run();history();}catch(Exception error){throw new AssertionError(error);}
    }
}
