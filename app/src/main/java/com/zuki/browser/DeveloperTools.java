package com.zuki.browser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Complete real Developer Tools environment:
 * Console, Elements (DOM inspector + live HTML/CSS + computed styles + highlight),
 * Network Inspector, Storage (localStorage/sessionStorage/Cookies),
 * Source & Live Editors (HTML/CSS/JS/JSON formatter), and Dev Tools
 * (UA editor, Performance API, Viewport Simulator, Color Picker, Screenshot, Export Logs).
 */
public class DeveloperTools {
    private final Context context;
    private final TabManager tabManager;
    private final BrowserManager browserManager;
    private final ConsoleManager consoleManager;
    private final NetworkInspector networkInspector;
    private final CookieManager cookieManager;
    private final DownloadManager downloadManager;
    private final SettingsManager settings;
    private final DevToolsActions actions;

    private View rootView;
    private FrameLayout bodyHost;
    private String activeSection = "console";
    private String consoleFilter = "ALL";
    private String netFilter = "ALL";
    private String netSearch = "";
    private LinearLayout consoleListView;
    private LinearLayout networkListView;

    public interface DevToolsActions {
        void onCloseDevTools();
        void onActivateColorPicker();
        void onSetViewportPreset(String label, int widthDp, int heightDp);
        void onOpenScriptLab();
        void onReloadActiveTab();
    }

    public DeveloperTools(Context context,
                          TabManager tabManager,
                          BrowserManager browserManager,
                          ConsoleManager consoleManager,
                          NetworkInspector networkInspector,
                          CookieManager cookieManager,
                          DownloadManager downloadManager,
                          SettingsManager settings,
                          DevToolsActions actions) {
        this.context = context;
        this.tabManager = tabManager;
        this.browserManager = browserManager;
        this.consoleManager = consoleManager;
        this.networkInspector = networkInspector;
        this.cookieManager = cookieManager;
        this.downloadManager = downloadManager;
        this.settings = settings;
        this.actions = actions;
    }

    public View buildView(ViewGroup parent) {
        rootView = LayoutInflater.from(context).inflate(R.layout.panel_devtools, parent, false);
        bodyHost = rootView.findViewById(R.id.dev_body_host);

        rootView.findViewById(R.id.dev_btn_close).setOnClickListener(v -> actions.onCloseDevTools());
        rootView.findViewById(R.id.dev_btn_export).setOnClickListener(v -> exportAllDebugLogs());

        bindSectionTab(R.id.dev_tab_console, "console");
        bindSectionTab(R.id.dev_tab_elements, "elements");
        bindSectionTab(R.id.dev_tab_network, "network");
        bindSectionTab(R.id.dev_tab_storage, "storage");
        bindSectionTab(R.id.dev_tab_source, "editors");
        bindSectionTab(R.id.dev_tab_tools, "tools");

        consoleManager.setListener(() -> {
            if ("console".equals(activeSection) && consoleListView != null) {
                populateConsoleRows(consoleListView);
            }
        });
        networkInspector.setListener(() -> {
            if ("network".equals(activeSection) && networkListView != null) {
                populateNetworkRows(networkListView);
            }
        });

        showSection(activeSection);
        return rootView;
    }

    public void showSection(String section) {
        activeSection = section;
        if (rootView == null) return;
        updateTabChip(R.id.dev_tab_console, "console".equals(section));
        updateTabChip(R.id.dev_tab_elements, "elements".equals(section));
        updateTabChip(R.id.dev_tab_network, "network".equals(section));
        updateTabChip(R.id.dev_tab_storage, "storage".equals(section));
        updateTabChip(R.id.dev_tab_source, "editors".equals(section));
        updateTabChip(R.id.dev_tab_tools, "tools".equals(section));

        bodyHost.removeAllViews();
        consoleListView = null;
        networkListView = null;

        switch (section) {
            case "elements": bodyHost.addView(buildElementsView()); break;
            case "network": bodyHost.addView(buildNetworkView()); break;
            case "storage": bodyHost.addView(buildStorageView()); break;
            case "editors": bodyHost.addView(buildEditorsView()); break;
            case "tools": bodyHost.addView(buildToolsView()); break;
            case "console":
            default: bodyHost.addView(buildConsoleView()); break;
        }
    }

    private void bindSectionTab(int id, String section) {
        rootView.findViewById(id).setOnClickListener(v -> showSection(section));
    }

    private void updateTabChip(int id, boolean active) {
        TextView tv = rootView.findViewById(id);
        tv.setBackgroundResource(active ? R.drawable.bg_badge_accent : R.drawable.bg_card_elevated);
        tv.setTextColor(context.getColor(active ? R.color.zuki_accent : R.color.zuki_text_secondary));
    }

    private WebView activeWebView() {
        BrowserTab t = tabManager.getCurrentTab();
        return t != null ? t.webView : null;
    }

    private BrowserTab activeTab() {
        return tabManager.getCurrentTab();
    }

    // ==================== 1. CONSOLE ====================
    private View buildConsoleView() {
        LinearLayout root = verticalLayout();
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        // Filter row
        LinearLayout bar = horizontalLayout();
        String[] filters = {"ALL", "LOG", "WARN", "ERROR"};
        for (String f : filters) {
            Button b = chipBtn(f);
            if (f.equals(consoleFilter)) {
                b.setTextColor(context.getColor(R.color.zuki_accent));
            }
            b.setOnClickListener(v -> {
                consoleFilter = f;
                showSection("console");
            });
            bar.addView(b);
        }
        Button clearBtn = chipBtn("Clear");
        clearBtn.setTextColor(context.getColor(R.color.zuki_error));
        clearBtn.setOnClickListener(v -> consoleManager.clear());
        bar.addView(clearBtn);
        root.addView(bar);

        // Log Scroll Area
        ScrollView sv = new ScrollView(context);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        svLp.topMargin = dp(8);
        sv.setLayoutParams(svLp);
        sv.setBackgroundResource(R.drawable.bg_input);

        consoleListView = verticalLayout();
        consoleListView.setPadding(dp(8), dp(8), dp(8), dp(8));
        populateConsoleRows(consoleListView);
        sv.addView(consoleListView);
        root.addView(sv);

        // Command Input Row with History ↑ ↓
        LinearLayout cmdRow = horizontalLayout();
        LinearLayout.LayoutParams cmdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cmdLp.topMargin = dp(8);
        cmdRow.setLayoutParams(cmdLp);

        EditText cmdInput = darkEditText("Evaluate JavaScript (e.g. document.title)");
        cmdInput.setTypeface(Typeface.MONOSPACE);
        cmdInput.setLayoutParams(new LinearLayout.LayoutParams(0, dp(46), 1f));
        cmdRow.addView(cmdInput);

        Button histPrev = chipBtn("↑");
        histPrev.setOnClickListener(v -> cmdInput.setText(consoleManager.getPrevCommand()));
        cmdRow.addView(histPrev);

        Button runBtn = primaryBtn("Run");
        runBtn.setOnClickListener(v -> {
            String code = cmdInput.getText().toString();
            if (!code.trim().isEmpty()) {
                consoleManager.executeScript(activeWebView(), code);
                cmdInput.setText("");
                sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
            }
        });
        cmdRow.addView(runBtn);
        root.addView(cmdRow);

        return root;
    }

    private void populateConsoleRows(LinearLayout container) {
        container.removeAllViews();
        List<ConsoleManager.LogEntry> logs = consoleManager.getEntries(consoleFilter);
        if (logs.isEmpty()) {
            container.addView(mutedText("No console messages yet. Execute JS below or browse a page."));
            return;
        }
        for (ConsoleManager.LogEntry e : logs) {
            TextView tv = new TextView(context);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextSize(11);
            tv.setPadding(dp(6), dp(5), dp(6), dp(5));
            String prefix = "[" + e.formattedTime() + " " + e.level + "] ";
            tv.setText(prefix + e.message + (e.source.isEmpty() ? "" : "  (" + e.source + (e.line > 0 ? ":" + e.line : "") + ")"));
            switch (e.level) {
                case "ERROR": tv.setTextColor(context.getColor(R.color.zuki_error)); break;
                case "WARN": tv.setTextColor(context.getColor(R.color.zuki_warning)); break;
                case "CMD": tv.setTextColor(context.getColor(R.color.zuki_secondary)); break;
                case "RESULT": tv.setTextColor(context.getColor(R.color.zuki_accent)); break;
                default: tv.setTextColor(context.getColor(R.color.zuki_text_primary)); break;
            }
            tv.setOnLongClickListener(v -> {
                copyText(e.message, "Copied console log");
                return true;
            });
            container.addView(tv);
            container.addView(divider());
        }
    }

    // ==================== 2. ELEMENTS / DOM INSPECTOR ====================
    private View buildElementsView() {
        ScrollView sv = new ScrollView(context);
        LinearLayout root = verticalLayout();
        root.setPadding(dp(12), dp(12), dp(12), dp(16));

        EditText selectorInput = darkEditText("CSS Selector (e.g. body, h1, header, a)");
        selectorInput.setText("body");
        selectorInput.setTypeface(Typeface.MONOSPACE);
        root.addView(selectorInput);

        LinearLayout btns = horizontalLayout();
        btns.setPadding(0, dp(8), 0, dp(8));
        Button btnInspect = primaryBtn("Inspect");
        Button btnHighlight = chipBtn("Highlight");
        Button btnTree = chipBtn("DOM Tree");
        btns.addView(btnInspect);
        btns.addView(btnHighlight);
        btns.addView(btnTree);
        root.addView(btns);

        TextView detailsBox = monoOutputBox("Tap Inspect to view dimensions, computed styles, HTML & selector.");
        root.addView(detailsBox);

        LinearLayout copyRow = horizontalLayout();
        copyRow.setPadding(0, dp(6), 0, dp(10));
        Button btnCopyHtml = chipBtn("Copy HTML");
        Button btnCopySel = chipBtn("Copy Selector");
        Button btnEditHtml = chipBtn("Edit HTML Live");
        copyRow.addView(btnCopyHtml);
        copyRow.addView(btnCopySel);
        copyRow.addView(btnEditHtml);
        root.addView(copyRow);

        root.addView(sectionLabel("ADD / EDIT CUSTOM CSS LIVE"));
        EditText cssInput = darkEditText("e.g. body { border: 2px solid #00E5A0; }");
        cssInput.setTypeface(Typeface.MONOSPACE);
        cssInput.setMinLines(3);
        root.addView(cssInput);

        Button applyCss = primaryBtn("Inject Custom CSS");
        applyCss.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) return;
            String css = cssInput.getText().toString();
            String js = "(function(){ let s=document.getElementById('__zuki_custom_css');" +
                    "if(!s){s=document.createElement('style');s.id='__zuki_custom_css';document.head.appendChild(s);}" +
                    "s.textContent=" + JSONObject.quote(css) + "; return 'CSS applied'; })()";
            wv.evaluateJavascript(js, r -> toast("Custom CSS applied to page"));
        });
        root.addView(applyCss);

        final String[] lastHtml = {""};
        btnInspect.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) { detailsBox.setText("No active webpage."); return; }
            String sel = selectorInput.getText().toString().trim();
            String js = "(function(){ try { const el = document.querySelector(" + JSONObject.quote(sel) + ");" +
                    "if(!el) return JSON.stringify({error:'Element not found: '+" + JSONObject.quote(sel) + "});" +
                    "const r = el.getBoundingClientRect(); const cs = getComputedStyle(el);" +
                    "return JSON.stringify({tag:el.tagName.toLowerCase(), id:el.id, classes:el.className," +
                    "width:Math.round(r.width), height:Math.round(r.height), top:Math.round(r.top), left:Math.round(r.left)," +
                    "display:cs.display, position:cs.position, color:cs.color, bg:cs.backgroundColor," +
                    "font:cs.fontSize+' '+cs.fontFamily, padding:cs.padding, margin:cs.margin," +
                    "html:el.outerHTML.slice(0,2500)}, null, 2); } catch(e){ return JSON.stringify({error:String(e)}); } })()";
            wv.evaluateJavascript(js, raw -> {
                String decoded = ConsoleManager.unquoteJs(raw);
                try {
                    JSONObject o = new JSONObject(decoded);
                    if (o.has("error")) {
                        detailsBox.setText(o.getString("error"));
                        return;
                    }
                    lastHtml[0] = o.optString("html", "");
                    detailsBox.setText(
                            "<" + o.optString("tag") + (o.optString("id").isEmpty() ? "" : "#" + o.optString("id")) + ">\n" +
                            "Dimensions: " + o.optInt("width") + " × " + o.optInt("height") + " px  (x:" + o.optInt("left") + ", y:" + o.optInt("top") + ")\n" +
                            "Display: " + o.optString("display") + " | Position: " + o.optString("position") + "\n" +
                            "Color: " + o.optString("color") + " | BG: " + o.optString("bg") + "\n" +
                            "Font: " + o.optString("font") + "\n" +
                            "Padding: " + o.optString("padding") + " | Margin: " + o.optString("margin") + "\n\n" +
                            "--- outerHTML ---\n" + lastHtml[0]);
                } catch (Exception e) {
                    detailsBox.setText(decoded);
                }
            });
        });

        btnHighlight.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) return;
            String sel = selectorInput.getText().toString().trim();
            String js = "(function(){ document.querySelectorAll('[data-zuki-hl]').forEach(e=>{e.style.outline='';e.removeAttribute('data-zuki-hl');});" +
                    "const el=document.querySelector(" + JSONObject.quote(sel) + ");" +
                    "if(!el) return 'Not found'; el.setAttribute('data-zuki-hl','1');" +
                    "el.style.outline='3px solid #00E5A0'; el.scrollIntoView({behavior:'smooth',block:'center'}); return 'Highlighted'; })()";
            wv.evaluateJavascript(js, r -> toast(ConsoleManager.unquoteJs(r)));
        });

        btnTree.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) return;
            String js = "(function(){ const lines=[]; function walk(n,d){ if(!n||d>4||lines.length>90) return;" +
                    "const pad='  '.repeat(d); const id=n.id?'#'+n.id:'';" +
                    "const cls=(typeof n.className==='string'&&n.className.trim())?'.'+n.className.trim().split(/\\s+/).slice(0,2).join('.'):'';" +
                    "lines.push(pad+'<'+n.tagName.toLowerCase()+id+cls+'>');" +
                    "Array.from(n.children||[]).slice(0,12).forEach(c=>walk(c,d+1)); }" +
                    "walk(document.body||document.documentElement,0); return lines.join('\\n'); })()";
            wv.evaluateJavascript(js, raw -> detailsBox.setText(ConsoleManager.unquoteJs(raw)));
        });

        btnCopyHtml.setOnClickListener(v -> copyText(lastHtml[0], "Copied element HTML"));
        btnCopySel.setOnClickListener(v -> copyText(selectorInput.getText().toString(), "Copied CSS selector"));

        btnEditHtml.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) return;
            String sel = selectorInput.getText().toString().trim();
            EditText editor = darkEditText("New innerHTML");
            editor.setTypeface(Typeface.MONOSPACE);
            editor.setMinLines(4);
            new AlertDialog.Builder(context)
                    .setTitle("Edit innerHTML of " + sel)
                    .setView(editor)
                    .setPositiveButton("Apply", (d, w) -> {
                        String newHtml = editor.getText().toString();
                        wv.evaluateJavascript("(function(){ const el=document.querySelector(" + JSONObject.quote(sel) +
                                "); if(el){ el.innerHTML=" + JSONObject.quote(newHtml) + "; return 'Updated'; } return 'Not found'; })()",
                                r -> toast(ConsoleManager.unquoteJs(r)));
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        sv.addView(root);
        return sv;
    }

    public static final class NetworkSearchWatcher implements TextWatcher {
        private final DeveloperTools owner;
        public NetworkSearchWatcher(DeveloperTools owner) { this.owner = owner; }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable s) {
            owner.netSearch = s.toString();
            if (owner.networkListView != null) owner.populateNetworkRows(owner.networkListView);
        }
    }

    // ==================== 3. NETWORK INSPECTOR ====================
    private View buildNetworkView() {
        LinearLayout root = verticalLayout();
        root.setPadding(dp(10), dp(10), dp(10), dp(10));

        EditText search = darkEditText("Filter URL or method…");
        search.setText(netSearch);
        search.addTextChangedListener(new NetworkSearchWatcher(this));
        root.addView(search);

        LinearLayout filters = horizontalLayout();
        filters.setPadding(0, dp(6), 0, dp(6));
        String[] types = {"ALL", "document", "script", "fetch", "BLOCKED"};
        for (String t : types) {
            Button b = chipBtn(t.equals("document") ? "Doc" : (t.equals("script") ? "JS" : t));
            if (t.equals(netFilter)) b.setTextColor(context.getColor(R.color.zuki_accent));
            b.setOnClickListener(v -> {
                netFilter = t;
                showSection("network");
            });
            filters.addView(b);
        }
        Button clr = chipBtn("Clear");
        clr.setTextColor(context.getColor(R.color.zuki_error));
        clr.setOnClickListener(v -> networkInspector.clear());
        filters.addView(clr);
        root.addView(filters);

        ScrollView sv = new ScrollView(context);
        sv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        networkListView = verticalLayout();
        populateNetworkRows(networkListView);
        sv.addView(networkListView);
        root.addView(sv);

        return root;
    }

    private void populateNetworkRows(LinearLayout container) {
        container.removeAllViews();
        List<NetworkInspector.NetworkEntry> items = networkInspector.getEntries(netSearch, netFilter);
        if (items.isEmpty()) {
            container.addView(mutedText("No captured requests matching filter. Reload a page to inspect traffic."));
            return;
        }
        for (NetworkInspector.NetworkEntry e : items) {
            LinearLayout card = verticalLayout();
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            card.setLayoutParams(lp);

            TextView head = new TextView(context);
            head.setTypeface(Typeface.MONOSPACE);
            head.setTextSize(11);
            String st = e.blocked ? "BLOCKED" : (e.statusCode > 0 ? String.valueOf(e.statusCode) : "REQ");
            head.setText(e.method + "  •  " + st + "  •  " + e.type.toUpperCase() + (e.durationMs >= 0 ? "  •  " + e.durationMs + "ms" : ""));
            head.setTextColor(context.getColor(e.blocked || e.statusCode >= 400 ? R.color.zuki_error : R.color.zuki_accent));
            card.addView(head);

            TextView url = new TextView(context);
            url.setText(e.url);
            url.setTextSize(11);
            url.setMaxLines(2);
            url.setTextColor(context.getColor(R.color.zuki_text_primary));
            card.addView(url);

            card.setOnClickListener(v -> new AlertDialog.Builder(context)
                    .setTitle("Request Details")
                    .setMessage(e.toFormattedDetails())
                    .setPositiveButton("Copy Info", (d, w) -> copyText(e.toFormattedDetails(), "Copied request details"))
                    .setNegativeButton("Close", null)
                    .show());
            container.addView(card);
        }
    }

    // ==================== 4. STORAGE (localStorage, sessionStorage, Cookies) ====================
    private View buildStorageView() {
        ScrollView sv = new ScrollView(context);
        LinearLayout root = verticalLayout();
        root.setPadding(dp(12), dp(12), dp(12), dp(16));

        TextView out = monoOutputBox("Choose a storage store to inspect.");
        LinearLayout row = horizontalLayout();
        Button bLocal = primaryBtn("localStorage");
        Button bSession = chipBtn("sessionStorage");
        Button bCookies = chipBtn("Cookies");
        row.addView(bLocal);
        row.addView(bSession);
        row.addView(bCookies);
        root.addView(row);
        root.addView(spacer(8));
        root.addView(out);

        LinearLayout actionsRow = horizontalLayout();
        actionsRow.setPadding(0, dp(8), 0, 0);
        Button bCopy = chipBtn("Copy");
        Button bClearCookies = chipBtn("Clear Site Cookies");
        bClearCookies.setTextColor(context.getColor(R.color.zuki_error));
        actionsRow.addView(bCopy);
        actionsRow.addView(bClearCookies);
        root.addView(actionsRow);

        Runnable loadLocal = () -> {
            WebView wv = activeWebView();
            if (wv == null) { out.setText("No active webpage."); return; }
            wv.evaluateJavascript("(function(){ try { const o={}; for(let i=0;i<localStorage.length;i++){const k=localStorage.key(i); o[k]=localStorage.getItem(k);} return JSON.stringify(o,null,2); } catch(e){return 'Unavailable: '+e;} })()",
                    r -> out.setText("--- localStorage ---\n" + ConsoleManager.unquoteJs(r)));
        };

        bLocal.setOnClickListener(v -> loadLocal.run());
        bSession.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) { out.setText("No active webpage."); return; }
            wv.evaluateJavascript("(function(){ try { const o={}; for(let i=0;i<sessionStorage.length;i++){const k=sessionStorage.key(i); o[k]=sessionStorage.getItem(k);} return JSON.stringify(o,null,2); } catch(e){return 'Unavailable: '+e;} })()",
                    r -> out.setText("--- sessionStorage ---\n" + ConsoleManager.unquoteJs(r)));
        });
        bCookies.setOnClickListener(v -> {
            BrowserTab t = activeTab();
            if (t == null || t.isIncognito || t.url == null || t.url.startsWith("zuki://")) {
                out.setText("[]");
                return;
            }
            out.setText(cookieManager.exportCookiesArrayJson(t.url));
        });
        bCopy.setOnClickListener(v -> copyText(out.getText().toString(), "Copied storage dump"));
        bClearCookies.setOnClickListener(v -> {
            BrowserTab t = activeTab();
            if (t != null) {
                cookieManager.clearCookiesForUrl(t.url);
                toast("Cleared cookies for current site");
                out.setText("[]");
            }
        });

        loadLocal.run();
        sv.addView(root);
        return sv;
    }

    // ==================== 5. SOURCE & LIVE EDITORS + JSON FORMATTER ====================
    private View buildEditorsView() {
        ScrollView sv = new ScrollView(context);
        LinearLayout root = verticalLayout();
        root.setPadding(dp(12), dp(12), dp(12), dp(16));

        root.addView(sectionLabel("VIEW PAGE SOURCE & JSON FORMATTER"));
        LinearLayout row = horizontalLayout();
        Button bSrc = primaryBtn("Load Page Source");
        Button bJsonFmt = chipBtn("Format JSON");
        Button bCopySrc = chipBtn("Copy");
        row.addView(bSrc);
        row.addView(bJsonFmt);
        row.addView(bCopySrc);
        root.addView(row);
        root.addView(spacer(8));

        CodeEditorView editor = new CodeEditorView(context);
        editor.setLanguage(CodeEditorView.LANG_HTML);
        editor.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)));
        root.addView(editor);

        LinearLayout injectRow = horizontalLayout();
        injectRow.setPadding(0, dp(8), 0, 0);
        Button bOpenLab = chipBtn("Open Full Script Lab IDE");
        Button bRunJs = primaryBtn("Run JS on Page");
        injectRow.addView(bOpenLab);
        injectRow.addView(bRunJs);
        root.addView(injectRow);

        bSrc.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) return;
            wv.evaluateJavascript("document.documentElement ? document.documentElement.outerHTML : ''", raw -> {
                editor.setLanguage(CodeEditorView.LANG_HTML);
                String src = ConsoleManager.unquoteJs(raw);
                editor.setText(src.length() > 14000 ? src.substring(0, 14000) : src);
            });
        });

        bJsonFmt.setOnClickListener(v -> {
            editor.setLanguage(CodeEditorView.LANG_JSON);
            String formatted = CodeEditorView.formatCode(CodeEditorView.LANG_JSON, editor.getText().toString());
            editor.setText(formatted);
            toast("Formatted JSON");
        });

        bCopySrc.setOnClickListener(v -> copyText(editor.getText().toString(), "Copied editor text"));
        bOpenLab.setOnClickListener(v -> actions.onOpenScriptLab());
        bRunJs.setOnClickListener(v -> {
            consoleManager.executeScript(activeWebView(), editor.getText().toString());
            toast("Executed in Console");
        });

        sv.addView(root);
        return sv;
    }

    // ==================== 6. TOOLS: UA, Performance, Viewport, Color Picker, Screenshot ====================
    private View buildToolsView() {
        ScrollView sv = new ScrollView(context);
        LinearLayout root = verticalLayout();
        root.setPadding(dp(12), dp(12), dp(12), dp(16));

        // Viewport Simulator
        root.addView(sectionLabel("DEVICE VIEWPORT SIMULATOR"));
        LinearLayout vpRow = horizontalLayout();
        Button vpMob = chipBtn("Mobile\n375px");
        Button vpTab = chipBtn("Tablet\n768px");
        Button vpDesk = chipBtn("Desktop\n1280px");
        Button vpReset = chipBtn("Reset");
        vpMob.setOnClickListener(v -> { actions.onSetViewportPreset("Mobile 375x667", 375, 667); actions.onCloseDevTools(); });
        vpTab.setOnClickListener(v -> { actions.onSetViewportPreset("Tablet 768x1024", 768, 1024); actions.onCloseDevTools(); });
        vpDesk.setOnClickListener(v -> { actions.onSetViewportPreset("Desktop 1280x720", 1280, 720); actions.onCloseDevTools(); });
        vpReset.setOnClickListener(v -> actions.onSetViewportPreset(null, -1, -1));
        vpRow.addView(vpMob); vpRow.addView(vpTab); vpRow.addView(vpDesk); vpRow.addView(vpReset);
        root.addView(vpRow);

        root.addView(spacer(12));
        root.addView(sectionLabel("PAGE UTILITIES"));
        LinearLayout utilRow = horizontalLayout();
        Button btnPicker = primaryBtn("Color Picker");
        Button btnShot = chipBtn("Screenshot");
        Button btnPerf = chipBtn("Performance");
        utilRow.addView(btnPicker); utilRow.addView(btnShot); utilRow.addView(btnPerf);
        root.addView(utilRow);

        TextView perfOut = monoOutputBox("Tap Performance to measure load timing & memory metrics.");
        LinearLayout.LayoutParams poLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        poLp.topMargin = dp(8);
        perfOut.setLayoutParams(poLp);
        root.addView(perfOut);

        btnPicker.setOnClickListener(v -> actions.onActivateColorPicker());
        btnShot.setOnClickListener(v -> {
            File file = browserManager.captureScreenshot(activeTab());
            if (file != null) {
                toast("Screenshot saved: " + file.getName());
                downloadManager.shareFile(context, file, "image/png");
            } else {
                toast("Could not capture screenshot");
            }
        });
        btnPerf.setOnClickListener(v -> {
            WebView wv = activeWebView();
            if (wv == null) { perfOut.setText("No active webpage."); return; }
            String js = "(function(){ const nav = performance.getEntriesByType('navigation')[0];" +
                    "const res = performance.getEntriesByType('resource').length;" +
                    "const mem = performance.memory ? Math.round(performance.memory.usedJSHeapSize/1048576)+' MB' : 'N/A';" +
                    "if(!nav) return JSON.stringify({resources:res, jsHeap:mem, domNodes:document.getElementsByTagName('*').length},null,2);" +
                    "return JSON.stringify({domInteractiveMs:Math.round(nav.domInteractive), domCompleteMs:Math.round(nav.domComplete)," +
                    "loadEventMs:Math.round(nav.loadEventEnd), transferKB:Math.round((nav.transferSize||0)/1024)," +
                    "resources:res, domNodes:document.getElementsByTagName('*').length, jsHeap:mem},null,2); })()";
            wv.evaluateJavascript(js, r -> perfOut.setText(ConsoleManager.unquoteJs(r)));
        });

        // User-Agent Editor
        root.addView(spacer(14));
        root.addView(sectionLabel("USER-AGENT EDITOR"));
        EditText uaInput = darkEditText("Custom User-Agent string");
        uaInput.setText(settings.getCustomUserAgent().isEmpty() ? BrowserManager.UA_MOBILE : settings.getCustomUserAgent());
        uaInput.setMinLines(2);
        root.addView(uaInput);

        LinearLayout uaPresets = horizontalLayout();
        uaPresets.setPadding(0, dp(6), 0, dp(6));
        Button uMob = chipBtn("Android");
        Button uDesk = chipBtn("Linux Desk");
        Button uFf = chipBtn("Firefox");
        Button uIos = chipBtn("iPhone");
        uMob.setOnClickListener(v -> uaInput.setText(BrowserManager.UA_MOBILE));
        uDesk.setOnClickListener(v -> uaInput.setText(BrowserManager.UA_DESKTOP));
        uFf.setOnClickListener(v -> uaInput.setText(BrowserManager.UA_FIREFOX));
        uIos.setOnClickListener(v -> uaInput.setText(BrowserManager.UA_IPHONE));
        uaPresets.addView(uMob); uaPresets.addView(uDesk); uaPresets.addView(uFf); uaPresets.addView(uIos);
        root.addView(uaPresets);

        Button applyUa = primaryBtn("Apply User-Agent & Reload");
        applyUa.setOnClickListener(v -> {
            settings.setCustomUserAgent(uaInput.getText().toString().trim());
            browserManager.applyUserAgent(activeTab());
            actions.onReloadActiveTab();
            toast("User-Agent updated");
        });
        root.addView(applyUa);

        sv.addView(root);
        return sv;
    }

    private void exportAllDebugLogs() {
        try {
            JSONObject bundle = new JSONObject();
            BrowserTab tab = activeTab();
            bundle.put("url", tab != null ? tab.url : "");
            bundle.put("title", tab != null ? tab.title : "");
            bundle.put("timestamp", System.currentTimeMillis());
            bundle.put("console", new JSONArray(consoleManager.exportAsJson()));
            bundle.put("network", new JSONArray(networkInspector.exportAsJson()));

            String name = "zuki_debug_" + System.currentTimeMillis() + ".json";
            File file = new File(downloadManager.getExportsDir(), name);
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(bundle.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            downloadManager.recordSavedFile(name, tab != null ? tab.url : "", "application/json", file, "Debug Log");
            downloadManager.shareFile(context, file, "application/json");
        } catch (Exception e) {
            toast("Export failed: " + e.getMessage());
        }
    }

    // --- UI Helpers ---
    private LinearLayout verticalLayout() {
        LinearLayout ll = new LinearLayout(context);
        ll.setOrientation(LinearLayout.VERTICAL);
        return ll;
    }

    private LinearLayout horizontalLayout() {
        LinearLayout ll = new LinearLayout(context);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        return ll;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(10);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(context.getColor(R.color.zuki_secondary));
        tv.setPadding(0, dp(4), 0, dp(6));
        return tv;
    }

    private TextView mutedText(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTextColor(context.getColor(R.color.zuki_text_muted));
        tv.setPadding(dp(8), dp(16), dp(8), dp(16));
        return tv;
    }

    private TextView monoOutputBox(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        tv.setTextColor(context.getColor(R.color.zuki_accent));
        tv.setBackgroundResource(R.drawable.bg_input);
        tv.setPadding(dp(10), dp(10), dp(10), dp(10));
        tv.setTextIsSelectable(true);
        return tv;
    }

    private EditText darkEditText(String hint) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setHintTextColor(context.getColor(R.color.zuki_text_muted));
        et.setTextColor(context.getColor(R.color.zuki_text_primary));
        et.setBackgroundResource(R.drawable.bg_input);
        et.setTextSize(12);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        return et;
    }

    private Button chipBtn(String text) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(11);
        b.setTextColor(context.getColor(R.color.zuki_text_primary));
        b.setBackgroundResource(R.drawable.bg_card_elevated);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.rightMargin = dp(6);
        b.setLayoutParams(lp);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setMinWidth(dp(44));
        return b;
    }

    private Button primaryBtn(String text) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(11);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(context.getColor(R.color.zuki_accent_text));
        b.setBackgroundColor(context.getColor(R.color.zuki_accent));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.rightMargin = dp(6);
        b.setLayoutParams(lp);
        b.setPadding(dp(12), 0, dp(12), 0);
        return b;
    }

    private View divider() {
        View v = new View(context);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        v.setBackgroundColor(context.getColor(R.color.zuki_border));
        return v;
    }

    private View spacer(int heightDp) {
        View v = new View(context);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        return v;
    }

    private void copyText(String text, String toastMsg) {
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Zuki DevTools", text == null ? "" : text));
            toast(toastMsg);
        }
    }

    private void toast(String msg) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
