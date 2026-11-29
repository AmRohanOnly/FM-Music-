import esbuild from 'esbuild';
import fs from 'fs';
import path from 'path';

fs.mkdirSync(path.resolve('dist-electron'), { recursive: true });

await esbuild.build({
  entryPoints: ['electron/main.ts'],
  bundle: true,
  platform: 'node',
  target: 'node20',
  format: 'cjs',
  outfile: 'dist-electron/main.cjs',
  external: ['electron', 'vite'],
  define: {
    'import.meta.url': '"file:///dist-electron/main.cjs"',
  },
  logLevel: 'info',
});
