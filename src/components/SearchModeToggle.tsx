import { Music2, PlaySquare } from 'lucide-react';

export type SearchMode = 'songs' | 'youtube';

interface SearchModeToggleProps {
  mode: SearchMode;
  onChange: (mode: SearchMode) => void;
  size?: 'sm' | 'md';
  className?: string;
}

const OPTIONS: Array<{ value: SearchMode; label: string; Icon: typeof Music2; title: string }> = [
  {
    value: 'songs',
    label: 'Songs Only',
    Icon: Music2,
    title: 'Filter results to music tracks only',
  },
  {
    value: 'youtube',
    label: 'YouTube',
    Icon: PlaySquare,
    title: 'Search broadly across all YouTube videos (live, covers, remixes)',
  },
];

export function SearchModeToggle({
  mode,
  onChange,
  size = 'md',
  className = '',
}: SearchModeToggleProps) {
  const isSmall = size === 'sm';

  return (
    <div
      role="radiogroup"
      aria-label="Search mode"
      className={`fm-search-mode-enter inline-flex items-center rounded-full bg-[var(--fm-surface-card)] border border-[var(--fm-glass-border)] p-0.5 shrink-0 ${className}`}
    >
      {OPTIONS.map(({ value, label, Icon, title }) => {
        const active = mode === value;
        return (
          <button
            key={value}
            type="button"
            role="radio"
            aria-checked={active}
            title={title}
            onMouseDown={(e) => {
              // Keep focus inside the search input so switching modes doesn't collapse search UI
              e.preventDefault();
            }}
            onClick={() => {
              if (mode !== value) {
                onChange(value);
              }
            }}
            className={`inline-flex items-center gap-1.5 rounded-full font-medium whitespace-nowrap transition-colors cursor-pointer ${
              isSmall ? 'h-6 px-2.5 text-[11px]' : 'h-7 px-3 text-xs'
            } ${
              active
                ? 'bg-[var(--fm-accent)] text-[var(--fm-accent-fg)] shadow-xs'
                : 'text-[var(--fm-text-muted)] hover:text-[var(--fm-text)]'
            }`}
          >
            <Icon className={isSmall ? 'w-3 h-3 shrink-0' : 'w-3.5 h-3.5 shrink-0'} />
            <span>{label}</span>
          </button>
        );
      })}
    </div>
  );
}
