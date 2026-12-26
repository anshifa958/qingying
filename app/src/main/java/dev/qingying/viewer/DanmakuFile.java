package dev.qingying.viewer;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** One independently readable entry per six-minute segment. Store only display data. */
final class DanmakuFile {
    private static final int RANKED=-2;
    private DanmakuFile(){}
    interface Source {List<DmPacket.Line> load(int number)throws IOException;}
    static int segments(int duration){return Math.max(1,(int)((duration+359L)/360));}
    // Keep independent, atomically committed segments until the final media entry is published.
    static int resume(File destination,int duration,String viewer,Source source,java.util.function.IntConsumer done)throws IOException{
        File dir=new File(destination+".segments");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot stage comments");
        return write(destination,duration,viewer,n->{
            File chunk=new File(dir,String.valueOf(n));
            if(chunk.isFile()){
                try{
                    List<DmPacket.Line> saved=read(chunk,1,viewer);
                    done.accept(n);return saved;
                }catch(IOException invalid){chunk.delete();}
            }
            List<DmPacket.Line> lines=source.load(n);
            File temp=new File(dir,"writing");
            write(temp,1,viewer,ignored->lines);
            if(!temp.renameTo(chunk))throw new IOException("Cannot save comment segment");
            done.accept(n);return lines;
        });
    }
    static void clearSegments(File destination){
        File dir=new File(destination+".segments");
        File[] chunks=dir.listFiles();
        if(chunks!=null)for(File f:chunks)if(f.getName().matches("writing|[0-9]+"))f.delete();
        dir.delete();
    }
    // An optional bitmap names only the current viewer's rows. No other sender data is saved.
    // Keeping it separate leaves ranked and legacy entries readable without an account.
    private static String marker(int segment,String viewer){
        return segment+".mine."+UUID.nameUUIDFromBytes(("qingying.dm."+viewer).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    static int write(File destination,int duration,String viewer,Source source)throws IOException{
        int segments=segments(duration);
        int count=0;
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destination)))){
            DataOutputStream data=new DataOutputStream(zip);
            for(int n=1;n<=segments;n++){
                List<DmPacket.Line> lines=source.load(n);
                BitSet mine=new BitSet();
                zip.putNextEntry(new ZipEntry(Integer.toString(n)));
                data.writeInt(RANKED);data.writeInt(lines.size());
                int index=0;
                for(DmPacket.Line line:lines){
                    if(line.own)mine.set(index);
                    index++;
                    data.writeInt(line.ms);data.writeInt(line.mode);data.writeInt(line.size);
                    data.writeInt(line.color);data.writeUTF(line.text);
                    data.writeInt(line.weight);data.writeLong(line.likes);
                }
                count+=lines.size();zip.closeEntry();
                if(!mine.isEmpty()&&!viewer.isEmpty()){
                    zip.putNextEntry(new ZipEntry(marker(n,viewer)));
                    zip.write(mine.toByteArray());zip.closeEntry();
                }
            }
        }
        return count;
    }
    static List<DmPacket.Line> read(File file,int number,String viewer)throws IOException{
        try(ZipFile zip=new ZipFile(file)){
            ZipEntry entry=zip.getEntry(Integer.toString(number));
            if(entry==null)return Collections.emptyList();
            try(DataInputStream input=new DataInputStream(new BufferedInputStream(zip.getInputStream(entry)))){
                int count=input.readInt();
                boolean ranked=count==RANKED;
                if(ranked)count=input.readInt();
                // Validate against the actual encoded entry, including older, unranked files.
                long payload=entry.getSize()-(ranked?8:4);
                if(count<0||payload<0||(long)count*(ranked?30:18)>payload)throw new IOException("Invalid danmaku count");
                List<DmPacket.Line> result=new ArrayList<>();
                for(int i=0;i<count;i++){
                    DmPacket.Line line=new DmPacket.Line();
                    line.ms=input.readInt();line.mode=input.readInt();line.size=input.readInt();
                    line.color=input.readInt();line.text=input.readUTF();
                    if(ranked){line.weight=input.readInt();line.likes=input.readLong();}
                    if(line.ms<0||line.mode<1||line.mode>7)throw new IOException("Invalid danmaku line");
                    result.add(line);
                }
                ZipEntry marker=viewer.isEmpty()?null:zip.getEntry(marker(number,viewer));
                if(marker!=null&&marker.getSize()>0&&marker.getSize()<=(count+7L)/8){
                    try(DataInputStream flags=new DataInputStream(zip.getInputStream(marker))){
                        byte[] bytes=new byte[(int)marker.getSize()];
                        flags.readFully(bytes);
                        BitSet mine=BitSet.valueOf(bytes);
                        for(int i=mine.nextSetBit(0);i>=0&&i<count;i=mine.nextSetBit(i+1))result.get(i).own=true;
                    }
                }
                return result;
            }
        }
    }
}
