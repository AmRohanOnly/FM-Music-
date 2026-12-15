import React, { useEffect, useId, useState } from 'react';
import { X, Plus, Check, ListMusic } from 'lucide-react';
import { Track } from '../data/musicCatalog';
import { UserPlaylist } from '../services/libraryStore';
import { TrackArtwork } from './TrackArtwork';

interface PlaylistPickerModalProps {
  track: Track | null;
  playlists: UserPlaylist[];
  onClose: () => void;
  onToggleTrackInPlaylist: (playlistId: string, track: Track) => void;
  onCreatePlaylistWithTrack: (name: string, track: Track) => void;
}

export function PlaylistPickerModal({
  track,
  playlists,
  onClose,
  onToggleTrackInPlaylist,
  onCreatePlaylistWithTrack,
}: PlaylistPickerModalProps) {
  const [newName, setNewName] = useState('');
  const headingId = useId();

  useEffect(() => {
    setNewName('');
  }, [track?.id]);

  useEffect(() => {
    if (!track) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [track, onClose]);

  if (!track) return null;

  const handleCreate = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newName.trim();
    if (!trimmed) return;
    onCreatePlaylistWithTrack(trimmed, track);
    setNewName('');
  };

  return (
    <div
      className="fixed inset-0 z-50 bg-black/70 flex items-end sm:items-center justify-center p-0 sm:p-4 animate-fade-in"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={headingId}
        onClick={(e) => e.stopPropagation()}
        className="liquid-glass-strong w-full sm:max-w-md rounded-t-3xl sm:rounded-3xl p-5 pb-[max(1.25rem,env(safe-area-inset-bottom))] sm:p-6 text-[var(--fm-text)] animate-scale-in max-h-[85vh] flex flex-col"
      >
        <div className="flex items-center justify-between pb-3 border-b border-[var(--fm-glass-border)]">
          <div className="flex items-center gap-2">
            <ListMusic className="w-4 h-4 text-[var(--fm-accent)]" aria-hidden="true" />
            <h3 id={headingId} className="font-semibold text-base sm:text-lg">Add to playlist</h3>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="w-9 h-9 rounded-full liquid-glass-button flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] cursor-pointer"
            aria-label="Close playlist picker"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Selected Track Preview */}
        <div className="mt-4 flex items-center gap-3 p-3 rounded-2xl liquid-glass">
          <div className="w-11 h-11 rounded-xl overflow-hidden shrink-0">
            <TrackArtwork src={track.thumbnail} alt={track.title} className="w-full h-full" />
          </div>
          <div className="min-w-0 flex-1">
            <p className="text-sm font-semibold truncate">{track.title}</p>
            <p className="text-xs text-[var(--fm-text-muted)] truncate">{track.artist}</p>
          </div>
        </div>

        {/* Create New Playlist Form */}
        <form onSubmit={handleCreate} className="mt-4 flex items-center gap-2">
          <input
            type="text"
            value={newName}
            onChange={(e) => setNewName(e.target.value)}
            placeholder="New playlist name"
            aria-label="New playlist name"
            maxLength={60}
            className="flex-1 min-w-0 h-11 px-3.5 rounded-xl liquid-glass-input text-sm text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/60 focus-visible:outline-2 focus-visible:outline-[var(--fm-accent)] focus:border-[var(--fm-accent)]"
          />
          <button
            type="submit"
            disabled={!newName.trim()}
            className="h-11 px-4 rounded-xl bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] font-semibold text-xs sm:text-sm flex items-center gap-1.5 disabled:opacity-40 cursor-pointer disabled:cursor-not-allowed shrink-0 transition-opacity"
          >
            <Plus className="w-4 h-4" />
            <span>Create</span>
          </button>
        </form>

        {/* Existing Playlists */}
        <div className="mt-4 flex-1 min-h-0 overflow-y-auto overscroll-contain space-y-2 pr-1">
          {playlists.length === 0 ? (
            <p className="text-xs text-[var(--fm-text-muted)] text-center py-6">
              No custom playlists yet. Create one above to save this song.
            </p>
          ) : (
            playlists.map((pl) => {
              const containsTrack = pl.tracks.some((t) => t.id === track.id);
              return (
                <button
                  key={pl.id}
                  type="button"
                  aria-pressed={containsTrack}
                  onClick={() => onToggleTrackInPlaylist(pl.id, track)}
                  className={`w-full min-h-12 px-3.5 py-2.5 rounded-2xl flex items-center justify-between gap-3 transition-colors cursor-pointer ${
                    containsTrack
                      ? 'liquid-glass border-[var(--fm-accent)]/60'
                      : 'liquid-glass-button'
                  }`}
                >
                  <div className="min-w-0 text-left">
                    <p className="text-sm font-semibold truncate">{pl.name}</p>
                    <p className="text-xs text-[var(--fm-text-muted)] tabular-nums">
                      {pl.tracks.length} {pl.tracks.length === 1 ? 'song' : 'songs'}
                    </p>
                  </div>
                  <div
                    className={`w-7 h-7 rounded-full flex items-center justify-center shrink-0 transition-colors ${
                      containsTrack
                        ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)]'
                        : 'bg-[var(--fm-glass)] text-[var(--fm-text-muted)]'
                    }`}
                  >
                    {containsTrack ? <Check className="w-4 h-4" /> : <Plus className="w-4 h-4" />}
                  </div>
                </button>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
}
