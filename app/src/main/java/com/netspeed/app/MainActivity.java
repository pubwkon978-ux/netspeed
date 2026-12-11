package com.netspeed.app;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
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

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setFitsSystemWindows(true);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);   // phone font size must not break the layout
        s.setMediaPlaybackRequiresUserGesture(false);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
        web.setWebViewClient(new WebViewClient() {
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
                    js("window.onHeadTap()");
                    return;
                }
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
        @JavascriptInterface public void updateHead(int n) { HeadService.setCount(n); }
        @JavascriptInterface public void hideHead() { stopService(new Intent(MainActivity.this, HeadService.class)); }
        @JavascriptInterface public void openApp() { startActivity(new Intent(MainActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("close", false)) { js("window.onHeadClose()"); moveTaskToBack(true); }
        else if (i.getBooleanExtra("head", false)) js("window.onHeadTap()");
    }

    // opening the app from its icon while the head is showing also returns to the chat
    @Override protected void onResume() {
        super.onResume();
        if (HeadService.running) js("window.onHeadTap()");
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1) {
            try {
                String token = GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException.class).getIdToken();
                js("window.onGoogleToken(" + JSONObject.quote(token) + ")");
            } catch (ApiException e) {
                js("window.onGoogleError('Google sign-in failed, code " + e.getStatusCode() + "')");
            }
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
        stopService(new Intent(this, HeadService.class));
        super.onDestroy();
    }
}
