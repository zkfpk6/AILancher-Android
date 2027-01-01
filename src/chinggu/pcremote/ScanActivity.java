package chinggu.pcremote;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 扫一扫：对着 AILancher「远程控制」页的二维码扫一下，直接把配对链接带回 MainActivity。
 * 同时提供「从图片识别」，方便没有摄像头的模拟器/切图党使用。
 */
public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {

    public static final String EXTRA_RESULT = "scan_result";

    private static final int REQ_CAMERA = 21;
    private static final int REQ_PICK = 22;

    private static final int BG = 0xFF0B0C0F;
    private static final int TEXT = 0xFFE7E9EE;
    private static final int MUTED = 0xFF7B8397;
    private static final int ACCENT = 0xFF46C98B;
    private static final int STROKE = 0xFF2C303A;

    private SurfaceView surface;
    private TextView status;
    private Camera camera;
    private HandlerThread camThread;
    private Handler camHandler;
    private Handler workHandler;
    private HandlerThread workThread;
    private final MultiFormatReader reader = new MultiFormatReader();
    private volatile boolean busy;
    private volatile boolean finished;
    private volatile byte[] yuv;
    private int previewW;
    private int previewH;
    private boolean permissionAsked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        List<BarcodeFormat> formats = new ArrayList<BarcodeFormat>();
        formats.add(BarcodeFormat.QR_CODE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, formats);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        reader.setHints(hints);

        workThread = new HandlerThread("scan-decode");
        workThread.start();
        workHandler = new Handler(workThread.getLooper());

        setContentView(buildUi());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        getWindow().getDecorView().postDelayed(new Runnable() {
            @Override public void run() { hideSystemBars(); }
        }, 400);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            status.setText("需要相机权限才能扫码，也可以先从图片识别");
            permissionAsked = true;
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ScanOverlay overlay = new ScanOverlay(this);
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 左上角关闭，和 Alma 的扫码页一致：没有标题栏，只有取景框和底部提示。
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xFFFFFFFF);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        close.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable cd = new android.graphics.drawable.GradientDrawable();
        cd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cd.setColor(0x66000000);
        close.setBackground(cd);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(36), dp(36));
        clp.gravity = Gravity.TOP | Gravity.START;
        clp.leftMargin = dp(16);
        clp.topMargin = dp(18);
        root.addView(close, clp);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(24), 0, dp(24), dp(30));

        status = new TextView(this);
        status.setText("扫描电脑上 AILancher →「远程控制」里的二维码");
        status.setTextColor(0xD9FFFFFF);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        status.setGravity(Gravity.CENTER);
        status.setLineSpacing(dp(3), 1f);
        bottom.addView(status);

        TextView hint = new TextView(this);
        hint.setText("把二维码放进取景框，扫到即配对");
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(6), 0, dp(12));
        bottom.addView(hint);

        TextView pick = new TextView(this);
        pick.setText("从图片识别");
        pick.setTextColor(0xFFFFFFFF);
        pick.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        pick.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable pd = new android.graphics.drawable.GradientDrawable();
        pd.setCornerRadius(dp(18));
        pd.setColor(0x33FFFFFF);
        pick.setBackground(pd);
        pick.setPadding(dp(16), dp(9), dp(16), dp(9));
        pick.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickImage(); }
        });
        bottom.addView(pick);

        root.addView(bottom, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        return root;
    }

    private void styleGhost(Button b) {
        b.setTextColor(TEXT);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(dp(10));
        d.setColor(0xFF1E222B);
        d.setStroke(dp(1), STROKE);
        b.setBackground(d);
    }

    /* ------------------------------------------------ 相机 */

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] grants) {
        if (code == REQ_CAMERA) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
                status.setText("对准电脑上 AILancher「远程控制」页的二维码");
                if (surface != null && surface.getHolder().getSurface() != null) startCamera();
            } else {
                status.setText("没有相机权限：可以点「从图片识别」，选一张含二维码的截图");
            }
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        startCamera();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (camera != null) {
            try {
                camera.stopPreview();
                camera.startPreview();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        releaseCamera();
    }

    private boolean hasCameraPermission() {
        try {
            return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return true;
        }
    }

    private synchronized void startCamera() {
        if (camera != null || surface == null) return;
        if (!hasCameraPermission()) return;
        try {
            camera = Camera.open();
        } catch (Throwable t) {
            camera = null;
            status.setText("打不开摄像头（模拟器可能没有）：用「从图片识别」选截图");
            return;
        }
        if (camera == null) return;
        try {
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = null;
            for (Camera.Size s : p.getSupportedPreviewSizes()) {
                int area = s.width * s.height;
                if (area <= 1280 * 720) {
                    if (best == null || area > best.width * best.height) best = s;
                }
            }
            if (best == null) best = p.getPreviewSize();
            p.setPreviewSize(best.width, best.height);
            List<String> modes = p.getSupportedFocusModes();
            if (modes != null) {
                if (modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                    p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                } else if (modes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                    p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                }
            }
            camera.setParameters(p);
            previewW = best.width;
            previewH = best.height;
            setDisplayOrientation();
            camera.setPreviewDisplay(surface.getHolder());
            camera.setPreviewCallback(this);

            camThread = new HandlerThread("scan-preview");
            camThread.start();
            camHandler = new Handler(camThread.getLooper());
            camera.startPreview();
            camHandler.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (camera != null) camera.autoFocus(null);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable t) {
            status.setText("摄像头初始化失败：" + t.getMessage());
            releaseCamera();
        }
    }

    private void setDisplayOrientation() {
        if (camera == null) return;
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0, info);
            int r = getWindowManager().getDefaultDisplay().getRotation();
            int deg = 0;
            if (r == Surface.ROTATION_90) deg = 90;
            else if (r == Surface.ROTATION_180) deg = 180;
            else if (r == Surface.ROTATION_270) deg = 270;
            int result;
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                result = (info.orientation + deg) % 360;
                result = (360 - result) % 360;
            } else {
                result = (info.orientation - deg + 360) % 360;
            }
            camera.setDisplayOrientation(result);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onPreviewFrame(byte[] data, Camera cam) {
        if (data == null || busy || finished) return;
        final int w = previewW;
        final int h = previewH;
        if (yuv == null || yuv.length != data.length) yuv = new byte[data.length];
        System.arraycopy(data, 0, yuv, 0, data.length);
        final byte[] frame = yuv;
        busy = true;
        workHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    String text = decodeYuv(frame, w, h);
                    if (text != null) finishWith(text);
                } finally {
                    busy = false;
                }
            }
        });
    }

    private String decodeYuv(byte[] data, int w, int h) {
        try {
            PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
            BinaryBitmap bmp = new BinaryBitmap(new HybridBinarizer(src));
            Result r = reader.decode(bmp);
            return r == null ? null : r.getText();
        } catch (Throwable ignored) {
            return null;
        } finally {
            reader.reset();
        }
    }

    /* ------------------------------------------------ 从图片识别 */

    private void pickImage() {
        Intent it;
        try {
            it = new Intent(Intent.ACTION_GET_CONTENT);
            it.setType("image/*");
            it.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(it, "选择含二维码的图片"), REQ_PICK);
        } catch (Throwable t) {
            try {
                Intent o = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                o.addCategory(Intent.CATEGORY_OPENABLE);
                o.setType("image/*");
                startActivityForResult(o, REQ_PICK);
            } catch (Throwable t2) {
                toast("这台设备没有可用的图片选择器");
            }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) {
            toast("没有拿到图片");
            return;
        }
        status.setText("正在识别图片…");
        String text = decodeUri(uri);
        if (text != null) {
            finishWith(text);
        } else {
            status.setText("这张图片里没识别到二维码，换一张（或把电脑上的二维码截图传进来）");
        }
    }

    private String decodeUri(Uri uri) {
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, opts);
            if (in != null) in.close();
            int scale = 1;
            while (opts.outWidth / scale > 1600 || opts.outHeight / scale > 1600) scale *= 2;
            BitmapFactory.Options real = new BitmapFactory.Options();
            real.inSampleSize = scale <= 0 ? 1 : scale;
            in = getContentResolver().openInputStream(uri);
            Bitmap bmp = BitmapFactory.decodeStream(in, null, real);
            if (in != null) in.close();
            if (bmp == null) return null;
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int[] px = new int[w * h];
            bmp.getPixels(px, 0, w, 0, 0, w, h);
            bmp.recycle();
            RGBLuminanceSource src = new RGBLuminanceSource(w, h, px);
            BinaryBitmap bb = new BinaryBitmap(new HybridBinarizer(src));
            Result r = reader.decode(bb);
            return r == null ? null : r.getText();
        } catch (Throwable t) {
            return null;
        } finally {
            reader.reset();
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /* ------------------------------------------------ 收尾 */

    private void finishWith(final String text) {
        if (finished) return;
        final String bad = Target.pairingError(text);
        if (bad != null) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    toast("不是有效的配对码：" + bad);
                    if (status != null) status.setText("只接受 Windows 远程页的配对码（ailauncher://p/…），请重新对准二维码");
                }
            });
            return;
        }
        finished = true;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                toast("已识别：" + shorten(text));
                Intent out = new Intent();
                out.putExtra(EXTRA_RESULT, text);
                setResult(RESULT_OK, out);
                finish();
            }
        });
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() <= 48 ? s : s.substring(0, 48) + "…";
    }

    private void releaseCamera() {
        try {
            if (camera != null) {
                camera.setPreviewCallback(null);
                camera.stopPreview();
                camera.release();
            }
        } catch (Throwable ignored) {
        }
        camera = null;
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
            camHandler = null;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        // 先取 decorView 保证窗口已安装，否则在未 setContentView 前调用 getInsetsController() 会 NPE。
        getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseCamera();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releaseCamera();
        if (workThread != null) {
            workThread.quitSafely();
            workThread = null;
        }
        reader.reset();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 取景框：沿用 Alma 的观感——240dp 白色圆角框，四周轻暗化，没有四角。 */
    private class ScanOverlay extends View {
        private final Paint dim = new Paint();
        private final Paint clear = new Paint();
        private final Paint border = new Paint();
        private final Rect hole = new Rect();
        private final android.graphics.Path path = new android.graphics.Path();

        ScanOverlay(android.content.Context c) {
            super(c);
            dim.setColor(0x66000000);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            border.setColor(0xE6FFFFFF);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(dp(2.2f));
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            int side = Math.min(dp(240), (int) (Math.min(w, h) * 0.68f));
            int left = (w - side) / 2;
            int top = (h - side) / 2;
            hole.set(left, top, left + side, top + side);
            path.reset();
            float r = dp(24);
            path.addRoundRect(new RectF(hole), r, r, android.graphics.Path.Direction.CW);
            canvas.drawRect(0, 0, w, h, dim);
            canvas.drawPath(path, clear);
            canvas.drawPath(path, border);
        }
    }
}
