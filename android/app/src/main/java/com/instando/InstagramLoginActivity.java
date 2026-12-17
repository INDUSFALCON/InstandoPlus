package com.instando;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;

public class InstagramLoginActivity extends Activity {

    public static final String INSTAGRAM_LOGIN_URL = "https://www.instagram.com/accounts/login/";
    private WebView webView;
    private ProgressBar progressBar;
    private boolean isLoginCompleted = false;
    private boolean isFinalizing = false;
    private int cookieChecks = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Root container
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0F1117"));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Top Toolbar
        RelativeLayout toolbar = new RelativeLayout(this);
        toolbar.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(56)
        ));
        toolbar.setBackgroundColor(Color.parseColor("#181B26"));
        toolbar.setPadding(dpToPx(16), 0, dpToPx(16), 0);

        // Close / Back button
        TextView btnClose = new TextView(this);
        btnClose.setText("✕");
        btnClose.setTextColor(Color.WHITE);
        btnClose.setTextSize(20);
        btnClose.setGravity(Gravity.CENTER);
        RelativeLayout.LayoutParams btnParams = new RelativeLayout.LayoutParams(dpToPx(40), dpToPx(40));
        btnParams.addRule(RelativeLayout.ALIGN_PARENT_START);
        btnParams.addRule(RelativeLayout.CENTER_VERTICAL);
        btnClose.setLayoutParams(btnParams);
        btnClose.setOnClickListener(v -> finish());
        toolbar.addView(btnClose);

        // Title container (Title + Domain)
        LinearLayout titleContainer = new LinearLayout(this);
        titleContainer.setOrientation(LinearLayout.VERTICAL);
        titleContainer.setGravity(Gravity.CENTER_VERTICAL);
        RelativeLayout.LayoutParams titleParams = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleParams.addRule(RelativeLayout.RIGHT_OF, btnClose.getId());
        titleParams.setMargins(dpToPx(50), 0, 0, 0);
        titleParams.addRule(RelativeLayout.CENTER_VERTICAL);
        titleContainer.setLayoutParams(titleParams);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("Connect Instagram");
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(16);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        titleContainer.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText("instagram.com (Official Login)");
        tvSub.setTextColor(Color.parseColor("#9CA3AF"));
        tvSub.setTextSize(11);
        titleContainer.addView(tvSub);

        toolbar.addView(titleContainer);
        root.addView(toolbar);

        // Security / Privacy Notice Banner
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setBackgroundColor(Color.parseColor("#1E2333"));
        banner.setPadding(dpToPx(14), dpToPx(8), dpToPx(14), dpToPx(8));
        banner.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvBanner = new TextView(this);
        tvBanner.setText("🔒 Sign in with your Instagram username and password. Google/Facebook sign-in is often blocked inside apps. Credentials go directly to Instagram and are never stored.");
        tvBanner.setTextColor(Color.parseColor("#D1D5DB"));
        tvBanner.setTextSize(11);
        banner.addView(tvBanner);
        root.addView(banner);

        // Progress Bar
        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(3)
        ));
        progressBar.setMax(100);
        progressBar.setProgress(0);
        root.addView(progressBar);

        // WebView
        webView = new WebView(this);
        webView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1.0f
        ));
        root.addView(webView);

        setContentView(root);

        setupWebView();
        webView.loadUrl(INSTAGRAM_LOGIN_URL);
    }

    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(webView, true);
        }

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar != null) {
                    progressBar.setProgress(newProgress);
                    if (newProgress >= 100) {
                        progressBar.setVisibility(View.GONE);
                    } else {
                        progressBar.setVisibility(View.VISIBLE);
                    }
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                checkLoginStatus(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                checkLoginStatus(url);
                // Instagram sometimes writes the session cookie a moment after the
                // page reports "finished", so poll a few times before giving up.
                cookieChecks = 0;
                pollCookies();
            }
        });
    }

    private void pollCookies() {
        if (isLoginCompleted || isFinalizing || isFinishing()) return;
        if (cookieChecks++ >= 6) return;
        webView.postDelayed(() -> {
            if (isLoginCompleted || isFinalizing || isFinishing()) return;
            checkLoginStatus(webView.getUrl());
            if (!isLoginCompleted && !isFinalizing) pollCookies();
        }, 700);
    }

    private void checkLoginStatus(String currentUrl) {
        if (isLoginCompleted || isFinalizing) return;

        CookieManager cookieManager = CookieManager.getInstance();
        String cookies = cookieManager.getCookie("https://www.instagram.com");

        if (cookies != null && cookies.contains("sessionid=")) {
            finalizeLogin(cookies);
        }
    }

    /**
     * Verifies the captured session before telling the user they are connected.
     * A 429/network error is not treated as a failure because the cookie itself
     * proves the login; an explicit auth rejection is.
     */
    private void finalizeLogin(final String cookies) {
        isFinalizing = true;
        isLoginCompleted = true;
        CookieManager.getInstance().flush();

        new Thread(() -> {
            boolean usable = true;
            boolean rejected = false;
            String reason = null;
            try {
                InstagramApi.Result result = InstagramApi.getJson(
                        InstagramApi.BASE_URL
                                + "/api/v1/users/web_profile_info/?username=instagram");
                if (result.isSuccessful()) {
                    JSONObject root = InstagramApi.parseJson(result.body);
                    if (root != null) {
                        usable = root.optJSONObject("data") != null
                                || root.optJSONObject("user") != null;
                        if (!usable) reason = "Instagram did not accept this session. Please sign in again.";
                    }
                    // A non-JSON 200 must not invalidate a cookie that provably exists.
                } else if (result.isLoginRequired() || result.code == 401 || result.code == 403) {
                    usable = false;
                    rejected = true;
                    reason = "Instagram rejected the session. Please sign in again.";
                }
                // 429 or a network error: keep the session, it is most likely valid.
            } catch (Exception ignored) {}

            final boolean ok = usable;
            final boolean hardReject = rejected;
            final String message = reason;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (ok) {
                    setResult(RESULT_OK);
                    Toast.makeText(this, "Instagram connected successfully.", Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    isFinalizing = false;
                    isLoginCompleted = false;
                    if (hardReject) {
                        CookieManager.getInstance().removeAllCookies(null);
                        CookieManager.getInstance().flush();
                    }
                    Toast.makeText(this,
                            message != null ? message : "Instagram did not accept the login. Please try again.",
                            Toast.LENGTH_LONG).show();
                    webView.loadUrl(INSTAGRAM_LOGIN_URL);
                }
            });
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackPressed();
    }

    private int dpToPx(int dp) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round((float) dp * density);
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }
}
