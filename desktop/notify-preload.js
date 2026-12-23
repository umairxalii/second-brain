// Bridge for the reminder cards window: receive cards from the app, send back clicks and the height to show.
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('sbCards', {
  onAdd: cb => ipcRenderer.on('sbn:add', (e, card) => cb(card)),
  act: (id, act) => ipcRenderer.send('sbn:act', { id: String(id || ''), act: String(act || '') }),
  onRemove: cb => ipcRenderer.on('sbn:remove', (e, id) => cb(String(id || ''))), // the app takes a card away (e.g. the call ended)
  size: h => ipcRenderer.send('sbn:size', Math.round(+h || 0)),
});
