import { useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertTriangle,
  Check,
  Clock,
  Copy,
  Download,
  Redo2,
  RotateCcw,
  Save,
  Undo2,
  X,
} from 'lucide-react';

export interface DesktopLyricsEditorProps {
  trackTitle: string;
  trackArtist: string;
  initialLrc: string;
  currentPositionMs: number;
  hasCustomSaved: boolean;
  onSave: (lrc: string) => void;
  onRevert: () => void;
  onClose: () => void;
}

export interface LrcValidationResult {
  syncedLineCount: number;
  plainLineCount: number;
  warnings: Array<{ lineNumber: number; message: string }>;
}

const METADATA_TAG_RE = /^\[(ti|ar|al|au|by|offset|length|re|ve|id|la|tool):.*\]$/i;
const SECTION_LABEL_RE = /^\[[a-z][a-z0-9\s\-/'&()]{0,36}\]$/i;
const LRC_TIME_TAG_RE = /\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/g;
const LRC_BROKEN_TIME_RE = /\[\d+:\d*(?:[.:]\d*)?(?:\]|\s|$)|\[\d+:\D[^\]]*\]/;

export function formatLrcTimestamp(ms: number): string {
  const clamped = Math.max(0, Math.round(Number.isFinite(ms) ? ms : 0));
  const totalCentis = Math.floor(clamped / 10);
  const centis = totalCentis % 100;
  const totalSec = Math.floor(totalCentis / 100);
  const secs = totalSec % 60;
  const mins = Math.floor(totalSec / 60);
  return `[${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}.${String(centis).padStart(2, '0')}]`;
}

export function shiftLrcTimestamps(lrc: string, deltaMs: number): string {
  return lrc.replace(LRC_TIME_TAG_RE, (_match, mStr: string, sStr: string, fracStr?: string) => {
    const mins = parseInt(mStr, 10);
    const secs = parseInt(sStr, 10);
    let fracMs = 0;
    if (fracStr) {
      if (fracStr.length === 1) fracMs = parseInt(fracStr, 10) * 100;
      else if (fracStr.length === 2) fracMs = parseInt(fracStr, 10) * 10;
      else fracMs = parseInt(fracStr.slice(0, 3), 10);
    }
    if (!Number.isFinite(mins) || !Number.isFinite(secs)) return _match;
    const totalMs = Math.max(0, mins * 60_000 + secs * 1000 + fracMs + deltaMs);
    return formatLrcTimestamp(totalMs);
  });
}

export function validateLrcContent(text: string): LrcValidationResult {
  const lines = text.replace(/\r\n/g, '\n').split('\n');
  let syncedLineCount = 0;
  let plainLineCount = 0;
  const warnings: Array<{ lineNumber: number; message: string }> = [];

  lines.forEach((rawLine, idx) => {
    const line = rawLine.trim();
    if (!line) return;

    // Ignore LRC metadata tags like [ti:], [ar:], [offset:], etc.
    if (METADATA_TAG_RE.test(line)) return;

    // Ignore section labels like [Chorus], [Verse 1], [Bridge], [Outro]
    if (SECTION_LABEL_RE.test(line)) return;

    const tags = Array.from(line.matchAll(LRC_TIME_TAG_RE));
    if (tags.length > 0) {
      let hasInvalid = false;
      for (const m of tags) {
        const secs = parseInt(m[2], 10);
        if (!Number.isFinite(secs) || secs < 0 || secs >= 60) {
          warnings.push({
            lineNumber: idx + 1,
            message: `Line ${idx + 1}: seconds "${m[2]}" should be 00–59`,
          });
          hasInvalid = true;
          break;
        }
      }
      if (!hasInvalid) {
        syncedLineCount += 1;
      }
      return;
    }

    // Warn only on malformed timestamp-like brackets (e.g. [01:2 or [1:xx])
    if (LRC_BROKEN_TIME_RE.test(line)) {
      warnings.push({
        lineNumber: idx + 1,
        message: `Line ${idx + 1}: malformed timestamp (expected [mm:ss.cc])`,
      });
      return;
    }

    // Check for unclosed timestamp-style bracket starting with digits
    if (/^\[\d{1,3}[^\]]*$/.test(line)) {
      warnings.push({
        lineNumber: idx + 1,
        message: `Line ${idx + 1}: unclosed timestamp bracket`,
      });
      return;
    }

    plainLineCount += 1;
  });

  return { syncedLineCount, plainLineCount, warnings };
}

function sanitizeFilename(input: string): string {
  return (
    input
      .replace(/[<>:"/\\|?*\x00-\x1f]/g, '')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 80) || 'lyrics'
  );
}

async function copyTextSafe(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    // Fallback below
  }
  try {
    const area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.opacity = '0';
    document.body?.appendChild(area);
    area.select();
    const ok = document.execCommand('copy');
    area.remove();
    return ok;
  } catch {
    return false;
  }
}

export function DesktopLyricsEditor({
  trackTitle,
  trackArtist,
  initialLrc,
  currentPositionMs,
  hasCustomSaved,
  onSave,
  onRevert,
  onClose,
}: DesktopLyricsEditorProps) {
  const [history, setHistory] = useState<string[]>([initialLrc]);
  const [historyIndex, setHistoryIndex] = useState(0);
  const [copied, setCopied] = useState(false);
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const dialogRef = useRef<HTMLDivElement | null>(null);
  const copiedTimerRef = useRef<number | null>(null);

  const text = history[historyIndex] ?? '';
  const canUndo = historyIndex > 0;
  const canRedo = historyIndex < history.length - 1;

  const validation = useMemo(() => validateLrcContent(text), [text]);

  useEffect(() => {
    const prevFocused = document.activeElement as HTMLElement | null;
    textareaRef.current?.focus({ preventScroll: true });
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        e.stopPropagation();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey, true);
    return () => {
      window.removeEventListener('keydown', onKey, true);
      if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
      if (prevFocused && prevFocused.isConnected && typeof prevFocused.focus === 'function') {
        prevFocused.focus({ preventScroll: true });
      }
    };
  }, [onClose]);

  const pushText = (next: string) => {
    if (next === text) return;
    setHistory((prev) => {
      const sliced = prev.slice(0, historyIndex + 1);
      sliced.push(next);
      return sliced.length > 80 ? sliced.slice(sliced.length - 80) : sliced;
    });
    setHistoryIndex((prev) => Math.min(prev + 1, 79));
  };

  const handleUndo = () => {
    if (!canUndo) return;
    setHistoryIndex((idx) => Math.max(0, idx - 1));
  };

  const handleRedo = () => {
    if (!canRedo) return;
    setHistoryIndex((idx) => Math.min(history.length - 1, idx + 1));
  };

  const handleShiftAll = (deltaMs: number) => {
    const shifted = shiftLrcTimestamps(text, deltaMs);
    if (shifted !== text) {
      pushText(shifted);
    }
  };

  const handleInsertTimestamp = () => {
    const ta = textareaRef.current;
    const stamp = formatLrcTimestamp(currentPositionMs);
    const value = text;
    if (!ta) {
      pushText(value ? `${value}\n${stamp} ` : `${stamp} `);
      return;
    }

    const selStart = ta.selectionStart ?? value.length;
    const lineStart = value.lastIndexOf('\n', Math.max(0, selStart - 1)) + 1;
    const lineEndIdx = value.indexOf('\n', selStart);
    const lineEnd = lineEndIdx === -1 ? value.length : lineEndIdx;
    const currentLine = value.slice(lineStart, lineEnd);

    const leadingStampRe = /^\s*\[\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?\]\s*/;
    const updatedLine = leadingStampRe.test(currentLine)
      ? currentLine.replace(leadingStampRe, `${stamp} `)
      : `${stamp} ${currentLine.trimStart()}`;

    const nextValue = value.slice(0, lineStart) + updatedLine + value.slice(lineEnd);
    pushText(nextValue);

    const nextCursor = lineStart + updatedLine.length;
    requestAnimationFrame(() => {
      ta.focus();
      ta.setSelectionRange(nextCursor, nextCursor);
    });
  };

  const handleCopy = async () => {
    const ok = await copyTextSafe(text);
    if (!ok) return;
    setCopied(true);
    if (copiedTimerRef.current !== null) window.clearTimeout(copiedTimerRef.current);
    copiedTimerRef.current = window.setTimeout(() => setCopied(false), 1800);
  };

  const handleExport = () => {
    const blob = new Blob([text], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${sanitizeFilename(`${trackArtist} - ${trackTitle}`)}.lrc`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  return (
    <div
      className="fixed inset-0 z-[70] flex items-center justify-center p-4 bg-black/70 backdrop-blur-sm"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-label="Edit lyrics"
        className="w-full max-w-3xl max-h-[88vh] flex flex-col rounded-[24px] bg-[var(--fm-bg-elevated)] border border-[var(--fm-glass-border)] text-[var(--fm-text)] shadow-2xl overflow-hidden"
      >
        {/* Header */}
        <div className="shrink-0 flex items-center justify-between gap-3 px-5 py-4 border-b border-[var(--fm-glass-border)]">
          <div className="min-w-0">
            <h2 className="text-base font-semibold truncate">Edit lyrics (LRC)</h2>
            <p className="text-xs text-[var(--fm-text-muted)] truncate mt-0.5">
              {trackTitle} · {trackArtist}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close lyrics editor"
            className="w-8 h-8 rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] flex items-center justify-center text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] transition-colors cursor-pointer shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Toolbar */}
        <div className="shrink-0 flex flex-wrap items-center justify-between gap-2 px-5 py-2.5 bg-[var(--fm-surface-card)] border-b border-[var(--fm-glass-border)]">
          <div className="flex flex-wrap items-center gap-1.5">
            <button
              type="button"
              onClick={handleUndo}
              disabled={!canUndo}
              title="Undo (Ctrl+Z)"
              aria-label="Undo"
              className="h-8 px-2.5 rounded-lg border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-medium flex items-center gap-1 hover:bg-[var(--fm-surface-hover)] disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer transition-colors"
            >
              <Undo2 className="w-3.5 h-3.5" />
              <span className="hidden sm:inline">Undo</span>
            </button>
            <button
              type="button"
              onClick={handleRedo}
              disabled={!canRedo}
              title="Redo (Ctrl+Y)"
              aria-label="Redo"
              className="h-8 px-2.5 rounded-lg border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-medium flex items-center gap-1 hover:bg-[var(--fm-surface-hover)] disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer transition-colors"
            >
              <Redo2 className="w-3.5 h-3.5" />
              <span className="hidden sm:inline">Redo</span>
            </button>

            <span className="w-px h-5 bg-[var(--fm-glass-border)] mx-0.5" aria-hidden="true" />

            <button
              type="button"
              onClick={() => handleShiftAll(-500)}
              className="h-8 px-2.5 rounded-lg border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-mono font-semibold hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors tabular-nums"
            >
              -0.5s all
            </button>
            <button
              type="button"
              onClick={() => handleShiftAll(500)}
              className="h-8 px-2.5 rounded-lg border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-mono font-semibold hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors tabular-nums"
            >
              +0.5s all
            </button>
            <button
              type="button"
              onClick={handleInsertTimestamp}
              title="Insert current playback timestamp at active line"
              className="h-8 px-2.5 rounded-lg bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)] text-[var(--fm-accent)] text-xs font-mono font-semibold flex items-center gap-1.5 hover:brightness-110 cursor-pointer transition-[filter] tabular-nums"
            >
              <Clock className="w-3.5 h-3.5" />
              <span>Insert {formatLrcTimestamp(currentPositionMs)}</span>
            </button>
          </div>

          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={handleCopy}
              className="h-8 px-2.5 rounded-lg border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-medium flex items-center gap-1 hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
            >
              {copied ? <Check className="w-3.5 h-3.5 text-[var(--fm-accent)]" /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copied ? 'Copied' : 'Copy'}</span>
            </button>
            <button
              type="button"
              onClick={handleExport}
              className="h-8 px-2.5 rounded-lg border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-medium flex items-center gap-1 hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
            >
              <Download className="w-3.5 h-3.5" />
              <span>Export LRC</span>
            </button>
          </div>
        </div>

        {/* Editor Area */}
        <div className="flex-1 min-h-0 p-4 flex flex-col gap-3 overflow-hidden">
          <textarea
            ref={textareaRef}
            value={text}
            onChange={(e) => pushText(e.target.value)}
            onKeyDown={(e) => {
              const mod = e.ctrlKey || e.metaKey;
              if (mod && e.key.toLowerCase() === 'z' && !e.shiftKey) {
                e.preventDefault();
                handleUndo();
              } else if (
                (mod && e.key.toLowerCase() === 'y') ||
                (mod && e.shiftKey && e.key.toLowerCase() === 'z')
              ) {
                e.preventDefault();
                handleRedo();
              }
            }}
            spellCheck={false}
            placeholder={'[00:12.50] First synced line\n[00:16.80] Second synced line'}
            aria-label="LRC lyrics content"
            className="flex-1 min-h-[260px] w-full resize-none rounded-[16px] bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] p-4 font-mono text-sm leading-relaxed text-[var(--fm-text)] placeholder:text-[var(--fm-text-muted)]/60 focus:outline-none focus:border-[var(--fm-accent)]"
          />

          {/* Live status / validation */}
          <div className="shrink-0 flex flex-col gap-1.5">
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--fm-text-muted)]">
              <span className="tabular-nums">
                {validation.syncedLineCount} synced {validation.syncedLineCount === 1 ? 'line' : 'lines'}
                {validation.plainLineCount > 0
                  ? ` · ${validation.plainLineCount} plain ${validation.plainLineCount === 1 ? 'line' : 'lines'}`
                  : ''}
              </span>
              {hasCustomSaved && (
                <span className="text-[var(--fm-accent)] font-medium">Custom override active</span>
              )}
            </div>

            {validation.warnings.length > 0 && (
              <div
                role="status"
                aria-live="polite"
                className="rounded-xl bg-amber-500/12 border border-amber-500/35 px-3 py-2 flex items-start gap-2 text-xs text-amber-200"
              >
                <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0 mt-0.5" />
                <div className="min-w-0 space-y-0.5">
                  <div className="font-semibold text-amber-300">
                    {validation.warnings.length} formatting{' '}
                    {validation.warnings.length === 1 ? 'warning' : 'warnings'}
                  </div>
                  <div className="truncate">
                    {validation.warnings[0].message}
                    {validation.warnings.length > 1
                      ? ` (+${validation.warnings.length - 1} more)`
                      : ''}
                  </div>
                </div>
              </div>
            )}
          </div>
        </div>

        {/* Footer */}
        <div className="shrink-0 flex flex-wrap items-center justify-between gap-2 px-5 py-3.5 border-t border-[var(--fm-glass-border)] bg-[var(--fm-surface-card)]">
          <button
            type="button"
            onClick={onRevert}
            className="h-9 px-3.5 rounded-full border border-[var(--fm-glass-border)] bg-[var(--fm-bg-elevated)] text-xs font-semibold text-[var(--fm-text-muted)] hover:text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] flex items-center gap-1.5 cursor-pointer transition-colors"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            <span>Revert to provider</span>
          </button>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onClose}
              className="h-9 px-4 rounded-full border border-[var(--fm-glass-border)] text-xs font-semibold text-[var(--fm-text)] hover:bg-[var(--fm-surface-hover)] cursor-pointer transition-colors"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={() => onSave(text)}
              className="h-9 px-5 rounded-full bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] text-xs font-semibold flex items-center gap-1.5 hover:brightness-105 cursor-pointer transition-[filter]"
            >
              <Save className="w-3.5 h-3.5" />
              <span>Save lyrics</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
