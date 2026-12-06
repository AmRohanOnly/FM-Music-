import { app, BrowserWindow, ipcMain, Menu, nativeImage, shell } from 'electron';
import path from 'path';
import type { Server } from 'http';
import { startServer } from '../server';

let mainWindow: BrowserWindow | null = null;
let serverInstance: Server | null = null;

function resolveAssetPath(...segments: string[]): string {
  const base = app.isPackaged ? app.getAppPath() : process.cwd();
  return path.join(base, 'electron', 'assets', ...segments);
}

function resolveDistPath(): string {
  const base = app.isPackaged ? app.getAppPath() : process.cwd();
  return path.join(base, 'dist');
}

async function createMainWindow() {
  const iconPath = resolveAssetPath('icon.png');
  const icon = nativeImage.createFromPath(iconPath);

  process.env.FM_APP_VERSION = app.getVersion();
  process.env.NODE_ENV = 'production';

  const { server, port } = await startServer({
    port: 0,
    host: '127.0.0.1',
    staticDistDir: resolveDistPath(),
    forceProdStatic: true,
    githubRepo: process.env.FM_GITHUB_REPO || 'AmRohanOnly/FM-Music-',
    appVersion: app.getVersion(),
  });
  serverInstance = server;

  const isWin = process.platform === 'win32';
  const isMac = process.platform === 'darwin';
  if (isMac) {
    Menu.setApplicationMenu(
      Menu.buildFromTemplate([
        { role: 'appMenu' },
        { role: 'editMenu' },
        { role: 'windowMenu' },
      ])
    );
  } else {
    Menu.setApplicationMenu(null);
  }

  mainWindow = new BrowserWindow({
    width: 1260,
    height: 840,
    minWidth: 880,
    minHeight: 620,
    title: 'FM Music',
    backgroundColor: '#000000',
    icon: icon.isEmpty() ? undefined : icon,
    autoHideMenuBar: !isMac,
    ...(isWin
      ? {
          titleBarStyle: 'hidden',
          titleBarOverlay: {
            color: '#000000',
            symbolColor: '#B8C4FF',
            height: 36,
          },
        }
      : isMac
      ? {
          titleBarStyle: 'hiddenInset',
          trafficLightPosition: { x: 14, y: 11 },
        }
      : {}),
    webPreferences: {
      preload: path.join(
        app.isPackaged ? app.getAppPath() : process.cwd(),
        'electron',
        'preload.cjs'
      ),
      contextIsolation: true,
      nodeIntegration: false,
      webSecurity: true,
    },
  });

  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://') || url.startsWith('http://')) {
      if (!url.startsWith(`http://127.0.0.1:${port}`)) {
        shell.openExternal(url).catch(() => {});
        return { action: 'deny' };
      }
    }
    return { action: 'allow' };
  });

  await mainWindow.loadURL(`http://127.0.0.1:${port}`);

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

ipcMain.handle('fm:open-external', async (_event, url: string) => {
  if (typeof url === 'string' && (url.startsWith('https://') || url.startsWith('http://'))) {
    await shell.openExternal(url);
    return true;
  }
  return false;
});

ipcMain.handle(
  'fm:update-titlebar',
  (_event, payload: { bgColor?: string; symbolColor?: string }) => {
    if (process.platform === 'win32' && mainWindow && typeof mainWindow.setTitleBarOverlay === 'function') {
      try {
        mainWindow.setTitleBarOverlay({
          color: payload?.bgColor || '#000000',
          symbolColor: payload?.symbolColor || '#B8C4FF',
          height: 36,
        });
      } catch {
        // Unsupported on older Windows builds
      }
    }
  }
);

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
    }
  });

  app.whenReady().then(() => {
    createMainWindow().catch((err) => {
      console.error('Failed to start FM Music desktop window:', err);
      app.quit();
    });

    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) {
        createMainWindow().catch(() => {});
      }
    });
  });

  app.on('window-all-closed', () => {
    if (serverInstance) {
      try {
        serverInstance.close();
      } catch {}
      serverInstance = null;
    }
    if (process.platform !== 'darwin') {
      app.quit();
    }
  });
}
