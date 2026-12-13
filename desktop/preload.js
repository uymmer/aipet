const { contextBridge, ipcRenderer, webUtils } = require('electron');

// 与安卓 Bridge 同名接口，共享核心 index.html 两边通用
contextBridge.exposeInMainWorld('ElectronBridge', {
  getState: () => ipcRenderer.sendSync('pet:getState'),
  saveState: (outfit, half) => ipcRenderer.send('pet:saveState', outfit, half),
  saveModelId: (id) => ipcRenderer.send('pet:saveModelId', id),
  scaleBy: (factor) => ipcRenderer.send('pet:scaleBy', factor),
  close: () => ipcRenderer.send('pet:close'),
  setPanelOpen: (open) => ipcRenderer.send('pet:setPanelOpen', open),
  dragStart: (x, y) => ipcRenderer.send('pet:dragStart', x, y),
  dragMove: (x, y) => ipcRenderer.send('pet:dragMove', x, y),
  getConfig: () => ipcRenderer.sendSync('pet:getConfig'),
  saveConfig: (json) => ipcRenderer.send('pet:saveConfig', json),
  getHistory: () => ipcRenderer.sendSync('pet:getHistory'),
  saveHistory: (json) => ipcRenderer.send('pet:saveHistory', json),
  listModels: () => ipcRenderer.sendSync('pet:listModels'),
  deleteModel: (id) => ipcRenderer.invoke('pet:deleteModel', id),
  importModel: () => ipcRenderer.invoke('pet:importModel'),
  importModelPath: (p) => ipcRenderer.invoke('pet:importModelPath', p),
  getPathForFile: (file) => {
    try { return webUtils.getPathForFile(file); } catch (e) { return file.path || ''; }
  }
});
