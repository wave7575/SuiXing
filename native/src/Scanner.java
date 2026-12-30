package org.suixing.pocket;
import android.content.Context;
import android.hardware.Camera;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.graphics.ImageFormat;
import android.os.Handler;
import android.os.Looper;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.concurrent.*;

// Process only preview luminance in memory. No camera app, image file or network calls.
@SuppressWarnings("deprecation")
final class Scanner extends SurfaceView implements SurfaceHolder.Callback {
  interface Result { void read(String data); }
  private final Result result;
  private final Handler main=new Handler(Looper.getMainLooper());
  private final ExecutorService decoder=Executors.newSingleThreadExecutor();
  private Camera camera;
  private boolean closed;
  private int width,height;
  Scanner(Context c, Result r){super(c);result=r;getHolder().addCallback(this);}
  public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){}
  public void surfaceDestroyed(SurfaceHolder holder){close();}
  public void surfaceCreated(SurfaceHolder holder){
    if(closed)return;
    try {
      Camera.CameraInfo info=new Camera.CameraInfo();int id=0;
      for(;id<Camera.getNumberOfCameras();id++){Camera.getCameraInfo(id,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;}
      camera=Camera.open(id);camera.setDisplayOrientation(info.orientation);
      Camera.Parameters p=camera.getParameters();
      Camera.Size best=null;double score=Double.MAX_VALUE;
      for(Camera.Size s:p.getSupportedPreviewSizes()){
        double cost=Math.abs(s.width-1280)+Math.abs(s.height-960)+800*Math.abs(s.width/(double)s.height-4.0/3);
        if(cost<score){score=cost;best=s;}
      }
      width=best.width;height=best.height;p.setPreviewSize(width,height);p.setPreviewFormat(ImageFormat.NV21);
      if(p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
      camera.setParameters(p);camera.setPreviewDisplay(holder);camera.startPreview();next();
    }catch(Exception e){close();main.post(()->result.read(null));}
  }
  private void next(){
    if(closed||camera==null)return;
    try{camera.setOneShotPreviewCallback((bytes,cam)->{
      if(closed)return;
      decoder.execute(()->{
        try{
          LuminanceSource src=new PlanarYUVLuminanceSource(bytes,width,height,0,0,width,height,false);
          String text=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src))).getText();
          main.post(()->{if(!closed)result.read(text);});
        }catch(Exception badFrame){main.postDelayed(this::next,130);}
      });
    });}catch(RuntimeException e){close();result.read(null);}
  }
  void close(){
    if(closed)return;closed=true;
    if(camera!=null){try{camera.stopPreview();}catch(RuntimeException ignored){}camera.release();camera=null;}
    decoder.shutdownNow();
  }
}
