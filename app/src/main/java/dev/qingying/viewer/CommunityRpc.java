package dev.qingying.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import okhttp3.*;

/** Fixed mobile RPCs. The app grant never goes into a URL or a redirect. */
enum CommunityRpc {
    DANMAKU("/bilibili.community.service.dm.v1.DM/DmSegMobile"),
    CAPTIONS("/bilibili.community.service.dm.v1.DM/DmView"),
    SEARCH("/bilibili.app.interface.v1.Space/SearchArchive"),
    VIDEO_STATUS("/bilibili.app.viewunite.v1.View/View"),
    MESSAGES("/bilibili.im.interface.v1.ImInterface/SyncFetchSessionMsgs"),
    SESSION("/bilibili.app.im.v1.im/SessionUpdate"),
    SEND("/bilibili.im.interface.v1.ImInterface/SendMsg",true),
    PIN("/bilibili.app.im.v1.im/PinSession",true),
    UNPIN("/bilibili.app.im.v1.im/UnpinSession",true),
    COMMENTS("/bilibili.main.community.reply.v1.Reply/MainList"),
    THREAD("/bilibili.main.community.reply.v1.Reply/DetailList");

    private final String path;
    private final boolean write;
    CommunityRpc(String path){this(path,false);}
    CommunityRpc(String path,boolean write){this.path=path;this.write=write;}
    private static final OkHttpClient HTTP=new OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(6,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS).build();

    private static void varint(ByteArrayOutputStream b,long value){
        if(value<0)throw new IllegalArgumentException();
        while(value>=128){b.write((int)value&127|128);value>>>=7;}
        b.write((int)value);
    }
    static void integer(ByteArrayOutputStream b,int field,long value){
        varint(b,field<<3);varint(b,value);
    }
    static void bytes(ByteArrayOutputStream b,int field,byte[] value){
        varint(b,(field<<3)|2);varint(b,value.length);b.write(value,0,value.length);
    }
    static void string(ByteArrayOutputStream out,int field,String value){
        bytes(out,field,value.getBytes(StandardCharsets.UTF_8));
    }
    // Match the mobile gRPC profile already used by Constants.userAgent. Both the
    // gateway and the downstream service need the same verified account context.
    private static void headers(Request.Builder request,String access){
        String deviceId=PiliSigner.buvid();
        ByteArrayOutputStream metadata=new ByteArrayOutputStream(),device=new ByteArrayOutputStream();
        if(access!=null){
            request.header("Authorization","identify_v1 "+access);
            string(metadata,1,access);
        }
        string(metadata,2,"android_hd");string(metadata,3,"android");integer(metadata,4,2001100);
        string(metadata,5,"master");string(metadata,6,deviceId);string(metadata,7,"android");
        integer(device,1,5);integer(device,2,2001100);string(device,3,deviceId);
        string(device,4,"android_hd");string(device,5,"android");string(device,7,"master");
        string(device,13,"2.0.1");
        request.header("buvid",deviceId).header("x-bili-trace-id",Constants.traceId)
            .header("x-bili-metadata-bin",Base64.getEncoder().encodeToString(metadata.toByteArray()))
            .header("x-bili-device-bin",Base64.getEncoder().encodeToString(device.toByteArray()));
    }
    static byte[] danmaku(Session viewer,long cid,int segment)throws IOException{
        if(cid<=0||segment<=0)throw new IllegalArgumentException();
        ByteArrayOutputStream message=new ByteArrayOutputStream();
        integer(message,2,cid);integer(message,3,1);integer(message,4,segment);
        return DANMAKU.read(viewer,message.toByteArray());
    }
    byte[] read(Session viewer,byte[] message)throws IOException{
        if(write)throw new IllegalStateException("Write requires an explicit submission");
        if(viewer==null&&(this==MESSAGES||this==SESSION||this==VIDEO_STATUS))throw new Bili.Problem("请先登录");
        if(viewer==null)return fetch(message,null);
        return viewer.community(this,message);
    }
    byte[] submit(Session actor,byte[] message)throws IOException{
        if(!write)throw new IllegalStateException("Not a submission");
        if(actor==null||actor!=Session.active)throw new Bili.Problem("登录状态已变化");
        return actor.community(this,message);
    }
    byte[] fetch(byte[] message,String access)throws IOException{
        if(write&&(access==null||access.isEmpty()))throw new Bili.Problem("请先登录");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        DataOutputStream body=new DataOutputStream(out);
        body.writeByte(0);body.writeInt(message.length);body.write(message);
        Request.Builder request=new Request.Builder().url(Bili.APP+path)
            .post(RequestBody.create(out.toByteArray(),MediaType.get("application/grpc")))
            .header("User-Agent",Constants.userAgent).header("te","trailers")
            .header("grpc-accept-encoding","gzip").header("Accept-Encoding","identity");
        headers(request,access);
        try(Response response=HTTP.newCall(request.build()).execute()){
            if(response.code()==401||response.code()==403||response.code()==412||response.code()==429)
                throw new Bili.Problem("平台暂时限制了本次请求，请稍后再试");
            if(!response.isSuccessful()||response.body()==null||!response.header("Content-Type","").startsWith("application/grpc"))
                throw new IOException("Mobile service unavailable");
            String status=response.header("grpc-status");
            if(status!=null&&!"0".equals(status))throw statusError(status);
            byte[] data=unframe(response.body().byteStream());
            String finalStatus=response.trailers().get("grpc-status");
            if(finalStatus!=null&&!"0".equals(finalStatus))throw statusError(finalStatus);
            if(write&&status==null&&finalStatus==null)throw new Bili.Problem("未确认操作结果，请刷新后核对");
            return data;
        }
    }
    private static IOException statusError(String code){
        return "12".equals(code)?new IOException("Unsupported RPC"):new Bili.Problem("移动端接口暂不可用");
    }
    static byte[] unframe(InputStream source)throws IOException{
        DataInputStream in=new DataInputStream(source);
        int gzip=in.readUnsignedByte(),length=in.readInt();
        if(gzip>1||length<0)throw new IOException("Invalid RPC frame");
        // A frame declares its wire size. Read incrementally instead of allocating from
        // an untrusted header or rejecting a valid large segment by its item count.
        byte[] wire=readBytes(in,length);
        if(in.read()!=-1)throw new IOException("Unexpected RPC frame");
        if(gzip==0)return wire;
        try(InputStream decoded=new GZIPInputStream(new ByteArrayInputStream(wire))){
            return readBytes(decoded,-1);
        }
    }
    static byte[] readBytes(InputStream in,int remaining)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];
        while(remaining!=0){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=in.read(buf,0,remaining<0?buf.length:Math.min(buf.length,remaining));
            if(n<0){if(remaining>0)throw new EOFException();break;}
            if(remaining>0)remaining-=n;
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
}
