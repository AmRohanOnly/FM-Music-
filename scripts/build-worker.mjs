import esbuild from 'esbuild';
import fs from 'fs';
import path from 'path';

fs.mkdirSync(path.resolve('dist-worker'), { recursive: true });

await esbuild.build({
  entryPoints: ['worker/index.ts'],
  bundle: true,
  platform: 'neutral',
  target: 'es2022',
  format: 'esm',
  mainFields: ['module', 'main'],
  conditions: ['workerd', 'worker', 'browser', 'module'],
  outfile: 'dist-worker/worker.js',
  minify: true,
  logLevel: 'info',
});
