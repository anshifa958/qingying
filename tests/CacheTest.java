package dev.qingying.viewer;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

public final class CacheTest {
    private static int checks;
    private static void check(boolean ok,String reason){
        checks++;if(!ok)throw new AssertionError(reason);
    }
    private interface Attempt {void run() throws IOException;}
    private static void invalid(Attempt a,String reason){
        try{a.run();throw new AssertionError(reason);}
        catch(IOException expected){checks++;}
    }
    private static void request(){
        String mix="0123456789abcdef0123456789abcdef";
        String u=CacheRequest.request("BV1234567890",11,22,0,64,1700000000,mix);
        check(u.startsWith("/x/player/wbi/playurl?avid=11&bvid=BV1234567890&cid=22&"),"video identity");
        check(u.contains("fnval=4048&")&&u.contains("qn=64&")&&!u.contains("ep_id="),"selected representation");
        check(u.endsWith("&w_rid="+AppSign.sign(u.substring(u.indexOf('?')+1,u.indexOf("&w_rid=")),mix)),"query signed after selecting quality");
        String v=CacheRequest.request("",0,42,24,Quality.BEST,1700000000,mix);
        check(v.startsWith("/pgc/player/web/v2/playurl?cid=42&ep_id=24&")&&v.contains("&qn=127&"),"episode discovery");
        try{CacheRequest.request("BV1234567890",11,0,0,64,1700000000,mix);throw new AssertionError("missing cid");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void tracks()throws IOException{
        for(String header:List.of("ftyp","styp")){
            byte[] data=new byte[270000];System.arraycopy(header.getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,data,4,4);
            for(int length:new int[]{-1,data.length}){
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                long[] last={0};
                CacheFile.copy(new ByteArrayInputStream(data),out,length,n->{check(n>last[0],"progress");last[0]=n;});
                check(Arrays.equals(data,out.toByteArray())&&last[0]==data.length,"complete track");
            }
            for(int n:new int[]{data.length+1,data.length-1})
                invalid(()->CacheFile.copy(new ByteArrayInputStream(data),OutputStream.nullOutputStream(),n,p->{}),"length");
            invalid(()->CacheFile.copy(new ByteArrayInputStream(data),OutputStream.nullOutputStream(),-1,p->{throw new InterruptedIOException();}),"cancel");
            for(int n:new int[]{0,4,8})
                invalid(()->CacheFile.copy(new ByteArrayInputStream(data,0,n),OutputStream.nullOutputStream(),-1,p->{}),"empty");
        }
        invalid(()->CacheFile.copy(new ByteArrayInputStream("<html>error</html>".getBytes()),OutputStream.nullOutputStream(),-1,p->{}),"error page");
    }
    private static void progress(){
        long audio=CacheFile.probeLength(206,"bytes 0-0/20000",1);
        check(audio==20000&&CacheFile.probeLength(200,null,20000)==20000,"audio metadata and full response");
        check(CacheFile.probeLength(206,"bytes 0-0/*",1)==-1&&CacheFile.probeLength(403,null,20)==-1,"unknown audio size");
        long all=CacheFile.combined(80000,audio);
        check(CacheFile.progress(0,all,0,4)==0&&CacheFile.progress(15000,all,0,4)==148,"combined progress");
        check(CacheFile.progress(80000,all,0,4)==792&&CacheFile.progress(81000,all,0,4)==801,"audio progress never restarts at zero");
        check(CacheFile.progress(all,all,0,4)==990&&CacheFile.progress(all,all,2,4)==995&&CacheFile.progress(all,all,4,4)==999,"segments and commit");
        check(CacheFile.progress(500,CacheFile.combined(1000,0),0,1)==495,"muxed file");
        check(CacheFile.progress(1000,CacheFile.combined(-1,audio),0,1)==-1&&CacheFile.combined(80000,-1)==-1,"missing lengths show size only");
        check(CacheFile.combined(Long.MAX_VALUE,audio)==-1&&CacheFile.progress(3_000_000_000L,4_000_000_000L,0,1)==742,"large files");
    }
    private static void resume()throws IOException{
        File file=Files.createTempFile("qy-resume",".part").toFile();
        try{
            byte[] data=new byte[120000];new Random(37).nextBytes(data);
            System.arraycopy("ftyp".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,data,4,4);
            final int cut=42000;
            for(String tag:List.of("\"version1\"","")){
                Files.write(file.toPath(),Arrays.copyOf(data,cut));
                new CacheFile.Partial(file,"video:80").save(data.length,tag);
                CacheFile.Partial part=new CacheFile.Partial(file,"video:80");
                int start=(int)part.start(),left=data.length-start;
                check(part.offset==cut&&start==(tag.isEmpty()?cut-16384:cut)&&!part.complete(),"recover from actual file size");
                check(new CacheFile.Partial(file,"video:64").offset==0,"do not mix quality");
                String range="bytes "+start+"-119999/120000";
                InputStream empty=InputStream.nullInputStream();
                check(!part.matches(null,left,tag,empty)&&!part.matches("bytes 5-119999/120000",left,tag,empty),"wrong start");
                check(!part.matches(range,left-1,tag,empty)&&!part.matches(range,left,"\"version2\"",empty),"bad length or validator");
                check(!part.matches("bytes "+start+"-119998/119999",-1,tag,empty),"changed full size");
                if(tag.isEmpty()){
                    check(!part.matches(range,left,tag,new ByteArrayInputStream(new byte[16384])),"different overlap");
                    invalid(()->part.matches(range,left,tag,empty),"truncated overlap");
                }
                InputStream rest=new ByteArrayInputStream(data,start,left);
                check(part.matches(range,left,tag,rest)&&rest.available()==data.length-cut,"validate and consume overlap");
                try(OutputStream out=new FileOutputStream(file,true)){
                    CacheFile.copy(rest,out,part.offset,part.length(),n->check(n>cut,"absolute progress"));
                }
                check(Arrays.equals(data,Files.readAllBytes(file.toPath())),"identical bytes after restart");
                check(new CacheFile.Partial(file,"video:80").complete(),"skip finished track on audio retry");
            }
            new CacheFile.Partial(file,"video:80").save(data.length-1,"");
            check(new CacheFile.Partial(file,"video:80").offset==0,"invalid size on disk");
            Files.write(CacheFile.Partial.metadata(file).toPath(),new byte[]{1});
            check(new CacheFile.Partial(file,"video:80").offset==0,"interrupted metadata write");
        }finally{
            Files.deleteIfExists(file.toPath());Files.deleteIfExists(CacheFile.Partial.metadata(file).toPath());
        }
    }
    private static void comments()throws IOException{
        File file=Files.createTempFile("qy-segments",".dm").toFile();
        try{
            int count=DanmakuFile.write(file,721,"42",n->{
                if(n==2)return List.of();
                DmPacket.Line l=new DmPacket.Line();l.ms=(n-1)*360000+52;l.mode=n;l.color=0x123456;l.size=19;l.text="弹幕🎬"+n;
                l.weight=8;l.likes=9000000000L;l.own=n==3;return List.of(l);
            });
            check(count==2,"nonempty lines only");
            DmPacket.Line three=DanmakuFile.read(file,3,"42").get(0);
            check(three.ms==720052&&three.mode==3&&three.size==19&&three.color==0x123456&&three.text.equals("弹幕🎬3"),"seek and recover fields");
            check(three.weight==8&&three.likes==9000000000L,"offline ranking fields");
            check(three.own&&!DanmakuFile.read(file,3,"47").get(0).own&&!DanmakuFile.read(file,3,"").get(0).own,"ownership follows viewer");
            check(DanmakuFile.read(file,1,"42").get(0).ms==52,"jump backwards");
            check(DanmakuFile.read(file,2,"42").isEmpty()&&DanmakuFile.read(file,4,"42").isEmpty(),"empty or absent segments");
            DmPacket.Line other=new DmPacket.Line();other.text="666";
            DmPacket.Line mine=new DmPacket.Line();mine.text="666";mine.own=true;
            List<DmPacket.Line> same=new ArrayList<>(Collections.nCopies(11,other));same.set(9,mine);
            DanmakuFile.write(file,360,"42",n->same);
            List<DmPacket.Line> restored=DanmakuFile.read(file,1,"42");
            check(restored.get(9).own&&restored.stream().filter(l->l.own).count()==1,"equal text and time are not identity");
            DanmakuFile.write(file,360,"",n->same);
            check(DanmakuFile.read(file,1,"42").stream().noneMatch(l->l.own),"guest refresh discards old marks");
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(new FileOutputStream(file))){
                zip.putNextEntry(new java.util.zip.ZipEntry("1"));
                DataOutputStream out=new DataOutputStream(zip);
                for(int v:new int[]{1,501,1,25,0xffffff})out.writeInt(v);
                out.writeUTF("older");zip.closeEntry();
            }
            DmPacket.Line legacy=DanmakuFile.read(file,1,"42").get(0);
            check(legacy.text.equals("older")&&legacy.weight==0&&legacy.likes==0&&!legacy.own,"legacy offline comments");
            DanmakuFile.write(file,360,"42",n->Collections.nCopies(9673,legacy));
            check(DanmakuFile.read(file,1,"42").size()==9673,"Large mobile segment on disk");
            int[] seen={0};
            check(DanmakuFile.write(file,360,"",n->{seen[0]++;return List.of();})==0&&seen[0]==1,"exact boundary");
            invalid(()->DanmakuFile.write(file,720,"",n->{throw new IOException();}),"offline failure");
            List<Integer> loaded=new ArrayList<>();
            invalid(()->DanmakuFile.resume(file,720,"42",n->{
                loaded.add(n);if(n==2)throw new InterruptedIOException();
                DmPacket.Line line=new DmPacket.Line();line.text="第一段";line.mode=1;line.own=true;return List.of(line);
            },n->{}),"pause comments");
            int resumed=DanmakuFile.resume(file,720,"42",n->{loaded.add(n);return List.of();},n->{});
            DmPacket.Line saved=DanmakuFile.read(file,1,"42").get(0);
            check(loaded.equals(List.of(1,2,2))&&resumed==1&&saved.text.equals("第一段")&&saved.own,"reuse completed comment segment and ownership");
            Files.write(file.toPath(),new byte[]{0,1});
            invalid(()->DanmakuFile.read(file,1,"42"),"broken sidecar");
        }finally{DanmakuFile.clearSegments(file);Files.deleteIfExists(file.toPath());}
    }
    public static void main(String[] args)throws IOException{
        request();tracks();progress();resume();comments();
        System.out.println("PASS "+checks+" cache checks.");
    }
}
