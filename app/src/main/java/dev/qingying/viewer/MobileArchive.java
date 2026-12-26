package dev.qingying.viewer;

import java.io.*;
import java.util.*;
import static dev.qingying.viewer.CommunityRpc.*;

/** Keyword searches use Space.SearchArchive, distinct from the chronological archive cursor. */
final class MobileArchive {
    private MobileArchive(){}
    static byte[] request(long mid,String term,int page,int size){
        if(mid<=0||term.isEmpty()||page<1||size<1)throw new IllegalArgumentException();
        ByteArrayOutputStream req=new ByteArrayOutputStream();
        string(req,1,term);integer(req,2,mid);integer(req,3,page);integer(req,4,size);
        return req.toByteArray();
    }
    static VideoQueue.Batch decode(byte[] data,long mid,String author,int page,int size)throws IOException{
        Proto in=new Proto(data);long total=0;
        VideoQueue.Batch batch=new VideoQueue.Batch();
        Set<String> seen=new HashSet<>();
        while(in.next()){
            if(in.field==2)total=in.number;
            if(in.field!=1)continue;
            Proto item=in.child();Clip c=new Clip();
            while(item.next()){
                if(item.field==1)archive(item.child(),c);
                if(item.field==8)c.publishedText=item.text();
            }
            if(c.aid<=0||c.title.isEmpty())continue;
            c.bv=FeedNumbers.bvid(c.aid);
            if(c.bv.isEmpty()||!seen.add(c.bv))continue;
            if(c.mid<=0)c.mid=mid;
            c.author=Clip.or(c.author,author);
            batch.items.add(c);
        }
        batch.next=!batch.items.isEmpty()&&(long)page*size<total;
        return batch;
    }
    private static void archive(Proto arc,Clip c)throws IOException{
        while(arc.next()){
            switch(arc.field){
                case 1->c.aid=arc.number;
                case 2->c.parts=Math.max(1,(int)arc.number);
                case 4->c.zone=arc.text();
                case 6->c.cover=Clip.norm(arc.text());
                case 7->c.title=Clip.plain(arc.text());
                case 8->c.published=arc.number;
                case 10->c.intro=arc.text();
                case 16->c.duration=(int)arc.number;
                case 22->{
                    Proto owner=arc.child();
                    while(owner.next())switch(owner.field){
                        case 1->c.mid=owner.number;
                        case 2->c.author=owner.text();
                        case 3->c.avatar=Clip.norm(owner.text());
                    }
                }
                case 23->{
                    Proto stat=arc.child();
                    while(stat.next())switch(stat.field){
                        case 2->c.views=stat.number;
                        case 3->c.dm=stat.number;
                        case 4->c.replies=stat.number;
                        case 5->c.favs=stat.number;
                        case 6->c.coins=stat.number;
                        case 7->c.shares=stat.number;
                        case 10->c.likes=stat.number;
                    }
                }
                case 26->c.cid=arc.number;
            }
        }
    }
}
