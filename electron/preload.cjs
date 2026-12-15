const { contextBridge, ipcRenderer } = require('electron');

const isWin = process.platform === 'win32';

contextBridge.exposeInMainWorld('fmDesktop', {
  isElectron: true,
  platform: process.platform,
  arch: process.arch,
  appVersion: process.env.FM_APP_VERSION || '1.0.0',
  hasNativeUpdater: isWin,
  openExternal: (url) => ipcRenderer.invoke('fm:open-external', String(url || '')),
  runInstaller: isWin
    ? (installerPath) => ipcRenderer.invoke('fm:run-installer', String(installerPath || ''))
    : undefined,
  updateTitleBar: (bgColor, symbolColor) =>
    ipcRenderer.invoke('fm:update-titlebar', { bgColor, symbolColor }),
});
