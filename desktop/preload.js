// Gives the Second Brain page two small abilities in the desktop app: show a Windows notification and bring the window forward.
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('sbDesktop', {
  isDesktop: true,
  notify: o => ipcRenderer.send('sb:notify', {
    title: String(o && o.title || ''), body: String(o && o.body || ''),
    join: String(o && o.join || ''), sticky: !!(o && o.sticky),
  }),
  show: () => ipcRenderer.send('sb:show'),
});
