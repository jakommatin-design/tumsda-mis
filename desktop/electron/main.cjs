const { app, BrowserWindow, ipcMain, protocol, screen, session, shell } = require('electron');
const fs = require('node:fs/promises');
const path = require('node:path');
const { initAutoUpdater, getUpdateStatus } = require('./updater.cjs');

if (process.platform === 'win32') app.setAppUserModelId('org.tumsda.tdcmis');

protocol.registerSchemesAsPrivileged([
  {
    scheme: 'tumsda',
    privileges: { standard: true, secure: true, supportFetchAPI: true, corsEnabled: true },
  },
]);

const distDirectory = path.resolve(__dirname, '..', 'dist');
const stateFile = () => path.join(app.getPath('userData'), 'window-state.json');
let mainWindow;
let saveTimer;

function isTrustedAppUrl(value) {
  try {
    const url = new URL(value);
    return app.isPackaged
      ? url.protocol === 'tumsda:' && url.hostname === 'app'
      : url.origin === 'http://127.0.0.1:5173';
  } catch {
    return false;
  }
}

function configureCameraPermission() {
  const allowsCamera = (permission, details, fallbackUrl) => {
    const mediaTypes = details?.mediaTypes || [];
    const requestingUrl = details?.requestingUrl || fallbackUrl;
    return permission === 'media'
      && details?.isMainFrame === true
      && mediaTypes.includes('video')
      && !mediaTypes.includes('audio')
      && isTrustedAppUrl(requestingUrl);
  };

  session.defaultSession.setPermissionCheckHandler((webContents, permission, requestingOrigin, details) =>
    allowsCamera(permission, details, requestingOrigin));
  session.defaultSession.setPermissionRequestHandler((webContents, permission, callback, details) =>
    callback(allowsCamera(permission, details, webContents.getURL())));
}

async function readWindowBounds() {
  const defaults = { width: 1440, height: 920 };
  try {
    const saved = JSON.parse(await fs.readFile(stateFile(), 'utf8'));
    const width = Math.max(1024, Math.min(Number(saved.width) || defaults.width, 2400));
    const height = Math.max(640, Math.min(Number(saved.height) || defaults.height, 1800));
    const display = screen.getDisplayMatching({
      x: Number(saved.x) || 0,
      y: Number(saved.y) || 0,
      width,
      height,
    });
    const area = display.workArea;
    return {
      x: Math.max(area.x, Math.min(Number(saved.x) || area.x, area.x + area.width - width)),
      y: Math.max(area.y, Math.min(Number(saved.y) || area.y, area.y + area.height - height)),
      width: Math.min(width, area.width),
      height: Math.min(height, area.height),
    };
  } catch {
    return defaults;
  }
}

function saveWindowBounds() {
  if (!mainWindow || mainWindow.isDestroyed() || mainWindow.isMaximized() || mainWindow.isFullScreen()) return;
  clearTimeout(saveTimer);
  const bounds = mainWindow.getBounds();
  saveTimer = setTimeout(() => {
    fs.mkdir(path.dirname(stateFile()), { recursive: true })
      .then(() => fs.writeFile(stateFile(), JSON.stringify(bounds), 'utf8'))
      .catch(() => {});
  }, 250);
}

async function registerAppProtocol() {
  await protocol.handle('tumsda', async (request) => {
    const pathname = decodeURIComponent(new URL(request.url).pathname).replace(/^\/+/, '');
    const requestedFile = path.resolve(distDirectory, pathname || 'index.html');
    if (requestedFile !== distDirectory && !requestedFile.startsWith(`${distDirectory}${path.sep}`)) {
      return new Response('Not found', { status: 404 });
    }
    try {
      const content = await fs.readFile(requestedFile);
      const contentType = {
        '.css': 'text/css; charset=utf-8',
        '.html': 'text/html; charset=utf-8',
        '.js': 'text/javascript; charset=utf-8',
        '.jpg': 'image/jpeg',
        '.jpeg': 'image/jpeg',
        '.svg': 'image/svg+xml',
        '.woff2': 'font/woff2',
        '.woff': 'font/woff',
      }[path.extname(requestedFile).toLowerCase()] || 'application/octet-stream';
      return new Response(content, { headers: { 'Content-Type': contentType } });
    } catch {
      return new Response('Not found', { status: 404 });
    }
  });
}

async function createWindow() {
  mainWindow = new BrowserWindow({
    ...(await readWindowBounds()),
    ...(process.platform === 'win32' ? { icon: path.join(__dirname, '..', 'assets', 'church-icon.ico') } : {}),
    minWidth: 1024,
    minHeight: 640,
    show: false,
    title: 'TUMSDA MIS',
    backgroundColor: '#f3f5f7',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });

  mainWindow.once('ready-to-show', () => {
    if (mainWindow && !mainWindow.isDestroyed()) mainWindow.show();
  });
  setTimeout(() => {
    if (mainWindow && !mainWindow.isDestroyed() && !mainWindow.isVisible()) {
      mainWindow.show();
    }
  }, 1500);
  mainWindow.on('resize', saveWindowBounds);
  mainWindow.on('move', saveWindowBounds);
  mainWindow.on('close', () => {
    if (mainWindow && !mainWindow.isMaximized() && !mainWindow.isFullScreen()) {
      const bounds = mainWindow.getBounds();
      fs.mkdir(path.dirname(stateFile()), { recursive: true })
        .then(() => fs.writeFile(stateFile(), JSON.stringify(bounds), 'utf8'))
        .catch(() => {});
    }
  });
  mainWindow.on('closed', () => {
    clearTimeout(saveTimer);
    mainWindow = undefined;
  });
  const isExternalMessagingUrl = (url) => url.startsWith('https://wa.me/') || url.startsWith('sms:');
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (isExternalMessagingUrl(url)) {
      void shell.openExternal(url);
    }
    return { action: 'deny' };
  });
  mainWindow.webContents.on('will-navigate', (event, url) => {
    if (isExternalMessagingUrl(url)) {
      event.preventDefault();
      void shell.openExternal(url);
      return;
    }
    const allowed = app.isPackaged
      ? url.startsWith('tumsda://app/')
      : url.startsWith('http://127.0.0.1:5173/');
    if (!allowed) event.preventDefault();
  });

  if (app.isPackaged) {
    await mainWindow.loadURL('tumsda://app/');
  } else {
    await mainWindow.loadURL('http://127.0.0.1:5173/');
  }
}

const gotSingleInstanceLock = app.requestSingleInstanceLock();
if (!gotSingleInstanceLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.show();
      mainWindow.focus();
    }
  });

  app.whenReady().then(async () => {
    configureCameraPermission();
    await registerAppProtocol();
    ipcMain.handle('tumsda:update-status', () => getUpdateStatus());
    await createWindow();
    initAutoUpdater();
    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) void createWindow();
    });
  });
}

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});