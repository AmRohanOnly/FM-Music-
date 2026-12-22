export interface SponsorSkipSegment {
  startSec: number;
  endSec: number;
  category: string;
}

const segmentCache = new Map<string, SponsorSkipSegment[]>();
const VIDEO_ID_RE = /^[A-Za-z0-9_-]{11}$/;

/**
 * Fetches non-music skip segments (`music_offtopic`, `intro`, `outro`) from SponsorBlock.
 * Fails silently on 404 or network issues so playback is never blocked.
 */
export async function fetchSponsorSkipSegments(videoId: string): Promise<SponsorSkipSegment[]> {
  const cleanId = String(videoId || '').trim();
  if (!VIDEO_ID_RE.test(cleanId)) return [];
  const cached = segmentCache.get(cleanId);
  if (cached) return cached;

  try {
    const categories = encodeURIComponent(JSON.stringify(['music_offtopic', 'intro', 'outro']));
    const res = await fetch(
      `https://sponsor.ajay.app/api/skipSegments?videoID=${encodeURIComponent(cleanId)}&categories=${categories}`,
      { signal: AbortSignal.timeout(3500) }
    );
    if (!res.ok) {
      segmentCache.set(cleanId, []);
      return [];
    }
    const raw = await res.json();
    if (!Array.isArray(raw)) {
      segmentCache.set(cleanId, []);
      return [];
    }
    const parsed: SponsorSkipSegment[] = raw
      .map((entry: any) => {
        const seg = entry?.segment;
        if (!Array.isArray(seg) || seg.length < 2) return null;
        const startSec = Number(seg[0]);
        const endSec = Number(seg[1]);
        if (!Number.isFinite(startSec) || !Number.isFinite(endSec) || endSec - startSec < 1.5) {
          return null;
        }
        return {
          startSec,
          endSec,
          category: String(entry?.category || 'music_offtopic'),
        };
      })
      .filter(Boolean) as SponsorSkipSegment[];
    parsed.sort((a, b) => a.startSec - b.startSec);
    segmentCache.set(cleanId, parsed);
    return parsed;
  } catch {
    return [];
  }
}

export function findActiveSkipTarget(
  segments: SponsorSkipSegment[],
  currentTimeSec: number,
  durationSec = 0
): number | null {
  for (const seg of segments) {
    if (currentTimeSec >= seg.startSec && currentTimeSec < seg.endSec - 0.5) {
      if (durationSec > 10 && seg.endSec >= durationSec - 1) {
        return Math.max(seg.startSec, durationSec - 0.25);
      }
      return seg.endSec;
    }
  }
  return null;
}
