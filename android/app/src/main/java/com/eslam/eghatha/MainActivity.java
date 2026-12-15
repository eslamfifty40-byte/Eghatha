package com.eslam.eghatha;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * إغاثة — WebView shell بسيط وموثوق.
 * يفتح الويب أب مباشرة (بدون Splash/شاشة فارغة)، موقع GPS بصلاحية
 * runtime + Geolocation، روابط الاتصال/الخرائط خارجياً، وتحديث إجباري
 * من GitHub Releases (نفس النسخة = لا شيء يظهر).
 */
public class MainActivity extends Activity {
    private static final String HOME = "https://eghatha-app.pages.dev/";
    private static final String VERSION = "1.0.0";
    private static final String UPDATE_API =
        "https://api.github.com/repos/eslamfifty40-byte/Eghatha/releases/latest";
    private static final int REQ_LOCATION = 1;
    private static final int REQ_FILE = 3;

    private WebView webView;
    private LinearLayout loadingOverlay;
    private TextView loadingText;
    private Button retryButton;
    private ValueCallback<Uri[]> fileCallback;
    private GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingGeoOrigin;
    private AlertDialog updateDialog;
    private boolean downloading;
    private boolean firstContentLoaded;
    private int autoRetries;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // لا Splash ولا شاشة فارغة: إخفاء شاشة النظام فوراً، على الرئيسية مباشرة.
        if (Build.VERSION.SDK_INT >= 31) {
            getSplashScreen().setOnExitAnimationListener(
                new android.window.SplashScreen.OnExitAnimationListener() {
                    @Override public void onSplashScreenExit(
                            android.window.SplashScreenView view) { view.remove(); }
                });
        }
        getWindow().setStatusBarColor(0xFF7F1D1D);
        getWindow().setNavigationBarColor(0xFF7F1D1D);
        // targetSdk 35 يرسم edge-to-edge: نطبّق insets النظام مرة واحدة.
        if (Build.VERSION.SDK_INT >= 30)
            getWindow().setDecorFitsSystemWindows(false);

        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFFFF5F5);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left, top, right, bottom;
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    left = bars.left; top = bars.top; right = bars.right;
                    bottom = Math.max(bars.bottom, ime.bottom);
                } else {
                    left = insets.getSystemWindowInsetLeft();
                    top = insets.getSystemWindowInsetTop();
                    right = insets.getSystemWindowInsetRight();
                    bottom = insets.getSystemWindowInsetBottom();
                }
                v.setPadding(left, top, right, bottom);
                return insets.consumeSystemWindowInsets();
            }
        });

        FrameLayout stage = new FrameLayout(this);
        webView = new WebView(this);
        webView.setBackgroundColor(0xFFFFF5F5);
        stage.addView(webView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // غطاء تحميل بسيط حتى أول رسم فعلي — لا شاشة فارغة أبداً.
        loadingOverlay = new LinearLayout(this);
        loadingOverlay.setOrientation(LinearLayout.VERTICAL);
        loadingOverlay.setGravity(Gravity.CENTER);
        loadingOverlay.setBackgroundColor(0xFFFFF5F5);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        loadingOverlay.setPadding(pad, pad, pad, pad);
        ProgressBar spinner = new ProgressBar(this);
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        spinLp.gravity = Gravity.CENTER_HORIZONTAL;
        loadingOverlay.addView(spinner, spinLp);
        loadingText = new TextView(this);
        loadingText.setText("بيفتح إغاثة…");
        loadingText.setTextColor(0xFF7F1D1D);
        loadingText.setTextSize(16);
        loadingText.setGravity(Gravity.CENTER);
        loadingOverlay.addView(loadingText);
        retryButton = new Button(this);
        retryButton.setText("حاول تاني");
        retryButton.setVisibility(View.GONE);
        retryButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                autoRetries = 0;
                showLoading("بيفتح إغاثة…", false);
                webView.loadUrl(HOME);
            }
        });
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        retryLp.gravity = Gravity.CENTER_HORIZONTAL;
        retryLp.topMargin = pad;
        loadingOverlay.addView(retryButton, retryLp);
        stage.addView(loadingOverlay, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(stage, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // شريط الإصدار الظاهر أسفل الشاشة — الضغط عليه فحص تحديث يدوي.
        TextView versionBar = new TextView(this);
        versionBar.setText("إغاثة  v" + VERSION);
        versionBar.setTextColor(0xFFFFFFFF);
        versionBar.setTextSize(12);
        versionBar.setGravity(Gravity.CENTER);
        int padV = Math.round(8 * getResources().getDisplayMetrics().density);
        versionBar.setPadding(0, padV, 0, padV);
        versionBar.setBackgroundColor(0xFF7F1D1D);
        versionBar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(true); }
        });
        root.addView(versionBar, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        root.requestApplyInsets();

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setLoadsImagesAutomatically(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(true);
        String ua = s.getUserAgentString();
        if (ua != null) s.setUserAgentString(ua.replace("; wv", "") + " EghathaApp/" + VERSION);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageCommitVisible(WebView view, String url) {
                firstContentLoaded = true;
                hideLoading();
            }
            @Override public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                firstContentLoaded = true;
                hideLoading();
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest req,
                                                  WebResourceError error) {
                if (req != null && req.isForMainFrame()) onMainFrameLoadFailed();
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest req,
                                                      WebResourceResponse response) {
                if (req != null && req.isForMainFrame() && response != null
                        && response.getStatusCode() >= 500) onMainFrameLoadFailed();
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return handleUrl(req.getUrl().toString());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(
                    String origin, GeolocationPermissions.Callback callback) {
                if (hasLocationPermission()) {
                    callback.invoke(origin, true, false);
                } else {
                    // اطلب صلاحية الموقع من النظام أولاً، ثم رد على الصفحة.
                    pendingGeoOrigin = origin;
                    pendingGeoCallback = callback;
                    requestLocationPermission();
                }
            }
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog,
                                          boolean isUserGesture, Message resultMsg) {
                WebView popup = new WebView(MainActivity.this);
                popup.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        String u = req.getUrl().toString();
                        if (!handleUrl(u)) webView.loadUrl(u);
                        return true;
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView v, String u) {
                        if (!handleUrl(u)) webView.loadUrl(u);
                        return true;
                    }
                });
                WebView.WebViewTransport transport =
                    (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String ua, String disp,
                                                  String mime, long len) {
                if (url != null && (url.toLowerCase().contains(".apk")
                        || "application/vnd.android.package-archive".equals(mime)))
                    downloadAndInstall(url);
                else if (url != null && !handleUrl(url)) openExternal(url);
            }
        });

        webView.loadUrl(HOME);
        // تطبيق طوارئ: صلاحية الموقع تُطلب من أول فتح.
        if (!hasLocationPermission()) requestLocationPermission();
        checkUpdate(false);
    }

    // ---- الموقع ----
    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
            || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLocationPermission() {
        requestPermissions(new String[]{
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_LOCATION && pendingGeoCallback != null) {
            pendingGeoCallback.invoke(pendingGeoOrigin, hasLocationPermission(), false);
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
        }
    }

    // ---- روابط خارجية: اتصال / رسائل / خرائط ----
    private boolean handleUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        if ((u.startsWith("http://") || u.startsWith("https://")) && u.contains(".apk")) {
            downloadAndInstall(url);
            return true;
        }
        Uri uri;
        try { uri = Uri.parse(url); } catch (Exception e) { return false; }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase();

        if (scheme.equals("tel") || scheme.equals("sms") || scheme.equals("smsto")
                || scheme.equals("geo") || scheme.equals("mailto")
                || scheme.equals("whatsapp") || scheme.equals("tg")
                || scheme.equals("telegram") || scheme.equals("market")) {
            if (!tryStart(new Intent(Intent.ACTION_VIEW, uri))) toastNoApp();
            return true;
        }
        if (scheme.equals("intent")) {
            openIntentUri(url);
            return true;
        }
        if (scheme.equals("http") || scheme.equals("https")) {
            boolean externalMaps =
                host.equals("maps.google.com") || host.startsWith("maps.google.")
                || host.equals("maps.app.goo.gl")
                || ((host.equals("www.google.com") || host.equals("google.com")
                     || host.startsWith("www.google.")) && path.startsWith("/maps"))
                || host.equals("www.openstreetmap.org") || host.equals("openstreetmap.org")
                || host.endsWith(".waze.com") || host.equals("waze.com")
                || host.equals("wa.me") || host.equals("api.whatsapp.com")
                || host.equals("t.me") || host.endsWith(".t.me");
            if (externalMaps) {
                if (tryStart(new Intent(Intent.ACTION_VIEW, uri))) return true;
                return false; // لا تطبيق خارجي: افتحها داخل الـWebView
            }
            return false; // باقي الويب داخل التطبيق
        }
        if (scheme.equals("about") || scheme.equals("data") || scheme.equals("blob")
                || scheme.equals("javascript") || scheme.equals("file")
                || scheme.equals("content")) {
            return false;
        }
        if (!tryStart(new Intent(Intent.ACTION_VIEW, uri))) toastNoApp();
        return true;
    }

    private void openIntentUri(String url) {
        try {
            Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.setComponent(null);
            if (tryStart(intent)) return;
            String fallback = intent.getStringExtra("browser_fallback_url");
            if (fallback != null && (fallback.startsWith("https://")
                    || fallback.startsWith("http://"))) {
                if (!handleUrl(fallback)) webView.loadUrl(fallback);
                return;
            }
            if (intent.getPackage() != null) {
                intent.setPackage(null);
                if (tryStart(intent)) return;
            }
        } catch (Exception e) { /* toast below */ }
        toastNoApp();
    }

    private boolean tryStart(Intent i) {
        try { startActivity(i); return true; }
        catch (ActivityNotFoundException e) { return false; }
        catch (Exception e) { return false; }
    }

    private void openExternal(String url) {
        if (!tryStart(new Intent(Intent.ACTION_VIEW, Uri.parse(url)))) webView.loadUrl(url);
    }

    private void toastNoApp() {
        Toast.makeText(this, "التطبيق المطلوب مش موجود على الموبايل", Toast.LENGTH_LONG).show();
    }

    // ---- تحميل/أخطاء ----
    private void onMainFrameLoadFailed() {
        if (firstContentLoaded) return;
        if (autoRetries < 3) {
            autoRetries++;
            showLoading("الاتصال بيحاول تاني…", false);
            uiHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (webView != null && !firstContentLoaded) webView.loadUrl(HOME);
                }
            }, 2000L * autoRetries);
        } else {
            showLoading("مش قادر يوصل لإغاثة، اتأكد من النت ودوس حاول تاني", true);
        }
    }

    private void showLoading(String text, boolean showRetry) {
        if (loadingOverlay == null) return;
        loadingText.setText(text);
        retryButton.setVisibility(showRetry ? View.VISIBLE : View.GONE);
        loadingOverlay.setVisibility(View.VISIBLE);
        loadingOverlay.bringToFront();
    }

    private void hideLoading() {
        if (loadingOverlay != null) loadingOverlay.setVisibility(View.GONE);
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_FILE && fileCallback != null) {
            Uri[] uris = null;
            if (result == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    uris = new Uri[n];
                    for (int i = 0; i < n; i++) uris[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    uris = new Uri[]{data.getData()};
                }
            }
            fileCallback.onReceiveValue(uris);
            fileCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    // ---- التحديث الإجباري من GitHub Releases ----
    private void checkUpdate(final boolean manual) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(UPDATE_API).openConnection();
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "EghathaApp/" + VERSION);
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    BufferedReader br = new BufferedReader(
                        new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    JSONObject rel = new JSONObject(sb.toString());
                    final String tag = rel.optString("tag_name", "").replaceFirst("^v", "");
                    String apk = null;
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets != null) for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.getJSONObject(i);
                        if (a.optString("name", "").toLowerCase().endsWith(".apk")) {
                            apk = a.optString("browser_download_url", null);
                            break;
                        }
                    }
                    final String apkUrl = apk;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (downloading) return;
                            if (apkUrl != null && isNewer(tag, VERSION)) {
                                showMandatoryUpdate(tag, apkUrl);
                            } else if (manual) {
                                Toast.makeText(MainActivity.this,
                                    "انت على آخر نسخة v" + VERSION, Toast.LENGTH_LONG).show();
                            }
                            // نفس النسخة (أو أقدم): لا يظهر شيء.
                        }
                    });
                } catch (Exception e) {
                    if (manual) runOnUiThread(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(MainActivity.this,
                                "مش قادر يتحقق من التحديث دلوقتي", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showMandatoryUpdate(String tag, final String apkUrl) {
        if (updateDialog != null && updateDialog.isShowing()) return;
        updateDialog = new AlertDialog.Builder(this)
            .setTitle("تحديث إجباري")
            .setMessage("في نسخة جديدة من إغاثة: v" + tag
                + "\nلازم تحدّث التطبيق عشان تكمل استخدام البرنامج.")
            .setCancelable(false)
            .setPositiveButton("تحديث دلوقتي", null)
            .create();
        updateDialog.setCanceledOnTouchOutside(false);
        updateDialog.show();
        updateDialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { downloadAndInstall(apkUrl); }
            });
    }

    /** مقارنة إصدارات رقمية: 1.0.10 أحدث من 1.0.9. */
    static boolean isNewer(String candidate, String current) {
        try {
            String[] a = candidate.trim().split("\\.");
            String[] b = current.trim().split("\\.");
            int n = Math.max(a.length, b.length);
            for (int i = 0; i < n; i++) {
                int x = i < a.length ? Integer.parseInt(a[i].replaceAll("[^0-9].*$", "")) : 0;
                int y = i < b.length ? Integer.parseInt(b[i].replaceAll("[^0-9].*$", "")) : 0;
                if (x != y) return x > y;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** تنزيل الـAPK داخل التطبيق مع تقدّم، ثم فتح المثبّت. */
    private void downloadAndInstall(final String apkUrl) {
        if (downloading) return;
        downloading = true;
        if (updateDialog != null && updateDialog.isShowing()) updateDialog.dismiss();
        final ProgressBar bar = new ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        final TextView label = new TextView(this);
        label.setText("بيتحمّل التحديث جوه البرنامج… 0%");
        box.addView(label);
        box.addView(bar);
        final AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("تحديث إغاثة")
            .setView(box)
            .setCancelable(false)
            .create();
        dlg.setCanceledOnTouchOutside(false);
        dlg.show();

        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File dir = new File(getCacheDir(), "update");
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, "Eghatha.apk");
                    String url = apkUrl;
                    HttpURLConnection c = null;
                    for (int hop = 0; hop < 6; hop++) {
                        c = (HttpURLConnection) new URL(url).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(15000);
                        c.setReadTimeout(30000);
                        c.setRequestProperty("User-Agent", "EghathaApp/" + VERSION);
                        int code = c.getResponseCode();
                        if (code >= 300 && code < 400) {
                            url = c.getHeaderField("Location");
                            c.disconnect();
                            continue;
                        }
                        if (code != 200) throw new Exception("HTTP " + code);
                        break;
                    }
                    long total = c.getContentLengthLong();
                    InputStream in = c.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[65536];
                    long done = 0;
                    int n;
                    int lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            if (pct != lastPct) {
                                lastPct = pct;
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        bar.setProgress(pct);
                                        label.setText("بيتحمّل التحديث جوه البرنامج… " + pct + "%");
                                    }
                                });
                            }
                        }
                    }
                    fos.close();
                    in.close();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            downloading = false;
                            dlg.dismiss();
                            installApk();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            downloading = false;
                            dlg.dismiss();
                            Toast.makeText(MainActivity.this,
                                "التحديث ما اتحمّلش، اتأكد من النت وحاول تاني",
                                Toast.LENGTH_LONG).show();
                            checkUpdate(false); // يعيد إظهار الحوار الإجباري للمحاولة
                        }
                    });
                }
            }
        }).start();
    }

    private void installApk() {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "اسمح بتثبيت التطبيقات من إغاثة عشان التحديث يثبّت",
                Toast.LENGTH_LONG).show();
            tryStart(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + getPackageName())));
            return;
        }
        Uri uri = Uri.parse("content://" + getPackageName() + ".updateprovider/Eghatha.apk");
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!tryStart(intent))
            Toast.makeText(this, "مش قادر يفتح المثبّت", Toast.LENGTH_LONG).show();
    }
}
