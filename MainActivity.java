package com.netspeed.app;
import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.content.SharedPreferences;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import androidx.core.content.FileProvider;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import android.os.Build;
import android.os.Environment;
import android.util.Base64;
import java.io.OutputStream;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.WindowManager;
import android.provider.Settings;
import android.webkit.*;
import android.widget.Toast;
import androidx.webkit.WebViewAssetLoader;
import com.google.android.gms.auth.api.signin.*;
import com.google.android.gms.common.api.ApiException;
import org.json.JSONObject;

public class MainActivity extends Activity {
    static final String HOST = "appassets.androidplatform.net";
    private WebView web;
    private ValueCallback<Uri[]> files;
    private MediaPlayer tone;
    private boolean pageOk, fromHead, skipResume;
    private Uri camUri, saveUri;
    private OutputStream saveOut;
    private boolean resumed;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private File override() { return new File(new File(getFilesDir(), "web"), "index.html"); }
    private void stopNative() { if (tone != null) { try { tone.release(); } catch (Exception ignored) {} tone = null; } }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // always protected, so the recent-apps picture of the chat is blank (screenshots inside the app are blocked too)
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);   // no chat picture in the recent-apps list
        try { File[] old = new File(getCacheDir(), "photos").listFiles(); if (old != null) for (File x : old) x.delete(); } catch (Exception ignored) {}
        try {   // a freshly installed APK always starts from its own built-in site files
            long lut = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            SharedPreferences sp = getSharedPreferences("app", 0);
            if (sp.getLong("lut", 0) != lut) { override().delete(); sp.edit().putLong("lut", lut).apply(); }
        } catch (Exception ignored) {}
        web = new WebView(this);
        web.setBackgroundColor(0xFFF3F7FF);   // opaque until the chat panel needs to be see-through
        web.setFitsSystemWindows(true);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);   // phone font size must not break the layout
        s.setMediaPlaybackRequiresUserGesture(false);
        final WebViewAssetLoader.AssetsPathHandler assets = new WebViewAssetLoader.AssetsPathHandler(this);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", path -> {
                File f = override();
                if (path.equals("index.html") && f.isFile()) {
                    try { return new WebResourceResponse("text/html", "utf-8", new FileInputStream(f)); } catch (Exception ignored) {}
                }
                return assets.handle(path);
            }).build();
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                pageOk = false;
                h.postDelayed(() -> {   // an updated page that never started is thrown away
                    if (!pageOk && override().isFile()) { override().delete(); web.reload(); }
                }, 20000);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) { r.grant(r.getResources()); }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (files != null) files.onReceiveValue(null);
                files = cb;
                skipResume = true;   // coming back from the file picker or camera must not close the chat panel
                if (p.isCaptureEnabled()) {   // the camera button: take a photo with the phone's camera app
                    try {
                        File d = new File(getCacheDir(), "photos"); d.mkdirs();
                        camUri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fp", new File(d, "photo_" + System.currentTimeMillis() + ".jpg"));
                        startActivityForResult(new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, camUri)
                            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION), 4);
                        return true;
                    } catch (Exception ignored) {}   // no camera app: fall back to the normal picker
                }
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(i, 2);
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 3);
        web.loadUrl("https://" + HOST + "/assets/index.html");
    }

    private void js(String code) { web.evaluateJavascript(code, null); }

    private GoogleSignInClient google() {
        return GoogleSignIn.getClient(this, new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(R.string.web_client_id)).requestEmail().build());
    }

    class Bridge {
        @JavascriptInterface public void signIn() {
            // sign out first so the account picker always appears
            runOnUiThread(() -> google().signOut().addOnCompleteListener(t -> startActivityForResult(google().getSignInIntent(), 1)));
        }
        @JavascriptInterface public void signOut() { runOnUiThread(() -> google().signOut()); }
        @JavascriptInterface public void showHead() {
            runOnUiThread(() -> {
                if (!Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "Allow 'Display over other apps', then tap the chat head button again", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                    js("window.onHeadFull()");
                    return;
                }
                // dropping the head on the X: lock the chat (and leave the app if it is on screen)
                HeadService.closeCb = () -> { js("window.onHeadClose()"); if (resumed) moveTaskToBack(true); };
                startForegroundService(new Intent(MainActivity.this, HeadService.class));
                moveTaskToBack(true);
            });
        }
        @JavascriptInterface public void vibrate(String csv) {
            String[] a = csv.split(",");
            long[] t = new long[a.length];
            for (int i = 0; i < a.length; i++) t[i] = Long.parseLong(a[i].trim());
            getSystemService(android.os.Vibrator.class).vibrate(android.os.VibrationEffect.createWaveform(t, -1));
        }
        @JavascriptInterface public boolean toneOk() { return true; }
        @JavascriptInterface public boolean playTone(String id, boolean loop) {
            try (AssetFileDescriptor t = getAssets().openFd("tones/" + id + ".mp3")) { } catch (Exception e) { return false; }   // file missing: the page falls back
            runOnUiThread(() -> {
                stopNative();
                try (AssetFileDescriptor fd = getAssets().openFd("tones/" + id + ".mp3")) {
                    MediaPlayer m = new MediaPlayer();
                    m.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(loop ? AudioAttributes.USAGE_NOTIFICATION_RINGTONE : AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                    m.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                    m.setLooping(loop);
                    m.setOnPreparedListener(MediaPlayer::start);
                    m.setOnCompletionListener(x -> { x.release(); if (tone == x) tone = null; });
                    m.setOnErrorListener((x, a, b) -> { x.release(); if (tone == x) tone = null; return true; });
                    tone = m;
                    m.prepareAsync();
                } catch (Exception ignored) {}
            });
            return true;
        }
        @JavascriptInterface public void stopTone() { runOnUiThread(MainActivity.this::stopNative); }
        @JavascriptInterface public void pageOk() { pageOk = true; }
        @JavascriptInterface public int appVersion() {
            try { return (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; }
        }
        @JavascriptInterface public void installApk(String url) {
            if (!url.startsWith("https://github.com/pubwkon978-ux/netspeed/releases/download/")) return;
            runOnUiThread(() -> {
                if (!getPackageManager().canRequestPackageInstalls()) {
                    Toast.makeText(MainActivity.this, "Allow installs from this app, then tap the update button again", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                    return;
                }
                Toast.makeText(MainActivity.this, "Downloading the update...", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    try {
                        File d = new File(getCacheDir(), "update"); d.mkdirs();
                        File f = new File(d, "NetSpeed.apk");
                        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                        c.setConnectTimeout(15000); c.setReadTimeout(30000);
                        try (InputStream in = c.getInputStream(); FileOutputStream o = new FileOutputStream(f)) {
                            byte[] buf = new byte[16384]; int n;
                            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                        }
                        Uri u = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fp", f);
                        startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, "Download failed. Try again.", Toast.LENGTH_LONG).show());
                    }
                }).start();
            });
        }
        // save a received photo / video / file into the phone's gallery or Downloads (Android 10 and newer)
        @JavascriptInterface public synchronized boolean beginSave(String name, String mime) {
            try {
                if (Build.VERSION.SDK_INT < 29) return false;
                String m = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
                Uri coll; String dir;
                if (m.startsWith("image/")) { coll = MediaStore.Images.Media.EXTERNAL_CONTENT_URI; dir = Environment.DIRECTORY_PICTURES; }
                else if (m.startsWith("video/")) { coll = MediaStore.Video.Media.EXTERNAL_CONTENT_URI; dir = Environment.DIRECTORY_MOVIES; }
                else { coll = MediaStore.Downloads.EXTERNAL_CONTENT_URI; dir = Environment.DIRECTORY_DOWNLOADS; }
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, m);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir + "/NetSpeed");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                saveUri = getContentResolver().insert(coll, v);
                saveOut = saveUri == null ? null : getContentResolver().openOutputStream(saveUri);
                return saveOut != null;
            } catch (Exception e) { saveOut = null; return false; }
        }
        @JavascriptInterface public synchronized boolean saveChunk(String b64) {
            try { saveOut.write(Base64.decode(b64, Base64.DEFAULT)); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public synchronized void endSave(boolean ok) {
            try { if (saveOut != null) saveOut.close(); } catch (Exception ignored) {}
            try {
                if (saveUri != null) {
                    if (ok) { ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.IS_PENDING, 0); getContentResolver().update(saveUri, v, null, null); }
                    else getContentResolver().delete(saveUri, null, null);
                }
            } catch (Exception ignored) {}
            saveOut = null; saveUri = null;
        }
        @JavascriptInterface public boolean saveUpdate(String html) {
            try {
                File d = new File(getFilesDir(), "web"); d.mkdirs();
                File t = new File(d, "index.tmp");
                try (FileOutputStream o = new FileOutputStream(t)) { o.write(html.getBytes("UTF-8")); }
                return t.renameTo(override());
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void setPanel(boolean on) { runOnUiThread(() -> web.setBackgroundColor(on ? 0 : 0xFFF3F7FF)); }
        @JavascriptInterface public void closePanel() { runOnUiThread(() -> moveTaskToBack(true)); }
        @JavascriptInterface public void updateHead(int n) { HeadService.setCount(n); }
        @JavascriptInterface public void hideHead() { stopService(new Intent(MainActivity.this, HeadService.class)); }
        @JavascriptInterface public void openApp() { startActivity(new Intent(MainActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("close", false)) { js("window.onHeadClose()"); moveTaskToBack(true); }
        else if (i.getBooleanExtra("head", false)) { fromHead = true; js("window.onHeadTap()"); }
    }

    // opening the app from its icon while the head is showing also returns to the chat
    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        // opened from the chat head: the page shows only the chat panel; opened from the app icon: the whole app
        if (HeadService.running && !fromHead && !skipResume) js("window.onHeadFull()");
        fromHead = false; skipResume = false;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1) {
            try {
                String token = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class).getIdToken();
                js("window.onGoogleToken(" + JSONObject.quote(token) + ")");
            } catch (ApiException e) {
                js("window.onGoogleError('Google sign-in failed, code " + e.getStatusCode() + "')");
            }
        } else if (req == 4) {
            if (files != null) { files.onReceiveValue(res == RESULT_OK && camUri != null ? new Uri[]{camUri} : null); files = null; }
        } else if (req == 2 && files != null) {
            Uri[] out = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    out = new Uri[data.getClipData().getItemCount()];
                    for (int i = 0; i < out.length; i++) out[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) out = new Uri[]{data.getData()};
            }
            files.onReceiveValue(out);
            files = null;
        }
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("window.onBack ? window.onBack() : false", handled -> {
            if (!"true".equals(handled)) moveTaskToBack(true);
        });
    }

    @Override protected void onDestroy() {
        HeadService.closeCb = null;
        stopService(new Intent(this, HeadService.class));
        super.onDestroy();
    }
}
