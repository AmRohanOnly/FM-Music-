export interface ImportedTrackStub {
  title: string;
  artist: string;
  album?: string;
  durationSec?: number;
  youtubeId?: string;
  thumbnailUrl?: string;
}

export interface ParsedPlaylistImport {
  playlistName: string;
  sourcePlatform: 'Spotify' | 'YouTube Music' | 'Apple Music' | 'M3U / CSV' | 'Text List' | 'JSON Backup';
  youtubeListId?: string;
  spotifyType?: 'playlist' | 'album' | 'track';
  spotifyId?: string;
  tracks: ImportedTrackStub[];
}

function splitCsvRow(line: string): string[] {
  const out: string[] = [];
  let cur = '';
  let inQuotes = false;
  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (ch === '"') {
      if (inQuotes && line[i + 1] === '"') {
        cur += '"';
        i++;
      } else {
        inQuotes = !inQuotes;
      }
    } else if (ch === ',' && !inQuotes) {
      out.push(cur.trim());
      cur = '';
    } else {
      cur += ch;
    }
  }
  out.push(cur.trim());
  return out;
}

export function extractSpotifyInfo(input: string): { type: 'playlist' | 'album' | 'track'; id: string } | null {
  const urlMatch = input.match(/open\.spotify\.com\/(?:intl-[a-z-]+\/)?(playlist|album|track)\/([A-Za-z0-9]+)/i);
  if (urlMatch) {
    return { type: urlMatch[1].toLowerCase() as 'playlist' | 'album' | 'track', id: urlMatch[2] };
  }
  const uriMatch = input.match(/spotify:(playlist|album|track):([A-Za-z0-9]+)/i);
  if (uriMatch) {
    return { type: uriMatch[1].toLowerCase() as 'playlist' | 'album' | 'track', id: uriMatch[2] };
  }
  return null;
}

export function extractYouTubePlaylistId(input: string): string | null {
  const m = input.match(/[?&]list=([A-Za-z0-9_-]+)/);
  if (m && m[1]) return m[1];
  return null;
}

export function parseRawPlaylistTextOrFile(raw: string, fallbackName = 'Imported Playlist'): ParsedPlaylistImport {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { playlistName: fallbackName, sourcePlatform: 'Text List', tracks: [] };
  }

  // 1. JSON array or FM Music backup JSON
  if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
    try {
      const parsed = JSON.parse(trimmed);
      if (Array.isArray(parsed)) {
        const tracks: ImportedTrackStub[] = parsed
          .filter((x) => x && (x.title || x.name))
          .map((x) => ({
            title: String(x.title || x.name).trim(),
            artist: String(x.artist || x.artists?.[0]?.name || '').trim(),
            youtubeId: typeof x.youtubeId === 'string' ? x.youtubeId : undefined,
            thumbnailUrl: typeof x.thumbnail === 'string' ? x.thumbnail : typeof x.thumbnailUrl === 'string' ? x.thumbnailUrl : undefined,
            durationSec: typeof x.duration === 'number' ? x.duration : undefined,
          }));
        if (tracks.length > 0) {
          return { playlistName: fallbackName, sourcePlatform: 'JSON Backup', tracks };
        }
      } else if (parsed && typeof parsed === 'object') {
        const tracksList = Array.isArray(parsed.tracks)
          ? parsed.tracks
          : Array.isArray(parsed.playlists?.[0]?.tracks)
            ? parsed.playlists[0].tracks
            : [];
        const name = String(parsed.name || parsed.playlists?.[0]?.name || fallbackName);
        if (tracksList.length > 0) {
          return {
            playlistName: name,
            sourcePlatform: 'JSON Backup',
            tracks: tracksList.map((x: any) => ({
              title: String(x.title || x.name || '').trim(),
              artist: String(x.artist || '').trim(),
              youtubeId: typeof x.youtubeId === 'string' ? x.youtubeId : undefined,
              thumbnailUrl: typeof x.thumbnail === 'string' ? x.thumbnail : undefined,
              durationSec: typeof x.duration === 'number' ? x.duration : undefined,
            })).filter((x: ImportedTrackStub) => x.title.length > 0),
          };
        }
      }
    } catch {
      // Fall through to text/CSV parser
    }
  }

  const lines = trimmed.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);

  // 2. M3U / M3U8 playlist (#EXTINF:210,Artist - Title + optional URL/URI on next line)
  if (lines.some((l) => l.startsWith('#EXTINF:') || l.toUpperCase() === '#EXTM3U')) {
    const playlistNameLine = lines.find((l) => l.startsWith('#PLAYLIST:'));
    const parsedName = playlistNameLine ? playlistNameLine.slice('#PLAYLIST:'.length).trim() || fallbackName : fallbackName;
    const tracks: ImportedTrackStub[] = [];
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i];
      if (!line.startsWith('#EXTINF:')) continue;
      const commaIdx = line.indexOf(',');
      if (commaIdx === -1) continue;
      const meta = line.slice(8, commaIdx).trim();
      const dur = parseInt(meta.split(/\s+/)[0] || '', 10);
      const label = line.slice(commaIdx + 1).trim();
      const nextLine = i + 1 < lines.length && !lines[i + 1].startsWith('#') ? lines[i + 1] : '';
      const ytMatch = nextLine.match(/(?:v=|youtu\.be\/)([A-Za-z0-9_-]{11})/);
      const youtubeId = ytMatch ? ytMatch[1] : undefined;
      const parts = label.split(/\s+[-–—]\s+/);
      if (parts.length >= 2) {
        tracks.push({
          artist: parts[0].trim(),
          title: parts.slice(1).join(' - ').trim(),
          durationSec: Number.isFinite(dur) && dur > 0 ? dur : undefined,
          ...(youtubeId ? { youtubeId } : {}),
        });
      } else if (label) {
        tracks.push({
          title: label,
          artist: '',
          durationSec: Number.isFinite(dur) && dur > 0 ? dur : undefined,
          ...(youtubeId ? { youtubeId } : {}),
        });
      }
    }
    if (tracks.length > 0) {
      return { playlistName: parsedName, sourcePlatform: 'M3U / CSV', tracks };
    }
  }

  // 3. Exportify / Spotify CSV (header contains Track Name / Artist Name)
  if (lines.length >= 2 && lines[0].includes(',')) {
    const header = splitCsvRow(lines[0]).map((h) => h.toLowerCase());
    const titleIdx = header.findIndex((h) => h.includes('track name') || h === 'title' || h === 'song' || h === 'name');
    const artistIdx = header.findIndex((h) => h.includes('artist'));
    const albumIdx = header.findIndex((h) => h.includes('album'));
    const durIdx = header.findIndex((h) => h.includes('duration'));
    if (titleIdx !== -1) {
      const tracks: ImportedTrackStub[] = [];
      for (let i = 1; i < lines.length; i++) {
        const cols = splitCsvRow(lines[i]);
        const title = (cols[titleIdx] || '').trim();
        if (!title) continue;
        const artist = (artistIdx !== -1 ? cols[artistIdx] : '').split(';')[0]?.trim() || '';
        const album = albumIdx !== -1 ? (cols[albumIdx] || '').trim() : undefined;
        const rawDur = durIdx !== -1 ? Number(cols[durIdx]) : NaN;
        const durationSec = Number.isFinite(rawDur) && rawDur > 0 ? (rawDur > 1000 ? Math.round(rawDur / 1000) : Math.round(rawDur)) : undefined;
        tracks.push({ title, artist, album, durationSec });
      }
      if (tracks.length > 0) {
        return { playlistName: fallbackName, sourcePlatform: 'M3U / CSV', tracks };
      }
    }
  }

  // 4. Plain text song list ("Title - Artist", "1. Title by Artist", or title per line)
  const tracks: ImportedTrackStub[] = [];
  for (const rawLine of lines) {
    if (rawLine.startsWith('#') || rawLine.startsWith('http://') || rawLine.startsWith('https://')) continue;
    const cleaned = rawLine.replace(/^\d+[.)]\s+/, '').trim();
    if (!cleaned) continue;
    const dashParts = cleaned.split(/\s+[-–—|]\s+/);
    if (dashParts.length >= 2) {
      tracks.push({
        title: dashParts[0].trim(),
        artist: dashParts.slice(1).join(' ').trim(),
      });
    } else {
      const byMatch = cleaned.match(/^(.+?)\s+\bby\b\s+(.+)$/i);
      if (byMatch) {
        tracks.push({ title: byMatch[1].trim(), artist: byMatch[2].trim() });
      } else {
        tracks.push({ title: cleaned, artist: '' });
      }
    }
  }

  return {
    playlistName: fallbackName,
    sourcePlatform: 'Text List',
    tracks,
  };
}

export interface ExportablePlaylistTrack {
  id: string;
  title: string;
  artist: string;
  album?: string;
  duration?: number;
  youtubeId?: string;
  thumbnail?: string;
}

export function formatPlaylistAsM3u8(
  playlistName: string,
  tracks: ExportablePlaylistTrack[]
): string {
  const safeName = String(playlistName || 'FM Music Playlist').replace(/[\r\n]+/g, ' ').trim();
  const out: string[] = ['#EXTM3U', `#PLAYLIST:${safeName}`];
  for (const track of tracks) {
    const dur =
      typeof track.duration === 'number' && Number.isFinite(track.duration) && track.duration > 0
        ? Math.round(track.duration)
        : -1;
    const artist = String(track.artist || 'Unknown Artist').replace(/[\r\n]+/g, ' ').trim();
    const title = String(track.title || 'Unknown Track').replace(/[\r\n]+/g, ' ').trim();
    out.push(`#EXTINF:${dur},${artist} - ${title}`);
    const ytId = String(track.youtubeId || '').trim();
    if (ytId) {
      out.push(`https://music.youtube.com/watch?v=${encodeURIComponent(ytId)}`);
    } else {
      out.push(`fmmusic://track/${encodeURIComponent(String(track.id || title))}`);
    }
  }
  return `${out.join('\n')}\n`;
}

export function formatPlaylistAsJson(
  playlistName: string,
  tracks: ExportablePlaylistTrack[]
): string {
  return JSON.stringify(
    {
      name: String(playlistName || 'FM Music Playlist').trim(),
      exportedAt: new Date().toISOString(),
      source: 'FM Music',
      tracks: tracks.map((t) => ({
        id: t.id,
        title: t.title,
        artist: t.artist,
        album: t.album || '',
        duration: typeof t.duration === 'number' ? Math.round(t.duration) : 0,
        ...(t.youtubeId ? { youtubeId: t.youtubeId } : {}),
        ...(t.thumbnail ? { thumbnail: t.thumbnail } : {}),
      })),
    },
    null,
    2
  );
}
