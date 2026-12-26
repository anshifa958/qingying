package dev.qingying.viewer;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import java.io.FileNotFoundException;

/** Non-exported fixture provider. The lab exercises Media3 over the same content scheme as local files. */
public final class LabVideos extends ContentProvider {
    static final String BASE="content://"+BuildConfig.APPLICATION_ID+".fixtures/";
    @Override public boolean onCreate(){return true;}
    @Override public AssetFileDescriptor openAssetFile(Uri uri,String mode)throws FileNotFoundException{
        if(!"r".equals(mode)||getContext()==null)throw new FileNotFoundException();
        int id;
        if(uri.toString().equals(BASE+"wide"))id=R.raw.testpattern_320x180;
        else if(uri.toString().equals(BASE+"tall"))id=R.raw.testpattern_180x320;
        else throw new FileNotFoundException();
        return getContext().getResources().openRawResourceFd(id);
    }
    @Override public String getType(Uri uri){return "video/mp4";}
    @Override public Uri insert(Uri u,ContentValues c){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String w,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues c,String w,String[] a){throw new UnsupportedOperationException();}
    @Override public Cursor query(Uri u,String[] cols,String where,String[] args,String order){return null;}
}
