const MetaInspector = {
  lastReport: "",
  async scan() {
    const script = `(function(){
      const metas = Array.from(document.querySelectorAll('meta')).map(m => ({
        name: m.getAttribute('name') || m.getAttribute('property') || m.getAttribute('charset') || 'meta',
        content: m.getAttribute('content') || ''
      })).slice(0, 25);
      return JSON.stringify({
        title: document.title,
        url: location.href,
        links: document.querySelectorAll('a').length,
        images: document.querySelectorAll('img').length,
        scripts: document.querySelectorAll('script').length,
        h1: document.querySelectorAll('h1').length,
        h2: document.querySelectorAll('h2').length,
        metas: metas
      }, null, 2);
    })()`;
    const raw = await Zuki.browser.executePageScript(script);
    this.lastReport = raw || "{}";
    const out = document.getElementById("report");
    if (out) out.textContent = this.lastReport;
    Zuki.ui.showNotification("SEO & Meta scan complete");
  },
  async copy() {
    if (!this.lastReport) await this.scan();
    await Zuki.clipboard.copy(this.lastReport);
    Zuki.ui.showNotification("Report copied to clipboard");
  }
};
window.addEventListener("DOMContentLoaded", () => MetaInspector.scan());
