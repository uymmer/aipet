package com.gubhost.arachnepet;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import android.speech.tts.TextToSpeech;
import android.view.WindowManager.LayoutParams;

import org.json.JSONObject;

public class PetService extends Service {

    public static volatile boolean running = false;

    private static final String ACTION_STOP = "com.gubhost.arachnepet.STOP";
    private static final String CHANNEL_ID = "arachne_pet";
    private static final int NOTIFY_ID = 1001;
    private static final String PREFS = "pet_state";

    // 窗口宽高比（高 = 宽 × 1.38），宽度范围（dp）
    private static final float ASPECT = 1.38f;
    private static final int MIN_W_DP = 110;
    private static final int MAX_W_DP = 340;
    private static final int DEF_W_DP = 190;

    private WindowManager windowManager;
    private WebView webView;
    private WindowManager.LayoutParams params;
    private SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean panelOpen = false;
    private int normalWidth, normalHeight, normalX, normalY;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        startForegroundWithNotification();
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createOverlay();
        running = true;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        saveWindowState();
        if (webView != null) {
            try {
                windowManager.removeView(webView);
            } catch (Exception ignored) {
            }
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    // ---------- 前台服务通知 ----------

    private void startForegroundWithNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "aipet", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("桌宠运行状态");
            nm.createNotificationChannel(channel);
        }

        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, PetService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("aipet 运行中")
                .setContentText("点「聊」和她 AI 聊天，拖动可以移动位置")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "停止", stopPending).build())
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFY_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFY_ID, notification);
        }
    }

    // ---------- 悬浮窗 ----------

    private void createOverlay() {
        int widthDp = clamp(prefs.getInt("widthDp", DEF_W_DP), MIN_W_DP, MAX_W_DP);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int defX = dm.widthPixels - dp(widthDp) - dp(8);
        int defY = dm.heightPixels / 3;

        params = new WindowManager.LayoutParams(
                dp(widthDp),
                Math.round(dp(widthDp) * ASPECT),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = prefs.getInt("x", defX);
        params.y = prefs.getInt("y", defY);

        webView = new TouchWebView(this);
        webView.setBackgroundColor(Color.TRANSPARENT);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        webView.setWebViewClient(new AssetWebViewClient());
        webView.addJavascriptInterface(new Bridge(), "Android");
        webView.loadUrl("https://arachne.local/index.html");

        windowManager.addView(webView, params);
    }

    private long lastSaveMs = 0;

    // 拖动中节流落盘（最多 2 秒一次），避免每次移动都写 SharedPreferences；销毁时强制保存
    private void saveWindowStateThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastSaveMs < 2000) return;
        lastSaveMs = now;
        saveWindowState();
    }

    private void saveWindowState() {
        if (params == null || panelOpen) return;
        prefs.edit()
                .putInt("x", params.x)
                .putInt("y", params.y)
                .putInt("widthDp", Math.round(params.width / density()))
                .apply();
    }

    private void applyParams() {
        if (webView == null || params == null) return;
        try {
            windowManager.updateViewLayout(webView, params);
        } catch (Exception ignored) {
        }
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private int dp(int v) {
        return Math.round(v * density());
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---------- 原生触摸：拖动/双指缩放/点击判定 ----------
    //
    // v1.2 修复滑动抽搐：v1.1 拖动走 JS pointermove 的窗口内相对坐标，
    // 位移经 rAF 合并 + 桥异步投递后才移动窗口；窗口一动，下一帧相对坐标
    // 就跳变，算出的位移在大小/正负之间振荡，窗口围着手指抖，人物抽搐。
    // 现在触摸在原生层用屏幕绝对坐标（raw）做绝对定位，同步
    // updateViewLayout，手指到哪窗口到哪，不经 JS、不累积误差。
    // 按钮列区域（右侧竖排按钮）放行给 WebView，保证按钮可点；
    // 其余区域原生消费：小位移短按 = 点击（转发 JS 台词+表情），
    // 超过 touchSlop = 拖动（通知 JS 冻结注视），双指 = 缩放窗口。

    private class TouchWebView extends WebView {
        private static final int MODE_NONE = 0;
        private static final int MODE_NATIVE = 1;
        private static final int MODE_WEB = 2;

        private int mode = MODE_NONE;
        private int activeId = -1;
        private float downRawX, downRawY;
        private int downWinX, downWinY;
        private long downTime;
        private boolean dragging;
        private boolean pinching;
        private float pinchStartDist;
        private int pinchStartWidthDp;
        private int pinchCenterX, pinchCenterY;
        private final int touchSlop;

        TouchWebView(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        // 右侧按钮列区域：CSS 里 right:3px、按钮 34px、6 个按钮纵向居中，
        // CSS 像素 ≈ dp。落在这个区域的触摸整段交给 WebView。
        private boolean inToolsZone(float x, float y) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || x < w - dp(44)) return false;
            int half = Math.min(h / 2, dp(178));
            return Math.abs(y - h / 2f) <= half;
        }

        private float rawX(MotionEvent e, int idx) {
            return e.getX(idx) + (e.getRawX() - e.getX());
        }

        private float rawY(MotionEvent e, int idx) {
            return e.getY(idx) + (e.getRawY() - e.getY());
        }

        private void notifyDragging(boolean d) {
            evaluateJavascript(
                    "window.__petSetDragging&&__petSetDragging(" + d + ")", null);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent e) {
            if (params == null) return super.dispatchTouchEvent(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    // 面板打开时下半区（聊天/设置/模型）整段交给 WebView，保证输入与滚动
                    if (panelOpen && e.getY() > getHeight() * 0.42f) {
                        mode = MODE_WEB;
                        break;
                    }
                    if (inToolsZone(e.getX(), e.getY())) {
                        mode = MODE_WEB;
                        break;
                    }
                    mode = MODE_NATIVE;
                    activeId = e.getPointerId(0);
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    downWinX = params.x;
                    downWinY = params.y;
                    downTime = System.currentTimeMillis();
                    dragging = false;
                    pinching = false;
                    return true;
                }
                case MotionEvent.ACTION_POINTER_DOWN: {
                    if (mode != MODE_NATIVE) break;
                    if (e.getPointerCount() == 2 && !pinching) {
                        pinching = true;
                        if (!dragging) {
                            dragging = true;
                            notifyDragging(true);
                        }
                        pinchStartDist = pointerDist(e);
                        pinchStartWidthDp = Math.round(params.width / density());
                        pinchCenterX = params.x + params.width / 2;
                        pinchCenterY = params.y + params.height / 2;
                    }
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (mode != MODE_NATIVE) break;
                    if (pinching && e.getPointerCount() >= 2) {
                        float d = pointerDist(e);
                        if (pinchStartDist > 0) {
                            int newDp = clamp(
                                    Math.round(pinchStartWidthDp * d / pinchStartDist),
                                    MIN_W_DP, MAX_W_DP);
                            params.width = dp(newDp);
                            params.height = Math.round(dp(newDp) * ASPECT);
                            params.x = pinchCenterX - params.width / 2;
                            params.y = pinchCenterY - params.height / 2;
                            clampPosition();
                            applyParams();
                            saveWindowStateThrottled();
                        }
                        return true;
                    }
                    int idx = e.findPointerIndex(activeId);
                    if (idx < 0) return true;
                    float dx = rawX(e, idx) - downRawX;
                    float dy = rawY(e, idx) - downRawY;
                    if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                        dragging = true;
                        notifyDragging(true);
                    }
                    if (dragging) {
                        // 绝对定位：窗口位置 = 按下时位置 + 手指屏幕位移
                        params.x = downWinX + Math.round(dx);
                        params.y = downWinY + Math.round(dy);
                        clampPosition();
                        applyParams();
                        saveWindowStateThrottled();
                    }
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    if (mode != MODE_NATIVE) break;
                    if (pinching) {
                        pinching = false;
                        // 剩下的手指重新锚定，避免窗口跳变；dragging 保持到全部松开
                        int remain = e.getActionIndex() == 0 ? 1 : 0;
                        if (e.getPointerCount() > remain) {
                            activeId = e.getPointerId(remain);
                            downRawX = rawX(e, remain);
                            downRawY = rawY(e, remain);
                            downWinX = params.x;
                            downWinY = params.y;
                        }
                        saveWindowState();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    if (mode != MODE_NATIVE) break;
                    boolean wasDragging = dragging;
                    long dt = System.currentTimeMillis() - downTime;
                    mode = MODE_NONE;
                    activeId = -1;
                    dragging = false;
                    pinching = false;
                    if (wasDragging) {
                        notifyDragging(false);
                        saveWindowState();
                    } else if (dt < 450) {
                        float nx = getWidth() > 0 ? e.getX() / getWidth() * 2f - 1f : 0f;
                        float ny = getHeight() > 0 ? e.getY() / getHeight() * 2f - 1f : 0f;
                        evaluateJavascript("window.__petTap&&__petTap("
                                + nx + "," + ny + ")", null);
                    }
                    return true;
                }
                case MotionEvent.ACTION_CANCEL: {
                    if (mode != MODE_NATIVE) break;
                    if (dragging) notifyDragging(false);
                    mode = MODE_NONE;
                    activeId = -1;
                    dragging = false;
                    pinching = false;
                    saveWindowState();
                    return true;
                }
                default:
                    break;
            }
            return super.dispatchTouchEvent(e);
        }

        private float pointerDist(MotionEvent e) {
            float dx = e.getX(0) - e.getX(1);
            float dy = e.getY(0) - e.getY(1);
            return (float) Math.hypot(dx, dy);
        }
    }

    // ---------- JS 桥 ----------

    private class Bridge {
        @JavascriptInterface
        public void scaleBy(final float factor) {
            mainHandler.post(() -> {
                if (params == null || factor <= 0 || panelOpen) return;
                int curDp = Math.round(params.width / density());
                int newDp = clamp(Math.round(curDp * factor), MIN_W_DP, MAX_W_DP);
                if (newDp == curDp) return;
                params.width = dp(newDp);
                params.height = Math.round(dp(newDp) * ASPECT);
                clampPosition();
                applyParams();
                saveWindowState();
            });
        }

        @JavascriptInterface
        public void close() {
            mainHandler.post(() -> stopSelf());
        }

        @JavascriptInterface
        public void saveState(int outfit, boolean half) {
            prefs.edit().putInt("outfit", outfit).putBoolean("half", half).apply();
        }

        @JavascriptInterface
        public void saveModelId(String modelId) {
            prefs.edit().putString("modelId", modelId == null ? "" : modelId).apply();
        }

        @JavascriptInterface
        public String getState() {
            int outfit = prefs.getInt("outfit", 0);
            boolean half = prefs.getBoolean("half", false);
            String modelId = prefs.getString("modelId", "");
            try {
                return new JSONObject()
                        .put("outfit", outfit).put("half", half).put("modelId", modelId)
                        .toString();
            } catch (Exception e) {
                return "{\"outfit\":0,\"half\":false}";
            }
        }

        // ---- AI 配置 / 对话记忆 / 人设：只存 SharedPreferences ----
        @JavascriptInterface
        public String getConfig() { return prefs.getString("ai_config", ""); }

        @JavascriptInterface
        public void saveConfig(String json) {
            prefs.edit().putString("ai_config", json == null ? "" : json).apply();
        }

        @JavascriptInterface
        public String getHistory() { return prefs.getString("ai_history", ""); }

        @JavascriptInterface
        public void saveHistory(String json) {
            prefs.edit().putString("ai_history", json == null ? "" : json).apply();
        }

        // ---- 模型管理 ----
        @JavascriptInterface
        public String listModels() { return ModelStore.listJson(PetService.this); }

        @JavascriptInterface
        public boolean deleteModel(String id) { return ModelStore.delete(PetService.this, id); }

        @JavascriptInterface
        public void importModel() {
            mainHandler.post(() -> {
                Intent intent = new Intent(PetService.this, MainActivity.class);
                intent.putExtra("importModel", true);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            });
        }

        // ---- 面板展开：临时放大窗口并获得焦点（输入法）----
        @JavascriptInterface
        public void setPanelOpen(final boolean open) {
            mainHandler.post(() -> {
                if (params == null || open == panelOpen) return;
                DisplayMetrics dm = getResources().getDisplayMetrics();
                if (open) {
                    normalWidth = params.width;
                    normalHeight = params.height;
                    normalX = params.x;
                    normalY = params.y;
                    params.width = Math.min(dm.widthPixels - dp(12), dp(350));
                    params.height = Math.min((int) (dm.heightPixels * 0.66f), dp(560));
                    params.flags &= ~LayoutParams.FLAG_NOT_FOCUSABLE;
                    params.softInputMode = LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
                    panelOpen = true;
                    clampPosition();
                } else {
                    params.width = normalWidth;
                    params.height = normalHeight;
                    params.x = normalX;
                    params.y = normalY;
                    params.flags |= LayoutParams.FLAG_NOT_FOCUSABLE;
                    panelOpen = false;
                    clampPosition();
                }
                applyParams();
            });
        }

        // ---- TTS 朗读 ----
        @JavascriptInterface
        public void speak(final String text) {
            if (text == null || text.isEmpty()) return;
            mainHandler.post(() -> {
                if (tts == null) {
                    tts = new TextToSpeech(PetService.this, status -> {
                        ttsReady = status == TextToSpeech.SUCCESS;
                        if (ttsReady) {
                            tts.setLanguage(Locale.CHINA);
                            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aipet");
                        }
                    });
                } else if (ttsReady) {
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "aipet");
                }
            });
        }

        // ---- AI 请求原生代理（绕 WebView CORS；Key 只发往用户填的接口）----
        @JavascriptInterface
        public void aiChat(final String url, final String apiKey,
                           final String bodyJson, final String cbId) {
            new Thread(() -> {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(120000);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setRequestProperty("Authorization", "Bearer " + apiKey);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(bodyJson.getBytes(StandardCharsets.UTF_8));
                    }
                    int code = conn.getResponseCode();
                    InputStream in = code >= 200 && code < 300
                            ? conn.getInputStream() : conn.getErrorStream();
                    String ctype = conn.getContentType() == null ? "" : conn.getContentType();
                    if (code < 200 || code >= 300) {
                        String err = readAll(in);
                        jsCallback(cbId, "error", "HTTP " + code + " " + err.substring(0, Math.min(160, err.length())));
                        return;
                    }
                    if (ctype.contains("application/json")) {
                        jsCallback(cbId, "json", readAll(in));
                        return;
                    }
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            line = line.trim();
                            if (!line.startsWith("data:")) continue;
                            String data = line.substring(5).trim();
                            if (data.equals("[DONE]")) break;
                            jsCallback(cbId, "line", data);
                        }
                    }
                    jsCallback(cbId, "done", "");
                } catch (Exception e) {
                    jsCallback(cbId, "error", e.getMessage() != null ? e.getMessage() : String.valueOf(e));
                } finally {
                    if (conn != null) conn.disconnect();
                }
            }).start();
        }

        private String readAll(InputStream in) throws IOException {
            if (in == null) return "";
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                char[] buf = new char[4096];
                int n;
                while ((n = reader.read(buf)) > 0) sb.append(buf, 0, n);
            }
            return sb.toString();
        }

        private void jsCallback(final String cbId, final String method, final String arg) {
            mainHandler.post(() -> {
                if (webView == null) return;
                webView.evaluateJavascript(
                        "window.__aiCallbacks&&__aiCallbacks[" + JSONObject.quote(cbId) + "]&&"
                                + "__aiCallbacks[" + JSONObject.quote(cbId) + "]." + method
                                + "(" + JSONObject.quote(arg) + ")", null);
            });
        }
    }

    private void clampPosition() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int keep = dp(48); // 至少留 48dp 在屏幕内，保证能拖回来
        params.x = clamp(params.x, -(params.width - keep), dm.widthPixels - keep);
        params.y = clamp(params.y, 0, dm.heightPixels - keep);
    }

    // ---------- assets 映射到 https://arachne.local/ ----------

    private class AssetWebViewClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            android.net.Uri uri = request.getUrl();
            if (uri == null || !"arachne.local".equals(uri.getHost())) {
                return null;
            }
            String path = uri.getPath();
            if (path == null || path.equals("/")) path = "/index.html";
            String assetPath = path.startsWith("/") ? path.substring(1) : path;
            try {
                if (assetPath.startsWith("user-models/")) {
                    File f = new File(getFilesDir(), assetPath);
                    String canonical = f.getCanonicalPath();
                    String base = new File(getFilesDir(), "user-models").getCanonicalPath();
                    if (!canonical.startsWith(base) || !f.exists()) {
                        return new WebResourceResponse("text/plain", "UTF-8",
                                new java.io.ByteArrayInputStream(new byte[0]));
                    }
                    return new WebResourceResponse(mimeOf(assetPath), "UTF-8",
                            new FileInputStream(f));
                }
                InputStream in = getAssets().open(assetPath);
                return new WebResourceResponse(mimeOf(assetPath), "UTF-8", in);
            } catch (IOException e) {
                return new WebResourceResponse("text/plain", "UTF-8",
                        new java.io.ByteArrayInputStream(new byte[0]));
            }
        }

        private String mimeOf(String path) {
            String p = path.toLowerCase();
            if (p.endsWith(".html")) return "text/html";
            if (p.endsWith(".js")) return "text/javascript";
            if (p.endsWith(".json")) return "application/json";
            if (p.endsWith(".png")) return "image/png";
            if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
            if (p.endsWith(".css")) return "text/css";
            return "application/octet-stream"; // .moc3 等
        }
    }
}
