const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('tumsdaDesktop', Object.freeze({
  version: process.env.npm_package_version || '0.1.0',
  getUpdateStatus: () => ipcRenderer.invoke('tumsda:update-status'),
}));