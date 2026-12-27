package dev.qingying.viewer;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static dev.qingying.viewer.Renderer.*;

/** In-memory receiver. No DNS, multicast, physical receiver, credentials or media are used. */
public final class RendererTest {
    private static int checks;
    private static final String PEER="192.168.42.6";
    private static final URI DESC=URI.create("http://"+PEER+":1400/api/description.xml?x=%2B42");
    private static final String URL="https://fixture.bilivideo.com/empty.mp4?x=1%2B2&test=1"+
        "&deadline=123456&auth_key=sample-123&upsig=ABC%2Btest%2F%3D&token=sample&sign=ABC+123&sid_hint=1";
    private static final String LOCATION="HTTP/1.1 200 OK\r\nST: "+DEVICE+"\r\nLoCaTiOn: ";
    private static final String SERVICE=AV+"1";

    private static void check(boolean b,String name){
        if(!b)throw new AssertionError(name);
        checks++;
    }
    interface Try {void run()throws Exception;}
    private static void reject(Try f,String name)throws Exception{
        try{f.run();}catch(IOException ok){checks++;return;}
        throw new AssertionError("Expected rejection for "+name);
    }
    private static InetAddress ip(int a,int b,int c,int d)throws IOException{
        return InetAddress.getByAddress(new byte[]{(byte)a,(byte)b,(byte)c,(byte)d});
    }
    private static String description(String url,String type,String base){
        return "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">"+(base==null?"":"<URLBase>"+base+"</URLBase>")+
            "<device><deviceType>"+DEVICE+"</deviceType><friendlyName>客厅 &amp; 电视</friendlyName><serviceList>"+
            "<service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/wrong</controlURL></service>"+
            "<service><serviceType>"+type+"</serviceType><controlURL>"+escape(url)+"</controlURL></service>"+
            "</serviceList></device></root>";
    }
    private static String envelope(String action,String payload){
        return "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body><u:"+action+
            "Response xmlns:u=\""+SERVICE+"\">"+payload+"</u:"+action+"Response></s:Body></s:Envelope>";
    }
    private static String packet(String body){
        return "HTTP/1.1 200 OK\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nContent-Length: "+body.getBytes(UTF_8).length+
            "\r\n\r\n"+body;
    }
    private static String chunked(String body){
        return "HTTP/1.1 200 OK\r\nTRANSFER-ENCODING: Chunked\r\n\r\n"+
            Integer.toHexString(body.getBytes(UTF_8).length)+";q=1\r\n"+body+"\r\n0\r\n\r\n";
    }
    private static ByteArrayInputStream stream(String data){return new ByteArrayInputStream(data.getBytes(UTF_8));}
    private static Element document(String xml)throws Exception{
        DocumentBuilderFactory f=DocumentBuilderFactory.newInstance();f.setNamespaceAware(true);
        return f.newDocumentBuilder().parse(stream(xml)).getDocumentElement();
    }
    private static String value(Element e,String tag){
        NodeList nodes=e.getElementsByTagNameNS("*",tag);
        check(nodes.getLength()==1,"Unique tag "+tag);
        return nodes.item(0).getTextContent();
    }
    private static final class Receiver implements Wire {
        final ArrayDeque<String> replies=new ArrayDeque<>();
        final ArrayList<String> requests=new ArrayList<>();
        final ArrayList<InetSocketAddress> targets=new ArrayList<>();
        int closed;
        Runnable connected=()->{};
        void reply(String action,String body){replies.add(packet(envelope(action,body)));}
        void position(String uri,String time){
            String field=uri==null?"":"<TrackURI>"+escape(uri)+"</TrackURI>";
            reply("GetPositionInfo",field+"<RelTime>"+time+"</RelTime>");
        }
        @Override public Socket open(){
            String reply=replies.removeFirst();
            return new Socket(){
                final ByteArrayOutputStream out=new ByteArrayOutputStream();
                @Override public void connect(SocketAddress addr,int timeout){
                    if(timeout<=0)throw new AssertionError("Unbounded connect timeout");
                    targets.add((InetSocketAddress)addr);
                    connected.run();
                }
                @Override public void setSoTimeout(int ms){if(ms<=0)throw new AssertionError("Unbounded read timeout");}
                @Override public InputStream getInputStream(){
                    requests.add(out.toString(UTF_8));return stream(reply);
                }
                @Override public OutputStream getOutputStream(){return out;}
                @Override public void close(){closed++;}
            };
        }
        Element request(int index,String action)throws Exception{
            String[] request=requests.get(index).split("\r\n\r\n",2);
            check(request.length==2,"Request framing");
            String headers=request[0],body=request[1];
            check(headers.startsWith("POST /control?x=1&y=%2F HTTP/1.1\r\nHost: "+PEER+":1400\r\n"),"Control endpoint");
            check(headers.contains("SOAPAction: \""+SERVICE+"#"+action+"\""),"SOAP action");
            check(!headers.toLowerCase(Locale.ROOT).matches("(?s).*(cookie|authorization|referer):.*"),"No account headers");
            Matcher length=Pattern.compile("Content-Length: (\\d+)").matcher(headers);
            check(length.find()&&Integer.parseInt(length.group(1))==body.getBytes(UTF_8).length,"UTF-8 byte length");
            Element root=document(body);
            check(root.getElementsByTagNameNS(SERVICE,action).getLength()==1,"Operation namespace");
            check(value(root,"InstanceID").equals("0"),"Instance ID");
            return root;
        }
    }
    private static void discoveryAndAddresses()throws Exception{
        for(String target:new String[]{DEVICE,AV+"1"}){
            String query=discovery(target);
            check(query.startsWith("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n"),"SSDP destination");
            check(query.contains("MAN: \"ssdp:discover\"")&&query.endsWith("ST: "+target+"\r\n\r\n"),"Narrow search");
        }
        try{discovery("ssdp:all");throw new AssertionError("Broad search");}
        catch(IllegalArgumentException ok){checks++;}
        InetAddress me=ip(192,168,42,5);
        check(localPeer(me,24,ip(192,168,42,6)),"Private LAN");
        check(localPeer(ip(10,12,4,5),23,ip(10,12,5,6)),"Non-octet subnet");
        check(localPeer(ip(172,16,3,1),30,ip(172,16,3,2)),"Point pair");
        for(InetAddress invalid:new InetAddress[]{me,ip(192,168,42,0),ip(192,168,42,255),ip(192,168,43,5),ip(10,0,0,3),
            ip(127,0,0,1),ip(239,255,255,250),ip(169,254,1,1),ip(203,0,113,42),InetAddress.getByAddress(new byte[16])})
            check(!localPeer(me,24,invalid),"Outside the local unicast subnet");
        for(int prefix:new int[]{-1,0,31,32,33})check(!localPeer(me,prefix,ip(192,168,42,6)),"Invalid network prefix");
        check(DESC.equals(location(LOCATION+DESC+"\r\n\r\n",PEER)),"Case-insensitive LOCATION");
        check(DESC.equals(location("HTTP/1.0 200 OK\nlocation:"+DESC+"\n\n",PEER)),"Legacy LF and HTTP 1.0");
        for(String candidate:new String[]{"https://"+PEER+"/desc","http://user@"+PEER+"/desc","http://"+PEER+":0/desc",
                "http://"+PEER+":65536/desc","http://"+PEER+"/desc#fragment","http://192.168.42.7/desc","file:///test.xml",
                "http://"+PEER+".example.invalid/desc","http://localhost/desc","http://127.0.0.1/desc","//"+PEER+"/desc",
                "http://"+PEER+":/desc","http://"+PEER+"/"+"x".repeat(2200),"http://"+PEER+"/%no"})
            check(location(LOCATION+candidate+"\r\n",PEER)==null,"Bad description endpoint");
        for(String bad:new String[]{null,"","HTTP/1.1 301 Moved\r\nLOCATION: "+DESC,LOCATION+DESC+"\r\nlocation:"+DESC,
            "HTTP/1.1 200 OK\r\n\r\nLocation: "+DESC,"NOTIFY * HTTP/1.1\r\nLOCATION:"+DESC,LOCATION+DESC+" ".repeat(8300)})
            check(location(bad,PEER)==null,"Bad SSDP reply");
    }
    private static void descriptions()throws Exception{
        Receiver mock=new Receiver();
        String older="_urn:schemas-upnp-org:service:AVTransport:1_control";
        Renderer old=parse(DESC,mock,description(older,SERVICE,null));
        check(old.control.getRawPath().equals("/api/"+older),"Legacy Lebo relative service name");
        check(old.host.equals(PEER)&&old.name.equals("客厅 & 电视"),"UTF-8 friendly name");
        Renderer alt=parse(DESC,mock,"\ufeff"+description("play",AV+"3","http://"+PEER+":4433/video/"));
        check(alt.control.toASCIIString().equals("http://"+PEER+":4433/video/play")&&alt.service.equals(AV+"3"),"Version and URLBase");
        Renderer absolute=parse(DESC,mock,description("http://"+PEER+":9090/play",AV+"2",null));
        check(absolute.control.getPort()==9090&&absolute.control.getPath().equals("/play"),"Absolute same-device control");
        Renderer ignoredBase=parse(DESC,mock,description("bar",SERVICE,"http://192.168.42.10/video/"));
        check(ignoredBase.control.equals(DESC.resolve("bar")),"Foreign URLBase ignored");
        for(String bad:new String[]{"https://"+PEER+"/c","http://user@"+PEER+"/ctrl","http://"+PEER+"/x#frag",
            "//192.168.42.2/service","http://localhost/ctrl","http://"+PEER+":0/ctrl","/x%GG", ""})
            reject(()->parse(DESC,mock,description(bad,SERVICE,null)),"Bad control URL");
        String valid=description("/control",SERVICE,null);
        for(String xml:new String[]{"",null,"<root>", "<!DOCTYPE root>"+valid,valid+"\0",valid.replace(DEVICE,"other"),
                valid.replace(SERVICE,AV+"0"),"x".repeat(MAX+1)})
            reject(()->parse(DESC,mock,xml),"Invalid device description");
        for(String desc:new String[]{"https://"+PEER+"/dd","http://127.0.0.1/dd","http://host.invalid/desc","http://203.0.113.9/desc"})
            reject(()->load(URI.create(desc),mock),"Do not open unsupported description endpoints");
        check(mock.targets.isEmpty(),"No external requests");
        Receiver discovery=new Receiver(),control=new Receiver();
        discovery.replies.add(packet(valid));control.reply("Pause","");
        Renderer separate=load(DESC,discovery,control);
        check(discovery.closed==1&&control.targets.isEmpty(),"Description socket released before selection");
        separate.pause();
        check(discovery.closed==1&&control.closed==1&&control.requests.get(0).startsWith("POST /control "),"Independent remote socket");
    }
    private static void controls()throws Exception{
        Receiver mock=new Receiver();
        mock.replies.add(packet(description("/control?x=1&y=%2F",SERVICE,null)));
        Renderer tv=load(DESC,mock);
        check(mock.requests.get(0).startsWith("GET /api/description.xml?x=%2B42 HTTP/1.1\r\n"),"Description GET");
        for(String media:new String[]{"http://fixture.bilivideo.com/file.mp4?access_key=x","content://files/video","https://other.invalid/x",
                "https://private@fixture.bilivideo.com/file.mp4","https://fixture.bilivideo.com/file.mp4#frag",
                URL+"&access_key=x",URL+"&SeSSDaTa=x",URL+"&bili_jct=x",URL+"&mobile_access_key=x",URL+"&%44edeUserID=x"})
            reject(()->tv.open(media,"test","video/mp4"),"No credentials or unsupported sources");
        String base=URL.substring(0,URL.indexOf('?')+1);
        for(String key:new String[]{"access_token","refresh_token","cookie","csrf","csrf_token","authorization",
                "DedeUserID__ckMd5","sid","mobile_access_key","SESSDATA","bili_jct","DedeUserID"}){
            String upper=key.toUpperCase(Locale.ROOT);
            String encoded="%"+Integer.toHexString(upper.charAt(0))+upper.substring(1).replace("_","%5f");
            check(!castable(base+key+"=sample",false),"Sensitive first field");
            check(!castable(URL+"&"+upper+"=sample",true),"Case-insensitive session field");
            reject(()->tv.open(URL+";"+encoded+"%3Dsample","test","video/mp4"),"Encoded session field");
        }
        check(!castable(URL+"&forward=%3Faccess%5Ftoken%3Dsample",true),"Encoded query in a field");
        check(castable(URL,false)&&castable(URL,true),"Ordinary CDN fields allowed unchanged");
        reject(()->tv.open(URL,"test","video/webm"),"Unsupported MIME type");
        check(mock.requests.size()==1,"Rejected media stays on the phone");
        String title="第 7 集 <现场> & '测' \"试\"";
        mock.reply("SetAVTransportURI","");tv.open(URL,title,"video/mp4");
        Element set=mock.request(1,"SetAVTransportURI");
        check(value(set,"CurrentURI").equals(URL),"Unchanged URI");
        Element didl=document(value(set,"CurrentURIMetaData"));
        check(value(didl,"title").equals(title),"Title escaped through SOAP and DIDL");
        check(value(didl,"res").equals(URL),"Unchanged URI in DIDL");
        check(((Element)didl.getElementsByTagNameNS("*","res").item(0)).getAttribute("protocolInfo").equals("http-get:*:video/mp4:*"),"Muxed MP4");
        mock.reply("Play","");tv.play();
        check(value(mock.request(2,"Play"),"Speed").equals("1"),"Normal speed");
        mock.reply("Seek","");tv.seek(3672);
        Element seek=mock.request(3,"Seek");
        check(value(seek,"Unit").equals("REL_TIME")&&value(seek,"Target").equals("01:01:12"),"Seek");
        mock.replies.add(chunked(envelope("GetPositionInfo","<TrackURI>"+escape(URL)+"</TrackURI><RelTime>1:01:12.780</RelTime>")));
        check(tv.position(URL)==3672,"Chunked response and matching track");
        mock.request(4,"GetPositionInfo");
        mock.position(URL+"0","00:00:00");check(tv.position(URL)==-2,"Different track");
        mock.position(URL+"0","NOT_IMPLEMENTED");check(tv.position(URL)==-2,"Different track takes precedence");
        mock.position("HTTP://other.invalid/test","00:00:31");check(tv.position(URL)==-2,"Receiver changed source");
        for(String uri:new String[]{null,"","NOT_IMPLEMENTED","not_implemented"}){
            mock.position(uri,"00:00:31");check(tv.position(URL)==31,"TrackURI optional");
        }
        mock.position(URL,"NOT_IMPLEMENTED");check(tv.position(URL)==-1,"Receiver cannot report progress");
        mock.position(URL+"0","00:00:11");check(tv.position()==11,"Old position API");
        mock.reply("GetTransportInfo","<CurrentTransportState>PLAYING</CurrentTransportState>");
        check(tv.state().equals("PLAYING"),"Transport status");mock.request(mock.requests.size()-1,"GetTransportInfo");
        mock.reply("Pause","");tv.pause();mock.request(mock.requests.size()-1,"Pause");
        mock.reply("Seek","");tv.seek(-5);
        check(value(mock.request(mock.requests.size()-1,"Seek"),"Target").equals("00:00:00"),"Negative seek clamped");
        mock.reply("Stop","");tv.stop();mock.request(mock.requests.size()-1,"Stop");
        mock.replies.add(packet(""));tv.stop();
        mock.replies.add(packet(""));reject(tv::position,"Missing reply for query");
        mock.replies.add(packet(envelope("Pause","")));reject(tv::play,"Unexpected action");
        mock.replies.add(packet("<html><body>test</body></html>"));reject(tv::play,"Non-SOAP response");
        mock.replies.add(packet("<Envelope><Body><Fault/></Body></Envelope>"));reject(tv::play,"SOAP fault");
        mock.replies.add("HTTP/1.1 500 Fault\r\n\r\n");reject(tv::play,"Server error");
        check(mock.closed==mock.targets.size()&&mock.replies.isEmpty(),"Every socket closed");
        for(InetSocketAddress target:mock.targets)check(target.getPort()==1400&&target.getAddress().getHostAddress().equals(PEER),"Only chosen receiver");
    }
    private static void ownership()throws Exception{
        Receiver mock=new Receiver();
        Renderer tv=parse(DESC,mock,description("/control?x=1&y=%2F",SERVICE,null));
        boolean[] live={true};
        Renderer.Control current=tv.new Control(URL,()->live[0]);
        mock.reply("SetAVTransportURI","");current.open("测试");
        mock.position(null,"00:00:00");mock.reply("Play","");current.play();
        check(!current.matched()&&!current.taken(),"Receiver lacking TrackURI plays but cannot report history");
        mock.position("NOT_IMPLEMENTED","00:00:03");mock.reply("Pause","");current.pause();
        check(!current.matched(),"Missing ownership never earns history");
        mock.position(URL,"00:00:04");mock.reply("Seek","");current.seek(30);
        check(current.matched(),"Explicit current URL");
        mock.position(URL,"00:00:31");
        Renderer.Position pos=current.position();
        check(pos.matches&&pos.seconds==31,"Matched position and time from the same reply");
        for(String bad:new String[]{"<TrackURI>"+escape(URL)+"</TrackURI><TrackURI>other</TrackURI>",
                "<TrackMetaData><TrackURI>"+escape(URL)+"</TrackURI></TrackMetaData>",
                "<TrackURI><Nested>"+escape(URL)+"</Nested></TrackURI>",
                "<RelTime>00:00:01</RelTime><RelTime>00:00:02</RelTime>"}){
            mock.reply("GetPositionInfo",bad);
            reject(current::position,"Ambiguous transport reply");
            check(!current.matched(),"Malformed evidence cannot reuse an earlier match");
        }
        mock.position(null,"00:00:32");
        check(!current.position().matches&&!current.matched(),"Missing URI invalidates prior proof");
        mock.position(URL+"0","00:00:10");
        reject(current::pause,"Takeover between polling and command");
        int requests=mock.requests.size();
        reject(current::play,"Do not play replacement content");
        reject(()->current.seek(50),"Do not seek replacement content");
        reject(current::state,"Do not probe a lost TV");
        current.stop();
        check(current.taken()&&!current.matched()&&mock.requests.size()==requests,"Takeover is sticky, including queued stop");

        Renderer.Control closing=tv.new Control(URL,()->live[0]);
        mock.reply("SetAVTransportURI","");closing.open("测试");
        mock.position(URL,"00:00:00");mock.reply("Play","");closing.play();
        live[0]=false;
        reject(()->closing.seek(42),"Cancellation after Play before initial seek");
        mock.position(URL,"00:00:01");mock.reply("Stop","");closing.stop();closing.stop();
        check(mock.requests.size()==requests+5,"Exactly one ordered stop after cancellation");
        live[0]=true;
        Renderer.Control race=tv.new Control(URL,()->live[0]);
        mock.reply("SetAVTransportURI","");race.open("测试");
        mock.position(URL,"00:00:00");mock.reply("Play","");race.play();
        int before=mock.requests.size();
        mock.position(URL,"00:00:02");mock.reply("Seek","");
        mock.connected=()->{if(mock.requests.size()==before+1)live[0]=false;};
        reject(()->race.seek(7),"Cancellation while opening control connection");
        check(mock.requests.size()==before+1,"No SOAP action after cancellation");
        mock.connected=()->{};
        mock.position(URL+"0","00:00:02");race.stop();
        check(race.taken()&&mock.requests.size()==before+2,"Cleanup detects new media before stop");
        check(mock.closed==mock.targets.size()&&mock.replies.isEmpty(),"All guarded connections released");
    }
    private static void switchRoute()throws Exception{
        Receiver mock=new Receiver();
        Renderer tv=parse(DESC,mock,description("/control?x=1&y=%2F",SERVICE,null));
        String other=URL.replace("https://fixture.","http://alternate."),time="00:01:19";
        Renderer.Control link=tv.new Control(URL,()->true);
        mock.reply("SetAVTransportURI","");link.open("测试");
        mock.position(URL,time);mock.reply("Play","");link.play();
        String playing="<CurrentTransportState>PLAYING</CurrentTransportState>";
        for(String state:new String[]{"STOPPED","PAUSED_PLAYBACK","NO_MEDIA_PRESENT","UNKNOWN"}){
            mock.reply("GetTransportInfo","<CurrentTransportState>"+state+"</CurrentTransportState>");
            check(link.replace(other,"测试",79,()->true)==Change.SKIPPED,"Do not override "+state);
        }
        mock.reply("GetTransportInfo",playing);mock.position(URL,"00:01:20");
        check(link.replace(other,"测试",79,()->true)==Change.SKIPPED,"Recovered before move");
        mock.reply("GetTransportInfo",playing);mock.position(null,time);
        check(link.replace(other,"测试",79,()->true)==Change.SKIPPED,"Unverified TV must not be moved");
        int before=mock.requests.size();
        boolean[] wanted={true};
        mock.reply("GetTransportInfo",playing);mock.position(URL,time);mock.reply("SetAVTransportURI","");
        mock.connected=()->{if(mock.requests.size()==before+2)wanted[0]=false;};
        reject(()->link.replace(other,"测试",79,()->wanted[0]),"Canceled before setting new URI");
        check(mock.requests.size()==before+2,"No automatic command after intervention");
        mock.connected=()->{};
        int start=mock.requests.size();
        mock.reply("GetTransportInfo",playing);mock.position(URL,time);mock.reply("SetAVTransportURI","");
        mock.position(other,"00:00:00");mock.reply("Play","");
        mock.position(other,"00:00:00");mock.reply("Seek","");
        check(link.replace(other,"测试",79,()->true)==Change.RESUMED,"Same stream on backup");
        check(value(mock.request(start+2,"SetAVTransportURI"),"CurrentURI").equals(other),"Preserve URL");
        mock.request(start+4,"Play");
        check(time.equals(value(mock.request(start+6,"Seek"),"Target")),"Resume at TV time");
        mock.position(other,"00:01:20");check(link.position().matches,"New URL owns controller");
        mock.reply("GetTransportInfo",playing);mock.position(URL,time);
        check(link.replace(other+"2","测试",79,()->true)==Change.SKIPPED&&link.taken(),"Taken before change");
        link.stop();
        check(mock.closed==mock.targets.size()&&mock.replies.isEmpty(),"No stop or leaked socket after takeover");
        Renderer.Control initial=tv.new Control(URL,()->true);
        mock.reply("SetAVTransportURI","");initial.open("测试");
        mock.position(URL,"00:00:00");mock.reply("Play","");initial.play();
        mock.reply("GetTransportInfo",playing);mock.position(URL,"00:00:00");mock.reply("SetAVTransportURI","");
        mock.position(other,"00:00:00");mock.reply("Play","");
        check(initial.replace(other,"测试",0,()->true)==Change.RESUMED,"First frame recovery without seek");
        mock.position(other,time);mock.reply("Stop","");initial.stop();
        check(mock.closed==mock.targets.size()&&mock.replies.isEmpty(),"Stop only on the current URL");
    }
    private static void limits()throws Exception{
        check(seconds("100:59:59")==363599&&seconds("0:00:00.01")==0,"Long and subsecond durations");
        for(String invalid:new String[]{"","-1:00:00","0:60:00","0:00:60","1:2:3","NOT_IMPLEMENTED","25","1234:01:00"})
            check(seconds(invalid)==-1,"Malformed duration");
        check(response(stream(packet("测试"))).equals("测试"),"UTF-8 content length");
        check(response(stream("HTTP/1.0 200 OK\r\n\r\ntest")).equals("test"),"Read to end");
        check(response(stream("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n1\r\na\r\n2\r\nbc\r\n0\r\n\r\n")).equals("abc"),"Chunk boundaries");
        for(String response:new String[]{"HTTP/1.1 302 Moved\r\nLocation: http://192.168.42.40/\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Length: "+(MAX+1)+"\r\n\r\n","HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nabc",
            "HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nxy",
            "HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\n", "HTTP/1.1 200 OK\r\nTransfer-Encoding: gzip\r\n\r\n",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n","HTTP/1.1 200 OK\r\n"+"A: 1\r\n".repeat(65)+"\r\n",
            "HTTP/1.1 200 OK\r\n\r\n"+"x".repeat(MAX+1),"HTTP/1.1 200 OK\r\nA:"+"x".repeat(4200)+"\r\n\r\n"})
            reject(()->Renderer.response(stream(response)),"Bad HTTP framing");
    }
    public static void main(String[] args)throws Exception{
        discoveryAndAddresses();descriptions();controls();ownership();switchRoute();limits();
        System.out.println("PASS "+checks+" DLNA discovery, device, transport, ownership and response checks (mock sockets only).");
    }
}
