package com.alphamovies.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.firebase.messaging.FirebaseMessaging;

import java.util.Locale;

public class MainActivity extends Activity {
    private static final String TAG = "AlphaMoviesMain";
    private static final int REQ_POST_NOTIFICATIONS = 701;
    private static final String NOTIFICATION_CHANNEL_ID = "movie_updates";
    private static final int EDGE_SWIPE_WIDTH_DP = 56;
    private static final int BACK_SWIPE_DISTANCE_DP = 96;
    private static final int REFRESH_SWIPE_DISTANCE_DP = 130;
    private static final int SWIPE_MAX_OFF_AXIS_DP = 90;

    private WebView webView;
    private AlphaWebViewClient navigation;
    private AlphaPlayBilling playBilling;
    private final java.util.List<CheckoutWindow> checkoutWindows = new java.util.ArrayList<>();
    private LinearLayout splashLayout;
    private LinearLayout offlineLayout;
    private LinearLayout refreshIndicator;
    private ProgressBar splashProgress;
    private TextView progressText;
    private FrameLayout customViewContainer;
    private AlphaWebChromeClient alphaWebChromeClient;

    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private boolean firstPageLoaded = false;
    private boolean returningFromCheckout;
    private String loadProblem;
    private long lastBackPressedTime = 0;
    private float gestureStartX = 0f;
    private float gestureStartY = 0f;
    private boolean gestureStartedAtTop = false;
    private int originalSystemUiVisibility = 0;
    private int originalOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureWindowForSafeHeader();
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        splashLayout = findViewById(R.id.splashLayout);
        offlineLayout = findViewById(R.id.offlineLayout);
        refreshIndicator = findViewById(R.id.refreshIndicator);
        splashProgress = findViewById(R.id.splashProgress);
        progressText = findViewById(R.id.progressText);
        customViewContainer = findViewById(R.id.customViewContainer);
        Button retryButton = findViewById(R.id.retryButton);

        setupWebView();
        playBilling = AlphaPlayBilling.createIfEnabled(this, () -> loadUrl(AppConfig.WEBSITE_URL + "account/"));
        createNotificationChannel();
        retryButton.setOnClickListener(v -> {
            if (webView == null) recreate();
            else {
                navigation.cancel();
                webView.stopLoading();
                webView.clearCache(true);
                loadHome();
            }
        });
        Button browserButton = findViewById(R.id.openBrowserButton);
        browserButton.setVisibility(Distribution.VIEWING_ONLY ? View.GONE : View.VISIBLE);
        browserButton.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.WEBSITE_URL)).addCategory(Intent.CATEGORY_BROWSABLE));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(this, "No browser is available on this device.", Toast.LENGTH_LONG).show();
            }
        });
        String launchUrl = getLaunchUrl(getIntent());
        if (launchUrl != null) {
            loadUrl(launchUrl);
        } else {
            loadHome();
        }
        // The site must not depend on permission prompts or Firebase responding.
        webView.post(this::registerNativeToken);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String launchUrl = getLaunchUrl(intent);
        if (launchUrl != null && webView != null) {
            returningFromCheckout = false;
            loadUrl(launchUrl);
        }
    }

    private void configureWindowForSafeHeader() {
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        // Do not draw the WebView behind the status bar or camera cutout.
        // This keeps the website header below punch-hole/notch areas.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
            window.setAttributes(attributes);
        }
    }

    private void setVideoCutoutMode(boolean fullscreen) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attributes = getWindow().getAttributes();
            attributes.layoutInDisplayCutoutMode = fullscreen
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;
            getWindow().setAttributes(attributes);
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        webView.setBackgroundColor(Color.BLACK);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(false);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setTextZoom(100);
        settings.setCacheMode(Distribution.VIEWING_ONLY ? WebSettings.LOAD_NO_CACHE : WebSettings.LOAD_DEFAULT);
        settings.setJavaScriptCanOpenWindowsAutomatically(!Distribution.VIEWING_ONLY);
        settings.setSupportMultipleWindows(!Distribution.VIEWING_ONLY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }

        String userAgent = settings.getUserAgentString();
        settings.setUserAgentString(userAgent + " " + Distribution.AGENT + BuildConfig.VERSION_NAME);
        if (getSharedPreferences("alpha_web_runtime", MODE_PRIVATE).getInt("installed", 0) != BuildConfig.VERSION_CODE) {
            webView.clearCache(true);
            getSharedPreferences("alpha_web_runtime", MODE_PRIVATE).edit().putInt("installed", BuildConfig.VERSION_CODE).apply();
        }

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(webView, true);
        }

        navigation = new AlphaWebViewClient();
        webView.setWebViewClient(navigation);
        alphaWebChromeClient = new AlphaWebChromeClient();
        webView.setWebChromeClient(alphaWebChromeClient);
        // The direct edition can embed gateway frames. Never give those frames a Java interface.
        if (Distribution.VIEWING_ONLY) {
            webView.addJavascriptInterface(new AlphaDownloadBridge(), "AlphaMoviesAndroidBridge");
        }
        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimeType, long contentLength) {
                startDownloadWithPageTitle(url, userAgent, contentDisposition, mimeType);
            }
        });
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (handleWebViewGesture(event)) {
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean handleWebViewGesture(MotionEvent event) {
        if (webView == null
                || webView.getVisibility() != View.VISIBLE
                || customView != null
                || splashLayout.getVisibility() == View.VISIBLE
                || offlineLayout.getVisibility() == View.VISIBLE) {
            return false;
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                gestureStartX = event.getX();
                gestureStartY = event.getY();
                gestureStartedAtTop = webView.getScrollY() <= 0;
                return false;
            case MotionEvent.ACTION_UP:
                return handleCompletedGesture(event);
            case MotionEvent.ACTION_CANCEL:
                gestureStartX = 0f;
                gestureStartY = 0f;
                gestureStartedAtTop = false;
                return false;
            default:
                return false;
        }
    }

    private boolean handleCompletedGesture(MotionEvent event) {
        float dx = event.getX() - gestureStartX;
        float dy = event.getY() - gestureStartY;
        float absDx = Math.abs(dx);
        float absDy = Math.abs(dy);
        int edgeWidth = dpToPx(EDGE_SWIPE_WIDTH_DP);
        int backDistance = dpToPx(BACK_SWIPE_DISTANCE_DP);
        int refreshDistance = dpToPx(REFRESH_SWIPE_DISTANCE_DP);
        int maxOffAxis = dpToPx(SWIPE_MAX_OFF_AXIS_DP);
        int screenWidth = getResources().getDisplayMetrics().widthPixels;

        boolean startedFromLeftEdge = gestureStartX <= edgeWidth;
        boolean startedFromRightEdge = gestureStartX >= screenWidth - edgeWidth;
        boolean swipedTowardCenter = (startedFromLeftEdge && dx > backDistance)
                || (startedFromRightEdge && dx < -backDistance);

        if (swipedTowardCenter && absDy < maxOffAxis) {
            handleBackSwipe();
            return true;
        }

        if (gestureStartedAtTop && dy > refreshDistance && absDx < maxOffAxis) {
            refreshCurrentPage();
            return true;
        }

        return false;
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void loadHome() {
        loadUrl(AppConfig.WEBSITE_URL);
    }

    private void loadUrl(String url) {
        if (webView == null) return;
        navigation.expectPage();
        offlineLayout.setVisibility(View.GONE);
        if (!firstPageLoaded) {
            showSplash(0);
        }
        String safeUrl = AppRoute.page(url) ? url : AppConfig.WEBSITE_URL;
        webView.loadUrl(safeUrl);
    }

    private void refreshCurrentPage() {
        if (webView == null) return;
        navigation.expectPage();
        offlineLayout.setVisibility(View.GONE);
        showRefreshIndicator();
        String currentUrl = webView.getUrl();
        if (!AppRoute.page(currentUrl)) {
            webView.loadUrl(AppConfig.WEBSITE_URL);
        } else {
            webView.reload();
        }
    }

    private String getLaunchUrl(Intent intent) {
        if (intent == null) return null;
        for (String key : new String[]{"url", "open_url", "click_url", "deeplink", "link"}) {
            String url = intent.getStringExtra(key);
            if (AppRoute.launch(url)) return url;
        }
        String url = intent.getDataString();
        return AppRoute.launch(url) ? url : null;
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIFICATIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            registerNativeToken();
        }
    }

    private void registerNativeToken() {
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (task.isSuccessful()) {
                MkTokenRegistrar.registerTokenAsync(getApplicationContext(), task.getResult());
            } else {
                Log.w(TAG, "Could not get native FCM token", task.getException());
            }
        });
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            NotificationChannel channel = new NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Alpha Movies Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            channel.setDescription("New movies, new episodes and account alerts from Alpha Movies.");
            manager.createNotificationChannel(channel);
        }
    }

    private void showRefreshIndicator() {
        if (refreshIndicator == null) return;
        refreshIndicator.setVisibility(View.VISIBLE);
        refreshIndicator.bringToFront();
    }

    private void hideRefreshIndicator() {
        if (refreshIndicator == null) return;
        refreshIndicator.setVisibility(View.GONE);
    }

    private void showSplash(int progress) {
        splashLayout.setVisibility(View.VISIBLE);
        splashLayout.setAlpha(1f);
        updateSplashProgress(progress);
    }

    private void updateSplashProgress(int progress) {
        int safeProgress = Math.max(0, Math.min(100, progress));
        splashProgress.setProgress(safeProgress);
        progressText.setText(safeProgress + "%");
    }

    private void hideSplashWhenReady() {
        if (firstPageLoaded) {
            splashLayout.setVisibility(View.GONE);
            return;
        }
        firstPageLoaded = true;
        updateSplashProgress(100);
        splashLayout.animate()
                .alpha(0f)
                .setDuration(280)
                .withEndAction(() -> {
                    splashLayout.setVisibility(View.GONE);
                    if (!isFinishing() && !isDestroyed()) requestNotificationPermissionIfNeeded();
                })
                .start();
    }

    private void showOffline(int message) {
        hideRefreshIndicator();
        splashLayout.animate().cancel();
        splashLayout.setVisibility(View.GONE);
        TextView messageView = findViewById(R.id.loadError);
        messageView.setText(message);
        if (loadProblem != null) messageView.append("\n\n" + loadProblem);
        offlineLayout.setVisibility(View.VISIBLE);
        offlineLayout.bringToFront();
    }

    private class AlphaDownloadBridge {
        @JavascriptInterface
        public void startMovieDownload(final String url, final String movieTitle) {
            if (!AppRoute.download(url)) return;
            runOnUiThread(() -> startDownload(
                    url,
                    webView != null ? webView.getSettings().getUserAgentString() : Distribution.AGENT + BuildConfig.VERSION_NAME,
                    "attachment",
                    guessMimeTypeFromUrl(url),
                    movieTitle
            ));
        }
    }

    private void injectDownloadClickInterceptor(WebView view) {
        if (view == null) return;
        String js = "(function(){"
                + "if(window.__alpha_movies_download_interceptor_v1)return;"
                + "window.__alpha_movies_download_interceptor_v1=true;"
                + "function isDownloadLink(a){"
                + "if(!a||!a.href)return false;"
                + "var h=String(a.href).toLowerCase();"
                + "var c=(a.className||'').toString();"
                + "return a.hasAttribute('download')"
                + "|| c.indexOf('mk-watch-white__download')!==-1"
                + "|| c.indexOf('mkmc-watch-download')!==-1"
                + "|| c.indexOf('mkmc-download-button')!==-1"
                + "|| c.indexOf('mkmc-theme-download-button')!==-1"
                + "|| c.indexOf('mk-download-button')!==-1"
                + "|| c.indexOf('download-movie-button')!==-1"
                + "|| /[?&](download|mkmc_download_movie|mk_download_link)=/.test(h)"
                + "|| /\\/download(-movie)?([/?#]|$)/.test(a.pathname)"
                + "|| h.indexOf('response-content-disposition=')!==-1;"
                + "}"
                + "document.addEventListener('click',function(e){"
                + "var a=e.target&&e.target.closest?e.target.closest('a'):null;"
                + "if(!isDownloadLink(a))return;"
                + "var access=a.getAttribute('data-download-access');"
                + "if(access==='login-required'||access==='subscription-required')return;"
                + "e.preventDefault();e.stopPropagation();"
                + "var title=a.getAttribute('data-movie-title')||a.getAttribute('data-title')||'';"
                + "if(!title)title=" + movieTitleJavascript() + ";"
                + (Distribution.VIEWING_ONLY
                        ? "try{window.AlphaMoviesAndroidBridge.startMovieDownload(a.href,title);}catch(err){window.location.href=a.href;}"
                        : "window.location.href=a.href;")
                + "},true);"
                + "})();";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            view.evaluateJavascript(js, null);
        } else {
            view.loadUrl("javascript:" + js);
        }
    }

    private boolean handleUrl(Uri uri) {
        String url = uri.toString();
        if (playBilling != null && (AppConfig.WEBSITE_URL + "account/?alpha_play=plans").equals(url)) {
            playBilling.open("plans");
            return true;
        }
        if (AppRoute.external(url)) {
            // Messaging apps receive only the destination URL, never Alpha session cookies.
            try {
                Intent open = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(open);
                returningFromCheckout = false;
                if (firstPageLoaded) navigation.cancel();
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, "Install a browser to open this link.", Toast.LENGTH_LONG).show();
            }
            hideRefreshIndicator();
            return true;
        }
        if (AppRoute.download(url)) {
            startDownloadWithPageTitle(url, webView.getSettings().getUserAgentString(),
                    "attachment", guessMimeTypeFromUrl(url));
            return true;
        }
        return !AppRoute.page(url);
    }

    private String guessMimeTypeFromUrl(String url) {
        if (url == null) return "application/octet-stream";
        String lower = url.toLowerCase(Locale.US);
        if (lower.contains(".mp4")) return "video/mp4";
        if (lower.contains(".mkv")) return "video/x-matroska";
        if (lower.contains(".webm")) return "video/webm";
        if (lower.contains(".m4v")) return "video/x-m4v";
        if (lower.contains(".mov")) return "video/quicktime";
        if (lower.contains(".avi")) return "video/x-msvideo";
        if (lower.contains(".3gp")) return "video/3gpp";
        return "application/octet-stream";
    }

    private String cleanDownloadFilename(String url, String contentDisposition, String mimeType) {
        String filename = URLUtil.guessFileName(url, contentDisposition, mimeType);
        if (filename != null) filename = filename.trim();

        if (filename == null
                || filename.isEmpty()
                || filename.equalsIgnoreCase("admin-post.php")
                || filename.equalsIgnoreCase("download")
                || filename.toLowerCase(Locale.US).endsWith(".bin")) {
            try {
                Uri uri = Uri.parse(url);
                String downloadName = uri.getQueryParameter("download");
                if (downloadName != null && downloadName.trim().length() > 2) {
                    filename = downloadName.trim();
                }
            } catch (Exception ignored) {}
        }

        if (filename == null || filename.trim().isEmpty() || filename.equalsIgnoreCase("admin-post.php")) {
            String ext = ".mp4";
            String safeUrl = url == null ? "" : url.toLowerCase(Locale.US);
            if (safeUrl.contains(".mkv")) ext = ".mkv";
            else if (safeUrl.contains(".webm")) ext = ".webm";
            else if (safeUrl.contains(".m4v")) ext = ".m4v";
            else if (safeUrl.contains(".mov")) ext = ".mov";
            else if (safeUrl.contains(".avi")) ext = ".avi";
            else if (safeUrl.contains(".3gp")) ext = ".3gp";
            filename = "Alpha-Movies-" + System.currentTimeMillis() + ext;
        }

        return MovieDownloadService.cleanMovieFilename(filename);
    }

    private String movieTitleJavascript() {
        return "(function(){"
                + "var selectors=['.mk-watch-white__title','.mkmc-watch-title','.mkmas-single .mk-single__title','h1.movie-title','h1.entry-title','h1'];"
                + "for(var i=0;i<selectors.length;i++){var h=document.querySelector(selectors[i]);"
                + "if(h&&h.textContent.trim())return h.textContent.trim();}"
                + "return (document.title||'').replace(/\\s*[|\\-–—]\\s*Alpha Movies.*$/i,'').trim();"
                + "})()";
    }

    private void startDownloadWithPageTitle(String url, String userAgent, String contentDisposition, String mimeType) {
        if (webView == null) {
            startDownload(url, userAgent, contentDisposition, mimeType, "");
            return;
        }
        webView.evaluateJavascript(movieTitleJavascript(), value -> {
            String title = "";
            try {
                Object decoded = new org.json.JSONTokener(value == null ? "null" : value).nextValue();
                if (decoded instanceof String) title = (String) decoded;
            } catch (org.json.JSONException ignored) {}
            startDownload(url, userAgent, contentDisposition, mimeType, title);
        });
    }

    private String withMovieTitle(String filename, String movieTitle) {
        String title = movieTitle == null ? "" : movieTitle.trim();
        if (title.isEmpty() || title.equalsIgnoreCase("Alpha Movies")
                || title.equalsIgnoreCase("Download Movie") || title.equalsIgnoreCase("Login Required")) return filename;
        int dot = filename.lastIndexOf('.');
        String extension = dot >= 0 ? filename.substring(dot) : ".mp4";
        title = title.replaceFirst("(?i)\\.(mp4|mkv|webm|m4v|mov|avi|3gp)$", "");
        return MovieDownloadService.cleanMovieFilename(title + extension);
    }

    private void startDownload(String url, String userAgent, String contentDisposition, String mimeType, String movieTitle) {
        try {
            if (!AppRoute.download(url)) return;

            String safeMimeType = (mimeType == null || mimeType.trim().isEmpty()) ? guessMimeTypeFromUrl(url) : mimeType;
            if (safeMimeType == null || safeMimeType.trim().isEmpty()) safeMimeType = "application/octet-stream";

            String filename = withMovieTitle(cleanDownloadFilename(url, contentDisposition, safeMimeType), movieTitle);
            // Only the first-party download endpoint receives session credentials.
            String cookies = AppRoute.site(url) ? CookieManager.getInstance().getCookie(url) : null;

            Intent serviceIntent = MovieDownloadService.newDownloadIntent(
                    this,
                    url,
                    filename,
                    safeMimeType,
                    userAgent != null ? userAgent : (Distribution.AGENT + BuildConfig.VERSION_NAME),
                    cookies == null ? "" : cookies
            );
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            Toast.makeText(this, "Downloading “" + filename + "”", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Log.w(TAG, "Movie download failed", e);
            Toast.makeText(this, "Download failed. Please try again.", Toast.LENGTH_LONG).show();
        }
    }

    private class AlphaWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUrl(Uri.parse(url));
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            return request.isForMainFrame() ? handleUrl(request.getUrl())
                    : !AppRoute.frame(url);
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            // WebView does not call shouldOverrideUrlLoading for form POSTs.
            if (!AppRoute.allowRequest(url, request.isForMainFrame())) {
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", null,
                        new ByteArrayInputStream(new byte[0]));
            }
            return null; // Includes signed video range requests, posters and player assets.
        }

        private final Handler timer = new Handler(Looper.getMainLooper());
        private int generation;
        private boolean waiting, committed, probing, ready, failed, errorPending;
        private int timeoutMessage;
        private final Runnable timeout = () -> {
            if (waiting) fail(timeoutMessage);
        };

        void expectPage() {
            cancel();
            waiting = true;
            failed = false;
            ready = false;
            errorPending = false;
            loadProblem = null;
            committed = false;
            timeoutMessage = R.string.load_timeout;
            timer.postDelayed(timeout, 25000);
        }

        void cancel() {
            ++generation;
            probing = false;
            waiting = false;
            timer.removeCallbacksAndMessages(null);
        }

        private void fail(int message) {
            if (failed || isDestroyed()) return;
            cancel();
            failed = true;
            if (webView != null) webView.stopLoading();
            showOffline(message);
        }

        @Override
        public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
            // Keep one deadline across redirects, but ignore callbacks from the previous document.
            if (!waiting) expectPage();
            generation++;
            committed = probing = ready = errorPending = false;
            loadProblem = null;
            timeoutMessage = R.string.load_timeout;
            if (Distribution.VIEWING_ONLY) view.setVisibility(View.INVISIBLE);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            if (view != webView || failed || ready) return;
            committed = true;
            if (!Distribution.VIEWING_ONLY) { displayDirectPage(view); return; }
            inspect(view);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view != webView || failed || ready) return;
            committed = true;
            if (!Distribution.VIEWING_ONLY) { displayDirectPage(view); return; }
            inspect(view);
        }

        private void displayDirectPage(WebView view) {
            if (view != webView || failed || errorPending || !AppRoute.page(view.getUrl())) return;
            cancel();
            ready = true;
            view.setVisibility(View.VISIBLE);
            offlineLayout.setVisibility(View.GONE);
            hideRefreshIndicator();
            hideSplashWhenReady();
            injectDownloadClickInterceptor(view);
            CookieManager.getInstance().flush();
        }

        // Don't wait for every poster or tracking request. Check the current document,
        // since fragments and canonical redirects can change the callback URL.
        void inspect(WebView view) {
            if (!Distribution.VIEWING_ONLY) return;
            if (view != webView || !waiting || probing || ready || failed
                    || (!committed && firstPageLoaded) || !AppRoute.page(view.getUrl())) return;
            final int ticket = generation;
            probing = true;
            String probe = "(function(){var b=document.body;"
                    + "if(!b||!b.getClientRects().length)return 0;"
                    + (Distribution.VIEWING_ONLY
                        ? "if(!document.head.querySelector('meta[name=alpha-android][content=viewing-only-v1]'))return -1;"
                        : "")
                    + "return (b.innerText||'').trim().length || b.querySelector('video,iframe,img[src]') ? 1 : 0;})()";
            view.evaluateJavascript(probe, result -> {
                if (ticket != generation || view != webView || failed || !waiting) return;
                if (!"1".equals(result) || !AppRoute.page(view.getUrl())) {
                    timeoutMessage = "-1".equals(result) ? R.string.load_reader : R.string.load_empty;
                    timer.postDelayed(() -> {
                        if (ticket == generation) {
                            probing = false;
                            inspect(view);
                        }
                    }, 350);
                    return;
                }
                view.postVisualStateCallback(ticket, new WebView.VisualStateCallback() {
                    @Override public void onComplete(long id) {
                        if (id != generation || view != webView || failed || !waiting) return;
                        if (!AppRoute.page(view.getUrl())) {
                            fail(R.string.load_server);
                            return;
                        }
                        cancel();
                        ready = true;
                        view.setVisibility(View.VISIBLE);
                        offlineLayout.setVisibility(View.GONE);
                        hideRefreshIndicator();
                        hideSplashWhenReady();
                        injectDownloadClickInterceptor(view);
                        CookieManager.getInstance().flush();
                    }
                });
            });
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (view != webView || !request.isForMainFrame()) return;
            String current = view.getUrl();
            String attempted = request.getUrl().toString();
            String detail = String.valueOf(error.getDescription()).replaceAll("[\\r\\n]+", " ");
            if (detail.length() > 140) detail = detail.substring(0, 140);
            if (detail.contains("ERR_ABORTED") || ready || !waiting || (current != null && !current.equals(attempted))) {
                Log.d(TAG, "Ignored superseded page callback: " + error.getErrorCode());
                return;
            }
            final int ticket = generation;
            final int code = error.getErrorCode();
            final String cause = "Error " + code + ": " + detail;
            Log.e(TAG, "Page load failed: " + cause);
            errorPending = true;
            loadProblem = cause;
            timer.postDelayed(() -> {
                if (ticket != generation || view != webView || ready || !waiting) return;
                fail(code == ERROR_TIMEOUT ? R.string.load_timeout
                        : code == ERROR_FAILED_SSL_HANDSHAKE ? R.string.load_secure
                        : code == ERROR_HOST_LOOKUP ? R.string.load_dns : R.string.load_connection);
            }, 750);
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest req, WebResourceResponse response) {
            if (view != webView || !req.isForMainFrame()) return;
            int status = response.getStatusCode();
            // Leave interactive verification responses visible in the direct edition.
            if (status >= 400 && status != 403 && status != 429 && status != 503) fail(R.string.load_server);
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            // A failed poster must not cover a valid home page.
            if (view == webView && (view.getUrl() == null || view.getUrl().equals(error.getUrl()))) {
                fail(R.string.load_secure);
            }
        }

        @Override
        @android.annotation.TargetApi(26)
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view != webView) return false;
            cancel();
            failed = true;
            webView = null;
            ((ViewGroup) view.getParent()).removeView(view);
            view.destroy();
            showOffline(R.string.load_render);
            return true;
        }
    }

    private class AlphaWebChromeClient extends WebChromeClient {
        @Override
        public boolean onCreateWindow(WebView opener, boolean isDialog, boolean isUserGesture, android.os.Message result) {
            if (Distribution.VIEWING_ONLY || !(result.obj instanceof WebView.WebViewTransport)) return false;
            CheckoutWindow window = new CheckoutWindow(MainActivity.this, opener.getSettings().getUserAgentString());
            checkoutWindows.add(window);
            window.open(result);
            return true;
        }


        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            super.onProgressChanged(view, newProgress);
            if (newProgress >= 30) navigation.inspect(view);
            if (!firstPageLoaded && splashLayout.getVisibility() == View.VISIBLE) {
                updateSplashProgress(newProgress);
            }
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customView != null) {
                callback.onCustomViewHidden();
                return;
            }
            customView = view;
            customViewCallback = callback;
            enterFullscreenVideoMode();
            webView.setVisibility(View.GONE);
            customViewContainer.setVisibility(View.VISIBLE);
            customViewContainer.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            customViewContainer.bringToFront();
        }

        @Override
        public void onHideCustomView() {
            if (customView == null) return;
            customViewContainer.removeView(customView);
            customViewContainer.setVisibility(View.GONE);
            customView = null;
            webView.setVisibility(View.VISIBLE);
            exitFullscreenVideoMode();
            if (customViewCallback != null) {
                customViewCallback.onCustomViewHidden();
                customViewCallback = null;
            }
        }
    }

    private void enterFullscreenVideoMode() {
        originalSystemUiVisibility = getWindow().getDecorView().getSystemUiVisibility();
        originalOrientation = getRequestedOrientation();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setVideoCutoutMode(true);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private void exitFullscreenVideoMode() {
        getWindow().getDecorView().setSystemUiVisibility(originalSystemUiVisibility);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setVideoCutoutMode(false);
        setRequestedOrientation(originalOrientation);
    }

    @Override
    public void onBackPressed() {
        handleBackNavigation();
    }

    private void handleBackNavigation() {
        if (navigateBackInsideApp()) return;

        long now = System.currentTimeMillis();
        if (now - lastBackPressedTime < 1800) {
            finish();
        } else {
            lastBackPressedTime = now;
            Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show();
        }
    }

    private void handleBackSwipe() {
        if (navigateBackInsideApp()) return;
        Toast.makeText(this, "No previous page", Toast.LENGTH_SHORT).show();
    }

    private boolean navigateBackInsideApp() {
        if (customView != null) {
            alphaWebChromeClient.onHideCustomView();
            return true;
        }

        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return true;
        }

        if (webView != null && !isHomeUrl(webView.getUrl())) {
            webView.loadUrl(AppConfig.WEBSITE_URL);
            return true;
        }

        return false;
    }

    private boolean isHomeUrl(String url) {
        if (url == null || url.trim().isEmpty()) return true;
        try {
            Uri currentUri = Uri.parse(url);
            Uri homeUri = Uri.parse(AppConfig.WEBSITE_URL);
            String currentHost = currentUri.getHost();
            String homeHost = homeUri.getHost();
            String currentPath = currentUri.getPath();

            if (currentHost == null || homeHost == null || !currentHost.equalsIgnoreCase(homeHost)) {
                return false;
            }

            return currentPath == null || currentPath.isEmpty() || "/".equals(currentPath);
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (playBilling != null) playBilling.resume();
        if (webView != null) {
            webView.onResume();
            if (returningFromCheckout) {
                returningFromCheckout = false;
                // Re-read the server's status. Do not replay an order URL/POST or assume payment.
                loadUrl(AppConfig.WEBSITE_URL + "account/");
            }
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        for (CheckoutWindow window : checkoutWindows) window.dismiss();
        checkoutWindows.clear();
        if (navigation != null) navigation.cancel();
        if (playBilling != null) playBilling.close();
        if (customView != null && alphaWebChromeClient != null) {
            alphaWebChromeClient.onHideCustomView();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
