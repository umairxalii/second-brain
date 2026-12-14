// Gives the Second Brain page a few small abilities in the desktop app: Windows notifications, bring the window forward, Google sign-in through the normal browser, saving tailored CVs as PDFs.
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('sbDesktop', {
  isDesktop: true,
  notify: o => ipcRenderer.send('sb:notify', {
    title: String(o && o.title || ''), body: String(o && o.body || ''), kind: String(o && o.kind || ''), at: +(o && o.at) || 0,
    url: String(o && o.url || ''), join: String(o && o.join || ''), copy: String(o && o.copy || ''),
    chat: !!(o && o.chat), sticky: !!(o && o.sticky), sound: !(o && o.sound === false),
  }),
  // Notion Calendar-style upcoming-meeting popup (title, live countdown, Join), and the agenda the tray shows
  meeting: o => ipcRenderer.send('sb:meeting', {
    id: String(o && o.id || ''), title: String(o && o.title || ''), start: +(o && o.start) || 0, end: +(o && o.end) || 0,
    join: String(o && o.join || ''), loc: String(o && o.loc || ''), color: String(o && o.color || ''), sound: !(o && o.sound === false),
    emails: (Array.isArray(o && o.emails) ? o.emails : []).slice(0, 20).map(x => String(x || '')),
  }),
  agenda: list => ipcRenderer.send('sb:agenda', (Array.isArray(list) ? list : []).slice(0, 30).map(x => ({ id: String(x && x.id || ''), title: String(x && x.title || ''), start: +(x && x.start) || 0, end: +(x && x.end) || 0, join: String(x && x.join || '') }))),
  show: () => ipcRenderer.send('sb:show'),
  // a reminder card's "Open" button asks the page to go to a route (e.g. "myday")
  onGoto: cb => ipcRenderer.on('sb:goto', (e, h) => cb(String(h || ''))),
  signIn: hint => ipcRenderer.invoke('sb:signin', String(hint || '')),
  // tailored CVs: save as PDF into the folder he picked once
  saveCV: (html, name) => ipcRenderer.invoke('sb:savecv', { html: String(html || ''), name: String(name || '') }),
  cvFolder: choose => ipcRenderer.invoke('sb:cvfolder', !!choose),
  showCV: file => ipcRenderer.send('sb:showcv', String(file || '')),
});
