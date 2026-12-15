import fs from 'fs';
import path from 'path';
import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

const isGitHubPages = process.env.GITHUB_PAGES === '1';
const basePath = isGitHubPages ? '/FM-Music-/' : '/';

function multiHostSpaPlugin(base: string): Plugin {
  const normalizedBase = base.endsWith('/') ? base : `${base}/`;
  const scopeNoTrailing = normalizedBase === '/' ? '/' : normalizedBase.replace(/\/$/, '');

  return {
    name: 'fm-music-multi-host-spa',
    transformIndexHtml(html) {
      if (normalizedBase === '/') return html;
      return html
        .replace('href="/icon-192.png"', `href="${normalizedBase}icon-192.png"`)
        .replace('href="/app-icon.svg"', `href="${normalizedBase}app-icon.svg"`)
        .replace('href="/icon-180.png"', `href="${normalizedBase}icon-180.png"`)
        .replace('href="/manifest.webmanifest"', `href="${normalizedBase}manifest.webmanifest"`);
    },
    writeBundle(options) {
      const outDir = options.dir || path.resolve('dist');
      if (normalizedBase !== '/') {
        const indexPath = path.join(outDir, 'index.html');
        const notFoundPath = path.join(outDir, '404.html');
        if (fs.existsSync(indexPath)) {
          fs.copyFileSync(indexPath, notFoundPath);
        }

        const manifestPath = path.join(outDir, 'manifest.webmanifest');
        if (fs.existsSync(manifestPath)) {
          try {
            const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
            manifest.id = normalizedBase;
            manifest.start_url = `${normalizedBase}player?source=pwa`;
            manifest.scope = `${scopeNoTrailing}/`;
            if (Array.isArray(manifest.icons)) {
              manifest.icons = manifest.icons.map((ic: { src?: string }) => ({
                ...ic,
                src:
                  typeof ic?.src === 'string' && ic.src.startsWith('/')
                    ? `${normalizedBase}${ic.src.slice(1)}`
                    : ic.src,
              }));
            }
            fs.writeFileSync(manifestPath, JSON.stringify(manifest, null, 2));
          } catch {
            // keep default manifest if unparseable
          }
        }

        const swPath = path.join(outDir, 'sw.js');
        if (fs.existsSync(swPath)) {
          const sw = fs.readFileSync(swPath, 'utf8');
          const rewritten = sw
            .replace("'/',", `'${normalizedBase}',`)
            .replace("'/manifest.webmanifest'", `'${normalizedBase}manifest.webmanifest'`)
            .replace("'/icon-180.png'", `'${normalizedBase}icon-180.png'`)
            .replace("'/icon-192.png'", `'${normalizedBase}icon-192.png'`)
            .replace("'/icon-512.png'", `'${normalizedBase}icon-512.png'`)
            .replace("'/app-icon.svg'", `'${normalizedBase}app-icon.svg'`)
            .replace(/caches\.match\('\/'\)/g, `caches.match('${normalizedBase}')`);
          fs.writeFileSync(swPath, rewritten);
        }
      }
    },
  };
}

// https://vitejs.dev/config/
export default defineConfig({
  base: basePath,
  plugins: [react(), tailwindcss(), multiHostSpaPlugin(basePath)],
  build: {
    rollupOptions: {
      output: {
        manualChunks(id) {
          const normId = id.replace(/\\/g, '/');
          if (
            normId.includes('/node_modules/react/') ||
            normId.includes('/node_modules/react-dom/') ||
            normId.includes('/node_modules/scheduler/')
          ) {
            return 'vendor-react';
          }
          if (normId.includes('/node_modules/lucide-react/')) {
            return 'vendor-icons';
          }
          if (normId.includes('/node_modules/')) {
            return 'vendor';
          }
        },
      },
    },
  },
  server: {
    host: '0.0.0.0',
    port: 3000,
  },
});
