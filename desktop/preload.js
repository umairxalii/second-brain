// Gives the Second Brain page a few small abilities in the desktop app: Windows notifications, bring the window forward, Google sign-in through the normal browser.
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('sbDesktop', {
  isDesktop: true,
  notify: o => ipcRenderer.send('sb:notify', {
    title: String(o && o.title || ''), body: String(o && o.body || ''),
    join: String(o && o.join || ''), copy: String(o && o.copy || ''), sticky: !!(o && o.sticky),
  }),
  show: () => ipcRenderer.send('sb:show'),
  signIn: hint => ipcRenderer.invoke('sb:signin', String(hint || '')),
});
