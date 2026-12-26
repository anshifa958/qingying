package dev.qingying.viewer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;

/** Accept complete MP4 or fragmented MP4 tracks, including responses without Content-Length. */
final class CacheFile {
    private CacheFile(){}
    interface Progress {void update(long bytes)throws IOException;}
    private static final Pattern RANGE=Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)",Pattern.CASE_INSENSITIVE);
    // A short request for audio metadata lets DASH video and audio share one byte counter.
    static long probeLength(int code,String range,long length){
        if(code==200)return length>0?length:-1;
        Matcher m=RANGE.matcher(range==null?"":range);
        if(code!=206||!m.matches()||!"0".equals(m.group(1))||!"0".equals(m.group(2))||length>1)return -1;
        try{long n=Long.parseLong(m.group(3));return n>0?n:-1;}
        catch(NumberFormatException invalid){return -1;}
    }
    static long combined(long track,long other){
        return track>0&&other>=0&&other<=Long.MAX_VALUE-track?track+other:-1;
    }
    /** Tenths of one percent. The last percent accounts for comment segments and the file commit. */
    static int progress(long bytes,long total,int comments,int segments){
        if(bytes<=0)return 0;
        if(total<=0)return -1;
        if(bytes<total)return (int)(bytes*990.0/total);
        return 990+(int)Math.min(9,Math.max(0,comments)*10L/Math.max(1,segments));
    }
    static void header(DataInput in,byte[] buffer)throws IOException{
        in.readFully(buffer,0,8);
        String box=new String(buffer,4,4,StandardCharsets.US_ASCII);
        if(!"ftyp".equals(box)&&!"styp".equals(box))throw new IOException("Not an MP4 track");
    }
    static void copy(InputStream input,OutputStream output,long length,Progress progress)throws IOException{
        copy(input,output,0,length,progress);
    }
    static void copy(InputStream input,OutputStream output,long offset,long length,Progress progress)throws IOException{
        byte[] buffer=new byte[128*1024];
        DataInputStream in=new DataInputStream(input);
        long total=offset;
        if(offset==0){header(in,buffer);output.write(buffer,0,8);total=8;}
        for(int n;(n=in.read(buffer))!=-1;){
            total+=n;
            if(length>=0&&total>length)throw new IOException("Unexpected byte count");
            output.write(buffer,0,n);progress.update(total);
        }
        if(total<=8||length>=0&&length!=total)throw new EOFException("Incomplete media");
    }

    /** The part size is authoritative. Never persist signed URLs, cookies or request headers. */
    static final class Partial {
        final File file,meta;
        private final String rendition;
        private long total=-1;
        private String validator="";
        long offset;
        Partial(File file,String rendition){
            this.file=file;this.rendition=rendition;meta=metadata(file);
            long size=file.length();
            if(size<8||!meta.isFile())return;
            try(DataInputStream in=new DataInputStream(new FileInputStream(meta));
                DataInputStream media=new DataInputStream(new FileInputStream(file))){
                if(!rendition.equals(in.readUTF()))return;
                long full=in.readLong();String tag=in.readUTF();
                if(full!=-1&&full<size)return;
                header(media,new byte[8]);
                total=full;validator=tag;offset=size;
            }catch(IOException ignored){/* An unrecognised partial must be replaced, never appended to. */}
        }
        static File metadata(File f){return new File(f.getParentFile(),f.getName()+".meta");}
        boolean complete(){return offset>8&&offset==total;}
        String validator(){return validator;}
        // Some backup CDNs have no strong validator. Compare an overlapping block before appending.
        long start(){return validator.isEmpty()?Math.max(0,offset-16384):offset;}
        void save(long size,String tag)throws IOException{
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(meta))){
                out.writeUTF(rendition);out.writeLong(size);out.writeUTF(tag);
            }
        }
        boolean matches(String range,long length,String tag,InputStream stream)throws IOException{
            Matcher m=RANGE.matcher(range==null?"":range);
            if(!m.matches()||start()==0||!validator.equals(tag))return false;
            long end,full;
            try{
                if(Long.parseLong(m.group(1))!=start())return false;
                end=Long.parseLong(m.group(2));full=Long.parseLong(m.group(3));
            }catch(NumberFormatException bad){return false;}
            if(full<=offset||end!=full-1||total>=0&&total!=full||length>=0&&length!=full-start())return false;
            int overlap=(int)(offset-start());
            if(overlap>0){
                byte[] old=new byte[overlap],incoming=new byte[overlap];
                try(RandomAccessFile f=new RandomAccessFile(file,"r")){f.seek(start());f.readFully(old);}
                new DataInputStream(stream).readFully(incoming);
                if(!java.util.Arrays.equals(old,incoming))return false;
            }
            total=full;return true;
        }
        long length(){return total;}
    }
}
