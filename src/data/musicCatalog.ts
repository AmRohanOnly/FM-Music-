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
