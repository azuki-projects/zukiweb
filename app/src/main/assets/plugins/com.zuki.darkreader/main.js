const DarkReader = {
  async apply(mode) {
    let css = "";
    let filter = "";
    if (mode === "invert") {
      filter = "invert(1) hue-rotate(180deg)";
      css = "img,video,canvas,picture{filter:invert(1) hue-rotate(180deg)!important;}";
    } else if (mode === "sepia") {
      filter = "sepia(0.45) brightness(0.92)";
    } else if (mode === "oled") {
      css = "html,body,div,section,main,article{background:#000!important;color:#eaeaea!important;border-color:#222!important;}a{color:#00E5A0!important;}";
    } else if (mode === "dim") {
      filter = "brightness(0.78) contrast(1.05)";
    }
    const js = `(function(){
      document.documentElement.style.filter = ${JSON.stringify(filter)};
      let s = document.getElementById('__zuki_dr_css');
      if (!s) { s = document.createElement('style'); s.id='__zuki_dr_css'; document.head.appendChild(s); }
      s.textContent = ${JSON.stringify(css)};
    })();`;
    await Zuki.browser.executePageScript(js);
    await Zuki.storage.set("preset", mode);
    const lbl = document.getElementById("active-mode");
    if (lbl) lbl.textContent = "Active: " + mode.toUpperCase();
    Zuki.ui.showNotification("Theme set to " + mode);
  },
  async init() {
    const saved = await Zuki.storage.get("preset");
    const lbl = document.getElementById("active-mode");
    if (lbl && saved) lbl.textContent = "Saved: " + saved.toUpperCase();
  }
};
window.addEventListener("DOMContentLoaded", () => DarkReader.init());
