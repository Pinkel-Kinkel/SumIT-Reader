package com.pinkelkinkel.sumitreader;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;

/** A full-screen WebView around the hosted SumIT Reader. The web app keeps the summaries in IndexedDB and
 *  serves them through its service worker, so after the first visit everything works offline. */
public class MainActivity extends Activity {
    static final String HOME = "https://pinkel-kinkel.github.io/SumIT-Reader/";
    static final String HOST = "pinkel-kinkel.github.io";
    static final String PATH = "/SumIT-Reader/";
    static final int PICK_FILES = 1;

    WebView web;
    ValueCallback<Uri[]> pending;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Android 15 draws apps under the status and navigation bars; the frame pads the page clear of them.
        FrameLayout frame = new FrameLayout(this);
        frame.setFitsSystemWindows(true);
        frame.setBackgroundColor(Color.parseColor("#0e1420"));
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0e1420"));
        frame.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(frame);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setTextZoom(100);

        web.addJavascriptInterface(new Bridge(), "SumITAndroid");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (isReader(u)) return false;
                String scheme = u.getScheme() == null ? "" : u.getScheme();
                // Page-internal loads (blob:, about:, data:) stay; real links to other sites go to the browser.
                if (!scheme.equals("http") && !scheme.equals("https") && !scheme.equals("mailto") && !scheme.equals("tel")) return false;
                openOutside(u);
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                // Only the first load can fail like this: once the reader is cached, its service worker answers offline.
                if (request.isForMainFrame()) showOffline();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pending != null) pending.onReceiveValue(null);
                pending = callback;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                // OneDrive offers its files through the system picker; it often reports ZIPs as octet-stream.
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "application/zip", "application/x-zip-compressed", "application/octet-stream" });
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(i, PICK_FILES);
                } catch (ActivityNotFoundException e) {
                    pending = null;
                    callback.onReceiveValue(null);
                    return false;
                }
                return true;
            }
        });
        web.setDownloadListener((url, ua, disposition, mime, length) -> openOutside(Uri.parse(url)));

        if (saved != null) web.restoreState(saved);
        else web.loadUrl(HOME);
    }

    static boolean isReader(Uri u) {
        return "https".equals(u.getScheme()) && HOST.equalsIgnoreCase(u.getHost()) && u.getPath() != null && u.getPath().startsWith(PATH);
    }

    void openOutside(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "אין אפליקציה שיכולה לפתוח את הקישור", Toast.LENGTH_SHORT).show();
        }
    }

    void showOffline() {
        String html = "<!doctype html><html lang=he dir=rtl><meta name=viewport content='width=device-width,initial-scale=1'>"
            + "<body style='margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#0e1420;color:#edf1f8;font-family:sans-serif;text-align:center'>"
            + "<div style='padding:24px'><h2>SumIT Reader</h2><p>אין חיבור לאינטרנט. בפעם הראשונה צריך אינטרנט כדי לטעון את הקורא.</p>"
            + "<button onclick=\"location.href='" + HOME + "'\" style='font-size:18px;padding:10px 24px;border:0;border-radius:10px;background:#3b82f6;color:#fff'>נסה שוב</button></div></body></html>";
        web.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_FILES) { super.onActivityResult(request, result, data); return; }
        if (pending == null) return;
        Uri[] picked = null;
        if (result == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                picked = new Uri[clip.getItemCount()];
                for (int i = 0; i < picked.length; i++) picked[i] = clip.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                picked = new Uri[] { data.getData() };
            }
        }
        pending.onReceiveValue(picked);
        pending = null;
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    /** Called from the reader page: WebView cannot open blob: PDFs, so the page hands the bytes over. */
    class Bridge {
        @JavascriptInterface
        public boolean isApp() { return true; }

        @JavascriptInterface
        public void openPdf(String base64, String name) {
            try {
                File dir = new File(getCacheDir(), "pdf");
                if (!dir.exists() && !dir.mkdirs()) throw new Exception("no cache folder");
                String safe = (name == null ? "summary" : name).replaceAll("[\\\\/:*?\"<>|\\r\\n]", "_").trim();
                if (safe.isEmpty()) safe = "summary";
                if (!safe.toLowerCase().endsWith(".pdf")) safe += ".pdf";
                File f = new File(dir, safe);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(Base64.decode(base64, Base64.DEFAULT)); }
                Uri u = FileProvider.getUriForFile(MainActivity.this, "com.pinkelkinkel.sumitreader.files", f);
                Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(view, "פתיחת PDF"));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "לא הצלחתי לפתוח את ה-PDF", Toast.LENGTH_SHORT).show());
            }
        }
    }
}
