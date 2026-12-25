package np.com.rabbitsolutions.anka;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ANKA for Android: the ANKA web app, bundled inside the APK so it works with no internet.
 * The page is served from https://appassets.androidplatform.net/assets/www/ (a secure origin,
 * so camera, WebRTC and saved data all behave as on the website). anka-native.js connects the
 * page's file saving, sharing, voice, vibration, screen-on and full screen to Android.
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final int BG = Color.parseColor("#05060A");
    private static final int REQ_FILE = 11;
    private static final int REQ_MEDIA = 12;
    private static final int REQ_STORAGE = 13;

    private WebView web;
    private FrameLayout root;
    private WebViewAssetLoader assets;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingMedia;
    private TextToSpeech tts;
    private volatile boolean ttsReady;
    private boolean fullscreen;
    private boolean lightBars;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // Keep the app clear of the status bar, camera cutout, navigation bar and keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            if (fullscreen) {
                v.setPadding(0, 0, 0, 0);
            } else {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                        | WindowInsetsCompat.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            }
            return WindowInsetsCompat.CONSUMED;
        });
        applyBars();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " ANKA-Android/" + versionName());
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, false);
        }

        assets = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return assets.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                openExternal(u.toString());
                return true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail d) {
                // The page crashed or was stopped to free memory. Saved matches are safe on the
                // phone, so start the page again.
                recreate();
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                ui.post(() -> handleMedia(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingMedia == request) pendingMedia = null;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                return chooseFile(cb, params);
            }
        });

        web.addJavascriptInterface(new Bridge(), "AnkaNative");

        tts = new TextToSpeech(this, status -> ttsReady = status == TextToSpeech.SUCCESS);

        if (saved == null || web.restoreState(saved) == null) web.loadUrl(START);
    }

    // ---------- back button ----------

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(function(){try{return !!(window.__ankaBack&&window.__ankaBack())}catch(e){return false}})()",
                v -> { if (!"true".equals(v)) moveTaskToBack(true); });
    }

    // ---------- camera ----------

    private void handleMedia(PermissionRequest r) {
        List<String> allowed = new ArrayList<>();
        List<String> need = new ArrayList<>();
        for (String res : r.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) {
                allowed.add(res);
                if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    need.add(Manifest.permission.CAMERA);
                }
            }
        }
        if (allowed.isEmpty()) { r.deny(); return; }
        if (need.isEmpty()) { r.grant(allowed.toArray(new String[0])); return; }
        if (pendingMedia != null) pendingMedia.deny();
        pendingMedia = r;
        requestPermissions(need.toArray(new String[0]), REQ_MEDIA);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_MEDIA && pendingMedia != null) {
            PermissionRequest r = pendingMedia;
            pendingMedia = null;
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            } else {
                r.deny();
                toast("Camera is off for ANKA. You can allow it in Settings › Apps › ANKA.");
            }
        }
    }

    // ---------- picking a file to import ----------

    private boolean chooseFile(ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = cb;
        boolean images = true;
        boolean any = false;
        for (String t : params.getAcceptTypes()) {
            for (String one : t.split(",")) {
                one = one.trim();
                if (one.isEmpty()) continue;
                any = true;
                if (!one.startsWith("image/")) images = false;
            }
        }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        // Backup and fixture files are often labelled oddly by phones, so show every file for those.
        i.setType(any && images ? "image/*" : "*/*");
        if (params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        try {
            startActivityForResult(Intent.createChooser(i, images && any ? "Choose a picture" : "Choose a file"), REQ_FILE);
            return true;
        } catch (ActivityNotFoundException e) {
            fileCallback = null;
            toast("No file app found on this phone");
            return false;
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_FILE || fileCallback == null) return;
        Uri[] out = null;
        if (result == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                out = new Uri[clip.getItemCount()];
                for (int k = 0; k < clip.getItemCount(); k++) out[k] = clip.getItemAt(k).getUri();
            } else if (data.getData() != null) {
                out = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(out);
        fileCallback = null;
    }

    // ---------- helpers ----------

    private void openExternal(String url) {
        try {
            Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            if ("intent".equals(Uri.parse(url).getScheme())) {
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
                i.setSelector(null);
            } else {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            startActivity(i);
        } catch (Exception e) {
            toast("No app found to open this link");
        }
    }

    private void toast(String msg) {
        ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1";
        }
    }

    private void applyBars() {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setAppearanceLightStatusBars(lightBars);
        c.setAppearanceLightNavigationBars(lightBars);
        if (fullscreen) {
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            c.show(WindowInsetsCompat.Type.systemBars());
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = fullscreen
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
            getWindow().setAttributes(lp);
        }
        ViewCompat.requestApplyInsets(root);
    }

    private static String safeName(String name) {
        String n = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (n.isEmpty()) n = "anka-file";
        if (n.length() > 120) n = n.substring(n.length() - 120);
        return n;
    }

    private File writeShared(String name, byte[] bytes) throws Exception {
        File dir = new File(getCacheDir(), "shared");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("no folder");
        File f = new File(dir, safeName(name));
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(bytes); }
        return f;
    }

    private void shareUris(ArrayList<Uri> uris, String mime, String title, String text) {
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            i.setClipData(ClipData.newRawUri("", uris.get(0)));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(mime == null || mime.isEmpty() ? "*/*" : mime);
        if (title != null && !title.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, title);
        if (text != null && !text.isEmpty()) i.putExtra(Intent.EXTRA_TEXT, text);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(i, title == null || title.isEmpty() ? "Share" : title);
        ui.post(() -> {
            try { startActivity(chooser); } catch (Exception e) { toast("No app found to share with"); }
        });
    }

    /** Save into the phone's Downloads, in an ANKA folder. Returns true when saved. */
    private boolean saveToDownloads(String name, String mime, byte[] bytes) {
        name = safeName(name);
        if (mime == null || mime.isEmpty()) mime = "application/octet-stream";
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver cr = getContentResolver();
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ANKA");
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                try (OutputStream o = cr.openOutputStream(uri)) {
                    if (o == null) return false;
                    o.write(bytes);
                }
                return true;
            }
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                ui.post(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE));
                return false;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ANKA");
            if (!dir.exists() && !dir.mkdirs()) return false;
            File f = new File(dir, name);
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(bytes); }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        if (web != null) {
            root.removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }

    // ---------- what the page can ask Android to do ----------

    private class Bridge {

        @JavascriptInterface
        public String saveFile(String name, String mime, String b64) {
            try {
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                if (saveToDownloads(name, mime, bytes)) {
                    toast("Saved in Downloads › ANKA");
                    return "saved";
                }
                // Could not save (older phone without storage access): offer the share sheet instead.
                File f = writeShared(name, bytes);
                ArrayList<Uri> one = new ArrayList<>();
                one.add(FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", f));
                shareUris(one, mime, safeName(name), null);
                return "shared";
            } catch (Exception e) {
                toast("Could not save the file");
                return "error";
            }
        }

        @JavascriptInterface
        public String shareFiles(String json) {
            try {
                JSONObject o = new JSONObject(json);
                JSONArray files = o.getJSONArray("files");
                ArrayList<Uri> uris = new ArrayList<>();
                String mime = null;
                for (int k = 0; k < files.length(); k++) {
                    JSONObject f = files.getJSONObject(k);
                    String m = f.optString("mime", "application/octet-stream");
                    mime = mime == null ? m : (mime.equals(m) ? mime : "*/*");
                    File out = writeShared(f.optString("name", "anka-file"), Base64.decode(f.getString("data"), Base64.DEFAULT));
                    uris.add(FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".files", out));
                }
                if (uris.isEmpty()) return "error";
                shareUris(uris, mime, o.optString("title", ""), o.optString("text", ""));
                return "ok";
            } catch (Exception e) {
                toast("Could not share the file");
                return "error";
            }
        }

        @JavascriptInterface
        public void shareText(String text, String title) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
            if (title != null && !title.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, title);
            Intent chooser = Intent.createChooser(i, "Share");
            ui.post(() -> {
                try { startActivity(chooser); } catch (Exception e) { toast("No app found to share with"); }
            });
        }

        @JavascriptInterface
        public void copyText(String text) {
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ANKA", text == null ? "" : text));
            });
        }

        @JavascriptInterface
        public String readText() {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null) return "";
                CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                return t == null ? "" : t.toString();
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void speak(String text, String lang, float rate, float pitch) {
            if (!ttsReady || tts == null || text == null || text.isEmpty()) return;
            try {
                Locale loc = lang == null || lang.isEmpty() ? new Locale("en", "IN") : Locale.forLanguageTag(lang);
                int ok = tts.setLanguage(loc);
                if (ok == TextToSpeech.LANG_MISSING_DATA || ok == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.ENGLISH);
                tts.setSpeechRate(rate > 0 ? rate : 1f);
                tts.setPitch(pitch > 0 ? pitch : 1f);
                tts.speak(text, TextToSpeech.QUEUE_ADD, null, "anka" + System.nanoTime());
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void stopSpeaking() {
            try { if (tts != null) tts.stop(); } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public boolean isSpeaking() {
            try { return tts != null && tts.isSpeaking(); } catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public void vibrate(String patternJson) {
            try {
                Vibrator vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                if (vib == null || !vib.hasVibrator()) return;
                JSONArray a = new JSONArray(patternJson);
                long total = 0;
                long[] p = new long[a.length() + 1];
                p[0] = 0;
                for (int k = 0; k < a.length(); k++) { p[k + 1] = Math.max(0, a.optLong(k, 0)); total += p[k + 1]; }
                if (total <= 0) { vib.cancel(); return; }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    if (a.length() == 1) vib.vibrate(VibrationEffect.createOneShot(p[1], VibrationEffect.DEFAULT_AMPLITUDE));
                    else vib.vibrate(VibrationEffect.createWaveform(p, -1));
                } else {
                    if (a.length() == 1) vib.vibrate(p[1]); else vib.vibrate(p, -1);
                }
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void keepAwake(boolean on) {
            ui.post(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void setFullscreen(boolean on) {
            ui.post(() -> {
                fullscreen = on;
                setRequestedOrientation(on ? ActivityInfo.SCREEN_ORIENTATION_FULL_USER : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                applyBars();
            });
        }

        @JavascriptInterface
        public void setOrientation(String o) {
            ui.post(() -> {
                String v = o == null ? "" : o;
                int r;
                if (v.startsWith("landscape")) r = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
                else if (v.startsWith("portrait") || v.equals("natural")) r = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                else if (v.equals("any")) r = ActivityInfo.SCREEN_ORIENTATION_FULL_USER;
                else r = fullscreen ? ActivityInfo.SCREEN_ORIENTATION_FULL_USER : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                setRequestedOrientation(r);
            });
        }

        @JavascriptInterface
        public void setBars(boolean light) {
            ui.post(() -> { lightBars = light; applyBars(); });
        }

        @JavascriptInterface
        public void setBackground(String css) {
            ui.post(() -> {
                try {
                    int c = Color.parseColor(css);
                    root.setBackgroundColor(c);
                    getWindow().getDecorView().setBackgroundColor(c);
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public void openExternal(String url) {
            ui.post(() -> MainActivity.this.openExternal(url));
        }

        @JavascriptInterface
        public String appVersion() {
            return versionName();
        }
    }
}
