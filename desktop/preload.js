// Gives the Second Brain page a few small abilities in the desktop app: Windows notifications, bring the window forward, Google sign-in through the normal browser, saving tailored CVs as PDFs.
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('sbDesktop', {
  isDesktop: true,
  notify: o => ipcRenderer.send('sb:notify', {
    title: String(o && o.title || ''), body: String(o && o.body || ''),
    join: String(o && o.join || ''), copy: String(o && o.copy || ''), sticky: !!(o && o.sticky),
  }),
  show: () => ipcRenderer.send('sb:show'),
  signIn: hint => ipcRenderer.invoke('sb:signin', String(hint || '')),
  // tailored CVs: save as PDF into the folder he picked once
  saveCV: (html, name) => ipcRenderer.invoke('sb:savecv', { html: String(html || ''), name: String(name || '') }),
  cvFolder: choose => ipcRenderer.invoke('sb:cvfolder', !!choose),
  showCV: file => ipcRenderer.send('sb:showcv', String(file || '')),
});
