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

interface CachedPlaybackEntry {
  url: string;
  mimeType: string;
}

const activeObjectUrlCache = new Map<string, CachedPlaybackEntry>();
let openDbPromise: Promise<IDBDatabase> | null = null;

function openOfflineAudioDb(): Promise<IDBDatabase> {
  if (openDbPromise) return openDbPromise;
  openDbPromise = new Promise((resolve, reject) => {
    if (typeof window === 'undefined' || !('indexedDB' in window)) {
      openDbPromise = null;
      reject(new Error('IndexedDB unavailable'));
      return;
    }
    try {
      const req = window.indexedDB.open(OFFLINE_DB_NAME, OFFLINE_DB_VERSION);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(OFFLINE_STORE_NAME)) {
          db.createObjectStore(OFFLINE_STORE_NAME, { keyPath: 'trackId' });
        }
      };
      req.onsuccess = () => {
        const db = req.result;
        db.onversionchange = () => {
          try {
            db.close();
          } catch {}
          openDbPromise = null;
        };
        db.onclose = () => {
          openDbPromise = null;
        };
        resolve(db);
      };
      req.onerror = () => {
        openDbPromise = null;
        reject(req.error || new Error('Failed to open offline audio store'));
      };
    } catch (err) {
      openDbPromise = null;
      reject(err instanceof Error ? err : new Error('Failed to open offline audio store'));
    }
  });
  return openDbPromise;
}

export async function saveOfflineAudioBlob(
  trackId: string,
  blob: Blob,
  mimeType = 'audio/mp4'
): Promise<boolean> {
  try {
    if (!trackId || !blob || blob.size < 4096) return false;
    const resolvedMime = mimeType || blob.type || 'audio/mp4';
    const db = await openOfflineAudioDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readwrite');
      tx.objectStore(OFFLINE_STORE_NAME).put({
        trackId,
        mimeType: resolvedMime,
        sizeBytes: blob.size,
        savedAt: new Date().toISOString(),
        blob,
      } satisfies StoredAudioRecord);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error || new Error('Failed to save offline audio'));
    });
    const prevEntry = activeObjectUrlCache.get(trackId);
    if (prevEntry) {
      URL.revokeObjectURL(prevEntry.url);
      activeObjectUrlCache.delete(trackId);
    }
    return true;
  } catch {
    return false;
  }
}

export async function getOfflineAudioBlob(
  trackId: string
): Promise<{ blob: Blob; mimeType: string; sizeBytes: number; savedAt: string } | null> {
  try {
    if (!trackId) return null;
    const db = await openOfflineAudioDb();
    const record = await new Promise<StoredAudioRecord | null>((resolve, reject) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readonly');
      const req = tx.objectStore(OFFLINE_STORE_NAME).get(trackId);
      req.onsuccess = () => resolve((req.result as StoredAudioRecord | undefined) || null);
      req.onerror = () => reject(req.error || new Error('Failed to read offline audio'));
    });
    if (!record?.blob || record.blob.size < 4096) return null;
    return {
      blob: record.blob,
      mimeType: record.mimeType || record.blob.type || 'audio/mp4',
      sizeBytes: record.sizeBytes || record.blob.size,
      savedAt: record.savedAt || '',
    };
  } catch {
    return null;
  }
}

export async function getOfflineAudioPlaybackUrl(
  trackId: string
): Promise<{ url: string; mimeType: string } | null> {
  try {
    if (!trackId) return null;
    const existing = activeObjectUrlCache.get(trackId);
    if (existing) {
      return { url: existing.url, mimeType: existing.mimeType };
    }
    const stored = await getOfflineAudioBlob(trackId);
    if (!stored) return null;
    const objectUrl = URL.createObjectURL(stored.blob);
    const mimeType = stored.mimeType || 'audio/mp4';
    activeObjectUrlCache.set(trackId, { url: objectUrl, mimeType });
    return { url: objectUrl, mimeType };
  } catch {
    return null;
  }
}

export async function deleteOfflineAudioBlob(trackId: string): Promise<void> {
  try {
    const prevEntry = activeObjectUrlCache.get(trackId);
    if (prevEntry) {
      URL.revokeObjectURL(prevEntry.url);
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

export interface OfflineStorageSummary {
  count: number;
  totalBytes: number;
  trackIds: string[];
  sizesById: Record<string, number>;
}

export async function getOfflineAudioStorageSummary(): Promise<OfflineStorageSummary> {
  try {
    const db = await openOfflineAudioDb();
    return await new Promise<OfflineStorageSummary>((resolve) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readonly');
      const req = tx.objectStore(OFFLINE_STORE_NAME).openCursor();
      let count = 0;
      let totalBytes = 0;
      const trackIds: string[] = [];
      const sizesById: Record<string, number> = {};

      req.onsuccess = () => {
        const cursor = req.result;
        if (cursor) {
          const record = cursor.value as Partial<StoredAudioRecord> | undefined;
          const id = String(record?.trackId || cursor.key);
          const size = Number(record?.sizeBytes || record?.blob?.size || 0);
          if (id) {
            count += 1;
            const safeSize = Number.isFinite(size) && size > 0 ? size : 0;
            totalBytes += safeSize;
            trackIds.push(id);
            sizesById[id] = safeSize;
          }
          cursor.continue();
        } else {
          resolve({ count, totalBytes, trackIds, sizesById });
        }
      };
      req.onerror = () => resolve({ count: 0, totalBytes: 0, trackIds: [], sizesById: {} });
    });
  } catch {
    return { count: 0, totalBytes: 0, trackIds: [], sizesById: {} };
  }
}

export async function clearOrphanedOfflineBlobs(
  activeTrackIds: Set<string>
): Promise<{ removedCount: number; freedBytes: number }> {
  try {
    const db = await openOfflineAudioDb();
    return await new Promise<{ removedCount: number; freedBytes: number }>((resolve) => {
      const tx = db.transaction(OFFLINE_STORE_NAME, 'readwrite');
      const req = tx.objectStore(OFFLINE_STORE_NAME).openCursor();
      let removedCount = 0;
      let freedBytes = 0;

      req.onsuccess = () => {
        const cursor = req.result;
        if (cursor) {
          const record = cursor.value as Partial<StoredAudioRecord> | undefined;
          const id = String(record?.trackId || cursor.key);
          if (!activeTrackIds.has(id)) {
            const size = Number(record?.sizeBytes || record?.blob?.size || 0);
            freedBytes += Number.isFinite(size) && size > 0 ? size : 0;
            removedCount += 1;
            const cached = activeObjectUrlCache.get(id);
            if (cached) {
              URL.revokeObjectURL(cached.url);
              activeObjectUrlCache.delete(id);
            }
            cursor.delete();
          }
          cursor.continue();
        }
      };
      tx.oncomplete = () => resolve({ removedCount, freedBytes });
      tx.onerror = () => resolve({ removedCount, freedBytes });
    });
  } catch {
    return { removedCount: 0, freedBytes: 0 };
  }
}

function getExtensionForAudioMime(mimeType?: string): string {
  const lower = String(mimeType || '').toLowerCase();
  if (lower.includes('mpeg') || lower.includes('mp3')) return '.mp3';
  if (lower.includes('webm')) return '.webm';
  if (lower.includes('ogg')) return '.ogg';
  if (lower.includes('flac')) return '.flac';
  if (lower.includes('wav')) return '.wav';
  return '.m4a';
}

function buildSafeAudioExportFilename(track: Track, mimeType?: string): string {
  const sanitize = (input: string) =>
    input
      .replace(/[<>:"/\\|?*\x00-\x1f]+/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
  const title = sanitize(track.title || '') || 'Track';
  const artist = sanitize(track.artist || '');
  const base = artist && artist.toLowerCase() !== 'unknown artist'
    ? `${title} - ${artist}`
    : title;
  const trimmedBase = base.slice(0, 100).trim() || 'fm-music-track';
  return `${trimmedBase}${getExtensionForAudioMime(mimeType)}`;
}

/**
 * Exports an offline-saved track from IndexedDB (or local backend download endpoint)
 * as a downloadable `.m4a` / audio file via a temporary object URL anchor.
 */
export async function exportOfflineAudioTrack(
  track: Track
): Promise<{ ok: boolean; filename?: string; error?: string }> {
  try {
    let blob: Blob | null = null;
    let mimeType = 'audio/mp4';

    const stored = await getOfflineAudioBlob(track.id);
    if (stored) {
      blob = stored.blob;
      mimeType = stored.mimeType;
    } else if (track.fallbackAudio) {
      const res = await fetch(apiUrl(track.fallbackAudio)).catch(() => null);
      if (res?.ok) {
        const fetchedBlob = await res.blob();
        if (fetchedBlob.size >= 4096) {
          blob = fetchedBlob;
          mimeType =
            (res.headers.get('content-type') || fetchedBlob.type || 'audio/mp4')
              .split(';')[0]
              .trim() || 'audio/mp4';
        }
      }
    }

    if (!blob) {
      return {
        ok: false,
        error: 'Offline audio file is not available locally. Download the track first.',
      };
    }

    const filename = buildSafeAudioExportFilename(track, mimeType);
    const objectUrl = URL.createObjectURL(blob);
    const anchor = document.createElement('a');
    anchor.href = objectUrl;
    anchor.download = filename;
    anchor.style.display = 'none';
    document.body?.appendChild(anchor);
    anchor.click();
    if (anchor.parentNode) {
      anchor.parentNode.removeChild(anchor);
    }
    window.setTimeout(() => URL.revokeObjectURL(objectUrl), 2500);
    return { ok: true, filename };
  } catch (err: unknown) {
    return {
      ok: false,
      error: err instanceof Error ? err.message : 'Failed to export audio file.',
    };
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
