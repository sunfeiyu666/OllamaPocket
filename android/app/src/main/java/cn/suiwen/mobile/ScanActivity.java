package cn.suiwen.mobile;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressWarnings("deprecation")
public class ScanActivity extends Activity implements SurfaceHolder.Callback {
    private Camera camera;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private volatile boolean busy;
    private SurfaceView preview;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        preview = new SurfaceView(this);
        preview.getHolder().addCallback(this);
        root.addView(preview);
        TextView tip = new TextView(this);
        tip.setText("对准电脑端「手机配对」二维码\n请将完整二维码放在画面中央");
        tip.setTextSize(17);
        tip.setTextColor(Color.WHITE);
        tip.setGravity(Gravity.CENTER);
        tip.setBackgroundColor(0x99000000);
        tip.setPadding(30,60,30,60);
        root.addView(tip,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        setContentView(root);
    }

    private void startCamera() {
        if (camera != null || !preview.getHolder().getSurface().isValid()) return;
        try {
            camera = Camera.open();
            Camera.Parameters params = camera.getParameters();
            if (params.getSupportedFocusModes().contains("continuous-picture")) {
                params.setFocusMode("continuous-picture");
            }
            Camera.Size best = params.getPreviewSize();
            for (Camera.Size size : params.getSupportedPreviewSizes()) {
                if (Math.abs(size.width-1280) < Math.abs(best.width-1280)) best = size;
            }
            params.setPreviewSize(best.width,best.height);
            camera.setParameters(params);
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0,info);
            camera.setDisplayOrientation((info.orientation-getWindowManager().getDefaultDisplay().getRotation()*90+360)%360);
            camera.setPreviewDisplay(preview.getHolder());
            int w=best.width, h=best.height;
            camera.setPreviewCallback((data, source) -> {
                if (busy || data == null || decoder.isShutdown()) return;
                busy = true;
                decoder.execute(() -> decode(data,w,h));
            });
            camera.startPreview();
        } catch (Exception ex) {
            releaseCamera();
            Toast.makeText(this,"无法打开相机，请使用手动配对码",Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void decode(byte[] data, int w, int h) {
        try {
            LuminanceSource source = new PlanarYUVLuminanceSource(data,w,h,0,0,w,h,false);
            String text = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
            if (text.matches("SW1\\|[0-9a-f]{32}\\|.{0,180}")) {
                runOnUiThread(() -> {
                    setResult(RESULT_OK,new Intent().putExtra("code",text));
                    finish();
                });
                return;
            }
        } catch (Exception ignored) { /* Wait for a complete QR image. */ }
        busy = false;
    }

    private void releaseCamera() {
        if (camera != null) {
            camera.setPreviewCallback(null);
            camera.stopPreview();
            camera.release();
            camera = null;
        }
    }
    public void surfaceCreated(SurfaceHolder holder) { startCamera(); }
    public void surfaceChanged(SurfaceHolder holder,int format,int w,int h) {}
    public void surfaceDestroyed(SurfaceHolder holder) { releaseCamera(); }
    @Override protected void onResume() { super.onResume(); startCamera(); }
    @Override protected void onPause() { releaseCamera(); super.onPause(); }
    @Override protected void onDestroy() { decoder.shutdownNow(); super.onDestroy(); }
}
