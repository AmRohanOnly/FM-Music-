export interface Track {
  id: string;
  youtubeId: string;
  title: string;
  artist: string;
  album?: string;
  vibe: 'New releases' | 'Hindi hits' | 'Chill' | 'Indie' | 'Focus' | 'Workout' | 'Top hits';
  duration: number; // in seconds
  durationFormatted: string;
  thumbnail: string;
  fallbackAudio?: string;
  lyrics?: string[];
  isPodcast?: boolean;
}

/**
 * Intentionally empty so brand-new desktop/web users start with a fresh library
 * and discover tracks live via YouTube Music / InnerTube.
 */
export const CURATED_CATALOG: Track[] = [];

export function searchCatalog(query: string): Track[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];

  return CURATED_CATALOG.filter(
    (track) =>
      track.title.toLowerCase().includes(q) ||
      track.artist.toLowerCase().includes(q) ||
      (track.album && track.album.toLowerCase().includes(q)) ||
      track.vibe.toLowerCase().includes(q)
  );
}
