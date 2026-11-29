const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('fmDesktop', {
  isElectron: true,
  platform: process.platform,
  appVersion: process.env.FM_APP_VERSION || '1.0.0',
  openExternal: (url) => ipcRenderer.invoke('fm:open-external', String(url || '')),
  updateTitleBar: (bgColor, symbolColor) =>
    ipcRenderer.invoke('fm:update-titlebar', { bgColor, symbolColor }),
});
