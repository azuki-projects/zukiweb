const SpeedNotes = {
  key: "notes_global",
  async init() {
    const url = await Zuki.browser.getCurrentUrl();
    const el = document.getElementById("page-url");
    if (el) el.textContent = url;
    const saved = await Zuki.storage.get(this.key);
    const box = document.getElementById("notes");
    if (box && saved) box.value = saved;
  },
  async save() {
    const box = document.getElementById("notes");
    await Zuki.storage.set(this.key, box ? box.value : "");
    Zuki.ui.showNotification("Notes saved securely");
  },
  async stampUrl() {
    const url = await Zuki.browser.getCurrentUrl();
    const box = document.getElementById("notes");
    if (box) box.value = (box.value ? box.value + "\n\n" : "") + "• " + url + "\n";
  },
  async copy() {
    const box = document.getElementById("notes");
    await Zuki.clipboard.copy(box ? box.value : "");
    Zuki.ui.showNotification("Copied notes");
  },
  async clear() {
    await Zuki.storage.remove(this.key);
    const box = document.getElementById("notes");
    if (box) box.value = "";
    Zuki.ui.showNotification("Notes cleared");
  }
};
window.addEventListener("DOMContentLoaded", () => SpeedNotes.init());
