package fr.macgiver.partitionlumineuse;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.HashMap;
import java.util.concurrent.locks.LockSupport;

/**
 * Partition lumineuse : l'interface (analyse, éditeur, réglages) tourne en HTML/JS
 * dans une WebView ; le flash est piloté ici, en natif, par un fil d'exécution
 * dédié qui suit la position de la musique transmise par la page.
 */
public class MainActivity extends Activity {
    private static final String HOST = "app.local";
    private WebView wv;
    private ValueCallback<Uri[]> fileCb;
    private final Torch torch = new Torch();
    private final Player player = new Player();
    private volatile boolean sessionActive = false;
    private volatile boolean volumeStop = true;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        torch.init(this);
        wv = new WebView(this);
        wv.setBackgroundColor(0xFF0E0E13);
        setContentView(wv);

        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String p = u.getPath();
                if (p == null || p.equals("/")) p = "/index.html";
                try {
                    InputStream in = getAssets().open("www" + p);
                    return new WebResourceResponse(mime(p), "utf-8", in);
                } catch (Exception e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", new HashMap<String, String>(), null);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });

        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(p.createIntent(), 1);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });

        wv.addJavascriptInterface(new Bridge(), "Android");
        wv.loadUrl("https://" + HOST + "/index.html");
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1 && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    /* ---------- Séance ---------- */

    private void enterSession(boolean screen) {
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (screen) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.screenBrightness = 1f;
            w.setAttributes(lp);
        }
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void exitSession() {
        Window w = getWindow();
        w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        w.setAttributes(lp);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    /** Arrêt décidé côté Android (touches de volume, retour, mise en veille). */
    private void stopFromNative() {
        sessionActive = false;
        player.stop();
        exitSession();
        if (wv != null) wv.evaluateJavascript("window.app&&window.app.stop(true)", null);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int c = e.getKeyCode();
        if (sessionActive && volumeStop && (c == KeyEvent.KEYCODE_VOLUME_UP || c == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) stopFromNative();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onBackPressed() {
        if (sessionActive) { stopFromNative(); return; }
        wv.evaluateJavascript("window.app?window.app.back():false", v -> {
            if (!"true".equals(v)) finish();
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sessionActive) stopFromNative();
    }

    @Override
    protected void onDestroy() {
        player.stop();
        torch.set(false, 0);
        super.onDestroy();
    }

    /* ---------- Test de vitesse ---------- */

    private static void waitUntil(long target) {
        long r;
        while ((r = target - System.nanoTime()) > 0) LockSupport.parkNanos(r);
    }

    private static void sleepMs(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private void runSpeedTest() {
        int[] steps = {5, 10, 15, 20, 25, 30, 40, 50, 60};
        JSONArray out = new JSONArray();
        try {
            for (int hz : steps) {
                double per = 1.0 / hz;
                long st = System.nanoTime();
                long dur = 1_500_000_000L;
                int cyc = 0;
                while (System.nanoTime() - st < dur) {
                    long on = st + (long) (cyc * per * 1e9);
                    waitUntil(on);
                    torch.set(true, 1);
                    waitUntil(on + (long) (per * 0.5e9));
                    torch.set(false, 0);
                    cyc++;
                }
                double got = cyc / ((System.nanoTime() - st) / 1e9);
                JSONObject o = new JSONObject();
                o.put("hz", hz);
                o.put("got", Math.round(got * 10) / 10.0);
                out.put(o);
                sleepMs(400);
            }
        } catch (Exception ignored) { }
        torch.set(false, 0);
        final String js = "window.onSpeedTest&&window.onSpeedTest(" + out + ")";
        runOnUiThread(() -> wv.evaluateJavascript(js, null));
    }

    /* ---------- Pont avec la page ---------- */

    class Bridge {
        @JavascriptInterface public boolean hasTorch() { return torch.ok(); }

        @JavascriptInterface public int torchLevels() { return torch.maxLevel; }

        @JavascriptInterface
        public void sessionStart(String evJson, double offset, boolean volStop, boolean screen) {
            try {
                JSONArray a = new JSONArray(evJson);
                int n = a.length();
                double[] t = new double[n], d = new double[n], in = new double[n];
                for (int k = 0; k < n; k++) {
                    JSONArray e = a.getJSONArray(k);
                    t[k] = e.getDouble(0);
                    d[k] = e.getDouble(1);
                    in[k] = e.getDouble(2);
                }
                volumeStop = volStop;
                sessionActive = true;
                if (!screen) player.start(t, d, in, offset);
                runOnUiThread(() -> enterSession(screen));
            } catch (Exception ignored) { }
        }

        @JavascriptInterface public void sync(double t) { player.sync(t); }

        @JavascriptInterface
        public void sessionStop() {
            sessionActive = false;
            player.stop();
            runOnUiThread(MainActivity.this::exitSession);
        }

        @JavascriptInterface
        public void blink() {
            new Thread(() -> {
                for (int k = 0; k < 3; k++) {
                    torch.set(true, 1); sleepMs(180);
                    torch.set(false, 0); sleepMs(320);
                }
            }).start();
        }

        @JavascriptInterface
        public void speedTest() { new Thread(MainActivity.this::runSpeedTest).start(); }

        @JavascriptInterface
        public void share(String name, String text) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, name);
            i.putExtra(Intent.EXTRA_TEXT, text);
            runOnUiThread(() -> {
                try { startActivity(Intent.createChooser(i, "Partager la partition")); } catch (Exception ignored) { }
            });
        }
    }

    /* ---------- Lecture de la partition sur le flash ---------- */

    class Player implements Runnable {
        private volatile double[] t = new double[0], d = new double[0], in = new double[0];
        private volatile double syncT = 0, offset = 0;
        private volatile long syncNs = 0;
        private volatile boolean run = false;
        private Thread th;

        synchronized void start(double[] t, double[] d, double[] in, double off) {
            stop();
            this.t = t; this.d = d; this.in = in; offset = off;
            syncT = 0; syncNs = System.nanoTime();
            run = true;
            th = new Thread(this, "flash");
            th.setPriority(Thread.MAX_PRIORITY);
            th.start();
        }

        void sync(double v) { syncT = v; syncNs = System.nanoTime(); }

        synchronized void stop() {
            run = false;
            if (th != null) {
                try { th.join(300); } catch (InterruptedException ignored) { }
                th = null;
            }
            torch.set(false, 0);
        }

        private int find(double[] T, double now) {
            int lo = 0, hi = T.length - 1, r = -1;
            while (lo <= hi) {
                int m = (lo + hi) >>> 1;
                if (T[m] <= now) { r = m; lo = m + 1; } else hi = m - 1;
            }
            return r;
        }

        @Override
        public void run() {
            while (run) {
                double[] T = t, D = d, I = in;
                double now = syncT + (System.nanoTime() - syncNs) / 1e9 + offset;
                int k = find(T, now);
                boolean on = k >= 0 && now < T[k] + D[k];
                torch.set(on, on ? I[k] : 0);
                double edge = on ? T[k] + D[k] : (k + 1 < T.length ? T[k + 1] : now + 0.05);
                long w = (long) Math.min((edge - now) * 1e9, 10_000_000L);
                LockSupport.parkNanos(Math.max(w, 100_000L));
            }
            torch.set(false, 0);
        }
    }

    /* ---------- Accès au flash ---------- */

    static class Torch {
        private CameraManager cm;
        private String id;
        int maxLevel = 1;
        private boolean state = false;
        private int level = -1;

        void init(Context c) {
            try {
                cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
                for (String i : cm.getCameraIdList()) {
                    CameraCharacteristics ch = cm.getCameraCharacteristics(i);
                    Boolean f = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                    if (f != null && f) {
                        if (id == null || (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK)) id = i;
                    }
                }
                if (id != null && Build.VERSION.SDK_INT >= 33) {
                    Integer m = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL);
                    if (m != null && m > 1) maxLevel = m;
                }
            } catch (Exception e) {
                id = null;
            }
        }

        boolean ok() { return id != null; }

        synchronized void set(boolean on, double i) {
            if (id == null) return;
            try {
                if (!on) {
                    if (state) { cm.setTorchMode(id, false); state = false; level = -1; }
                    return;
                }
                if (maxLevel > 1 && Build.VERSION.SDK_INT >= 33) {
                    int l = Math.max(1, (int) Math.round(i * maxLevel));
                    if (!state || l != level) { cm.turnOnTorchWithStrengthLevel(id, l); level = l; state = true; }
                } else if (!state) {
                    cm.setTorchMode(id, true);
                    state = true;
                }
            } catch (Exception ignored) { }
        }
    }
}
