import { Track } from '../../data/musicCatalog';
import { AppUpdateCheckResult } from '../../services/appUpdateService';
import type { BaseThemeId as SoftThemeId } from '../../services/dynamicColorExtractor';
import {
  FmMusicBackup,
  PlayerCustomization,
  RadioTunerMode,
  ThemeId,
  UserPlaylist,
} from '../../services/libraryStore';

export type { SoftThemeId };

export type RestoreMode = 'merge' | 'replace';

export type SettingsPageId =
  | 'appearance'
  | 'playback'
  | 'equalizer'
  | 'timers'
  | 'library'
  | 'updates'
  | 'tools';

export type SettingsCategoryGroup = 'personalize' | 'audio' | 'system';

export interface SettingsPageConfig {
  id: SettingsPageId;
  label: string;
  shortLabel: string;
  description: string;
  group: SettingsCategoryGroup;
}

export interface SettingsSearchEntry {
  id: string;
  pageId: SettingsPageId;
  sectionId: string;
  title: string;
  subtitle: string;
  keywords: string[];
}

export interface SettingsSectionHighlight {
  sectionId: string;
  nonce: number;
}

export interface SettingsModalProps {
  isOpen: boolean;
  onClose: () => void;
  currentTheme: ThemeId;
  onSelectTheme: (themeId: ThemeId) => void;
  customization: PlayerCustomization;
  onUpdateCustomization: (patch: Partial<PlayerCustomization>) => void;
  sleepTimerRemainingSec: number | null;
  sleepAtTrackEnd: boolean;
  onSetSleepTimer: (minutes: number | null) => void;
  onSetSleepAtTrackEnd: (enabled: boolean) => void;
  skippedTrackCount: number;
  onResetSkipHistory: () => void;
  dynamicAccentHex?: string | null;
  likedTracks: Track[];
  playlists: UserPlaylist[];
  downloadedTracks: Track[];
  onRestoreBackup: (backup: FmMusicBackup, mode: RestoreMode) => void;
  onOpenDiagnostics?: () => void;
  onNotify: (message: string) => void;
  updateCheckResult: AppUpdateCheckResult | null;
  updateCheckError: string | null;
  isCheckingUpdate: boolean;
  onCheckForUpdates: (repoOverride?: string) => void;
  onOpenUpdatePrompt: () => void;
  // Optional extended integration props (strictly optional for App.tsx compatibility)
  initialPage?: SettingsPageId;
  onOpenHandoff?: () => void;
  onOpenLocalMusic?: () => void;
  onOpenSoundCapsule?: () => void;
  onOpenWebsite?: () => void;
  downloadsDirectory?: string;
  offlineTrackCount?: number;
  offlineStorageBytes?: number;
  localTrackCount?: number;
  localFolderCount?: number;
  onClearCache?: () => void | Promise<void>;
  radioTuner?: RadioTunerMode;
  onSelectRadioTuner?: (tuner: RadioTunerMode) => void;
}
