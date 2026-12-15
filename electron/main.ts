import { app, BrowserWindow, ipcMain, Menu, nativeImage, screen, shell } from 'electron';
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

interface SavedWindowState {
  x?: number;
  y?: number;
  width: number;
  height: number;
  isMaximized?: boolean;
}

function getWindowStatePath(): string {
  return path.join(app.getPath('userData'), 'window-state.json');
}

function loadSavedWindowState(): SavedWindowState {
  const defaults: SavedWindowState = { width: 1260, height: 840, isMaximized: false };
  try {
    const raw = fs.readFileSync(getWindowStatePath(), 'utf8');
    const parsed = JSON.parse(raw);
    const width = Math.max(880, Math.min(4096, Number(parsed?.width) || defaults.width));
    const height = Math.max(620, Math.min(2560, Number(parsed?.height) || defaults.height));
    const x = typeof parsed?.x === 'number' && Number.isFinite(parsed.x) ? parsed.x : undefined;
    const y = typeof parsed?.y === 'number' && Number.isFinite(parsed.y) ? parsed.y : undefined;
    const isMaximized = Boolean(parsed?.isMaximized);

    if (x !== undefined && y !== undefined) {
      const visibleOnDisplay = screen.getAllDisplays().some((d) => {
        const wa = d.workArea;
        return (
          x < wa.x + wa.width - 80 &&
          x + width > wa.x + 80 &&
          y < wa.y + wa.height - 60 &&
          y + height > wa.y + 60
        );
      });
      if (visibleOnDisplay) {
        return { x, y, width, height, isMaximized };
      }
    }
    return { width, height, isMaximized };
  } catch {
    return defaults;
  }
}

function saveWindowState(win: BrowserWindow) {
  try {
    if (win.isDestroyed()) return;
    const isMaximized = win.isMaximized();
    const bounds = isMaximized || win.isMinimized() ? win.getNormalBounds() : win.getBounds();
    const payload: SavedWindowState = {
      x: bounds.x,
      y: bounds.y,
      width: Math.max(880, bounds.width),
      height: Math.max(620, bounds.height),
      isMaximized,
    };
    fs.mkdirSync(app.getPath('userData'), { recursive: true });
    fs.writeFileSync(getWindowStatePath(), JSON.stringify(payload), 'utf8');
  } catch {
    // Ignore non-fatal state persistence error
  }
}

function isExpectedAppOrigin(rawUrl: string): boolean {
  if (activeServerPort <= 0) return false;
  const expectedOrigin = `http://127.0.0.1:${activeServerPort}`;
  return (
    rawUrl.startsWith(expectedOrigin) &&
    (rawUrl.length === expectedOrigin.length ||
      ['/', '?', '#'].includes(rawUrl[expectedOrigin.length]))
  );
}

function closeDesktopServer() {
  if (!serverInstance) return;
  try {
    if (typeof (serverInstance as any).closeAllConnections === 'function') {
      (serverInstance as any).closeAllConnections();
    }
    serverInstance.close();
  } catch {}
  serverInstance = null;
  activeServerPort = 0;
}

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

  if (!serverInstance || activeServerPort <= 0) {
    const { server, port } = await startDesktopServer(appVersion);
    serverInstance = server;
    activeServerPort = port;
  }
  const port = activeServerPort;
  const savedWindowState = loadSavedWindowState();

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
    width: savedWindowState.width,
    height: savedWindowState.height,
    ...(savedWindowState.x !== undefined && savedWindowState.y !== undefined
      ? { x: savedWindowState.x, y: savedWindowState.y }
      : {}),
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
      backgroundThrottling: false,
    },
  });

  if (savedWindowState.isMaximized) {
    mainWindow.maximize();
  }

  let saveBoundsTimer: ReturnType<typeof setTimeout> | null = null;
  const scheduleBoundsSave = () => {
    if (!mainWindow || mainWindow.isDestroyed()) return;
    if (saveBoundsTimer) clearTimeout(saveBoundsTimer);
    saveBoundsTimer = setTimeout(() => {
      if (mainWindow && !mainWindow.isDestroyed()) {
        saveWindowState(mainWindow);
      }
    }, 300);
  };
  mainWindow.on('resize', scheduleBoundsSave);
  mainWindow.on('move', scheduleBoundsSave);
  mainWindow.on('close', () => {
    if (saveBoundsTimer) {
      clearTimeout(saveBoundsTimer);
      saveBoundsTimer = null;
    }
    if (mainWindow) {
      saveWindowState(mainWindow);
    }
  });

  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://') || url.startsWith('http://')) {
      if (!isExpectedAppOrigin(url)) {
        shell.openExternal(url).catch(() => {});
        return { action: 'deny' };
      }
    }
    return { action: 'allow' };
  });

  mainWindow.webContents.on('will-navigate', (event, url) => {
    if ((url.startsWith('https://') || url.startsWith('http://')) && !isExpectedAppOrigin(url)) {
      event.preventDefault();
      shell.openExternal(url).catch(() => {});
    }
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
  if (!isExpectedAppOrigin(senderUrl)) {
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
      closeDesktopServer();
      app.quit();
    });
    return true;
  } catch {
    return false;
  }
});

ipcMain.handle('fm:open-external', async (event, url: string) => {
  const senderUrl = String(event.senderFrame?.url || event.sender?.getURL() || '');
  if (activeServerPort > 0 && !isExpectedAppOrigin(senderUrl)) {
    return false;
  }
  if (typeof url === 'string' && (url.startsWith('https://') || url.startsWith('http://'))) {
    await shell.openExternal(url);
    return true;
  }
  return false;
});

ipcMain.handle(
  'fm:update-titlebar',
  (event, payload: { bgColor?: string; symbolColor?: string }) => {
    const senderUrl = String(event.senderFrame?.url || event.sender?.getURL() || '');
    if (activeServerPort > 0 && !isExpectedAppOrigin(senderUrl)) {
      return;
    }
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
  if (process.platform === 'win32') {
    app.setAppUserModelId('com.fmmusic.client');
  }

  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      if (!mainWindow.isVisible()) mainWindow.show();
      mainWindow.focus();
    } else if (app.isReady()) {
      createMainWindow().catch(() => {});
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

  app.on('before-quit', () => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      saveWindowState(mainWindow);
    }
    closeDesktopServer();
  });

  app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') {
      closeDesktopServer();
      app.quit();
    }
  });
}
