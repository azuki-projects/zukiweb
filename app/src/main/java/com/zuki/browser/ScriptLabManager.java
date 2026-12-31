package com.zuki.browser;

import android.annotation.SuppressLint;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Built-in Script Lab IDE supporting JS, HTML, CSS, and JSON editing with
 * line numbers, syntax highlighting, auto-indent, formatting, SQLite script saving,
 * import/export, sandboxed execution with log capture, templates, and Plugin Creation Wizard.
 */
public class ScriptLabManager {
    private final Context context;
    private final StorageManager storage;
    private final PluginManager pluginManager;
    private final ConsoleManager consoleManager;
    private final TabManager tabManager;
    private final DownloadManager downloadManager;
    private final ScriptLabActions actions;

    private final Map<String, String> buffers = new HashMap<>();
    private String currentLang = CodeEditorView.LANG_JS;
    private View rootView;
    private CodeEditorView editor;
    private TextView logText;
    private ScrollView logScroll;
    private FrameLayout previewHost;
    private WebView sandboxWebView;
    private boolean previewVisible = false;

    public interface ScriptLabActions {
        void onCloseScriptLab();
        void onRequestImportScript();
        void onPluginCreated(PluginManifest manifest);
    }

    public static class SavedScript {
        public final long id;
        public final String name;
        public final String language;
        public final String code;

        public SavedScript(long id, String name, String language, String code) {
            this.id = id;
            this.name = name;
            this.language = language;
            this.code = code;
        }
    }

    public ScriptLabManager(Context context,
                            PluginManager pluginManager,
                            ConsoleManager consoleManager,
                            TabManager tabManager,
                            DownloadManager downloadManager,
                            ScriptLabActions actions) {
        this.context = context;
        this.storage = StorageManager.getInstance(context);
        this.pluginManager = pluginManager;
        this.consoleManager = consoleManager;
        this.tabManager = tabManager;
        this.downloadManager = downloadManager;
        this.actions = actions;

        buffers.put(CodeEditorView.LANG_JS,
                "// Zuki Script Lab — JavaScript Sandbox\n" +
                "const items = ['HTML', 'CSS', 'JS', 'Plugins'];\n" +
                "console.log('Running in Zuki Sandbox:', items.join(' • '));\n" +
                "const el = document.getElementById('demo');\n" +
                "if (el) el.textContent = 'Updated at ' + new Date().toLocaleTimeString();\n");
        buffers.put(CodeEditorView.LANG_HTML,
                "<div class=\"card\">\n" +
                "  <h2>⚡ Zuki Sandbox</h2>\n" +
                "  <p id=\"demo\">Tap Sandbox to execute live HTML + CSS + JS!</p>\n" +
                "  <button onclick=\"console.log('Button clicked!')\">Test Log</button>\n" +
                "</div>\n");
        buffers.put(CodeEditorView.LANG_CSS,
                "body {\n  background: #0D0D12;\n  color: #FFFFFF;\n  font-family: sans-serif;\n  padding: 16px;\n}\n" +
                ".card {\n  background: #17171F;\n  border: 1px solid #00E5A0;\n  border-radius: 14px;\n  padding: 16px;\n}\n" +
                "h2 { color: #00E5A0; }\n" +
                "button {\n  margin-top: 10px;\n  background: #7777FF;\n  color: #fff;\n  border: none;\n  border-radius: 10px;\n  padding: 10px 16px;\n}\n");
        buffers.put(CodeEditorView.LANG_JSON,
                "{\n  \"project\": \"Zuki Browser\",\n  \"engine\": \"WebView + Java\",\n  \"features\": [\"DevTools\", \"Plugins\", \"ScriptLab\"]\n}\n");
    }

    public View buildView(ViewGroup parent) {
        rootView = LayoutInflater.from(context).inflate(R.layout.panel_script_lab, parent, false);

        FrameLayout editorHost = rootView.findViewById(R.id.lab_editor_host);
        editor = new CodeEditorView(context);
        editor.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        editorHost.addView(editor);

        logText = rootView.findViewById(R.id.lab_log_text);
        logScroll = rootView.findViewById(R.id.lab_log_scroll);
        previewHost = rootView.findViewById(R.id.lab_preview_host);

        rootView.findViewById(R.id.lab_btn_close).setOnClickListener(v -> actions.onCloseScriptLab());
        rootView.findViewById(R.id.lab_btn_wizard).setOnClickListener(v -> showPluginWizard());

        rootView.findViewById(R.id.lab_lang_js).setOnClickListener(v -> switchLanguage(CodeEditorView.LANG_JS));
        rootView.findViewById(R.id.lab_lang_html).setOnClickListener(v -> switchLanguage(CodeEditorView.LANG_HTML));
        rootView.findViewById(R.id.lab_lang_css).setOnClickListener(v -> switchLanguage(CodeEditorView.LANG_CSS));
        rootView.findViewById(R.id.lab_lang_json).setOnClickListener(v -> switchLanguage(CodeEditorView.LANG_JSON));

        rootView.findViewById(R.id.lab_btn_run).setOnClickListener(v -> runInSandbox());
        rootView.findViewById(R.id.lab_btn_inject).setOnClickListener(v -> injectIntoActiveTab());
        rootView.findViewById(R.id.lab_btn_format).setOnClickListener(v -> {
            String formatted = CodeEditorView.formatCode(currentLang, editor.getText().toString());
            editor.setText(formatted);
            appendLog("Formatted " + currentLang + " buffer.");
        });
        rootView.findViewById(R.id.lab_btn_save).setOnClickListener(v -> showSaveDialog());
        rootView.findViewById(R.id.lab_btn_load).setOnClickListener(v -> showSavedScriptsDialog());
        rootView.findViewById(R.id.lab_btn_templates).setOnClickListener(v -> showTemplatesDialog());
        rootView.findViewById(R.id.lab_btn_import).setOnClickListener(v -> actions.onRequestImportScript());
        rootView.findViewById(R.id.lab_btn_export).setOnClickListener(v -> exportCurrentBuffer());

        TextView togglePreview = rootView.findViewById(R.id.lab_toggle_preview);
        togglePreview.setOnClickListener(v -> setPreviewMode(!previewVisible));
        rootView.findViewById(R.id.lab_clear_log).setOnClickListener(v -> logText.setText(""));

        switchLanguage(currentLang);
        return rootView;
    }

    public void loadImportedText(String filename, String content) {
        if (editor == null) return;
        String lower = filename == null ? "" : filename.toLowerCase();
        if (lower.endsWith(".html") || lower.endsWith(".htm")) switchLanguage(CodeEditorView.LANG_HTML);
        else if (lower.endsWith(".css")) switchLanguage(CodeEditorView.LANG_CSS);
        else if (lower.endsWith(".json")) switchLanguage(CodeEditorView.LANG_JSON);
        else switchLanguage(CodeEditorView.LANG_JS);
        editor.setText(content);
        buffers.put(currentLang, content);
        appendLog("Imported " + filename + " (" + content.length() + " chars)");
    }

    private void switchLanguage(String lang) {
        if (editor != null) {
            buffers.put(currentLang, editor.getText().toString());
        }
        currentLang = lang;
        updateLangChip(R.id.lab_lang_js, CodeEditorView.LANG_JS.equals(lang));
        updateLangChip(R.id.lab_lang_html, CodeEditorView.LANG_HTML.equals(lang));
        updateLangChip(R.id.lab_lang_css, CodeEditorView.LANG_CSS.equals(lang));
        updateLangChip(R.id.lab_lang_json, CodeEditorView.LANG_JSON.equals(lang));

        editor.setLanguage(lang);
        editor.setText(buffers.get(lang));
    }

    private void updateLangChip(int id, boolean active) {
        TextView tv = rootView.findViewById(id);
        tv.setBackgroundResource(active ? R.drawable.bg_badge_accent : R.drawable.bg_card_elevated);
        tv.setTextColor(context.getColor(active ? R.color.zuki_accent : R.color.zuki_text_secondary));
    }

    private void setPreviewMode(boolean showPreview) {
        previewVisible = showPreview;
        logScroll.setVisibility(showPreview ? View.GONE : View.VISIBLE);
        previewHost.setVisibility(showPreview ? View.VISIBLE : View.GONE);
        TextView label = rootView.findViewById(R.id.lab_out_label);
        TextView toggle = rootView.findViewById(R.id.lab_toggle_preview);
        label.setText(showPreview ? "LIVE SANDBOX PREVIEW" : "SANDBOX OUTPUT & LOGS");
        toggle.setText(showPreview ? "LOGS" : "PREVIEW");
    }

    public static final class SandboxWebChromeClient extends WebChromeClient {
        private final ScriptLabManager owner;
        public SandboxWebChromeClient(ScriptLabManager owner) { this.owner = owner; }
        @Override
        public boolean onConsoleMessage(ConsoleMessage cm) {
            if (cm != null) {
                owner.appendLog("[" + cm.messageLevel() + "] " + cm.message() + " (L" + cm.lineNumber() + ")");
            }
            return true;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void runInSandbox() {
        buffers.put(currentLang, editor.getText().toString());
        if (CodeEditorView.LANG_JSON.equals(currentLang)) {
            String raw = buffers.get(CodeEditorView.LANG_JSON);
            try {
                String pretty = CodeEditorView.formatCode(CodeEditorView.LANG_JSON, raw);
                editor.setText(pretty);
                setPreviewMode(false);
                appendLog("✓ Valid JSON (" + pretty.length() + " chars)");
            } catch (Exception e) {
                appendLog("✗ JSON Error: " + e.getMessage());
            }
            return;
        }

        if (sandboxWebView == null) {
            sandboxWebView = new WebView(context);
            WebSettings ws = sandboxWebView.getSettings();
            ws.setJavaScriptEnabled(true);
            ws.setAllowFileAccess(false);
            ws.setAllowContentAccess(false);
            ws.setDomStorageEnabled(false);
            sandboxWebView.setBackgroundColor(context.getColor(R.color.zuki_bg));
            sandboxWebView.setWebChromeClient(new SandboxWebChromeClient(this));
            previewHost.addView(sandboxWebView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        String doc = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                "<style>" + buffers.get(CodeEditorView.LANG_CSS) + "</style></head><body>" +
                buffers.get(CodeEditorView.LANG_HTML) +
                "<script>try {\n" + buffers.get(CodeEditorView.LANG_JS) + "\n} catch(e) { console.error(e.message || e); }</script>" +
                "</body></html>";

        setPreviewMode(true);
        appendLog("▶ Running sandbox bundle…");
        sandboxWebView.loadDataWithBaseURL("about:blank", doc, "text/html", "UTF-8", null);
    }

    private void injectIntoActiveTab() {
        buffers.put(currentLang, editor.getText().toString());
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.webView == null) {
            toast("No active browser tab");
            return;
        }
        String code = buffers.get(currentLang);
        if (CodeEditorView.LANG_CSS.equals(currentLang)) {
            String js = "(function(){ let s=document.getElementById('__zuki_lab_css'); if(!s){s=document.createElement('style');s.id='__zuki_lab_css';document.head.appendChild(s);} s.textContent="
                    + org.json.JSONObject.quote(code) + "; return 'Lab CSS injected'; })()";
            consoleManager.executeScript(tab.webView, js);
            appendLog("Injected CSS into active tab: " + tab.title);
            toast("CSS injected into page");
        } else if (CodeEditorView.LANG_JS.equals(currentLang)) {
            consoleManager.executeScript(tab.webView, code);
            setPreviewMode(false);
            appendLog("Executed JS on active tab: " + tab.title);
            toast("JS executed on page");
        } else {
            toast("Switch to JS or CSS tab to inject onto active page");
        }
    }

    private void showSaveDialog() {
        buffers.put(currentLang, editor.getText().toString());
        EditText nameInput = new EditText(context);
        nameInput.setHint("Script name (e.g. DarkCardDemo)");
        nameInput.setTextColor(context.getColor(R.color.zuki_text_primary));
        nameInput.setPadding(48, 32, 48, 32);
        new AlertDialog.Builder(context)
                .setTitle("Save " + currentLang + " Script")
                .setView(nameInput)
                .setPositiveButton("Save", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) name = "Untitled_" + currentLang;
                    ContentValues cv = new ContentValues();
                    cv.put("name", name);
                    cv.put("language", currentLang);
                    cv.put("code", editor.getText().toString());
                    cv.put("updated_at", System.currentTimeMillis());
                    storage.getWritableDatabase().insert("scripts", null, cv);
                    appendLog("Saved script: " + name);
                    toast("Saved " + name);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showSavedScriptsDialog() {
        List<SavedScript> list = loadSavedScripts();
        if (list.isEmpty()) {
            toast("No saved scripts yet");
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            labels[i] = "[" + list.get(i).language + "] " + list.get(i).name;
        }
        new AlertDialog.Builder(context)
                .setTitle("Saved Scripts")
                .setItems(labels, (d, idx) -> {
                    SavedScript s = list.get(idx);
                    switchLanguage(s.language);
                    editor.setText(s.code);
                    appendLog("Loaded: " + s.name);
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private List<SavedScript> loadSavedScripts() {
        List<SavedScript> list = new ArrayList<>();
        try (Cursor c = storage.getReadableDatabase().query("scripts",
                new String[]{"id", "name", "language", "code"},
                null, null, null, null, "updated_at DESC")) {
            while (c.moveToNext()) {
                list.add(new SavedScript(c.getLong(0), c.getString(1), c.getString(2), c.getString(3)));
            }
        }
        return list;
    }

    private void showTemplatesDialog() {
        String[] names = {
                "Zuki Plugin Starter (JS + HTML + CSS)",
                "DOM Element Counter (JS)",
                "Midnight Theme CSS",
                "JSON API Fetch Demo (JS)",
                "Interactive HTML Counter"
        };
        new AlertDialog.Builder(context)
                .setTitle("Load Template")
                .setItems(names, (d, i) -> {
                    switch (i) {
                        case 0:
                            buffers.put(CodeEditorView.LANG_JS,
                                    "const MyPlugin = {\n  async run() {\n    const url = await Zuki.browser.getCurrentUrl();\n    const title = await Zuki.browser.getTitle();\n    document.getElementById('out').textContent = title + '\\n' + url;\n    Zuki.ui.showNotification('Plugin ran!');\n  }\n};");
                            buffers.put(CodeEditorView.LANG_HTML,
                                    "<div class='card'>\n  <h2>⚡ My Zuki Plugin</h2>\n  <button onclick='MyPlugin.run()'>Inspect Active Tab</button>\n  <pre id='out'>Tap above</pre>\n</div>");
                            buffers.put(CodeEditorView.LANG_CSS,
                                    "body{background:#0D0D12;color:#fff;font-family:sans-serif;padding:16px}.card{background:#17171F;border:1px solid #2A2A36;border-radius:14px;padding:16px}button{width:100%;padding:12px;margin:10px 0;background:#00E5A0;color:#071A14;border:none;border-radius:10px;font-weight:bold}pre{font-size:11px;color:#00E5A0;white-space:pre-wrap}");
                            switchLanguage(CodeEditorView.LANG_JS);
                            break;
                        case 1:
                            switchLanguage(CodeEditorView.LANG_JS);
                            editor.setText("const stats = {\n  links: document.querySelectorAll('a').length,\n  images: document.querySelectorAll('img').length,\n  buttons: document.querySelectorAll('button').length,\n  scripts: document.querySelectorAll('script').length\n};\nconsole.log('DOM Stats:', JSON.stringify(stats, null, 2));");
                            break;
                        case 2:
                            switchLanguage(CodeEditorView.LANG_CSS);
                            editor.setText("html, body { background: #0A0A10 !important; color: #EAEAF2 !important; }\na { color: #00E5A0 !important; }\nimg { opacity: 0.92; }");
                            break;
                        case 3:
                            switchLanguage(CodeEditorView.LANG_JS);
                            editor.setText("fetch('https://httpbin.org/json')\n  .then(r => r.json())\n  .then(d => console.log('JSON:', JSON.stringify(d, null, 2)))\n  .catch(e => console.error(e));");
                            break;
                        case 4:
                            buffers.put(CodeEditorView.LANG_HTML,
                                    "<div class='card'><h2>Counter: <span id='n'>0</span></h2><button onclick='inc()'>+ Increment</button></div>");
                            buffers.put(CodeEditorView.LANG_JS,
                                    "let count = 0;\nfunction inc() {\n  count++;\n  document.getElementById('n').textContent = count;\n  console.log('Count is now', count);\n}");
                            switchLanguage(CodeEditorView.LANG_HTML);
                            break;
                    }
                    appendLog("Loaded template: " + names[i]);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void exportCurrentBuffer() {
        buffers.put(currentLang, editor.getText().toString());
        String ext = currentLang.toLowerCase();
        String name = "zuki_script_" + System.currentTimeMillis() + "." + ext;
        File file = new File(downloadManager.getExportsDir(), name);
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(buffers.get(currentLang).getBytes(StandardCharsets.UTF_8));
            downloadManager.recordSavedFile(name, "script-lab", "text/plain", file, "Script Export");
            downloadManager.shareFile(context, file, "text/plain");
        } catch (Exception e) {
            toast("Export failed: " + e.getMessage());
        }
    }

    /**
     * Interactive Plugin Creation Wizard creating a complete live plugin directly
     * from the current Script Lab JS/HTML/CSS buffers into ZukiBrowser/plugins/.
     */
    public void showPluginWizard() {
        if (editor != null) buffers.put(currentLang, editor.getText().toString());

        ScrollView sv = new ScrollView(context);
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(48, 24, 48, 16);

        EditText idIn = wizardInput("Plugin ID (e.g. com.dev.mytool)", "com.dev.customtool");
        EditText nameIn = wizardInput("Display Name", "My Custom Tool");
        EditText authorIn = wizardInput("Author", "Developer");
        EditText descIn = wizardInput("Description", "Created inside Zuki Script Lab.");

        CheckBox pRead = wizardCheck("browser.read (URL / Title / Source)", true);
        CheckBox pNav = wizardCheck("browser.navigation (Reload / Back / Forward)", true);
        CheckBox pScript = wizardCheck("browser.script (Run JS on page - Sensitive)", true);
        CheckBox pClip = wizardCheck("clipboard.write (Copy text - Sensitive)", true);
        CheckBox pNotify = wizardCheck("ui.notification (Toast alerts)", true);
        CheckBox pStorage = wizardCheck("storage.local (Isolated storage)", true);
        CheckBox pPanel = wizardCheck("ui.panel (Open HTML panel)", true);
        CheckBox pSession = wizardCheck("cookies.session (Cookie & session login JSON - Sensitive)", false);

        form.addView(idIn); form.addView(nameIn); form.addView(authorIn); form.addView(descIn);
        form.addView(pRead); form.addView(pNav); form.addView(pScript);
        form.addView(pClip); form.addView(pNotify); form.addView(pStorage); form.addView(pPanel);
        form.addView(pSession);
        sv.addView(form);

        new AlertDialog.Builder(context)
                .setTitle("Plugin Creation Wizard")
                .setMessage("Packages your current Script Lab JS, HTML & CSS buffers into an installed Zuki plugin.")
                .setView(sv)
                .setPositiveButton("Create & Install", (d, w) -> {
                    String pid = idIn.getText().toString().trim().replaceAll("[^a-zA-Z0-9._-]", "");
                    if (pid.isEmpty()) pid = "com.dev.plugin" + System.currentTimeMillis();
                    PluginManifest m = new PluginManifest();
                    m.id = pid;
                    m.name = nameIn.getText().toString().trim().isEmpty() ? pid : nameIn.getText().toString().trim();
                    m.version = "1.0.0";
                    m.author = authorIn.getText().toString().trim();
                    m.category = "Developer";
                    m.icon = "🛠️";
                    m.description = descIn.getText().toString().trim();
                    m.mainJs = "main.js";
                    m.interfaceHtml = "index.html";
                    m.cssFile = "style.css";
                    List<String> perms = new ArrayList<>();
                    if (pRead.isChecked()) perms.add(PluginPermissionManager.PERM_BROWSER_READ);
                    if (pNav.isChecked()) perms.add(PluginPermissionManager.PERM_BROWSER_NAV);
                    if (pScript.isChecked()) perms.add(PluginPermissionManager.PERM_BROWSER_SCRIPT);
                    if (pClip.isChecked()) perms.add(PluginPermissionManager.PERM_CLIPBOARD_WRITE);
                    if (pNotify.isChecked()) perms.add(PluginPermissionManager.PERM_UI_NOTIFY);
                    if (pStorage.isChecked()) perms.add(PluginPermissionManager.PERM_STORAGE);
                    if (pPanel.isChecked()) perms.add(PluginPermissionManager.PERM_UI_PANEL);
                    if (pSession.isChecked()) perms.add(PluginPermissionManager.PERM_COOKIES_SESSION);
                    m.permissions = perms;

                    String html = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><link rel='stylesheet' href='style.css'></head><body>"
                            + buffers.get(CodeEditorView.LANG_HTML) + "</body></html>";

                    if (pluginManager.installOrUpdateCustom(m,
                            buffers.get(CodeEditorView.LANG_JS),
                            html,
                            buffers.get(CodeEditorView.LANG_CSS))) {
                        toast("Installed plugin: " + m.name);
                        actions.onPluginCreated(m);
                    } else {
                        toast("Failed to create plugin");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText wizardInput(String hint, String value) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setText(value);
        et.setTextColor(context.getColor(R.color.zuki_text_primary));
        et.setHintTextColor(context.getColor(R.color.zuki_text_muted));
        et.setTextSize(13);
        return et;
    }

    private CheckBox wizardCheck(String label, boolean checked) {
        CheckBox cb = new CheckBox(context);
        cb.setText(label);
        cb.setChecked(checked);
        cb.setTextColor(context.getColor(R.color.zuki_text_secondary));
        cb.setTextSize(12);
        return cb;
    }

    private void appendLog(String line) {
        if (logText == null) return;
        String cur = logText.getText().toString();
        logText.setText(cur.isEmpty() ? line : cur + "\n" + line);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void toast(String msg) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
    }
}
