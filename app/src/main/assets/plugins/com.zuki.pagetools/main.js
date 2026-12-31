const ZukiPageTools = {
  async init() {
    try {
      const url = await Zuki.browser.getCurrentUrl();
      const title = await Zuki.browser.getTitle();
      const urlEl = document.getElementById("cur-url");
      const titleEl = document.getElementById("cur-title");
      if (urlEl) urlEl.textContent = url || "(no URL)";
      if (titleEl) titleEl.textContent = title || "(untitled)";
      Zuki.devtools.log("Zuki Page Tools v1.2.0 loaded for " + url);
    } catch (e) {
      Zuki.devtools.log("Init error: " + e);
    }
  },

  async copyUrl() {
    const url = await Zuki.browser.getCurrentUrl();
    await Zuki.clipboard.copy(url);
    Zuki.ui.showNotification("URL copied!");
  },

  async reload() {
    await Zuki.browser.reload();
    Zuki.ui.showNotification("Page reloaded");
  },

  async darkMode() {
    await Zuki.browser.executePageScript(`
      (function(){
        const cur = document.documentElement.style.filter;
        document.documentElement.style.filter =
          cur === "invert(1) hue-rotate(180deg)" ? "" : "invert(1) hue-rotate(180deg)";
        return document.documentElement.style.filter ? "ON" : "OFF";
      })();
    `);
    Zuki.ui.showNotification("Toggled dark CSS filter");
  },

  async showPageSource() {
    const html = await Zuki.browser.getPageSource();
    const box = document.getElementById("output-box");
    const pre = document.getElementById("output-pre");
    if (box && pre) {
      pre.textContent = html ? html.slice(0, 12000) : "(empty)";
      box.style.display = "block";
    }
    Zuki.devtools.log("Source length: " + (html ? html.length : 0));
  },

  async copyAiPluginPrompt() {
    try {
      const prompt = await Zuki.ai.getPluginPrompt();
      await Zuki.clipboard.copy(prompt);
      const box = document.getElementById("output-box");
      const pre = document.getElementById("output-pre");
      const lbl = document.getElementById("output-label");
      if (lbl) lbl.textContent = "AI PLUGIN ZIP PROMPT (COPIED)";
      if (box && pre) {
        pre.textContent = prompt;
        box.style.display = "block";
      }
      Zuki.ui.showNotification("AI Plugin ZIP prompt copied!");
    } catch (e) {
      Zuki.ui.showNotification("Failed: " + (e.message || e));
    }
  },

  async copyForAi() {
    const url = await Zuki.browser.getCurrentUrl();
    const title = await Zuki.browser.getTitle();
    const summary = await Zuki.browser.executePageScript(
      "(document.body && document.body.innerText ? document.body.innerText.slice(0, 1500) : '')"
    );
    const payload = "Title: " + title + "\nURL: " + url + "\n\nExcerpt:\n" + summary;
    await Zuki.clipboard.copy(payload);
    Zuki.ui.showNotification("Copied page context for AI!");
  }
};

window.addEventListener("DOMContentLoaded", () => ZukiPageTools.init());
