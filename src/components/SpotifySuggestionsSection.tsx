import { MoreVertical, Plus, RefreshCw } from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { TrackArtwork } from './TrackArtwork';

export type SpotifyMode = 'api' | 'public_embed' | 'none';

export type TrackWithSource = Track & {
  source?: string;
  isSpotify?: boolean;
  spotifyUrl?: string;
  spotifyPlaylist?: string;
};

/**
 * Returns true ONLY when a track genuinely originated from Spotify
 * (`isSpotify: true` or `source: 'spotify_api' | 'spotify_embed'`).
 * Never returns true for YouTube Music, Saavn, or curated fallbacks.
 */
export function isSpotifyTrack(track?: TrackWithSource | null): boolean {
  if (!track) return false;
  if (track.isSpotify === true) return true;
  if (track.isSpotify === false) return false;
  const src = String(track.source || '').toLowerCase();
  return src === 'spotify_api' || src === 'spotify_embed' || src === 'spotify';
}

export function SpotifyGlyph({ className = 'w-3 h-3' }: { className?: string }) {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="currentColor"
      aria-hidden="true"
      className={className}
    >
      <path d="M12 2C6.477 2 2 6.477 2 12s4.477 10 10 10 10-4.477 10-10S17.523 2 12 2zm4.586 14.424a.622.622 0 0 1-.857.207c-2.348-1.435-5.304-1.76-8.785-.964a.622.622 0 1 1-.277-1.215c3.809-.87 7.076-.496 9.712 1.115a.623.623 0 0 1 .207.857zm1.223-2.722a.78.78 0 0 1-1.072.257c-2.687-1.652-6.785-2.131-9.965-1.166a.78.78 0 0 1-.973-.519.781.781 0 0 1 .519-.972c3.632-1.102 8.147-.568 11.234 1.328a.78.78 0 0 1 .257 1.072zm.105-2.835C14.692 8.95 9.375 8.775 6.297 9.71a.937.937 0 1 1-.543-1.793c3.532-1.072 9.404-.865 13.115 1.338a.937.937 0 0 1-.955 1.612z" />
    </svg>
  );
}

export function SpotifyBadge({
  compact = false,
  label = 'Spotify',
}: {
  compact?: boolean;
  label?: string;
}) {
  return (
    <span
      className={`inline-flex items-center gap-1 rounded-full border border-[#1DB954]/35 bg-[#1DB954]/14 text-[#1DB954] font-semibold leading-none shrink-0 ${
        compact ? 'px-1.5 py-0.5 text-[10px]' : 'px-2 py-0.5 text-[11px]'
      }`}
    >
      <SpotifyGlyph className={compact ? 'w-2.5 h-2.5' : 'w-3 h-3'} />
      <span>{label}</span>
    </span>
  );
}

interface SuggestedPicksSectionProps {
  tracks: TrackWithSource[];
  spotifyConfigured: boolean;
  spotifyMode: SpotifyMode;
  spotifyPlaylist?: string;
  isLoading?: boolean;
  activeTrackId?: string;
  title?: string;
  onPlayTrack: (track: Track, explicitQueue?: Track[]) => void;
  onEnqueueTrack?: (track: Track) => void;
  onOpenTrackOptions?: (track: Track) => void;
  onRefresh?: () => void;
}

export function SuggestedPicksSection({
  tracks,
  spotifyConfigured,
  spotifyMode,
  spotifyPlaylist,
  isLoading = false,
  activeTrackId,
  title,
  onPlayTrack,
  onEnqueueTrack,
  onOpenTrackOptions,
  onRefresh,
}: SuggestedPicksSectionProps) {
  const hasGenuineSpotify =
    (spotifyMode === 'api' || spotifyMode === 'public_embed') &&
    tracks.some((t) => isSpotifyTrack(t));

  if (!isLoading && tracks.length === 0) {
    if (!spotifyConfigured && spotifyMode === 'none') {
      return (
        <section className="mb-8">
          <div className="rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] px-4 py-3 flex items-center justify-between gap-3">
            <div className="min-w-0">
              <div className="text-sm font-semibold text-[var(--fm-text)]">
                Spotify suggestions
              </div>
              <p className="text-xs text-[var(--fm-text-muted)] mt-0.5">
                Spotify API not configured and public playlist feed unavailable — showing YouTube Music recommendations.
              </p>
            </div>
            {onRefresh && (
              <button
                type="button"
                onClick={onRefresh}
                aria-label="Refresh suggestions"
                title="Refresh suggestions"
                className="w-8 h-8 rounded-full bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] transition-colors cursor-pointer shrink-0"
              >
                <RefreshCw className="w-3.5 h-3.5" />
              </button>
            )}
          </div>
        </section>
      );
    }
    return null;
  }

  const heading =
    title || (hasGenuineSpotify ? 'Spotify picks' : 'Curated picks');

  const subtitle = hasGenuineSpotify
    ? spotifyMode === 'api'
      ? spotifyPlaylist
        ? `Live Spotify recommendations · ${spotifyPlaylist}`
        : 'Live Spotify API recommendations'
      : spotifyPlaylist
        ? `Public Spotify playlist · ${spotifyPlaylist}`
        : 'From Spotify public playlist'
    : !spotifyConfigured
      ? 'YouTube Music fallback · Spotify API not configured'
      : 'Optimized picks with artist variety';

  return (
    <section className="mb-8">
      <div className="flex items-center justify-between gap-3 mb-3">
        <div className="min-w-0">
          <div className="flex items-center gap-2 flex-wrap">
            <h2 className="text-lg font-semibold tracking-tight text-[var(--fm-text)] truncate">
              {heading}
            </h2>
            {hasGenuineSpotify && (
              <SpotifyBadge
                label={spotifyMode === 'api' ? 'Spotify' : 'Spotify Playlist'}
              />
            )}
          </div>
          <p className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5">
            {isLoading ? 'Loading suggestions...' : subtitle}
          </p>
        </div>
        {onRefresh && (
          <button
            type="button"
            onClick={onRefresh}
            disabled={isLoading}
            aria-label="Refresh suggestions"
            title="Refresh suggestions"
            className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] disabled:opacity-50 transition-colors cursor-pointer shrink-0"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${isLoading ? 'animate-spin' : ''}`} />
          </button>
        )}
      </div>

      {isLoading && tracks.length === 0 ? (
        <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar" aria-busy="true">
          {[0, 1, 2, 3, 4].map((idx) => (
            <div key={idx} className="w-[148px] shrink-0">
              <div className="w-[148px] h-[148px] rounded-2xl bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)]" />
              <div className="h-3.5 w-3/4 rounded bg-[var(--fm-surface-card)] mt-2" />
              <div className="h-3 w-1/2 rounded bg-[var(--fm-surface-card)] mt-1.5" />
            </div>
          ))}
        </div>
      ) : (
        <div className="flex gap-3 overflow-x-auto pb-2 no-scrollbar">
          {tracks.map((track) => {
            const isActive = activeTrackId === track.id;
            const showSpotify = isSpotifyTrack(track);
            return (
              <div
                key={`sp_rec_${track.id}`}
                role="button"
                tabIndex={0}
                onClick={() => onPlayTrack(track, tracks)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    onPlayTrack(track, tracks);
                  }
                }}
                className="w-[148px] shrink-0 cursor-pointer group"
              >
                <div
                  className={`relative w-[148px] h-[148px] rounded-2xl overflow-hidden border bg-[var(--fm-surface-card)] ${
                    isActive
                      ? 'border-2 border-[var(--fm-accent)]'
                      : 'border-[var(--fm-glass-border)]'
                  }`}
                >
                  <TrackArtwork
                    src={track.thumbnail}
                    alt={track.title}
                    className="w-full h-full"
                  />
                  {showSpotify && (
                    <div className="absolute top-2 left-2 pointer-events-none">
                      <span
                        title={
                          track.spotifyPlaylist
                            ? `Spotify · ${track.spotifyPlaylist}`
                            : 'Spotify recommendation'
                        }
                        className="inline-flex items-center justify-center w-6 h-6 rounded-full bg-black/72 text-[#1DB954] backdrop-blur-xs"
                      >
                        <SpotifyGlyph className="w-3.5 h-3.5" />
                      </span>
                    </div>
                  )}
                  {onOpenTrackOptions && (
                    <button
                      type="button"
                      aria-label={`Options for ${track.title}`}
                      title="Track options"
                      onClick={(e) => {
                        e.stopPropagation();
                        onOpenTrackOptions(track);
                      }}
                      className="fm-hover-reveal absolute top-2 right-2 w-7 h-7 rounded-full bg-black/60 text-white flex items-center justify-center transition-opacity cursor-pointer"
                    >
                      <MoreVertical className="w-3.5 h-3.5" />
                    </button>
                  )}
                  {onEnqueueTrack && (
                    <button
                      type="button"
                      aria-label={`Add ${track.title} to queue`}
                      title="Add to queue"
                      onClick={(e) => {
                        e.stopPropagation();
                        onEnqueueTrack(track);
                      }}
                      className="absolute bottom-2 right-2 w-7 h-7 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center justify-center shadow-sm hover:brightness-105 cursor-pointer"
                    >
                      <Plus className="w-4 h-4" />
                    </button>
                  )}
                </div>
                <div
                  className={`mt-2 text-sm font-medium line-clamp-2 leading-snug ${
                    isActive ? 'text-[var(--fm-accent)]' : 'text-[var(--fm-text)]'
                  }`}
                >
                  {track.title}
                </div>
                <div className="flex items-center gap-1.5 mt-0.5 min-w-0">
                  <span className="text-xs text-[var(--fm-text-muted)] truncate">
                    {track.artist || 'Unknown artist'}
                  </span>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}
