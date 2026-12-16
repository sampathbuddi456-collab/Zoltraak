package com.zoltraak.ai;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.Random;

/**
 * Manages two isolated headless WebView instances so AI 1 (Fern) and AI 2 (Frieren)
 * can autonomously browse Wikipedia/science/lore topics in the background during
 * awake hours (5 AM - 11 PM) with renderer crash recovery.
 */
public class DualWebBrowserManager {

    private static final String[] AI1_TOPICS = {
            "https://en.m.wikipedia.org/wiki/Circadian_rhythm",
            "https://en.m.wikipedia.org/wiki/Antikythera_mechanism",
            "https://en.m.wikipedia.org/wiki/Atomic_clock",
            "https://en.m.wikipedia.org/wiki/Memory_consolidation",
            "https://en.m.wikipedia.org/wiki/Navigation"
    };

    private static final String[] AI2_TOPICS = {
            "https://en.m.wikipedia.org/wiki/Neutron_star",
            "https://en.m.wikipedia.org/wiki/Hyperdimensional_computing",
            "https://en.m.wikipedia.org/wiki/Bioluminescence",
            "https://en.m.wikipedia.org/wiki/Tardigrade",
            "https://en.m.wikipedia.org/wiki/Lagrange_point"
    };

    private final Context appContext;
    private final BrainEngine brainEngine;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Random rng = new Random();

    private WebView ai1WebView;
    private WebView ai2WebView;
    private String ai1LastUrl = "Idle";
    private String ai2LastUrl = "Idle";

    public DualWebBrowserManager(Context context, BrainEngine engine) {
        this.appContext = context.getApplicationContext();
        this.brainEngine = engine;
        mainHandler.post(() -> {
            ai1WebView = createIsolatedWebView(true);
            ai2WebView = createIsolatedWebView(false);
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createIsolatedWebView(boolean isAiOne) {
        WebView wv = new WebView(appContext);
        WebSettings settings = wv.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadsImagesAutomatically(false);
        settings.setBlockNetworkImage(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                return !(url.startsWith("http://") || url.startsWith("https://"));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (isAiOne) ai1LastUrl = url;
                else ai2LastUrl = url;

                view.evaluateJavascript(
                        "(function(){var p=document.querySelector('p');return p?p.innerText.slice(0,220):'';})();",
                        value -> {
                            String clean = sanitizeJsString(value);
                            String title = view.getTitle() != null ? view.getTitle() : "Web Note";
                            if (!clean.isEmpty()) {
                                brainEngine.ingestWebDiscovery(isAiOne, title, clean);
                            }
                        }
                );
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                try {
                    view.destroy();
                } catch (Throwable ignored) {}
                if (isAiOne) {
                    ai1WebView = createIsolatedWebView(true);
                } else {
                    ai2WebView = createIsolatedWebView(false);
                }
                return true;
            }
        });
        return wv;
    }

    public void triggerAutonomousBrowse(boolean isAiOne) {
        mainHandler.post(() -> {
            WebView target = isAiOne ? ai1WebView : ai2WebView;
            if (target == null) {
                target = createIsolatedWebView(isAiOne);
                if (isAiOne) ai1WebView = target;
                else ai2WebView = target;
            }
            String[] pool = isAiOne ? AI1_TOPICS : AI2_TOPICS;
            String url = pool[rng.nextInt(pool.length)];
            target.loadUrl(url);
        });
    }

    public String getStatusSummary() {
        return "AI 1 Web: " + shorten(ai1LastUrl) + "\nAI 2 Web: " + shorten(ai2LastUrl);
    }

    public void destroy() {
        mainHandler.post(() -> {
            try {
                if (ai1WebView != null) ai1WebView.destroy();
                if (ai2WebView != null) ai2WebView.destroy();
            } catch (Throwable ignored) {}
        });
    }

    private static String sanitizeJsString(String raw) {
        if (raw == null || "null".equals(raw)) return "";
        String s = raw;
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
            s = s.substring(1, s.length() - 1);
        }
        return s.replace("\\n", " ").replace("\\\"", "\"").replaceAll("\\s+", " ").trim();
    }

    private static String shorten(String url) {
        if (url == null) return "Idle";
        return url.replace("https://en.m.wikipedia.org/wiki/", "").replace("_", " ");
    }
}
