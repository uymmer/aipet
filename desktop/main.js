// aipet 电脑版（Windows）：Electron 透明置顶桌宠 + 系统托盘
// 共享核心 core/index.html 与安卓版同一份；模型/配置/人设/对话只存本地 userData。
const { app, BrowserWindow, Tray, Menu, ipcMain, dialog, protocol, screen, nativeImage } =
  require('electron');
const fs = require('fs');
const path = require('path');
const modelStore = require('./model-store');

const ASPECT = 1.38;
const MIN_W = 180, MAX_W = 540, DEF_W = 260;

protocol.registerSchemesAsPrivileged([
  { scheme: 'aipet', privileges: { standard: true, secure: true, supportFetchAPI: true, corsEnabled: true } }
]);

let win = null;
let tray = null;
let panelOpen = false;
let normalBounds = null;
let dragAnchor = null;

function userData() { return app.getPath('userData'); }
function readJsonFile(name, fallback) {
  try { return JSON.parse(fs.readFileSync(path.join(userData(), name), 'utf8')); }
  catch (e) { return fallback; }
}
function writeJsonFile(name, value) {
  try { fs.writeFileSync(path.join(userData(), name), JSON.stringify(value)); } catch (e) {}
}
function readTextFile(name) {
  try { return fs.readFileSync(path.join(userData(), name), 'utf8'); } catch (e) { return ''; }
}
function writeTextFile(name, text) {
  try { fs.writeFileSync(path.join(userData(), name), text || ''); } catch (e) {}
}

let state = { outfit: 0, half: false, modelId: '', x: null, y: null, width: DEF_W };
function loadState() {
  const saved = readJsonFile('state.json', null);
  if (saved) state = Object.assign(state, saved);
}
function saveState() { writeJsonFile('state.json', state); }

const MIME = {
  '.html': 'text/html', '.js': 'text/javascript', '.json': 'application/json',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg',
  '.css': 'text/css', '.moc3': 'application/octet-stream'
};
function serveFile(filePath) {
  try {
    const data = fs.readFileSync(filePath);
    const ext = path.extname(filePath).toLowerCase();
    return new Response(data, { headers: { 'Content-Type': MIME[ext] || 'application/octet-stream' } });
  } catch (e) {
    return new Response('not found', { status: 404 });
  }
}

function clampToWorkArea(bounds) {
  const area = screen.getDisplayMatching(bounds).workArea;
  bounds.x = Math.max(area.x - bounds.width + 60, Math.min(bounds.x, area.x + area.width - 60));
  bounds.y = Math.max(area.y, Math.min(bounds.y, area.y + area.height - 60));
  return bounds;
}

function createWindow() {
  const width = Math.max(MIN_W, Math.min(MAX_W, state.width || DEF_W));
  const height = Math.round(width * ASPECT);
  const area = screen.getPrimaryDisplay().workArea;
  const x = state.x != null ? state.x : area.x + area.width - width - 24;
  const y = state.y != null ? state.y : area.y + Math.round(area.height / 3);
  win = new BrowserWindow({
    width, height, x, y,
    transparent: true, frame: false, resizable: false,
    alwaysOnTop: true, skipTaskbar: true, hasShadow: false,
    icon: path.join(__dirname, 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true, nodeIntegration: false,
      webSecurity: false // 允许直连用户填的 AI 接口（跨域）
    }
  });
  win.setAlwaysOnTop(true, 'screen-saver');
  win.loadURL('aipet://core/index.html');
  win.on('moved', () => {
    if (panelOpen) return;
    const b = win.getBounds();
    state.x = b.x; state.y = b.y; state.width = b.width;
    saveState();
  });
  win.on('closed', () => { win = null; });
}

function showWindow() {
  if (!win) createWindow();
  win.show();
  win.focus();
}
function openPanel(fn) {
  showWindow();
  win.webContents.executeJavaScript('window.' + fn + '&&' + fn + '()').catch(() => {});
}

function createTray() {
  const iconPath = path.join(__dirname, 'icon.png');
  let image = nativeImage.createFromPath(iconPath);
  if (!image.isEmpty()) image = image.resize({ width: 32, height: 32 });
  tray = new Tray(image);
  tray.setToolTip('aipet');
  const menu = Menu.buildFromTemplate([
    { label: '显示 / 隐藏', click: () => (win && win.isVisible() ? win.hide() : showWindow()) },
    { label: '和她聊天', click: () => openPanel('__petOpenChat') },
    { label: '模型管理', click: () => openPanel('__petOpenModels') },
    { label: 'AI 与人设设置', click: () => openPanel('__petOpenSettings') },
    { type: 'separator' },
    {
      label: '开机自启', type: 'checkbox',
      checked: app.getLoginItemSettings().openAtLogin,
      click: (item) => app.setLoginItemSettings({ openAtLogin: item.checked })
    },
    { type: 'separator' },
    { label: '退出 aipet', click: () => app.quit() }
  ]);
  tray.setContextMenu(menu);
  tray.on('click', () => (win && win.isVisible() ? win.hide() : showWindow()));
}

// ---- IPC：与安卓 Bridge 同名接口 ----
ipcMain.on('pet:getState', (e) => {
  e.returnValue = JSON.stringify({ outfit: state.outfit, half: state.half, modelId: state.modelId });
});
ipcMain.on('pet:saveState', (_e, outfit, half) => {
  state.outfit = outfit; state.half = !!half; saveState();
});
ipcMain.on('pet:saveModelId', (_e, id) => { state.modelId = id || ''; saveState(); });
ipcMain.on('pet:getConfig', (e) => { e.returnValue = readTextFile('config.json'); });
ipcMain.on('pet:saveConfig', (_e, json) => writeTextFile('config.json', json));
ipcMain.on('pet:getHistory', (e) => { e.returnValue = readTextFile('history.json'); });
ipcMain.on('pet:saveHistory', (_e, json) => writeTextFile('history.json', json));
ipcMain.on('pet:listModels', (e) => { e.returnValue = modelStore.listJson(userData()); });
ipcMain.handle('pet:deleteModel', (_e, id) => modelStore.deleteModel(userData(), id));
ipcMain.handle('pet:importModel', async () => {
  const result = await dialog.showOpenDialog(win, {
    title: '选择 Live2D 模型 zip 包',
    filters: [{ name: 'Live2D 模型包', extensions: ['zip'] }],
    properties: ['openFile']
  });
  if (result.canceled || !result.filePaths.length) {
    return JSON.stringify({ error: '已取消选择' });
  }
  return modelStore.importZip(userData(), result.filePaths[0]);
});
ipcMain.handle('pet:importModelPath', (_e, p) => modelStore.importZip(userData(), p));

ipcMain.on('pet:scaleBy', (_e, factor) => {
  if (!win || panelOpen || !(factor > 0)) return;
  const b = win.getBounds();
  const width = Math.max(MIN_W, Math.min(MAX_W, Math.round(b.width * factor)));
  win.setBounds(clampToWorkArea({ x: b.x, y: b.y, width, height: Math.round(width * ASPECT) }));
  state.width = width; saveState();
});
ipcMain.on('pet:close', () => { if (win) win.hide(); }); // 关闭=隐藏到托盘
ipcMain.on('pet:setPanelOpen', (_e, open) => {
  if (!win || open === panelOpen) return;
  if (open) {
    normalBounds = win.getBounds();
    const area = screen.getDisplayMatching(normalBounds).workArea;
    const width = Math.min(area.width - 16, 400);
    const height = Math.min(area.height - 16, 620);
    win.setBounds(clampToWorkArea({
      x: normalBounds.x + normalBounds.width - width,
      y: normalBounds.y + normalBounds.height - height,
      width, height
    }));
    panelOpen = true;
  } else {
    panelOpen = false;
    if (normalBounds) win.setBounds(clampToWorkArea(normalBounds));
  }
});
ipcMain.on('pet:dragStart', (_e, sx, sy) => {
  if (!win) return;
  const b = win.getBounds();
  dragAnchor = { sx, sy, x: b.x, y: b.y };
});
ipcMain.on('pet:dragMove', (_e, sx, sy) => {
  if (!win || !dragAnchor) return;
  const b = win.getBounds();
  win.setBounds(clampToWorkArea({
    x: dragAnchor.x + Math.round(sx - dragAnchor.sx),
    y: dragAnchor.y + Math.round(sy - dragAnchor.sy),
    width: b.width, height: b.height
  }));
});

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', showWindow);
  app.whenReady().then(() => {
    loadState();
    protocol.handle('aipet', (request) => {
      const url = new URL(request.url);
      const pathname = decodeURIComponent(url.pathname).replace(/^\//, '');
      if (url.hostname === 'core') {
        return serveFile(path.join(__dirname, 'core', pathname || 'index.html'));
      }
      if (url.hostname === 'user') {
        const base = modelStore.baseDir(userData());
        const target = path.join(base, pathname);
        if (!path.resolve(target).startsWith(path.resolve(base))) {
          return new Response('forbidden', { status: 403 });
        }
        return serveFile(target);
      }
      return new Response('not found', { status: 404 });
    });
    createWindow();
    createTray();
  });
  app.on('window-all-closed', (e) => e.preventDefault()); // 托盘常驻
}
