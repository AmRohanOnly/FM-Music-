import { useState, useEffect } from 'react';
import { Disc3 } from 'lucide-react';

interface TrackArtworkProps {
  src?: string;
  alt: string;
  className?: string;
  imgClassName?: string;
  iconClassName?: string;
}

export function TrackArtwork({
  src,
  alt,
  className = '',
  imgClassName = '',
  iconClassName = 'w-5 h-5',
}: TrackArtworkProps) {
  const [hasError, setHasError] = useState(false);

  useEffect(() => {
    setHasError(false);
  }, [src]);

  const trimmedSrc = src?.trim() || '';
  const hasWidth = /\b(?:[a-z]+:)?(?:w|size)-(?:\d+|\[|auto|px|screen|fit|min|max|full|\d+\/\d+)\b/.test(className);
  const hasHeight = /\b(?:[a-z]+:)?(?:h|size)-(?:\d+|\[|auto|px|screen|fit|min|max|full|\d+\/\d+)\b|\b(?:[a-z]+:)?aspect-/.test(className);
  const defaultSize = `${hasWidth ? '' : 'w-full'} ${hasHeight ? '' : 'h-full'}`.trim();
  const sizeClass = imgClassName || defaultSize;

  if (!trimmedSrc || hasError) {
    return (
      <div
        role="img"
        aria-label={alt}
        className={`flex items-center justify-center bg-[var(--fm-bg-elevated)] text-[var(--fm-text-muted)] ${defaultSize} ${className}`}
      >
        <Disc3 className={iconClassName} aria-hidden="true" />
      </div>
    );
  }

  return (
    <img
      src={trimmedSrc}
      alt={alt}
      loading="lazy"
      decoding="async"
      draggable={false}
      referrerPolicy="no-referrer"
      onError={() => setHasError(true)}
      className={`object-cover block bg-[var(--fm-surface-card)] ${sizeClass} ${className}`}
    />
  );
}
