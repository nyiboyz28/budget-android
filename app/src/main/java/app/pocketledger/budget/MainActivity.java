package app.pocketledger.budget;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.provider.Settings;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** Offline-first shell: the whole UI ships inside the APK and is served from a private https origin. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final int PICK_FILE = 1, SAVE_FILE = 2;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private byte[] pendingSave;
    private static final String INSTALL_STATUS = "app.pocketledger.budget.INSTALL_STATUS";
    private volatile boolean updating;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(web);
        // Android 15 draws edge to edge; keep content clear of system bars and the keyboard.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
            return v.onApplyWindowInsets(insets);
        });
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (HOST.equals(request.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl())); } catch (ActivityNotFoundException ignored) { }
                return true; // never load remote pages inside the app
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                boolean image = String.join(",", params.getAcceptTypes()).contains("image");
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(image ? "image/*" : "*/*");
                try { startActivityForResult(i, PICK_FILE); } catch (ActivityNotFoundException e) { fileCallback = null; return false; }
                return true;
            }
        });

        IntentFilter filter = new IntentFilter(INSTALL_STATUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(installReceiver, filter);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        String code = signInCode(getIntent());
        if (code != null) web.loadUrl("https://" + HOST + "/assets/www/index.html#oauth=" + code);
        else if (saved == null || web.restoreState(saved) == null) web.loadUrl("https://" + HOST + "/assets/www/index.html");
    }

    /** The one-time code from pocketledger://auth. It is useless without the secret kept inside this app. */
    private static String signInCode(Intent intent) {
        Uri u = intent == null ? null : intent.getData();
        if (u == null || !"pocketledger".equals(u.getScheme()) || !"auth".equals(u.getHost())) return null;
        String code = u.getQueryParameter("code");
        return code != null && code.matches("[0-9a-f]{64}") ? code : null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String code = signInCode(intent);
        if (code != null) web.evaluateJavascript("window.oauthReturn && window.oauthReturn('" + code + "')", null);
    }

    private class Bridge {
        @JavascriptInterface
        public boolean supportsSocial() { return true; }

        @JavascriptInterface
        public int appVersion() {
            try {
                PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
                return info.versionCode;
            } catch (Exception e) {
                return 0;
            }
        }

        @JavascriptInterface
        public void installUpdate(String url, String sha256) {
            runOnUiThread(() -> {
                if (url == null || !url.startsWith("https://")) { status("Update link is not valid"); return; }
                if (!getPackageManager().canRequestPackageInstalls()) {
                    status("Allow installs from this app, then tap Update again");
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                    return;
                }
                if (updating) return;
                updating = true;
                new Thread(() -> download(url, sha256)).start();
            });
        }

        @JavascriptInterface
        public void saveFile(String name, String mime, String base64) {
            runOnUiThread(() -> {
                pendingSave = Base64.decode(base64, Base64.DEFAULT);
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name);
                try { startActivityForResult(i, SAVE_FILE); } catch (ActivityNotFoundException e) { toast("No file manager available"); }
            });
        }
    }

    /** Streams the APK straight into an install session. Android itself verifies it is signed with the same key. */
    private void download(String address, String sha256) {
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        int id = -1;
        try {
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(getPackageName());
            id = installer.createSession(params);
            HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            if (c.getResponseCode() != 200 || !"https".equals(c.getURL().getProtocol())) throw new Exception("Download failed (" + c.getResponseCode() + ")");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (PackageInstaller.Session session = installer.openSession(id)) {
                try (InputStream in = c.getInputStream(); OutputStream out = session.openWrite("update.apk", 0, -1)) {
                    byte[] buffer = new byte[65536];
                    long total = 0, size = c.getContentLengthLong();
                    int n, shown = -1;
                    while ((n = in.read(buffer)) != -1) {
                        out.write(buffer, 0, n);
                        digest.update(buffer, 0, n);
                        total += n;
                        if (total > 100L * 1024 * 1024) throw new Exception("File is too large");
                        int pct = size > 0 ? (int) (total * 100 / size) : 0;
                        if (pct / 25 != shown) { shown = pct / 25; status("Downloading " + pct + "%"); }
                    }
                    session.fsync(out);
                }
                StringBuilder hex = new StringBuilder();
                for (byte b : digest.digest()) hex.append(String.format("%02x", b));
                if (sha256 != null && !sha256.isEmpty() && !sha256.equalsIgnoreCase(hex.toString())) throw new Exception("Checksum does not match");
                Intent back = new Intent(INSTALL_STATUS).setPackage(getPackageName());
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                session.commit(PendingIntent.getBroadcast(this, id, back, flags).getIntentSender());
            }
        } catch (Exception e) {
            if (id != -1) try { installer.abandonSession(id); } catch (Exception ignored) { }
            status("Update failed: " + e.getMessage());
        } finally {
            updating = false;
        }
    }

    private final BroadcastReceiver installReceiver = new BroadcastReceiver() {
        @Override
        @SuppressWarnings("deprecation")
        public void onReceive(Context context, Intent intent) {
            int result = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                // only ever open the system installer
                if (confirm != null && isSystemComponent(confirm)) startActivity(confirm);
            } else if (result != PackageInstaller.STATUS_SUCCESS) {
                status("Update was not installed");
            }
        }
    };

    @Override
    protected void onDestroy() {
        unregisterReceiver(installReceiver);
        super.onDestroy();
    }

    private boolean isSystemComponent(Intent intent) {
        android.content.pm.ResolveInfo r = getPackageManager().resolveActivity(intent, 0);
        return r != null && r.activityInfo != null
                && (r.activityInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    private void status(String text) {
        runOnUiThread(() -> web.evaluateJavascript("window.updateStatus && window.updateStatus(" + JSONObject.quote(text) + ")", null));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == PICK_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(uri == null ? null : new Uri[]{uri});
            fileCallback = null;
        } else if (request == SAVE_FILE && uri != null && pendingSave != null) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                out.write(pendingSave);
                toast("Saved");
            } catch (Exception e) {
                toast("Could not save the file");
            }
            pendingSave = null;
        }
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show(); }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.handleBack ? window.handleBack() : false", handled -> {
            if (!"true".equals(handled)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.appResumed && window.appResumed()", null); // sync when the app comes back
    }

    @Override
    protected void onPause() { web.onPause(); super.onPause(); }

    @Override
    protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
}
