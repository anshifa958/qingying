package dev.qingying.viewer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.zip.DeflaterOutputStream;

/** Synthetic protocol frames only. The harness opens no sockets and prints no message bodies. */
public final class LivePacketTest {
    private static int checks;
    private static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    private static byte[] frame(int op,int version,int header,byte[] bytes){
        ByteBuffer output=ByteBuffer.allocate(header+bytes.length);
        output.putInt(output.capacity()).putShort((short)header).putShort((short)version).putInt(op).putInt(3);
        output.position(header);output.put(bytes);return output.array();
    }
    private static byte[] frame(int op,String value){
        return frame(op,0,16,value.getBytes(StandardCharsets.UTF_8));
    }
    private static byte[] concat(byte[]... frames)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(byte[] f:frames)out.write(f);
        return out.toByteArray();
    }
    private static byte[] zipped(byte[] data)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(DeflaterOutputStream zip=new DeflaterOutputStream(out)){zip.write(data);}
        return frame(5,2,16,out.toByteArray());
    }
    private static void rejected(byte[] data,String label)throws Exception{
        try{LivePacket.parse(data);throw new AssertionError(label);}
        catch(IOException expected){checks++;}
    }
    public static void main(String[] args)throws Exception{
        ByteBuffer heartbeat=ByteBuffer.wrap(LivePacket.heartbeat());
        check(heartbeat.getInt()==16&&heartbeat.getShort()==16&&heartbeat.getShort()==1
            &&heartbeat.getInt()==2&&heartbeat.getInt()==1&&!heartbeat.hasRemaining(),"heartbeat envelope");
        String hello="{\"roomid\":123,\"protover\":2}";
        ByteBuffer sub=ByteBuffer.wrap(LivePacket.subscribe(hello));
        check(sub.getInt()==sub.capacity()&&sub.getShort()==16&&sub.getShort()==1&&sub.getInt()==7
            &&sub.getInt()==1&&StandardCharsets.UTF_8.decode(sub).toString().equals(hello),"subscription envelope");
        String sample="{\"cmd\":\"DANMU_MSG\",\"info\":[[0,1,25,16777215],\"合成测试🌸\",[0,\"测试\"]]}";
        byte[] event=frame(5,sample),other=frame(5,"{\"cmd\":\"GIFT\"}"),ok=frame(8,"{\"code\":0}");
        byte[] pong=frame(3,1,16,new byte[4]),ignored=frame(91,"{}");
        List<LivePacket.Frame> batch=LivePacket.parse(concat(ok,zipped(concat(event,ignored,other)),pong));
        check(batch.size()==4&&batch.get(0).operation==8&&batch.get(3).operation==3,"mixed operations");
        check(batch.get(1).operation==5&&batch.get(1).body.equals(sample),"UTF-8 and frame order");
        check(batch.get(2).body.contains("GIFT"),"inner boundary");
        check(LivePacket.parse(zipped(zipped(event))).get(0).body.equals(sample),"nested zlib");
        check(LivePacket.parse(frame(5,1,24,sample.getBytes(StandardCharsets.UTF_8))).get(0).body.equals(sample),"extended header");
        check(LivePacket.parse(ignored).isEmpty(),"unknown operation");
        check(LivePacket.parse(frame(5,"[".repeat(64)+"]".repeat(64))).isEmpty(),"oversized JSON depth ignored");
        check(LivePacket.boundedJson("{\"text\":\"[\\\"{{{\"}"),"brackets and escaped quotes inside text");
        rejected(null,"null");
        rejected(new byte[0],"empty");
        rejected(Arrays.copyOf(event,15),"partial header");
        rejected(Arrays.copyOf(event,event.length-1),"partial body");
        rejected(concat(ok,new byte[]{1}),"unframed tail");
        rejected(ByteBuffer.wrap(event.clone()).putInt(0,0).array(),"zero length");
        rejected(ByteBuffer.wrap(event.clone()).putInt(0,Integer.MAX_VALUE).array(),"overflow");
        rejected(ByteBuffer.wrap(event.clone()).putShort(4,(short)12).array(),"short header");
        rejected(ByteBuffer.wrap(event.clone()).putShort(4,(short)0xffff).array(),"oversized header");
        rejected(frame(5,0,16,new byte[]{(byte)0xC2}),"invalid UTF-8");
        rejected(frame(3,1,16,new byte[1]),"partial pong");
        rejected(frame(5,3,16,new byte[]{1}),"unnegotiated compression");
        rejected(frame(5,2,16,new byte[]{0,0,0}),"invalid deflate");
        byte[] z=zipped(event);
        rejected(ByteBuffer.wrap(Arrays.copyOf(z,z.length-1)).putInt(0,z.length-1).array(),"truncated zlib");
        rejected(ByteBuffer.wrap(Arrays.copyOf(z,z.length+1)).putInt(0,z.length+1).array(),"trailing zlib");
        rejected(zipped(zipped(zipped(zipped(event)))),"nesting limit");
        rejected(zipped(new byte[4*1024*1024+1]),"expansion budget");
        rejected(new byte[LivePacket.MAX_WIRE+1],"wire limit");
        rejected(frame(5,0,16,new byte[256*1024+1]),"event limit");
        byte[][] repeated=new byte[1025][];Arrays.fill(repeated,ignored);
        rejected(concat(repeated),"frame limit");
        check(LiveChat.allowed("broadcastlv.chat.bilibili.com",443),"TLS live host");
        check(LiveChat.allowed("broadcastlv.chat.bilibili.com",2245),"alternate secure live port");
        check(LiveChat.websocketUrl("broadcastlv.chat.bilibili.com",443).equals("wss://broadcastlv.chat.bilibili.com/sub"),"default WSS port");
        check(LiveChat.websocketUrl("broadcastlv.chat.bilibili.com",2245).equals("wss://broadcastlv.chat.bilibili.com:2245/sub"),"advertised alternate WSS port");
        String mixin=LiveDanmakuAuth.mixinKey("https://i0.hdslb.com/wbi/0123456789abcdefghijklmnopqrstuv.png",
            "https://i0.hdslb.com/wbi/ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef.jpg");
        check(mixin.equals("OPi2V8nAfSava3NDrL5RB9KjtseHcGJd"),"WBI mixin key");
        check(LiveDanmakuAuth.requestPath(407149,mixin,1_700_000_000).equals(
            "/xlive/web-room/v1/index/getDanmuInfo?id=407149&web_location=444.8&wts=1700000000&w_rid=4ff57265204360cd02986aaf2e360107"),"signed live ticket URL");
        check(LiveDanmakuAuth.ticketUrl("/xlive/web-room/v1/index/getDanmuInfo?id=407149")
            .equals("https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo?id=407149"),"ticket URL uses live API origin once");
        for(String host:new String[]{null,"bad.invalid","other.bilibili.com","room.chat.bilibili.com.example.org",
            "room.chat.bilibili.com/redirect","user@room.chat.bilibili.com","127.0.0.1","a..chat.bilibili.com"})
            check(!LiveChat.allowed(host,443),"untrusted host");
        check(!LiveChat.allowed("room.chat.bilibili.com",80),"non-TLS port");
        check(LiveChat.Text.chatEvent("DANMU_MSG")&&LiveChat.Text.chatEvent("DANMU_MSG:4:0"),"chat variants");
        for(String cmd:new String[]{null,"","DANMU_MSG_EXTRA","SUPER_CHAT_MESSAGE","SEND_GIFT","INTERACT_WORD"})
            check(!LiveChat.Text.chatEvent(cmd),"non-chat events");
        LiveChat.Text t=LiveChat.Text.from("  测试  ","  合成\n测试\u202e🎉",0x123456);
        check(t!=null&&t.user.equals("测试")&&t.text.equals("合成 测试🎉")&&t.color==0xff123456,"sanitized text and opaque ARGB");
        check(LiveChat.Text.from(null,"   \t",0)==null&&LiveChat.Text.from(null,1234,0)==null,"no blank or structured messages");
        check(LiveChat.clean("🎉🎉🎉",2).equals("🎉🎉"),"bounded Unicode text");
        check(LiveChat.opaque(null)==-1&&LiveChat.opaque(-1)==-1&&LiveChat.opaque(0x1000000L)==-1,"invalid colors");
        System.out.println("PASS "+checks+" read-only live chat protocol, host and display checks.");
    }
}
