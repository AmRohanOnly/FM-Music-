import React, { useEffect, useId, useRef, useState } from 'react';
import { X, Check } from 'lucide-react';

interface PlaylistRenameModalProps {
  isOpen: boolean;
  onClose: () => void;
  playlistId: string;
  currentName: string;
  onRename: (playlistId: string, newName: string) => void;
}

export function PlaylistRenameModal({
  isOpen,
  onClose,
  playlistId,
  currentName,
  onRename,
}: PlaylistRenameModalProps) {
  const [name, setName] = useState(currentName);
  const inputRef = useRef<HTMLInputElement>(null);
  const headingId = useId();

  useEffect(() => {
    if (!isOpen) return;
    setName(currentName);
    const timer = window.setTimeout(() => inputRef.current?.select(), 40);
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener('keydown', onKey);
    };
  }, [isOpen, currentName, onClose]);

  if (!isOpen) return null;

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) return;
    if (trimmed !== currentName) {
      onRename(playlistId, trimmed);
    }
    onClose();
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/70 animate-fade-in"
      onClick={onClose}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby={headingId}
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-md liquid-glass-strong rounded-3xl p-6 shadow-2xl border border-[var(--fm-glass-border)] space-y-5 max-h-[90vh] overflow-y-auto"
      >
        <div className="flex items-center justify-between gap-3">
          <h3 id={headingId} className="text-lg font-semibold text-[var(--fm-text)]">Rename playlist</h3>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close rename modal"
            className="w-8 h-8 rounded-full flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-glass)] transition-colors cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div>
            <label
              htmlFor="playlist-rename-input"
              className="block text-xs font-medium text-[var(--fm-text-muted)] mb-1.5"
            >
              Playlist title
            </label>
            <input
              id="playlist-rename-input"
              ref={inputRef}
              type="text"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Playlist name"
              className="w-full h-11 px-3.5 rounded-xl liquid-glass-input text-[var(--fm-text)] placeholder-[var(--fm-text-muted)]/50 focus-visible:outline-2 focus-visible:outline-[var(--fm-accent)] focus:border-[var(--fm-accent)] text-sm transition-colors"
              maxLength={60}
              required
            />
          </div>

          <div className="flex items-center justify-end gap-2 pt-1">
            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2 rounded-xl text-xs font-medium text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-glass)] transition-colors cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={!name.trim() || name.trim() === currentName}
              className="px-4 py-2 rounded-xl text-xs font-semibold bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] flex items-center gap-1.5 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer transition-opacity"
            >
              <Check className="w-3.5 h-3.5" />
              <span>Save</span>
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
