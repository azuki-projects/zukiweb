package com.zuki.browser;

/**
 * Provides a ready-to-paste specification prompt so users can generate valid
 * Zuki Browser plugin ZIP packages with any AI assistant and import them via
 * Plugins -> Import ZIP.
 */
public class PluginAiPrompt {
    public static String getPromptText() {
        return "Build a complete Zuki Browser plugin as a ZIP-ready folder with these 4 files ONLY:\n" +
                "  my-plugin/\n" +
                "    manifest.json\n" +
                "    main.js\n" +
                "    index.html\n" +
                "    style.css\n\n" +
                "RULES:\n" +
                "1. Output exact complete contents for all 4 files (no placeholders, no external CDNs, no Kotlin/Java).\n" +
                "2. manifest.json fields:\n" +
                "   - id: unique reverse-domain string using only [a-zA-Z0-9._-]\n" +
                "   - name, version, author, category (Utilities | Developer | Appearance | Productivity), icon (single emoji), description\n" +
                "   - main: \"main.js\", interface: \"index.html\", css: \"style.css\"\n" +
                "   - permissions: array containing ONLY the permissions needed from the list below.\n" +
                "3. Available Permissions:\n" +
                "   - \"browser.read\" -> URL, title, page HTML source\n" +
                "   - \"browser.navigation\" -> reload, goBack, goForward\n" +
                "   - \"browser.script\" -> run JS on active webpage (sensitive)\n" +
                "   - \"tabs.read\" -> list non-private tabs\n" +
                "   - \"tabs.manage\" -> create/close tabs (sensitive)\n" +
                "   - \"clipboard.write\" -> copy text to clipboard (sensitive)\n" +
                "   - \"ui.panel\" -> open/close HTML panel\n" +
                "   - \"ui.notification\" -> toast notifications\n" +
                "   - \"storage.local\" -> isolated key/value storage per plugin\n" +
                "   - \"devtools.read\" -> log to console & open inspector (sensitive)\n" +
                "   - \"cookies.session\" -> export/import current site cookies as pure JSON array [] (sensitive)\n\n" +
                "4. Controlled Promise-based Zuki JavaScript API (already injected into window.Zuki):\n" +
                "   - await Zuki.browser.getCurrentUrl()\n" +
                "   - await Zuki.browser.getTitle()\n" +
                "   - await Zuki.browser.getPageSource()\n" +
                "   - await Zuki.browser.reload() / goBack() / goForward()\n" +
                "   - await Zuki.browser.executePageScript(jsCode)\n" +
                "   - await Zuki.tabs.getAll() -> [{id, title, url, active}]\n" +
                "   - await Zuki.tabs.create(url) / close(tabId)\n" +
                "   - await Zuki.ui.showNotification(message)\n" +
                "   - await Zuki.ui.openPanel(html) / closePanel()\n" +
                "   - await Zuki.storage.get(key) / set(key, value) / remove(key)\n" +
                "   - await Zuki.session.exportFullJson() -> pure JSON array string [{domain, expirationDate?, hostOnly, httpOnly, name, path, sameSite, secure, session, storeId, value, id}]\n" +
                "   - await Zuki.session.importFullJson(jsonArrayString) -> imports cookies from []\n" +
                "   - await Zuki.devtools.log(message) / inspect()\n" +
                "   - await Zuki.clipboard.copy(text)\n\n" +
                "5. Theme colors (use dark UI): background #0D0D12, surface #17171F, border #2A2A36, accent #00E5A0, secondary #7777FF, text #FFFFFF.\n" +
                "6. In index.html, link style.css with <link rel=\"stylesheet\" href=\"style.css\"> and include <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">. Zuki automatically injects main.js and style.css safely.\n" +
                "7. Never use localStorage directly inside the plugin (it is disabled for isolation); always use Zuki.storage.get/set/remove.\n" +
                "8. Package the folder as a .zip file (with manifest.json at root or one folder deep) so I can import it in Zuki Browser -> Plugins -> Import ZIP.\n\n" +
                "Now create this plugin for me: [DESCRIBE YOUR PLUGIN IDEA HERE]";
    }
}
