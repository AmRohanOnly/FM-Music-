import { apiUrl } from './apiBase';
import { Track } from '../data/musicCatalog';
import { musicNetworkClient } from './musicNetworkClient';

/**
 * IndexedDB offline audio blob store for Web / macOS / iOS browsers when a local
 * desktop filesystem backend (/api/downloads/save) is not present.
 */

const OFFLINE_DB_NAME = 'fm_offline_audio_v1';
const OFFLINE_DB_VERSION = 1;
const OFFLINE_STORE_NAME = 'audio_blobs';

interface StoredAudioRecord {
  trackId: string;
  mimeType: string;
  sizeBytes: number;
  savedAt: string;
  blob: Blob;
}

const activeObjectUrlCache = new Map<string, string>();

function openOfflineAudioDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (typeof window === 'undefined' || !('indexedDB' in window)) {
      reject(new Error('IndexedDB unavailable'));
      return;
    }
    const req = window.indexedDB.open(OFFLINE_DB_NAME, OFFLINE_DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(OFFLINE_STORE_NAME)) {
        db.createObjectStore(OFFLINE_STORE_NAME, { keyPath: 'trackId' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error || new Error('Failed to open offline audio store'));
  });
}

export async function saveOfflineAudioBlob(
  trackId: string,
  blob: Blob,
  mimeType = 'audio/mp4'
): Promise<boolean> {
  try {
    if (!trackId || !blob || blob.size < 4096) return false;
    const db = await openOfflineAudioDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readwrite');
      tx.objectStore(OFFLINE_STORE_NAME).put({
        trackId,
        mimeType: mimeType || blob.type || 'audio/mp4',
        sizeBytes: blob.size,
        savedAt: new Date().toISOString(),
        blob,
      } satisfies StoredAudioRecord);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error || new Error('Failed to save offline audio'));
    });
    const prevUrl = activeObjectUrlCache.get(trackId);
    if (prevUrl) {
      URL.revokeObjectURL(prevUrl);
      activeObjectUrlCache.delete(trackId);
    }
    return true;
  } catch {
    return false;
  }
}

export async function getOfflineAudioPlaybackUrl(
  trackId: string
): Promise<{ url: string; mimeType: string } | null> {
  try {
    if (!trackId) return null;
    const existingUrl = activeObjectUrlCache.get(trackId);
    if (existingUrl) {
      return { url: existingUrl, mimeType: 'audio/mp4' };
    }
    const db = await openOfflineAudioDb();
    const record = await new Promise<StoredAudioRecord | null>((resolve, reject) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readonly');
      const req = tx.objectStore(OFFLINE_STORE_NAME).get(trackId);
      req.onsuccess = () => resolve((req.result as StoredAudioRecord | undefined) || null);
      req.onerror = () => reject(req.error || new Error('Failed to read offline audio'));
    });
    if (!record?.blob || record.blob.size < 4096) return null;
    const objectUrl = URL.createObjectURL(record.blob);
    activeObjectUrlCache.set(trackId, objectUrl);
    return { url: objectUrl, mimeType: record.mimeType || record.blob.type || 'audio/mp4' };
  } catch {
    return null;
  }
}

export async function deleteOfflineAudioBlob(trackId: string): Promise<void> {
  try {
    const prevUrl = activeObjectUrlCache.get(trackId);
    if (prevUrl) {
      URL.revokeObjectURL(prevUrl);
      activeObjectUrlCache.delete(trackId);
    }
    if (!trackId) return;
    const db = await openOfflineAudioDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readwrite');
      tx.objectStore(OFFLINE_STORE_NAME).delete(trackId);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch {
    // ignore cleanup failures
  }
}

export async function listOfflineAudioTrackIds(): Promise<Set<string>> {
  try {
    const db = await openOfflineAudioDb();
    return await new Promise<Set<string>>((resolve) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readonly');
      const req = tx.objectStore(OFFLINE_STORE_NAME).getAllKeys();
      req.onsuccess = () => {
        const keys = Array.isArray(req.result) ? req.result.map((k) => String(k)) : [];
        resolve(new Set(keys));
      };
      req.onerror = () => resolve(new Set());
    });
  } catch {
    return new Set();
  }
}

async function fetchAudioBlobWithFailover(
  videoId: string,
  track: Track
): Promise<{ blob: Blob; mimeType: string } | null> {
  const excluded: string[] = [];
  for (let attempt = 0; attempt < 3; attempt++) {
    const stream = await musicNetworkClient
      .extractPlayerStreamUrl(videoId, {
        title: track.title,
        artist: track.artist,
        duration: track.duration,
        refresh: attempt > 0,
        excludeSources: excluded,
      })
      .catch(() => null);
    if (!stream || stream.requiresYouTubeEngine) {
      break;
    }

    const candidates: string[] = [];
    if (stream.url && stream.directCorsSafe) candidates.push(stream.url);
    if (stream.proxyUrl) candidates.push(apiUrl(stream.proxyUrl));
    if (stream.url && !candidates.includes(stream.url)) candidates.push(stream.url);

    for (const candidateUrl of candidates) {
      try {
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 45_000);
        try {
          const res = await fetch(candidateUrl, { signal: controller.signal });
          if (res.ok || res.status === 206) {
            const rawMime = (res.headers.get('content-type') || stream.mimeType || 'audio/mp4')
              .split(';')[0]
              .trim();
            const buf = await res.arrayBuffer();
            if (buf.byteLength >= 4096) {
              return {
                blob: new Blob([buf], { type: rawMime || 'audio/mp4' }),
                mimeType: rawMime || 'audio/mp4',
              };
            }
          }
        } finally {
          clearTimeout(timer);
        }
      } catch {
        // Try next candidate URL
      }
    }

    if (stream.source && !excluded.includes(stream.source)) {
      excluded.push(stream.source);
    } else {
      break;
    }
  }
  return null;
}

export async function downloadTrackOfflineInBrowser(
  track: Track
): Promise<{ ok: boolean; error?: string }> {
  try {
    let targetYtId = String(track.youtubeId || '')
      .replace(/^ytm_/, '')
      .trim();
    if (!targetYtId && !String(track.id).startsWith('local_') && !String(track.id).startsWith('uploaded_')) {
      targetYtId =
        (await musicNetworkClient.resolveAlternateVideoId(track.title, track.artist).catch(() => null)) || '';
    }

    if (track.fallbackAudio && /^https?:\/\//i.test(track.fallbackAudio)) {
      const directRes = await fetch(track.fallbackAudio).catch(() => null);
      if (directRes?.ok) {
        const mime = (directRes.headers.get('content-type') || 'audio/mp4').split(';')[0].trim();
        const blob = await directRes.blob();
        if (blob.size >= 4096 && (await saveOfflineAudioBlob(track.id, blob, mime))) {
          return { ok: true };
        }
      }
    }

    if (!targetYtId) {
      return { ok: false, error: 'No ad-free audio stream found for this track.' };
    }

    let fetched = await fetchAudioBlobWithFailover(targetYtId, track);
    if (!fetched) {
      const altId = await musicNetworkClient
        .resolveAlternateVideoId(track.title, track.artist, targetYtId)
        .catch(() => null);
      if (altId && altId !== targetYtId) {
        fetched = await fetchAudioBlobWithFailover(altId, track);
      }
    }

    if (!fetched) {
      return { ok: false, error: 'No ad-free downloadable stream found for this track.' };
    }

    const saved = await saveOfflineAudioBlob(track.id, fetched.blob, fetched.mimeType);
    if (!saved) {
      return { ok: false, error: 'Browser offline storage is full or unavailable.' };
    }
    return { ok: true };
  } catch (err: unknown) {
    return {
      ok: false,
      error: err instanceof Error ? err.message : 'Failed to save song for offline playback.',
    };
  }
}
