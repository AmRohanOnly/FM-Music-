import esbuild from 'esbuild';
import fs from 'fs';
import path from 'path';

fs.mkdirSync(path.resolve('dist-server'), { recursive: true });

await esbuild.build({
  entryPoints: ['server.ts'],
  bundle: true,
  platform: 'node',
  target: 'node20',
  format: 'cjs',
  outfile: 'dist-server/server.cjs',
  external: ['vite'],
  define: {
    'import.meta.url': '"file:///dist-server/server.cjs"',
  },
  minify: true,
  logLevel: 'info',
});
