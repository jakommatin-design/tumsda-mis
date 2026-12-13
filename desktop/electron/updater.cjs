const { app } = require('electron');

let lastStatus = {
  state: 'idle',
  currentVersion: app.getVersion(),
  message: 'Running latest installed version.',
};

function initAutoUpdater() {
  if (!app.isPackaged) {
    lastStatus = {
      state: 'dev',
      currentVersion: app.getVersion(),
      message: 'Auto-update checks run automatically in packaged Windows releases.',
    };
    return;
  }

  try {
    const { autoUpdater } = require('electron-updater');
    autoUpdater.autoDownload = false;
    autoUpdater.on('checking-for-update', () => {
      lastStatus = { state: 'checking', currentVersion: app.getVersion(), message: 'Checking for updates…' };
    });
    autoUpdater.on('update-available', (info) => {
      lastStatus = { state: 'available', currentVersion: app.getVersion(), message: `Update ${info.version} is available.` };
    });
    autoUpdater.on('update-not-available', () => {
      lastStatus = { state: 'up-to-date', currentVersion: app.getVersion(), message: 'You are on the latest version.' };
    });
    autoUpdater.on('error', () => {
      lastStatus = { state: 'offline', currentVersion: app.getVersion(), message: 'Update check skipped while offline.' };
    });
    autoUpdater.checkForUpdates().catch(() => {});
  } catch {
    lastStatus = {
      state: 'standby',
      currentVersion: app.getVersion(),
      message: 'Update feed configured for packaged release builds.',
    };
  }
}

function getUpdateStatus() {
  return lastStatus;
}

module.exports = { initAutoUpdater, getUpdateStatus };
