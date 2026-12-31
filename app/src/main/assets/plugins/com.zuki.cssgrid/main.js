const CssDebugger = {
  async toggleBoxes() {
    const res = await Zuki.browser.executePageScript(`(function(){
      let s = document.getElementById('__zuki_grid_dbg');
      if (s) { s.remove(); return 'OFF'; }
      s = document.createElement('style'); s.id='__zuki_grid_dbg';
      s.textContent = '* { outline: 1px solid rgba(0,229,160,0.45) !important; } div,section,main,header,footer { outline-color: rgba(119,119,255,0.6) !important; }';
      document.head.appendChild(s); return 'ON';
    })()`);
    Zuki.ui.showNotification("Layout boxes: " + res);
  },
  async toggleBadge() {
    await Zuki.browser.executePageScript(`(function(){
      let b = document.getElementById('__zuki_vp_badge');
      if (b) { b.remove(); return; }
      b = document.createElement('div'); b.id='__zuki_vp_badge';
      b.style.cssText = 'position:fixed;bottom:12px;right:12px;z-index:2147483647;background:#0D0D12ee;color:#00E5A0;border:1px solid #00E5A0;border-radius:8px;padding:6px 10px;font:bold 12px monospace;';
      const upd = () => { b.textContent = window.innerWidth + ' x ' + window.innerHeight + ' px'; };
      upd(); window.addEventListener('resize', upd);
      document.body.appendChild(b);
    })()`);
    Zuki.ui.showNotification("Toggled viewport badge");
  },
  async designMode() {
    const res = await Zuki.browser.executePageScript(`(function(){
      document.designMode = document.designMode === 'on' ? 'off' : 'on';
      return document.designMode;
    })()`);
    Zuki.ui.showNotification("designMode: " + res);
  }
};
