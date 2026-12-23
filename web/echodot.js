// EchoDot v0.10 · 开发者 shotamiao · https://github.com/shotamiao/EchoDot
// <echodot-status endpoint="https://status.example.com" credit></echodot-status>
(() => {
  if (customElements.get('echodot-status')) return;
  class EchoDotStatus extends HTMLElement {
    static get observedAttributes() { return ['endpoint','devices']; }
    constructor() {
      super();
      this.attachShadow({mode:'open'}).innerHTML = '<style>' +
        ':host{display:inline-flex;vertical-align:middle;align-items:center;gap:.65em;font:inherit;line-height:1.5}' +
        ':host([hidden]){display:none}a{display:none;color:inherit;font-size:.82em}:host([credit]) a{display:inline}' +
        'span{display:inline-flex;align-items:center;gap:.55em;white-space:nowrap}' +
        'i{width:.55em;height:.55em;flex:none;border-radius:100%;background:#929a9a;margin:0 .22em}' +
        '[data-state=online] i{background:var(--echodot-color,#0ba879);box-shadow:0 0 0 .22em #16b88924}' +
        '[data-state=unknown] i{background:transparent;box-shadow:inset 0 0 0 1.5px currentColor;opacity:.65}' +
        'small{font-size:.85em;opacity:.75}small:empty{display:none}</style>' +
        '<span role="status" aria-live="polite"><i aria-hidden="true"></i><bdi></bdi><small></small></span>' +
        '<a target="_blank" rel="noopener noreferrer" href="https://github.com/shotamiao/EchoDot" title="EchoDot v0.10 · 开发者 shotamiao · GitHub 项目">EchoDot ↗</a>';
      this.panel = this.shadowRoot.querySelector('span');
      this.visibility = () => this.refresh();
    }
    connectedCallback() {
      document.addEventListener('visibilitychange',this.visibility);
      window.addEventListener('online',this.visibility);
      window.addEventListener('offline',this.visibility);
      this.refresh();
    }
    disconnectedCallback() {
      document.removeEventListener('visibilitychange',this.visibility);
      window.removeEventListener('online',this.visibility);
      window.removeEventListener('offline',this.visibility);
      this.cancel();
    }
    attributeChangedCallback() {
      if (this.isConnected) this.refresh();
    }
    cancel() {
      clearTimeout(this.next);
      this.pending?.abort();
      this.pending = null;
    }
    render(data) {
      const online = data?.online;
      this.panel.dataset.state = online === true ? 'online' : online === false ? 'offline' : 'unknown';
      this.panel.querySelector('bdi').textContent = online === true ? '在线' :
        online === false ? '离线' : online === null ? '未公开' : data === null ? '状态未知' : '查询中';
      const names = [];
      if (online && this.hasAttribute('devices')) {
        const extra=Object.entries(data.devices||{}).filter(([id,value])=>
          !['windows','android'].includes(id) && value===true).length;
        if (data.devices?.windows===true) names.push('电脑');
        if (data.devices?.android===true) names.push('手机');
        if (extra) names.push((names.length?'另有 ':'')+extra+' 台设备');
      }
      this.panel.querySelector('small').textContent = names.join(' · ');
    }
    async refresh() {
      this.cancel();
      const endpoint = this.getAttribute('endpoint')?.trim();
      if (this.current !== endpoint) { this.current = endpoint; this.render(); }
      if (!endpoint || !navigator.onLine) { this.render(null); return; }
      if (document.hidden) return;
      const current = this.pending = new AbortController();
      const timeout = setTimeout(() => current.abort(),8000);
      try {
        const url = new URL('/v1/status',endpoint);
        if (/(?:^|\.)(?:example\.(?:com|org|net)|example|invalid|test)$/i.test(url.hostname.replace(/\.$/,'')))
          throw Error('Replace the example hostname');
        if (url.username || url.password) throw Error('Public address required');
        if (url.protocol !== 'https:' && url.hostname !== '127.0.0.1' && url.hostname !== 'localhost')
          throw Error('HTTPS required');
        const response = await fetch(url, {
          signal:current.signal,cache:'no-store',credentials:'omit',referrerPolicy:'no-referrer',redirect:'error'
        });
        if (!response.ok) throw Error('Unavailable');
        const data = await response.json();
        if (typeof data?.online !== 'boolean' && data?.online !== null) throw Error('Invalid status');
        if (this.pending === current) this.render(data);
      } catch {
        if (this.pending === current) this.render(null);
      } finally {
        clearTimeout(timeout);
        if (this.pending === current) this.next = setTimeout(() => this.refresh(),60000);
      }
    }
  }
  customElements.define('echodot-status',EchoDotStatus);
})();
