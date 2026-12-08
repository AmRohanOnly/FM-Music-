import React from 'react';
import ReactDOM from 'react-dom/client';
import App from './App';
import './index.css';
import { publicAssetUrl } from './services/apiBase';

if (
  typeof window !== 'undefined' &&
  'serviceWorker' in navigator &&
  window.location.protocol.startsWith('http') &&
  !(window as any)?.fmDesktop?.isElectron
) {
  window.addEventListener('load', () => {
    navigator.serviceWorker.register(publicAssetUrl('sw.js')).catch(() => {});
  });
}

ReactDOM.createRoot(document.getElementById('root') as HTMLElement).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);
