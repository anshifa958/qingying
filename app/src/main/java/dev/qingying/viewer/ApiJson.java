package dev.qingying.viewer;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Decode while downloading. Do not keep a second full byte array and UTF-16 string. */
final class ApiJson {
    private ApiJson(){}
    // A feed card needs one page's dimensions. Do not materialize the entire UGC catalogue.
    static int orientation(InputStream stream,String bv,long cid)throws IOException{
        JsonReader in=new JsonReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
        int code=-1,orientation=0;String actual="";
        try{
            in.beginObject();
            while(in.hasNext()){
                String field=in.nextName();
                if(field.equals("code"))code=in.nextInt();
                else if(field.equals("data")&&in.peek()==JsonToken.BEGIN_OBJECT){
                    in.beginObject();
                    while(in.hasNext()){
                        String name=in.nextName();
                        if(name.equals("bvid"))actual=in.nextString();
                        else if(name.equals("pages")&&in.peek()==JsonToken.BEGIN_ARRAY){
                            in.beginArray();
                            while(in.hasNext()){
                                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                                if(orientation!=0||in.peek()!=JsonToken.BEGIN_OBJECT){in.skipValue();continue;}
                                JSONObject page=object(in,false,false);
                                if(cid==0||page.optLong("cid")==cid)
                                    orientation=Clip.direction(page.optJSONObject("dimension"));
                            }
                            in.endArray();
                        }else in.skipValue();
                    }
                    in.endObject();
                }else in.skipValue();
            }
            in.endObject();
            return code==0&&bv.equalsIgnoreCase(actual)?orientation:0;
        }catch(JSONException|IllegalStateException|NumberFormatException malformed){
            throw new IOException("Invalid video dimensions",malformed);
        }
    }
    static JSONObject read(InputStream stream)throws IOException{return read(stream,false);}
    static JSONObject read(InputStream stream,boolean collection)throws IOException{
        JsonReader reader=new JsonReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
        try{
            JSONObject root=object(reader,collection,false);
            if(reader.peek()!=JsonToken.END_DOCUMENT)throw new IOException("Trailing API data");
            return root;
        }catch(JSONException|IllegalStateException|NumberFormatException malformed){
            throw new IOException("Invalid API response",malformed);
        }
    }
    private static JSONObject object(JsonReader in,boolean collection,boolean card)throws IOException,JSONException{
        JSONObject out=new JSONObject();in.beginObject();
        while(in.hasNext()){
            String key=in.nextName();
            if(card&&!videoField(key)){in.skipValue();continue;}
            if(collection&&key.equals("item")&&in.peek()==JsonToken.BEGIN_ARRAY){
                JSONArray rows=new JSONArray();in.beginArray();
                while(in.hasNext()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(in.peek()==JsonToken.BEGIN_OBJECT)rows.put(object(in,false,true));
                    else in.skipValue();
                }
                in.endArray();out.put(key,rows);
            }else out.put(key,value(in,collection));
        }
        in.endObject();return out;
    }
    private static Object value(JsonReader in,boolean collection)throws IOException,JSONException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        switch(in.peek()){
            case BEGIN_OBJECT:return object(in,collection,false);
            case BEGIN_ARRAY:
                JSONArray list=new JSONArray();in.beginArray();
                while(in.hasNext())list.put(value(in,collection));
                in.endArray();return list;
            case BOOLEAN:return in.nextBoolean();
            case NULL:in.nextNull();return JSONObject.NULL;
            case STRING:return in.nextString();
            case NUMBER:
                String text=in.nextString();
                if(text.indexOf('.')>=0||text.indexOf('E')>=0||text.indexOf('e')>=0)return Double.parseDouble(text);
                try{
                    long n=Long.parseLong(text);
                    if(n==(int)n)return (int)n;
                    return n;
                }catch(NumberFormatException wide){return text;}
            default:throw new IOException("Invalid JSON value");
        }
    }
    // The mobile catalogue returns every entry in one response. Discard unrelated
    // promotion and player metadata before allocating its nested objects.
    private static boolean videoField(String name){
        return switch(name){
            case "goto","param","aid","bvid","title","cid","first_cid","videos","mid","cover","author","name","face",
                "play","danmaku","reply","like","duration","length","ptime","ctime","pub_date","publish_time_text","tname","rname" -> true;
            default -> false;
        };
    }
}
