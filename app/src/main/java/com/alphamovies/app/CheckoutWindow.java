package com.alphamovies.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Message;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/** A real child browsing window preserves window.opener, form POSTs and checkout callbacks. */
final class CheckoutWindow extends Dialog {
    private final Activity owner;
    private final WebView browser;
    private final List<CheckoutWindow> children = new ArrayList<>();
    private final String userAgent;
    private boolean disposed;

    @SuppressLint("SetJavaScriptEnabled")
    CheckoutWindow(Activity activity, String agent) {
        super(activity, android.R.style.Theme_Material_NoActionBar);
        owner = activity;
        userAgent = agent;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.WHITE);
        panel.setPadding(0, Math.round(8 * activity.getResources().getDisplayMetrics().density), 0, 0);
        Button close = new Button(activity);
        close.setText("Close payment window");
        close.setAllCaps(false);
        close.setOnClickListener(v -> dismiss());
        panel.addView(close, new LinearLayout.LayoutParams(-1, -2));
        browser = new WebView(activity);
        browser.setBackgroundColor(Color.WHITE);
        panel.addView(browser, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(panel);
        WebSettings settings = browser.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUserAgentString(agent);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser, true);
        // No native JavaScript interfaces are attached to payment windows.
        browser.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return route(url); }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return request.isForMainFrame() ? route(request.getUrl().toString())
                        : !AppRoute.frame(request.getUrl().toString());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (!"about:blank".equals(url) && !AppRoute.allowRequest(url, request.isForMainFrame())) {
                    return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", null,
                            new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }
            @Override public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
            }
            @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, android.net.http.SslError error) {
                handler.cancel();
                Toast.makeText(owner, "A secure payment connection could not be established.", Toast.LENGTH_LONG).show();
            }
        });
        browser.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean gesture, Message result) {
                if (!(result.obj instanceof WebView.WebViewTransport)) return false;
                CheckoutWindow child = new CheckoutWindow(owner, userAgent);
                children.add(child);
                child.open(result);
                return true;
            }
            @Override public void onCloseWindow(WebView view) { dismiss(); }
        });
    }

    void open(Message result) {
        if (Distribution.VIEWING_ONLY || disposed) return;
        show();
        if (getWindow() != null) getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        ((WebView.WebViewTransport) result.obj).setWebView(browser);
        result.sendToTarget();
    }

    private boolean route(String url) {
        if (AppRoute.external(url)) {
            try {
                owner.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
            } catch (ActivityNotFoundException | SecurityException missing) {
                Toast.makeText(owner, "Unable to open this messaging link.", Toast.LENGTH_LONG).show();
            }
            return true;
        }
        return !"about:blank".equals(url) && !AppRoute.page(url);
    }

    @Override public void onBackPressed() {
        if (!disposed && browser.canGoBack()) browser.goBack();
        else dismiss();
    }

    @Override public void dismiss() {
        if (!disposed) {
            disposed = true;
            for (CheckoutWindow child : children) child.dismiss();
            children.clear();
            CookieManager.getInstance().flush();
            browser.stopLoading();
            browser.destroy();
        }
        super.dismiss();
    }
}
