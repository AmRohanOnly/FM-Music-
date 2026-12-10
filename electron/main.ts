import { app, BrowserWindow, ipcMain, Menu, nativeImage, shell } from 'electron';
import path from 'path';
import fs from 'fs';
import os from 'os';
import { spawn } from 'child_process';
import type { Server } from 'http';
import { startServer } from '../server';

let mainWindow: BrowserWindow | null = null;
let serverInstance: Server | null = null;
let activeServerPort = 0;

const PREFERRED_DESKTOP_PORTS = [47321, 47322, 47323];

function resolveAssetPath(...segments: string[]): string {
  const base = app.isPackaged ? app.getAppPath() : process.cwd();
  return path.join(base, 'electron', 'assets', ...segments);
}

function resolveDistPath(): string {
  const base = app.isPackaged ? app.getAppPath() : process.cwd();
  return path.join(base, 'dist');
}

async function startDesktopServer(appVersion: string) {
  const baseOptions = {
    host: '127.0.0.1',
    staticDistDir: resolveDistPath(),
    forceProdStatic: true,
    githubRepo: process.env.FM_GITHUB_REPO || 'AmRohanOnly/FM-Music-',
    appVersion,
  };

  for (const candidatePort of PREFERRED_DESKTOP_PORTS) {
    try {
      return await startServer({ ...baseOptions, port: candidatePort });
    } catch (err: any) {
      const code = err?.code;
      if (code === 'EADDRINUSE' || code === 'EACCES') {
        continue;
      }
      throw err;
    }
  }

  return startServer({ ...baseOptions, port: 0 });
}

async function createMainWindow() {
  const iconPath = resolveAssetPath('icon.png');
  const icon = nativeImage.createFromPath(iconPath);

  const appVersion = app.getVersion();
  process.env.FM_APP_VERSION = appVersion;
  process.env.NODE_ENV = 'production';

  const { server, port } = await startDesktopServer(appVersion);
  serverInstance = server;
  activeServerPort = port;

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
      sandbox: false,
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

ipcMain.handle('fm:run-installer', async (event, rawInstallerPath: string) => {
  if (process.platform !== 'win32' || activeServerPort <= 0) {
    return false;
  }
  const senderUrl = String(event.senderFrame?.url || event.sender?.getURL() || '');
  const expectedOrigin = `http://127.0.0.1:${activeServerPort}`;
  if (
    !senderUrl.startsWith(expectedOrigin) ||
    (senderUrl.length > expectedOrigin.length &&
      !['/', '?', '#'].includes(senderUrl[expectedOrigin.length]))
  ) {
    return false;
  }
  if (typeof rawInstallerPath !== 'string' || !rawInstallerPath || rawInstallerPath.includes('\0')) {
    return false;
  }
  if (rawInstallerPath.split(/[\\/]/).includes('..')) {
    return false;
  }

  try {
    const updateDir = path.join(os.tmpdir(), 'FMMusicUpdate');
    if (!fs.existsSync(updateDir)) return false;
    const canonUpdateDir = fs.realpathSync(updateDir);
    const resolved = path.resolve(rawInstallerPath);
    if (!resolved.toLowerCase().endsWith('.exe')) return false;

    const lstat = fs.lstatSync(resolved);
    if (!lstat.isFile() || lstat.isSymbolicLink()) return false;

    const canonInstaller = fs.realpathSync(resolved);
    const dirPrefix = canonUpdateDir.endsWith(path.sep) ? canonUpdateDir : `${canonUpdateDir}${path.sep}`;
    if (!canonInstaller.toLowerCase().startsWith(dirPrefix.toLowerCase())) {
      return false;
    }

    const child = spawn(canonInstaller, ['/S'], {
      cwd: canonUpdateDir,
      detached: true,
      stdio: 'ignore',
      windowsHide: true,
    });
    child.unref();

    setImmediate(() => {
      if (serverInstance) {
        try {
          serverInstance.close();
        } catch {}
        serverInstance = null;
      }
      app.quit();
    });
    return true;
  } catch {
    return false;
  }
});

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
