package com.zuki.browser;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslCertificate;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Zuki Browser main host Activity (Pure Java + Android XML).
 * Coordinates the live multi-tab WebView engine, navigation chrome, autocomplete,
 * find-in-page, QR sharing, color picker, viewport simulator, isolated plugin
 * HTML panel overlay, DevTools workbench, Script Lab IDE, and secondary screens.
 */
public class MainActivity extends AppCompatActivity implements
        BrowserManager.BrowserCallbacks,
        DeveloperTools.DevToolsActions,
        PluginsPanelController.PluginPanelCallbacks,
        ScriptLabManager.ScriptLabActions,
        SecondaryPanelsController.Callbacks {
    private SettingsManager settings;
    private StorageManager storage;
    private BookmarkManager bookmarkManager;
    private HistoryManager historyManager;
    private DownloadManager downloadManager;
    private CookieManager cookieManager;
    private ConsoleManager consoleManager;
    private NetworkInspector networkInspector;
    private TabManager tabManager;
    private BrowserManager browserManager;
    private PluginManager pluginManager;
    private DeveloperTools devTools;
    private PluginsPanelController pluginsController;
    private ScriptLabManager scriptLab;
    private SecondaryPanelsController secondaryPanels;

    private FrameLayout webViewContainer;
    private FrameLayout panelHost;
    private FrameLayout pluginPanelScrim;
    private FrameLayout pluginWebViewHost;
    private TextView pluginPanelTitle;
    private FrameLayout fullscreenContainer;
    private AutoCompleteTextView addressInput;
    private ImageButton btnSecurity;
    private ImageButton btnGo;
    private ImageButton btnReload;
    private TextView txtTabCount;
    private ProgressBar progressBar;
    private ImageButton fabDevTools;
    private View topBar;
    private View bottomBar;
    private View bottomDivider;
    private TextView btnExitFullscreen;
    private View findBar;
    private EditText findInput;
    private TextView findCount;
    private View colorPickerBar;
    private View colorPickerOverlay;
    private View colorSwatch;
    private TextView colorHexText;
    private View viewportBanner;
    private TextView viewportBannerText;

    private WebView activePluginWebView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private View customVideoView;
    private ValueCallback<Uri[]> pendingFileCallback;
    private String lastPickedHex = "#00E5A0";
    private boolean panelOpen = false;
    private List<String[]> lastSuggestions = new ArrayList<>();

    private ActivityResultLauncher<String[]> fileChooserLauncher;
    private ActivityResultLauncher<String[]> pluginZipLauncher;
    private ActivityResultLauncher<String[]> scriptImportLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        CrashGuard.install(this);
        super.onCreate(savedInstanceState);
        initActivityResultLaunchers();

        try {
            setContentView(R.layout.activity_main);
            initManagers();
            bindViews();
            applyToolbarPreferences();
            setupBackHandler();

            String intentUrl = handleIncomingIntent(getIntent());
            createAndShowTab(intentUrl != null ? intentUrl : settings.getHomepage(), false);

            View decor = getWindow() != null ? getWindow().getDecorView() : null;
            if (decor != null) {
                decor.post(() -> CrashGuard.showLastCrashIfAny(MainActivity.this));
            }
        } catch (Throwable t) {
            CrashGuard.showErrorFallbackView(this, t);
        }
    }

    private void initManagers() {
        settings = SettingsManager.getInstance(this);
        storage = StorageManager.getInstance(this);
        bookmarkManager = new BookmarkManager(this);
        historyManager = new HistoryManager(this);
        downloadManager = new DownloadManager(this);
        cookieManager = new CookieManager();
        consoleManager = new ConsoleManager();
        networkInspector = new NetworkInspector();
        tabManager = new TabManager();
        pluginManager = new PluginManager(this);

        browserManager = new BrowserManager(this, settings, historyManager, downloadManager,
                cookieManager, consoleManager, networkInspector);
        browserManager.setCallbacks(this);

        devTools = new DeveloperTools(this, tabManager, browserManager, consoleManager,
                networkInspector, cookieManager, downloadManager, settings, this);

        pluginsController = new PluginsPanelController(this, pluginManager, downloadManager, this);

        scriptLab = new ScriptLabManager(this, pluginManager, consoleManager, tabManager, downloadManager, this);

        secondaryPanels = new SecondaryPanelsController(this, tabManager, bookmarkManager, historyManager,
                downloadManager, cookieManager, settings, this);
    }

    // --- BrowserManager.BrowserCallbacks ---
    @Override public void onTabUpdated(BrowserTab tab) {
        if (tab == tabManager.getCurrentTab()) syncChromeWithTab(tab);
    }
    @Override public void onPageFinished(BrowserTab tab, String url) {
        if (tab == tabManager.getCurrentTab()) syncChromeWithTab(tab);
    }
    @Override public void onOpenFileChooser(ValueCallback<Uri[]> callback) {
        if (pendingFileCallback != null) pendingFileCallback.onReceiveValue(null);
        pendingFileCallback = callback;
        fileChooserLauncher.launch(new String[]{"*/*"});
    }
    @Override public void onShowCustomView(View view, WebChromeClient.CustomViewCallback callback) {
        showFullscreenVideo(view, callback);
    }
    @Override public void onHideCustomView() {
        hideFullscreenVideo();
    }
    @Override public void onOpenPopupRequested(String url) {
        createAndShowTab(url, false);
    }
    @Override public void onNavigateFromHome(String urlOrQuery) {
        browserManager.loadUrl(tabManager.getCurrentTab(), urlOrQuery);
    }

    // --- DeveloperTools.DevToolsActions ---
    @Override public void onCloseDevTools() { closeOverlayPanel(); }
    @Override public void onActivateColorPicker() { closeOverlayPanel(); startColorPicker(); }
    @Override public void onSetViewportPreset(String label, int wDp, int hDp) { applyViewportPreset(label, wDp, hDp); }
    @Override public void onOpenScriptLab() { openScriptLabPanel(); }
    @Override public void onReloadActiveTab() { reloadCurrentTab(); }

    // --- PluginsPanelController.PluginPanelCallbacks ---
    @Override public void onClosePlugins() { closeOverlayPanel(); }
    @Override public void onOpenPluginPanel(PluginManifest m) { launchPluginPanel(m); }
    @Override public void onRequestImportZip() { pluginZipLauncher.launch(new String[]{"application/zip", "application/octet-stream", "*/*"}); }
    @Override public void onOpenPluginWizard() { scriptLab.showPluginWizard(); }

    // --- ScriptLabManager.ScriptLabActions ---
    @Override public void onCloseScriptLab() { closeOverlayPanel(); }
    @Override public void onRequestImportScript() { scriptImportLauncher.launch(new String[]{"text/*", "application/json", "*/*"}); }
    @Override public void onPluginCreated(PluginManifest m) { openPluginsPanel(); }

    // --- SecondaryPanelsController.Callbacks ---
    @Override public void onClosePanel() { closeOverlayPanel(); }
    @Override public void onOpenUrl(String url) {
        closeOverlayPanel();
        browserManager.loadUrl(tabManager.getCurrentTab(), url);
    }
    @Override public void onNewTab(String url, boolean incognito) {
        closeOverlayPanel();
        createAndShowTab(url, incognito);
    }
    @Override public void onTabSelected(String tabId) {
        tabManager.switchTo(tabId);
        attachActiveTabWebView();
        closeOverlayPanel();
    }
    @Override public void onTabsChanged() {
        attachActiveTabWebView();
        updateTabCount();
    }
    @Override public void onToolbarSettingsChanged() { applyToolbarPreferences(); }
    @Override public void onClearBrowsingData() {
        historyManager.clearAll();
        cookieManager.clearAllCookies();
        browserManager.clearCache(tabManager.getCurrentTab());
        toast("Browsing data cleared");
    }

    private void initActivityResultLaunchers() {
        fileChooserLauncher = registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
            if (pendingFileCallback != null) {
                Uri[] arr = (uris != null && !uris.isEmpty()) ? uris.toArray(new Uri[0]) : null;
                pendingFileCallback.onReceiveValue(arr);
                pendingFileCallback = null;
            }
        });

        pluginZipLauncher = registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri == null) return;
            try {
                PluginManifest m = pluginManager.importFromZipUri(uri);
                toast("Imported plugin: " + m.name);
                if (panelOpen) pluginsController.refresh();
            } catch (Exception e) {
                toast("Import failed: " + e.getMessage());
            }
        });

        scriptImportLauncher = registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            if (uri == null) return;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) return;
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
                String name = uri.getLastPathSegment() == null ? "script.js" : uri.getLastPathSegment();
                scriptLab.loadImportedText(name, bos.toString(StandardCharsets.UTF_8.name()));
            } catch (Exception e) {
                toast("Import failed: " + e.getMessage());
            }
        });
    }

    private void bindViews() {
        webViewContainer = findViewById(R.id.webview_container);
        panelHost = findViewById(R.id.panel_host);
        pluginPanelScrim = findViewById(R.id.plugin_panel_scrim);
        pluginWebViewHost = findViewById(R.id.plugin_webview_host);
        pluginPanelTitle = findViewById(R.id.plugin_panel_title);
        fullscreenContainer = findViewById(R.id.fullscreen_container);
        addressInput = findViewById(R.id.address_input);
        btnSecurity = findViewById(R.id.btn_security);
        btnGo = findViewById(R.id.btn_go);
        btnReload = findViewById(R.id.btn_reload);
        txtTabCount = findViewById(R.id.txt_tab_count);
        progressBar = findViewById(R.id.progress_bar);
        fabDevTools = findViewById(R.id.fab_devtools);
        topBar = findViewById(R.id.top_bar);
        bottomBar = findViewById(R.id.bottom_bar);
        bottomDivider = findViewById(R.id.bottom_divider);
        btnExitFullscreen = findViewById(R.id.btn_exit_fullscreen);
        findBar = findViewById(R.id.find_bar);
        findInput = findViewById(R.id.find_input);
        findCount = findViewById(R.id.find_count);
        colorPickerBar = findViewById(R.id.color_picker_bar);
        colorPickerOverlay = findViewById(R.id.color_picker_overlay);
        colorSwatch = findViewById(R.id.color_swatch);
        colorHexText = findViewById(R.id.color_hex_text);
        viewportBanner = findViewById(R.id.viewport_banner);
        viewportBannerText = findViewById(R.id.viewport_banner_text);

        // Address bar navigation + autocomplete + physical Enter key
        addressInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE) {
                navigateFromAddressBar();
                return true;
            }
            return false;
        });
        addressInput.setOnKeyListener(new AddressKeyListener(this));
        addressInput.addTextChangedListener(new AddressTextWatcher(this));

        addressInput.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < lastSuggestions.size()) {
                String url = lastSuggestions.get(position)[1];
                addressInput.setText(url);
                hideKeyboard();
                addressInput.dismissDropDown();
                closeOverlayPanel();
                browserManager.loadUrl(tabManager.getCurrentTab(), url);
            }
        });

        btnSecurity.setOnClickListener(v -> showSecurityDialog());
        btnGo.setOnClickListener(v -> navigateFromAddressBar());
        btnReload.setOnClickListener(v -> {
            BrowserTab t = tabManager.getCurrentTab();
            if (t == null || t.webView == null) return;
            if (t.isLoading) t.webView.stopLoading();
            else t.webView.reload();
        });
        findViewById(R.id.btn_tabs_top).setOnClickListener(v -> openPanel(secondaryPanels.buildTabsView(panelHost)));
        findViewById(R.id.btn_menu).setOnClickListener(this::showOverflowMenu);

        // Bottom Bar
        findViewById(R.id.btn_back).setOnClickListener(v -> goBackCurrent());
        findViewById(R.id.btn_forward).setOnClickListener(v -> goForwardCurrent());
        findViewById(R.id.btn_home).setOnClickListener(v -> {
            closeOverlayPanel();
            browserManager.loadUrl(tabManager.getCurrentTab(), settings.getHomepage());
        });
        findViewById(R.id.btn_devtools_nav).setOnClickListener(v -> openDevToolsPanel("console"));
        findViewById(R.id.btn_plugins_nav).setOnClickListener(v -> openPluginsPanel());
        findViewById(R.id.btn_lab_nav).setOnClickListener(v -> openScriptLabPanel());
        fabDevTools.setOnClickListener(v -> openDevToolsPanel("console"));

        btnExitFullscreen.setOnClickListener(v -> setFullscreenBrowsing(false));
        findViewById(R.id.btn_close_plugin_panel).setOnClickListener(v -> closePluginPanel());
        findViewById(R.id.btn_viewport_reset).setOnClickListener(v -> applyViewportPreset(null, -1, -1));

        setupFindInPage();
        setupColorPicker();
        applyPointerFeedback();
    }

    private void navigateFromAddressBar() {
        if (addressInput == null || browserManager == null || tabManager == null) return;
        String raw = addressInput.getText() == null ? "" : addressInput.getText().toString();
        hideKeyboard();
        addressInput.dismissDropDown();
        addressInput.clearFocus();
        closeOverlayPanel();
        BrowserTab current = tabManager.getCurrentTab();
        if (current == null) {
            createAndShowTab(raw, false);
        } else {
            browserManager.loadUrl(current, raw);
        }
    }

    private void applyPointerFeedback() {
        PointerIcon hand = PointerIcon.getSystemIcon(this, PointerIcon.TYPE_HAND);
        PointerIcon text = PointerIcon.getSystemIcon(this, PointerIcon.TYPE_TEXT);

        int[] handIds = {
                R.id.btn_security, R.id.btn_go, R.id.btn_reload, R.id.btn_tabs_top, R.id.btn_menu,
                R.id.btn_back, R.id.btn_forward, R.id.btn_home, R.id.btn_devtools_nav,
                R.id.btn_plugins_nav, R.id.btn_lab_nav, R.id.fab_devtools, R.id.btn_exit_fullscreen,
                R.id.btn_find_prev, R.id.btn_find_next, R.id.btn_find_close,
                R.id.btn_copy_color, R.id.btn_close_picker, R.id.btn_close_plugin_panel,
                R.id.btn_viewport_reset
        };
        for (int id : handIds) {
            View v = findViewById(id);
            if (v != null) v.setPointerIcon(hand);
        }
        if (addressInput != null) addressInput.setPointerIcon(text);
        if (findInput != null) findInput.setPointerIcon(text);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setHoverTooltip(R.id.btn_go, "Go (Enter)");
            setHoverTooltip(R.id.btn_reload, "Reload (Ctrl+R / F5)");
            setHoverTooltip(R.id.btn_back, "Back (Alt+Left)");
            setHoverTooltip(R.id.btn_forward, "Forward (Alt+Right)");
            setHoverTooltip(R.id.btn_home, "Home (Alt+Home)");
            setHoverTooltip(R.id.btn_tabs_top, "Tabs (Ctrl+T / Ctrl+Tab)");
            setHoverTooltip(R.id.btn_devtools_nav, "DevTools (F12 / Ctrl+Shift+I)");
            setHoverTooltip(R.id.fab_devtools, "DevTools (F12)");
            setHoverTooltip(R.id.btn_menu, "Menu");
        }
    }

    private void setHoverTooltip(int viewId, String text) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            View v = findViewById(viewId);
            if (v != null) v.setTooltipText(text);
        }
    }

    private void setupFindInPage() {
        findInput.addTextChangedListener(new FindTextWatcher(this));
        findInput.setOnKeyListener(new FindKeyListener(this));
        findViewById(R.id.btn_find_next).setOnClickListener(v -> {
            BrowserTab t = tabManager.getCurrentTab();
            if (t != null && t.webView != null) t.webView.findNext(true);
        });
        findViewById(R.id.btn_find_prev).setOnClickListener(v -> {
            BrowserTab t = tabManager.getCurrentTab();
            if (t != null && t.webView != null) t.webView.findNext(false);
        });
        findViewById(R.id.btn_find_close).setOnClickListener(v -> {
            findBar.setVisibility(View.GONE);
            BrowserTab t = tabManager.getCurrentTab();
            if (t != null && t.webView != null) t.webView.clearMatches();
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupColorPicker() {
        colorPickerOverlay.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN || ev.getAction() == MotionEvent.ACTION_MOVE) {
                Bitmap bmp = browserManager.captureVisibleBitmap(tabManager.getCurrentTab());
                if (bmp != null) {
                    int x = Math.max(0, Math.min(bmp.getWidth() - 1, (int) ev.getX()));
                    int y = Math.max(0, Math.min(bmp.getHeight() - 1, (int) ev.getY()));
                    int pixel = bmp.getPixel(x, y);
                    lastPickedHex = String.format("#%06X", (0xFFFFFF & pixel));
                    colorSwatch.setBackgroundColor(pixel);
                    colorHexText.setText(lastPickedHex + "  •  RGB(" + Color.red(pixel) + "," + Color.green(pixel) + "," + Color.blue(pixel) + ")");
                }
            }
            return true;
        });
        findViewById(R.id.btn_copy_color).setOnClickListener(v -> copyText(lastPickedHex, "Copied " + lastPickedHex));
        findViewById(R.id.btn_close_picker).setOnClickListener(v -> {
            colorPickerBar.setVisibility(View.GONE);
            colorPickerOverlay.setVisibility(View.GONE);
        });
    }

    private void startColorPicker() {
        colorPickerBar.setVisibility(View.VISIBLE);
        colorPickerOverlay.setVisibility(View.VISIBLE);
        toast("Tap anywhere on the webpage to sample a color");
    }

    private void setupBackHandler() {
        getOnBackPressedDispatcher().addCallback(this, new ZukiBackCallback(this));
    }

    public static final class AddressKeyListener implements View.OnKeyListener {
        private final MainActivity host;
        public AddressKeyListener(MainActivity host) { this.host = host; }
        @Override
        public boolean onKey(View v, int keyCode, KeyEvent event) {
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                host.navigateFromAddressBar();
                return true;
            }
            return false;
        }
    }

    public static final class FindKeyListener implements View.OnKeyListener {
        private final MainActivity host;
        public FindKeyListener(MainActivity host) { this.host = host; }
        @Override
        public boolean onKey(View v, int keyCode, KeyEvent event) {
            if (event != null && event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                BrowserTab t = host.tabManager.getCurrentTab();
                if (t != null && t.webView != null) {
                    t.webView.findNext(!event.isShiftPressed());
                }
                return true;
            }
            return false;
        }
    }

    public static final class AddressTextWatcher implements TextWatcher {
        private final MainActivity host;
        public AddressTextWatcher(MainActivity host) { this.host = host; }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable s) {
            if (host.addressInput == null || !host.addressInput.hasFocus()) return;
            String q = s.toString().trim();
            if (q.length() < 2) return;
            host.lastSuggestions = host.historyManager.getAutocompleteSuggestions(q);
            List<String> display = new ArrayList<>();
            for (String[] pair : host.lastSuggestions) display.add(pair[0] + " — " + pair[1]);
            ArrayAdapter<String> adapter = new ArrayAdapter<>(host,
                    android.R.layout.simple_dropdown_item_1line, display);
            host.addressInput.setAdapter(adapter);
        }
    }

    public static final class FindTextWatcher implements TextWatcher {
        private final MainActivity host;
        public FindTextWatcher(MainActivity host) { this.host = host; }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable s) {
            BrowserTab t = host.tabManager.getCurrentTab();
            if (t != null && t.webView != null) t.webView.findAllAsync(s.toString());
        }
    }

    public static final class ZukiBackCallback extends OnBackPressedCallback {
        private final MainActivity host;
        public ZukiBackCallback(MainActivity host) {
            super(true);
            this.host = host;
        }
        @Override
        public void handleOnBackPressed() {
            if (host.customVideoView != null) {
                host.hideFullscreenVideo();
            } else if (host.pluginPanelScrim.getVisibility() == View.VISIBLE) {
                host.closePluginPanel();
            } else if (host.panelOpen) {
                host.closeOverlayPanel();
            } else if (host.findBar.getVisibility() == View.VISIBLE) {
                host.findBar.setVisibility(View.GONE);
            } else if (host.colorPickerBar.getVisibility() == View.VISIBLE) {
                host.colorPickerBar.setVisibility(View.GONE);
                host.colorPickerOverlay.setVisibility(View.GONE);
            } else {
                BrowserTab t = host.tabManager.getCurrentTab();
                if (t != null && t.webView != null && t.webView.canGoBack()) {
                    t.webView.goBack();
                } else {
                    host.finish();
                }
            }
        }
    }

    public static final class PluginBridge implements PluginAPI.HostBridgeActions {
        private final MainActivity host;
        public PluginBridge(MainActivity host) { this.host = host; }
        @Override public void onReloadActiveTab() { host.reloadCurrentTab(); }
        @Override public void onGoBackActiveTab() { host.goBackCurrent(); }
        @Override public void onGoForwardActiveTab() { host.goForwardCurrent(); }
        @Override public void onCreateTab(String url) { host.createAndShowTab(url, false); host.closePluginPanel(); host.closeOverlayPanel(); }
        @Override public void onCloseTab(String tabId) { host.tabManager.closeTab(tabId); host.attachActiveTabWebView(); }
        @Override public void onOpenHtmlPanel(String title, String html) { host.showDynamicPluginHtml(title, html); }
        @Override public void onClosePanel() { host.closePluginPanel(); }
        @Override public void onOpenDevToolsInspect() { host.closePluginPanel(); host.openDevToolsPanel("elements"); }
    }

    private void createAndShowTab(String url, boolean incognito) {
        BrowserTab tab = new BrowserTab(url, incognito, settings.isDesktopDefault(), settings.getDefaultZoom());
        browserManager.createWebViewForTab(tab);
        if (tab.webView != null) {
            tab.webView.setFindListener((active, count, done) ->
                    runOnUiThread(() -> {
                        if (findCount != null) {
                            findCount.setText(count == 0 ? "0/0" : (active + 1) + "/" + count);
                        }
                    }));
        } else {
            toast("Android System WebView unavailable");
        }
        tabManager.addTab(tab, true);
        attachActiveTabWebView();
    }

    private void attachActiveTabWebView() {
        if (webViewContainer == null) return;
        webViewContainer.removeAllViews();
        BrowserTab cur = tabManager.getCurrentTab();
        if (cur == null || cur.webView == null) return;
        ViewGroup parent = (ViewGroup) cur.webView.getParent();
        if (parent != null) parent.removeView(cur.webView);
        webViewContainer.addView(cur.webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        syncChromeWithTab(cur);
        updateTabCount();
    }

    private void syncChromeWithTab(BrowserTab tab) {
        if (tab == null || isFinishing() || isDestroyed()) return;
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || addressInput == null || progressBar == null
                    || btnReload == null || btnSecurity == null) {
                return;
            }
            if (!addressInput.hasFocus()) {
                String display = SettingsManager.BUILTIN_HOME.equals(tab.url) ? "" : tab.url;
                addressInput.setText(display);
            }
            progressBar.setVisibility(tab.isLoading ? View.VISIBLE : View.GONE);
            progressBar.setProgress(tab.progress);
            btnReload.setImageResource(tab.isLoading ? R.drawable.ic_close : R.drawable.ic_reload);

            if (tab.isIncognito) {
                btnSecurity.setImageResource(R.drawable.ic_shield);
                btnSecurity.setColorFilter(getColor(R.color.zuki_secondary));
            } else if (tab.sslHasError) {
                btnSecurity.setImageResource(R.drawable.ic_lock);
                btnSecurity.setColorFilter(getColor(R.color.zuki_error));
            } else if (tab.url != null && tab.url.startsWith("https://")) {
                btnSecurity.setImageResource(R.drawable.ic_lock);
                btnSecurity.setColorFilter(getColor(R.color.zuki_accent));
            } else {
                btnSecurity.setImageResource(R.drawable.ic_globe);
                btnSecurity.setColorFilter(getColor(R.color.zuki_text_secondary));
            }
            updateTabCount();
        });
    }

    private void updateTabCount() {
        if (txtTabCount != null && tabManager != null) {
            txtTabCount.setText(String.valueOf(tabManager.getTabCount()));
        }
    }

    private void showOverflowMenu(View anchor) {
        if (isFinishing() || isDestroyed()) return;
        BrowserTab tab = tabManager.getCurrentTab();
        View root = LayoutInflater.from(this).inflate(R.layout.dialog_overflow_menu, null, false);
        Dialog sheet = createBottomSheetDialog(root);

        boolean isBm = tab != null && bookmarkManager.isBookmarked(tab.url);
        ImageButton quickBookmark = root.findViewById(R.id.menu_quick_bookmark);
        quickBookmark.setImageResource(isBm ? R.drawable.ic_bookmark : R.drawable.ic_bookmark_outline);
        quickBookmark.setOnClickListener(v -> { sheet.dismiss(); toggleBookmark(); });
        root.findViewById(R.id.menu_quick_share).setOnClickListener(v -> { sheet.dismiss(); shareCurrentPage(); });
        root.findViewById(R.id.menu_quick_qr).setOnClickListener(v -> { sheet.dismiss(); showQrDialog(); });
        root.findViewById(R.id.menu_btn_close).setOnClickListener(v -> sheet.dismiss());

        ScrollView scrollView = root.findViewById(R.id.menu_scroll_view);
        int maxScrollPx = Math.round(getResources().getDisplayMetrics().heightPixels * 0.65f);
        ViewGroup.LayoutParams svLp = scrollView.getLayoutParams();
        svLp.height = Math.min(svLp.height > 0 ? svLp.height : maxScrollPx, maxScrollPx);
        scrollView.setLayoutParams(svLp);

        LinearLayout container = root.findViewById(R.id.menu_items_container);
        addMenuRow(container, R.drawable.ic_code, "Cookies []", "[]", true, () -> {
            sheet.dismiss();
            showCookiesJsonSheet();
        });
        addMenuGap(container, 8);
        addMenuRow(container, R.drawable.ic_add, "New Tab", null, false, () -> {
            sheet.dismiss();
            createAndShowTab(settings.getHomepage(), false);
        });
        addMenuRow(container, R.drawable.ic_shield, "New Private Tab", null, false, () -> {
            sheet.dismiss();
            createAndShowTab(SettingsManager.BUILTIN_HOME, true);
        });
        boolean desktopOn = tab != null && tab.isDesktopMode;
        addMenuRow(container, R.drawable.ic_globe, "Desktop Mode", desktopOn ? "ON" : "OFF", false, () -> {
            sheet.dismiss();
            toggleDesktopMode();
        });
        addMenuRow(container, R.drawable.ic_search, "Find in Page", null, false, () -> {
            sheet.dismiss();
            findBar.setVisibility(View.VISIBLE);
            findInput.requestFocus();
        });
        int zoom = tab != null ? tab.zoomPercent : 100;
        addMenuRow(container, R.drawable.ic_play, "Page Zoom", zoom + "%", false, () -> {
            sheet.dismiss();
            showZoomDialog();
        });
        addMenuRow(container, R.drawable.ic_globe, "Fullscreen Browsing", null, false, () -> {
            sheet.dismiss();
            setFullscreenBrowsing(true);
        });
        addMenuRow(container, R.drawable.ic_download, "Save Offline Page", null, false, () -> {
            sheet.dismiss();
            if (tab != null) downloadManager.saveOfflinePage(tab.webView, tab.title);
        });
        addMenuGap(container, 8);
        addMenuRow(container, R.drawable.ic_bookmark_outline, "Bookmarks", null, false, () -> {
            sheet.dismiss();
            openPanel(secondaryPanels.buildBookmarksView(panelHost));
        });
        addMenuRow(container, R.drawable.ic_history, "History", null, false, () -> {
            sheet.dismiss();
            openPanel(secondaryPanels.buildHistoryView(panelHost));
        });
        addMenuRow(container, R.drawable.ic_download, "Downloads", null, false, () -> {
            sheet.dismiss();
            openPanel(secondaryPanels.buildDownloadsView(panelHost));
        });
        addMenuRow(container, R.drawable.ic_lock, "Site Permissions", null, false, () -> {
            sheet.dismiss();
            openPanel(secondaryPanels.buildSitePermissionsView(panelHost));
        });
        addMenuGap(container, 8);
        addMenuRow(container, R.drawable.ic_terminal, "Developer Tools", null, false, () -> {
            sheet.dismiss();
            openDevToolsPanel("console");
        });
        addMenuRow(container, R.drawable.ic_plugin, "Zuki Plugins", null, false, () -> {
            sheet.dismiss();
            openPluginsPanel();
        });
        addMenuRow(container, R.drawable.ic_copy, "AI Plugin Prompt", null, false, () -> {
            sheet.dismiss();
            showAiPluginPromptDialog();
        });
        addMenuRow(container, R.drawable.ic_code, "Script Lab IDE", null, false, () -> {
            sheet.dismiss();
            openScriptLabPanel();
        });
        addMenuRow(container, R.drawable.ic_settings, "Settings & Privacy", null, false, () -> {
            sheet.dismiss();
            openPanel(secondaryPanels.buildSettingsView(panelHost));
        });

        sheet.show();
    }

    private void addMenuRow(LinearLayout parent, int iconRes, String label, String badge,
                            boolean highlight, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(highlight ? R.drawable.bg_badge_accent : R.drawable.bg_card);
        row.setClickable(true);
        row.setFocusable(true);
        int padH = dp(14);
        row.setPadding(padH, dp(10), padH, dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        row.setLayoutParams(lp);
        row.setMinimumHeight(dp(48));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setContentDescription(label);
        icon.setColorFilter(getColor(highlight ? R.color.zuki_accent : R.color.zuki_text_secondary));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        iconLp.setMarginEnd(dp(14));
        row.addView(icon, iconLp);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(14);
        tv.setTextColor(getColor(highlight ? R.color.zuki_accent : R.color.zuki_text_primary));
        if (highlight) tv.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(tv, tvLp);

        if (badge != null && !badge.isEmpty()) {
            TextView bv = new TextView(this);
            bv.setText(badge);
            bv.setTextSize(11);
            bv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            bv.setTextColor(getColor(R.color.zuki_accent));
            bv.setPadding(dp(8), dp(2), dp(8), dp(2));
            bv.setBackgroundResource(R.drawable.bg_card_elevated);
            row.addView(bv);
        }

        row.setOnClickListener(v -> action.run());
        parent.addView(row);
    }

    private void addMenuGap(LinearLayout parent, int heightDp) {
        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        parent.addView(gap);
    }

    private void showCookiesJsonSheet() {
        if (isFinishing() || isDestroyed()) return;
        BrowserTab tab = tabManager.getCurrentTab();
        View root = LayoutInflater.from(this).inflate(R.layout.dialog_cookies_json, null, false);
        Dialog sheet = createBottomSheetDialog(root);

        ScrollView scrollBox = root.findViewById(R.id.cookies_scroll_box);
        int targetHeight = Math.round(getResources().getDisplayMetrics().heightPixels * 0.52f);
        ViewGroup.LayoutParams sbLp = scrollBox.getLayoutParams();
        sbLp.height = Math.max(dp(220), Math.min(targetHeight, dp(520)));
        scrollBox.setLayoutParams(sbLp);

        EditText jsonInput = root.findViewById(R.id.cookies_json_input);
        Runnable loadCurrentCookies = () -> {
            BrowserTab cur = tabManager.getCurrentTab();
            String arrJson = (cur == null || cur.isIncognito || cur.url == null || cur.url.startsWith("zuki://"))
                    ? "[]"
                    : cookieManager.exportCookiesArrayJson(cur.url);
            jsonInput.setText(arrJson);
        };
        loadCurrentCookies.run();

        root.findViewById(R.id.cookies_sheet_close).setOnClickListener(v -> sheet.dismiss());
        root.findViewById(R.id.cookies_btn_copy).setOnClickListener(v ->
                copyText(jsonInput.getText().toString(), "Copied"));
        root.findViewById(R.id.cookies_btn_refresh).setOnClickListener(v -> {
            loadCurrentCookies.run();
            toast("Refreshed");
        });
        root.findViewById(R.id.cookies_btn_import).setOnClickListener(v -> {
            BrowserTab cur = tabManager.getCurrentTab();
            if (cur == null || cur.isIncognito || cur.url == null) {
                toast("[]");
                return;
            }
            try {
                int count = cookieManager.importCookiesArrayJson(cur.url, jsonInput.getText().toString());
                loadCurrentCookies.run();
                reloadCurrentTab();
                toast("Imported " + count);
            } catch (Exception e) {
                toast("Invalid []");
            }
        });
        root.findViewById(R.id.cookies_btn_clear).setOnClickListener(v -> {
            if (tab != null && !tab.isIncognito && tab.url != null) {
                cookieManager.clearCookiesForUrl(tab.url);
            }
            jsonInput.setText("[]");
            toast("Cleared");
        });

        sheet.show();
    }

    private void showAiPluginPromptDialog() {
        if (isFinishing() || isDestroyed()) return;
        String prompt = PluginAiPrompt.getPromptText();
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(prompt);
        tv.setTextColor(getColor(R.color.zuki_accent));
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        tv.setTextIsSelectable(true);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("AI Plugin ZIP Prompt")
                .setView(sv)
                .setPositiveButton("Copy Prompt", (d, w) -> copyText(prompt, "AI prompt copied"))
                .setNegativeButton("Close", null)
                .show();
    }

    private Dialog createBottomSheetDialog(View content) {
        Dialog dialog = new Dialog(this, R.style.ZukiBottomSheetDialogTheme);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
        }
        return dialog;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void showSecurityDialog() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null) return;
        String host = BrowserManager.getHost(t.url);
        SslCertificate cert = t.sslCertificate;
        StringBuilder sb = new StringBuilder();
        sb.append("URL: ").append(t.url).append("\n");
        sb.append("Mode: ").append(t.isIncognito ? "Incognito Private Session" : "Standard").append("\n");
        sb.append("Connection: ").append(t.sslHasError ? "Certificate Error!" :
                (t.url.startsWith("https://") ? "HTTPS Encrypted" : "Not Encrypted")).append("\n");
        sb.append("Trackers Blocked: ").append(t.blockedTrackers).append("\n");
        if (cert != null) {
            sb.append("Issued To: ").append(cert.getIssuedTo().getCName()).append("\n");
            sb.append("Issued By: ").append(cert.getIssuedBy().getCName()).append("\n");
        }
        boolean jsNow = host.isEmpty() ? settings.isJsEnabledDefault()
                : storage.isJsEnabledForHost(host, settings.isJsEnabledDefault());
        sb.append("JavaScript on site: ").append(jsNow ? "Enabled" : "Disabled");

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(host.isEmpty() ? "Zuki Page Security" : host)
                .setMessage(sb.toString())
                .setPositiveButton("Close", null);
        if (!host.isEmpty()) {
            b.setNeutralButton(jsNow ? "Disable JS for Site" : "Enable JS for Site", (d, w) -> {
                storage.setJsEnabledForHost(host, !jsNow);
                reloadCurrentTab();
                toast("JavaScript " + (!jsNow ? "enabled" : "disabled") + " for " + host);
            });
        }
        b.show();
    }

    private void showZoomDialog() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null || t.webView == null) return;
        String[] levels = {"75%", "90%", "100% (Default)", "125%", "150%", "175%", "200%"};
        int[] vals = {75, 90, 100, 125, 150, 175, 200};
        new AlertDialog.Builder(this)
                .setTitle("Page Zoom")
                .setItems(levels, (d, i) -> {
                    t.zoomPercent = vals[i];
                    t.webView.getSettings().setTextZoom(vals[i]);
                    toast("Zoom set to " + vals[i] + "%");
                })
                .show();
    }

    private void showQrDialog() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null) return;
        Bitmap qr = QrCodeGenerator.generate(t.url, 520);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(qr);
        iv.setPadding(48, 32, 48, 16);
        new AlertDialog.Builder(this)
                .setTitle("QR Code: " + t.title)
                .setMessage(t.url)
                .setView(iv)
                .setPositiveButton("Copy URL", (d, w) -> copyText(t.url, "URL copied"))
                .setNegativeButton("Close", null)
                .show();
    }

    private void toggleBookmark() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null) return;
        if (bookmarkManager.isBookmarked(t.url)) {
            bookmarkManager.removeByUrl(t.url);
            toast("Bookmark removed");
        } else {
            bookmarkManager.addBookmark(t.title, t.url, "General");
            toast("Bookmarked: " + t.title);
        }
    }

    private void toggleDesktopMode() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null) return;
        t.isDesktopMode = !t.isDesktopMode;
        browserManager.applyUserAgent(t);
        reloadCurrentTab();
        toast("Desktop mode: " + (t.isDesktopMode ? "ON" : "OFF"));
    }

    private void shareCurrentPage() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null) return;
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT, t.title);
        share.putExtra(Intent.EXTRA_TEXT, t.url);
        startActivity(Intent.createChooser(share, "Share Webpage"));
    }

    private void applyViewportPreset(String label, int widthDp, int heightDp) {
        ViewGroup.LayoutParams rawLp = webViewContainer.getLayoutParams();
        FrameLayout.LayoutParams lp = (rawLp instanceof FrameLayout.LayoutParams)
                ? (FrameLayout.LayoutParams) rawLp
                : new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        if (label == null || widthDp <= 0) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            viewportBanner.setVisibility(View.GONE);
        } else {
            float d = getResources().getDisplayMetrics().density;
            lp.width = Math.min(getResources().getDisplayMetrics().widthPixels, Math.round(widthDp * d));
            lp.height = Math.round(heightDp * d);
            lp.gravity = Gravity.CENTER;
            viewportBannerText.setText("Viewport Simulator: " + label);
            viewportBanner.setVisibility(View.VISIBLE);
        }
        webViewContainer.setLayoutParams(lp);
    }

    private void setFullscreenBrowsing(boolean fs) {
        settings.setFullscreenMode(fs);
        topBar.setVisibility(fs ? View.GONE : View.VISIBLE);
        bottomBar.setVisibility(fs ? View.GONE : View.VISIBLE);
        bottomDivider.setVisibility(fs ? View.GONE : View.VISIBLE);
        fabDevTools.setVisibility(fs ? View.GONE : (settings.isShowDevtoolsFab() ? View.VISIBLE : View.GONE));
        btnExitFullscreen.setVisibility(fs ? View.VISIBLE : View.GONE);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                if (fs) ctrl.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                else ctrl.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        }
    }

    private void applyToolbarPreferences() {
        findViewById(R.id.btn_home).setVisibility(settings.isShowHomeButton() ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_plugins_nav).setVisibility(settings.isShowPluginsButton() ? View.VISIBLE : View.GONE);
        fabDevTools.setVisibility(!panelOpen && settings.isShowDevtoolsFab() ? View.VISIBLE : View.GONE);
    }

    // ==================== ISOLATED PLUGIN HTML PANEL ====================
    @SuppressLint("SetJavaScriptEnabled")
    private void launchPluginPanel(PluginManifest manifest) {
        closePluginPanel();
        pluginPanelTitle.setText((manifest.icon == null ? "" : manifest.icon + " ") + manifest.name);

        WebView pWeb;
        try {
            pWeb = new WebView(this);
        } catch (Throwable e) {
            toast("Android System WebView unavailable");
            return;
        }
        activePluginWebView = pWeb;
        WebSettings ws = pWeb.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setDomStorageEnabled(false); // Plugin uses isolated SQLite Zuki.storage!
        pWeb.setBackgroundColor(getColor(R.color.zuki_bg));

        PluginAPI api = new PluginAPI(this, manifest, pluginManager.getPermissionManager(),
                tabManager, consoleManager, cookieManager, new PluginBridge(this));

        pWeb.addJavascriptInterface(api, "_ZukiBridge");
        String sdk = "<script>" + api.buildSdkScript() + "</script>";
        String bodyHtml = pluginManager.buildExecutableHtml(manifest);
        String full = bodyHtml.contains("<head>")
                ? bodyHtml.replace("<head>", "<head>" + sdk)
                : sdk + bodyHtml;

        pWeb.loadDataWithBaseURL("about:blank", full, "text/html", "UTF-8", null);
        pluginWebViewHost.removeAllViews();
        pluginWebViewHost.addView(pWeb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pluginPanelScrim.setVisibility(View.VISIBLE);
    }

    private void showDynamicPluginHtml(String title, String html) {
        if (activePluginWebView != null) {
            String wrapped = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                    "<style>body{background:#0D0D12;color:#fff;font-family:sans-serif;padding:16px}pre{white-space:pre-wrap;word-break:break-all}</style></head><body>"
                    + html + "</body></html>";
            activePluginWebView.loadDataWithBaseURL("about:blank", wrapped, "text/html", "UTF-8", null);
        }
    }

    private void closePluginPanel() {
        pluginPanelScrim.setVisibility(View.GONE);
        if (activePluginWebView != null) {
            activePluginWebView.destroy();
            activePluginWebView = null;
        }
        pluginWebViewHost.removeAllViews();
    }

    // ==================== PANEL NAVIGATION ====================
    private void openDevToolsPanel(String section) {
        View v = devTools.buildView(panelHost);
        devTools.showSection(section);
        openPanel(v);
    }

    private void openPluginsPanel() {
        openPanel(pluginsController.buildView(panelHost));
    }

    private void openScriptLabPanel() {
        openPanel(scriptLab.buildView(panelHost));
    }

    private void openPanel(View view) {
        panelHost.removeAllViews();
        panelHost.addView(view);
        panelHost.setVisibility(View.VISIBLE);
        panelOpen = true;
        fabDevTools.setVisibility(View.GONE);
    }

    private void closeOverlayPanel() {
        panelHost.setVisibility(View.GONE);
        panelHost.removeAllViews();
        panelOpen = false;
        fabDevTools.setVisibility(settings.isShowDevtoolsFab() && !settings.isFullscreenMode() ? View.VISIBLE : View.GONE);
        syncChromeWithTab(tabManager.getCurrentTab());
    }

    private void showFullscreenVideo(View view, WebChromeClient.CustomViewCallback callback) {
        customVideoView = view;
        customViewCallback = callback;
        fullscreenContainer.removeAllViews();
        fullscreenContainer.addView(view);
        fullscreenContainer.setVisibility(View.VISIBLE);
    }

    private void hideFullscreenVideo() {
        if (customVideoView != null) {
            fullscreenContainer.removeView(customVideoView);
            customVideoView = null;
        }
        fullscreenContainer.setVisibility(View.GONE);
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }
    }

    private void reloadCurrentTab() {
        BrowserTab t = tabManager.getCurrentTab();
        if (t != null && t.webView != null) t.webView.reload();
    }

    private void goBackCurrent() {
        closeOverlayPanel();
        BrowserTab t = tabManager.getCurrentTab();
        if (t != null && t.webView != null && t.webView.canGoBack()) t.webView.goBack();
    }

    private void goForwardCurrent() {
        closeOverlayPanel();
        BrowserTab t = tabManager.getCurrentTab();
        if (t != null && t.webView != null && t.webView.canGoForward()) t.webView.goForward();
    }

    private String handleIncomingIntent(Intent intent) {
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            return intent.getData().toString();
        }
        return null;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String url = handleIncomingIntent(intent);
        if (url != null) createAndShowTab(url, false);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && getCurrentFocus() != null) {
            imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        }
    }

    private void copyText(String text, String msg) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Zuki Browser", text));
            toast(msg);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event != null && event.getAction() == KeyEvent.ACTION_DOWN && handleHardwareKeyShortcut(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleHardwareKeyShortcut(KeyEvent event) {
        if (tabManager == null || settings == null) return false;
        int keyCode = event.getKeyCode();
        boolean ctrl = event.isCtrlPressed();
        boolean shift = event.isShiftPressed();
        boolean alt = event.isAltPressed();

        if (keyCode == KeyEvent.KEYCODE_FORWARD) {
            goForwardCurrent();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_F5) {
            reloadCurrentTab();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_F6) {
            focusAddressBar();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_F11) {
            setFullscreenBrowsing(!settings.isFullscreenMode());
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_F12) {
            openDevToolsPanel("console");
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            return handleEscapeKey();
        }

        if (alt && !ctrl) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                goBackCurrent();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                goForwardCurrent();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MOVE_HOME) {
                closeOverlayPanel();
                browserManager.loadUrl(tabManager.getCurrentTab(), settings.getHomepage());
                return true;
            }
        }

        if (ctrl && !alt) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_L:
                    focusAddressBar();
                    return true;
                case KeyEvent.KEYCODE_T:
                    if (shift) {
                        TabManager.ClosedTab closed = tabManager.popRecentlyClosed();
                        if (closed != null) {
                            closeOverlayPanel();
                            createAndShowTab(closed.url, false);
                            toast("Reopened: " + closed.title);
                        } else {
                            toast("No recently closed tabs");
                        }
                    } else {
                        closeOverlayPanel();
                        createAndShowTab(settings.getHomepage(), false);
                    }
                    return true;
                case KeyEvent.KEYCODE_N:
                    if (shift) {
                        closeOverlayPanel();
                        createAndShowTab(SettingsManager.BUILTIN_HOME, true);
                        return true;
                    }
                    return false;
                case KeyEvent.KEYCODE_W:
                    closeCurrentTabShortcut();
                    return true;
                case KeyEvent.KEYCODE_R:
                    if (shift) {
                        BrowserTab cur = tabManager.getCurrentTab();
                        if (cur != null) browserManager.clearCache(cur);
                    }
                    reloadCurrentTab();
                    return true;
                case KeyEvent.KEYCODE_F:
                    if (findBar != null && findInput != null) {
                        findBar.setVisibility(View.VISIBLE);
                        findInput.requestFocus();
                        findInput.selectAll();
                    }
                    return true;
                case KeyEvent.KEYCODE_D:
                    toggleBookmark();
                    return true;
                case KeyEvent.KEYCODE_H:
                    openPanel(secondaryPanels.buildHistoryView(panelHost));
                    return true;
                case KeyEvent.KEYCODE_J:
                    openPanel(secondaryPanels.buildDownloadsView(panelHost));
                    return true;
                case KeyEvent.KEYCODE_B:
                    openPanel(secondaryPanels.buildBookmarksView(panelHost));
                    return true;
                case KeyEvent.KEYCODE_I:
                    if (shift) {
                        openDevToolsPanel("console");
                        return true;
                    }
                    return false;
                case KeyEvent.KEYCODE_EQUALS:
                case KeyEvent.KEYCODE_PLUS:
                case KeyEvent.KEYCODE_NUMPAD_ADD:
                    adjustTabZoom(10);
                    return true;
                case KeyEvent.KEYCODE_MINUS:
                case KeyEvent.KEYCODE_NUMPAD_SUBTRACT:
                    adjustTabZoom(-10);
                    return true;
                case KeyEvent.KEYCODE_0:
                case KeyEvent.KEYCODE_NUMPAD_0:
                    setTabZoom(100);
                    return true;
                case KeyEvent.KEYCODE_TAB:
                    cycleTab(shift ? -1 : 1);
                    return true;
                default:
                    return false;
            }
        }
        return false;
    }

    private void focusAddressBar() {
        if (addressInput == null) return;
        if (settings != null && settings.isFullscreenMode()) {
            setFullscreenBrowsing(false);
        }
        addressInput.requestFocus();
        addressInput.selectAll();
    }

    private boolean handleEscapeKey() {
        if (customVideoView != null) {
            hideFullscreenVideo();
            return true;
        }
        if (pluginPanelScrim != null && pluginPanelScrim.getVisibility() == View.VISIBLE) {
            closePluginPanel();
            return true;
        }
        if (panelOpen) {
            closeOverlayPanel();
            return true;
        }
        if (findBar != null && findBar.getVisibility() == View.VISIBLE) {
            findBar.setVisibility(View.GONE);
            BrowserTab t = tabManager.getCurrentTab();
            if (t != null && t.webView != null) t.webView.clearMatches();
            return true;
        }
        if (colorPickerBar != null && colorPickerBar.getVisibility() == View.VISIBLE) {
            colorPickerBar.setVisibility(View.GONE);
            colorPickerOverlay.setVisibility(View.GONE);
            return true;
        }
        if (addressInput != null && addressInput.hasFocus()) {
            addressInput.dismissDropDown();
            addressInput.clearFocus();
            return true;
        }
        BrowserTab t = tabManager.getCurrentTab();
        if (t != null && t.isLoading && t.webView != null) {
            t.webView.stopLoading();
            return true;
        }
        return false;
    }

    private void closeCurrentTabShortcut() {
        BrowserTab cur = tabManager.getCurrentTab();
        if (cur == null) return;
        tabManager.closeTab(cur.id);
        if (tabManager.getTabCount() == 0) {
            createAndShowTab(settings.getHomepage(), false);
        } else {
            attachActiveTabWebView();
        }
    }

    private void cycleTab(int delta) {
        int count = tabManager.getTabCount();
        if (count <= 1) return;
        int next = (tabManager.getCurrentIndex() + delta + count) % count;
        tabManager.switchToIndex(next);
        attachActiveTabWebView();
    }

    private void adjustTabZoom(int deltaPercent) {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null) return;
        setTabZoom(t.zoomPercent + deltaPercent);
    }

    private void setTabZoom(int targetPercent) {
        BrowserTab t = tabManager.getCurrentTab();
        if (t == null || t.webView == null) return;
        int clamped = Math.max(50, Math.min(250, targetPercent));
        t.zoomPercent = clamped;
        t.webView.getSettings().setTextZoom(clamped);
        toast("Zoom: " + clamped + "%");
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (event != null && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_SCROLL) {
                if ((event.getMetaState() & KeyEvent.META_CTRL_ON) != 0) {
                    float vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                    if (vScroll != 0f) {
                        adjustTabZoom(vScroll > 0f ? 10 : -10);
                        return true;
                    }
                }
            } else if (action == MotionEvent.ACTION_BUTTON_PRESS) {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_BACK) {
                    goBackCurrent();
                    return true;
                }
                if (button == MotionEvent.BUTTON_FORWARD) {
                    goForwardCurrent();
                    return true;
                }
                if (button == MotionEvent.BUTTON_TERTIARY) {
                    String linkUrl = getHoveredLinkUrl();
                    if (linkUrl != null) {
                        createAndShowTab(linkUrl, false);
                        toast("Opened link in new tab");
                        return true;
                    }
                }
                if (button == MotionEvent.BUTTON_SECONDARY && !panelOpen
                        && (pluginPanelScrim == null || pluginPanelScrim.getVisibility() != View.VISIBLE)
                        && (addressInput == null || !isEventInsideView(event, addressInput))) {
                    showMouseContextMenu();
                    return true;
                }
            }
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private boolean isEventInsideView(MotionEvent event, View view) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        float x = event.getRawX();
        float y = event.getRawY();
        return x >= loc[0] && x <= loc[0] + view.getWidth()
                && y >= loc[1] && y <= loc[1] + view.getHeight();
    }

    private String getHoveredLinkUrl() {
        BrowserTab t = tabManager == null ? null : tabManager.getCurrentTab();
        if (t == null || t.webView == null) return null;
        try {
            WebView.HitTestResult hit = t.webView.getHitTestResult();
            if (hit == null) return null;
            int type = hit.getType();
            if ((type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                    || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
                    && hit.getExtra() != null && !hit.getExtra().isEmpty()) {
                return hit.getExtra();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void showMouseContextMenu() {
        if (isFinishing() || isDestroyed() || tabManager == null) return;
        BrowserTab tab = tabManager.getCurrentTab();
        String linkUrl = getHoveredLinkUrl();

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (linkUrl != null) {
            labels.add("Open Link in New Tab");
            actions.add(() -> createAndShowTab(linkUrl, false));
            labels.add("Copy Link URL");
            actions.add(() -> copyText(linkUrl, "Link copied"));
        }
        labels.add("Back");
        actions.add(this::goBackCurrent);
        labels.add("Forward");
        actions.add(this::goForwardCurrent);
        labels.add("Reload");
        actions.add(this::reloadCurrentTab);
        if (tab != null && tab.url != null && !tab.url.isEmpty()) {
            labels.add("Copy Page URL");
            actions.add(() -> copyText(tab.url, "URL copied"));
        }
        labels.add("Cookies []");
        actions.add(this::showCookiesJsonSheet);
        labels.add("Inspect (DevTools)");
        actions.add(() -> openDevToolsPanel("elements"));

        String[] items = labels.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(linkUrl != null ? linkUrl : (tab != null && tab.title != null ? tab.title : "Zuki Browser"))
                .setItems(items, (d, which) -> {
                    if (which >= 0 && which < actions.size()) {
                        actions.get(which).run();
                    }
                })
                .show();
    }

    @Override
    protected void onDestroy() {
        closePluginPanel();
        tabManager.destroyAll();
        super.onDestroy();
    }
}
