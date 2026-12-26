package dev.qingying.viewer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.*;
import android.util.Size;
import android.view.Surface;
import android.view.TextureView;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Decode in memory. The gallery path accepts only a user-selected content URI. */
final class ScanReader implements AutoCloseable {
    interface Listener {
        void found(String text);
        void failed(String message);
        void ready(boolean torch);
    }

    static String readImage(Context c,Uri uri)throws IOException{
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException();
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException();
            BitmapFactory.decodeStream(in,null,opts);
        }
        if(opts.outWidth<16||opts.outHeight<16||opts.outWidth>24000||opts.outHeight>24000)throw new IOException();
        opts.inSampleSize=1;
        while(Math.max(opts.outHeight,opts.outWidth)/opts.inSampleSize>2200)opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;opts.inPreferredConfig=Bitmap.Config.ARGB_8888;
        Bitmap bmp;
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            if(in==null)throw new IOException();
            bmp=BitmapFactory.decodeStream(in,null,opts);
        }
        if(bmp==null)throw new IOException();
        int width=bmp.getWidth(),height=bmp.getHeight();
        int[] colors=new int[width*height];
        try{bmp.getPixels(colors,0,width,0,0,width,height);}
        finally{bmp.recycle();}
        RGBLuminanceSource source=new RGBLuminanceSource(width,height,colors);
        Arrays.fill(colors,0);
        String code=decode(source,true);
        if(code==null)throw new IOException();
        return code;
    }

    static String decode(LuminanceSource pixels,boolean careful){
        Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.CHARACTER_SET,"UTF-8");
        if(careful)hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);
        QRCodeMultiReader decoder=new QRCodeMultiReader();
        for(int pass=0;pass<(careful?2:1);pass++){
            try{
                BinaryBitmap image=new BinaryBitmap(new HybridBinarizer(pass==0?pixels:pixels.invert()));
                Result[] list=decoder.decodeMultiple(image,hints);
                if(list.length>1)return "";
                if(list.length==1)return list[0].getText();
            }catch(ReaderException | RuntimeException ignored){
                // Keep scanning frames with no full QR code.
            }finally{decoder.reset();}
        }
        return null;
    }

    private final CameraManager manager;
    private final Listener listener;
    private final HandlerThread worker=new HandlerThread("QingYingCamera");
    private final HandlerThread decoder=new HandlerThread("QingYingQR",android.os.Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler io,decodeQueue,ui=new Handler(Looper.getMainLooper());
    private final AtomicBoolean closed=new AtomicBoolean(),decoding=new AtomicBoolean();
    private final TextureView view;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CaptureRequest.Builder request;
    private ImageReader frames;
    private Surface display;
    private boolean flash;
    private int frameNumber;
    private long lastFrame;
    ScanReader(Context c,TextureView view,Listener listener){
        this.manager=c.getSystemService(CameraManager.class);
        this.view=view;this.listener=listener;
        worker.start();io=new Handler(worker.getLooper());
        decoder.start();decodeQueue=new Handler(decoder.getLooper());
    }

    private void post(Runnable callback){ui.post(()->{if(!closed.get())callback.run();});}
    private void unavailable(){post(()->listener.failed("相机暂时不可用，可从相册识别登录二维码"));}
    private static Size best(Size[] sizes,Size[] outputs){
        Size selected=null;long best=Long.MAX_VALUE;
        List<Size> allowed=Arrays.asList(outputs);
        for(Size s:sizes){
            if(!allowed.contains(s)||s.getWidth()>1920||s.getHeight()>1440)continue;
            long cost=Math.abs((long)s.getWidth()*s.getHeight()-1280L*720);
            if(cost<best){selected=s;best=cost;}
        }
        return selected;
    }
    @SuppressLint("MissingPermission")
    void start(){
        SurfaceTexture texture=view.getSurfaceTexture();
        if(texture==null||closed.get())return;
        io.post(()->{
            try{
                if(closed.get())return;
                String id=null;
                for(String candidate:manager.getCameraIdList()){
                    Integer direction=manager.getCameraCharacteristics(candidate).get(CameraCharacteristics.LENS_FACING);
                    if(id==null)id=candidate;
                    if(direction!=null&&direction==CameraCharacteristics.LENS_FACING_BACK){id=candidate;break;}
                }
                if(id==null){unavailable();return;}
                CameraCharacteristics config=manager.getCameraCharacteristics(id);
                StreamConfigurationMap map=config.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if(map==null){unavailable();return;}
                Size size=best(map.getOutputSizes(ImageFormat.YUV_420_888),map.getOutputSizes(SurfaceTexture.class));
                if(size==null){unavailable();return;}
                flash=Boolean.TRUE.equals(config.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
                int w=size.getWidth(),h=size.getHeight();
                texture.setDefaultBufferSize(w,h);
                display=new Surface(texture);
                frames=ImageReader.newInstance(w,h,ImageFormat.YUV_420_888,3);
                frames.setOnImageAvailableListener(this::frame,io);
                Integer angle=config.get(CameraCharacteristics.SENSOR_ORIENTATION);
                post(()->{
                    float aspect=angle!=null&&angle%180==90?(float)h/w:(float)w/h;
                    float target=(float)view.getWidth()/Math.max(1,view.getHeight());
                    Matrix matrix=new Matrix();
                    matrix.setScale(Math.max(1f,aspect/target),Math.max(1f,target/aspect),view.getWidth()/2f,view.getHeight()/2f);
                    view.setTransform(matrix);
                });
                if(closed.get())return;
                manager.openCamera(id,new CameraDevice.StateCallback(){
                    @Override public void onOpened(CameraDevice d){
                        if(closed.get()){d.close();return;}
                        device=d;preview(config);
                    }
                    @Override public void onDisconnected(CameraDevice d){d.close();unavailable();}
                    @Override public void onError(CameraDevice d,int error){d.close();unavailable();}
                },io);
            }catch(CameraAccessException|RuntimeException e){unavailable();}
        });
    }
    private void preview(CameraCharacteristics config){
        try{
            request=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(display);request.addTarget(frames.getSurface());
            int[] modes=config.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            if(modes!=null)for(int mode:modes)if(mode==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                request.set(CaptureRequest.CONTROL_AF_MODE,mode);
            device.createCaptureSession(Arrays.asList(display,frames.getSurface()),new CameraCaptureSession.StateCallback(){
                @Override public void onConfigured(CameraCaptureSession s){
                    if(closed.get()){s.close();return;}
                    session=s;capture(false);post(()->listener.ready(flash));
                }
                @Override public void onConfigureFailed(CameraCaptureSession s){s.close();unavailable();}
            },io);
        }catch(CameraAccessException | RuntimeException problem){unavailable();}
    }
    private void capture(boolean on){
        if(closed.get()||request==null||session==null)return;
        try{
            if(flash)request.set(CaptureRequest.FLASH_MODE,on?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF);
            session.setRepeatingRequest(request.build(),null,io);
        }catch(CameraAccessException|RuntimeException e){unavailable();}
    }
    void torch(boolean on){if(!closed.get())io.post(()->capture(on));}
    // Drain Camera2 immediately, even when ZXing is still working on the previous frame.
    private void frame(ImageReader source){
        if(closed.get())return;
        final int w,h;
        final byte[] pixels;
        try(Image image=source.acquireLatestImage()){
            long now=SystemClock.elapsedRealtime();
            if(image==null||decoding.get()||now-lastFrame<200)return;
            lastFrame=now;
            w=image.getWidth();h=image.getHeight();
            Image.Plane luma=image.getPlanes()[0];
            ByteBuffer buffer=luma.getBuffer();
            int offset=buffer.position(),row=luma.getRowStride();
            pixels=new byte[w*h];
            for(int y=0;y<h;y++){
                buffer.position(offset+y*row);buffer.get(pixels,y*w,w);
            }
        }catch(RuntimeException ignored){return;}
        if(closed.get())return;
        decoding.set(true);
        boolean careful=++frameNumber%4==0;
        if(!decodeQueue.post(()->{
            try{
                if(closed.get())return;
                String raw=decode(new PlanarYUVLuminanceSource(pixels,w,h,0,0,w,h,false),careful);
                if(raw!=null)post(()->listener.found(raw));
            }finally{Arrays.fill(pixels,(byte)0);decoding.set(false);}
        }))decoding.set(false);
    }
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;
        decoder.quitSafely();
        io.post(()->{
            if(session!=null)session.close();
            if(device!=null)device.close();
            if(frames!=null)frames.close();
            if(display!=null)display.release();
            worker.quitSafely();
        });
    }
}
