package dev.qingying.viewer;
import java.io.*;
public final class DmPacketTest {
    public static void main(String[] args)throws Exception{
        byte[] raw={10,7,16,64,24,1,58,1,65,10,7,16,3,24,1,58,1,66};
        var lines=DmPacket.parse(raw);
        if(lines.size()!=2||!lines.get(0).text.equals("B")||lines.get(1).ms!=64)throw new AssertionError();
        raw[5]=7;if(DmPacket.parse(raw).size()!=1)throw new AssertionError();
        byte[] own={10,19,8,1,50,8,'c','b','f','4','3','9','2','6',58,1,65,98,2,'4','2'};
        var atZero=DmPacket.parse(own,null,"123456789").get(0);
        if(!atZero.own||atZero.ms!=0||!atZero.id.equals("42"))throw new AssertionError("Own line at zero");
        if(DmPacket.parse(own).get(0).own||DmPacket.parse(own,null,"123").get(0).own)
            throw new AssertionError("Changed account");
        ByteArrayOutputStream crowded=new ByteArrayOutputStream();
        for(int i=0;i<33000;i++)crowded.write(new byte[]{10,5,16,50,58,1,66});
        crowded.write(own);
        var large=DmPacket.parse(crowded.toByteArray(),null,"123456789");
        if(large.size()!=33001||!large.get(0).own)throw new AssertionError("Unsorted mobile segment truncated");
        for(byte[] bad:new byte[][]{{10,5,1},{10,-1},{7}}){
            try{DmPacket.parse(bad);throw new AssertionError();}catch(IOException expected){}
        }
        System.out.println("Segment decode, order, special modes and bounds passed.");
    }
}
