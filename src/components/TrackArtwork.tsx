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

  const hasExplicitSize = /\b(?:w|h|size)-(?:\d+|\[|auto|px|screen|fit|min|max)\b/.test(className);
  const sizeClass = imgClassName || (hasExplicitSize ? '' : 'w-full h-full');

  if (!src || hasError) {
    return (
      <div
        className={`flex items-center justify-center bg-[var(--fm-glass)] text-[var(--fm-accent)] ${hasExplicitSize ? '' : 'w-full h-full'} ${className}`}
        aria-label={alt}
      >
        <Disc3 className={iconClassName} />
      </div>
    );
  }

  return (
    <img
      src={src}
      alt={alt}
      loading="lazy"
      decoding="async"
      referrerPolicy="no-referrer"
      onError={() => setHasError(true)}
      className={`object-cover block bg-white/[0.06] ${sizeClass} ${className}`}
    />
  );
}
