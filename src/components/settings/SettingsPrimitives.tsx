import React from 'react';

export function SettingsCard({
  id,
  highlighted = false,
  children,
  className = '',
}: {
  id?: string;
  highlighted?: boolean;
  children: React.ReactNode;
  className?: string;
}) {
  return (
    <section
      id={id}
      className={`rounded-2xl bg-[var(--fm-surface-card)] border p-4 transition-[border-color,box-shadow] duration-300 ${
        highlighted
          ? 'border-[var(--fm-accent)] ring-2 ring-[var(--fm-accent)]/45'
          : 'border-[var(--fm-glass-border)]'
      } ${className}`}
    >
      {children}
    </section>
  );
}

export function SettingsSectionHeader({
  icon: Icon,
  title,
  description,
  rightSlot,
}: {
  icon?: React.ComponentType<{ className?: string }>;
  title: string;
  description?: string;
  rightSlot?: React.ReactNode;
}) {
  return (
    <div className="flex items-start justify-between gap-3">
      <div className="flex items-start gap-2.5 min-w-0">
        {Icon && (
          <div className="w-8 h-8 rounded-xl bg-[var(--fm-accent-subtle)] border border-[var(--fm-accent-border)]/40 flex items-center justify-center text-[var(--fm-accent)] shrink-0 mt-0.5">
            <Icon className="w-4 h-4" />
          </div>
        )}
        <div className="min-w-0">
          <h3 className="text-sm font-semibold text-[var(--fm-text)] leading-snug">{title}</h3>
          {description && (
            <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-relaxed">
              {description}
            </p>
          )}
        </div>
      </div>
      {rightSlot && <div className="shrink-0">{rightSlot}</div>}
    </div>
  );
}

export function SettingsSwitch({
  checked,
  onChange,
  label,
  disabled = false,
}: {
  checked: boolean;
  onChange: (next: boolean) => void;
  label: string;
  disabled?: boolean;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={`relative inline-flex h-7 w-12 shrink-0 items-center rounded-full border transition-colors cursor-pointer disabled:opacity-45 ${
        checked
          ? 'bg-[var(--fm-accent)] border-[var(--fm-accent)]'
          : 'bg-[var(--fm-input-bg)] border-[var(--fm-glass-border)]'
      }`}
    >
      <span
        className={`inline-block h-5 w-5 rounded-full shadow-xs transition-transform duration-200 ${
          checked
            ? 'translate-x-6 bg-[var(--fm-accent-fg)]'
            : 'translate-x-1 bg-[var(--fm-text-muted)]'
        }`}
      />
    </button>
  );
}

export function SettingsToggleRow({
  icon: Icon,
  title,
  description,
  checked,
  onChange,
  statusLabel,
  bordered = false,
}: {
  icon?: React.ComponentType<{ className?: string }>;
  title: string;
  description: string;
  checked: boolean;
  onChange: (next: boolean) => void;
  statusLabel?: string;
  bordered?: boolean;
}) {
  return (
    <div
      className={`flex items-center justify-between gap-3 ${
        bordered ? 'pt-3 border-t border-[var(--fm-glass-border)]' : ''
      }`}
    >
      <div className="flex items-start gap-2.5 min-w-0">
        {Icon && <Icon className="w-4 h-4 text-[var(--fm-accent)] shrink-0 mt-0.5" />}
        <div className="min-w-0">
          <div className="flex items-center gap-2 flex-wrap">
            <span className="text-sm font-semibold text-[var(--fm-text)]">{title}</span>
            {statusLabel && (
              <span className="text-[11px] font-medium px-2 py-0.5 rounded-full bg-[var(--fm-input-bg)] border border-[var(--fm-glass-border)] text-[var(--fm-text-muted)]">
                {statusLabel}
              </span>
            )}
          </div>
          <p className="text-xs text-[var(--fm-text-muted)] mt-0.5 leading-relaxed">
            {description}
          </p>
        </div>
      </div>
      <SettingsSwitch checked={checked} onChange={onChange} label={title} />
    </div>
  );
}

export function formatStorageBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${Math.round(bytes)} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(1)} MB`;
  return `${(mb / 1024).toFixed(2)} GB`;
}
