import {
  INITIAL_PLATFORM_DATA,
  INITIAL_SAVED_PNRS,
} from '../data/railwayData';
import {
  DbVersionState,
  PlatformData,
  PlatformReport,
  RecentSearch,
  SavedPnr,
  UserSettings,
} from '../types/rail';

const KEYS = {
  PNRS: 'find_your_train_user_pnrs_v1',
  RECENT: 'find_your_train_recent_searches_v1',
  PLATFORMS: 'find_your_train_platform_data_v1',
  REPORTS: 'find_your_train_platform_reports_v1',
  DB_VERSIONS: 'find_your_train_db_versions_v1',
  ROADMAP: 'find_your_train_roadmap_done_v1',
  REVERSED_COACHES: 'find_your_train_reversed_coaches_v1',
  HERO_EXPANDED: 'find_your_train_hero_expanded_v1',
  SETTINGS: 'find_your_train_settings_v1',
};

export const DEFAULT_USER_SETTINGS: UserSettings = {
  locale: 'en-US',
  themeMode: 'system',
  defaultAlarmMode: 'DISTANCE',
  defaultAlarmThreshold: 5,
  shareLiveStatusDefault: false,
};

function safeRead<T>(key: string, fallback: T): T {
  try {
    const raw = window.localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function safeWrite<T>(key: string, value: T): void {
  try {
    window.localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Ignore storage quota or private-mode restrictions
  }
}

export const INITIAL_RECENT_SEARCHES: RecentSearch[] = [
  { id: 1, query_type: 'ROUTE', query_value: 'SBC-MYS', label: 'SBC → MYS', searched_at: Date.now() - 3600_000 },
  { id: 2, query_type: 'ROUTE', query_value: 'SBC-MAS', label: 'SBC → MAS', searched_at: Date.now() - 7200_000 },
  { id: 3, query_type: 'TRAIN', query_value: '12627', label: '12627 Karnataka Express', searched_at: Date.now() - 10800_000 },
];

export const storage = {
  loadPnrs: (): SavedPnr[] => safeRead(KEYS.PNRS, INITIAL_SAVED_PNRS),
  savePnrs: (data: SavedPnr[]) => safeWrite(KEYS.PNRS, data),

  loadRecent: (): RecentSearch[] => safeRead(KEYS.RECENT, INITIAL_RECENT_SEARCHES),
  saveRecent: (data: RecentSearch[]) => safeWrite(KEYS.RECENT, data),

  loadPlatforms: (): PlatformData[] => safeRead(KEYS.PLATFORMS, INITIAL_PLATFORM_DATA),
  savePlatforms: (data: PlatformData[]) => safeWrite(KEYS.PLATFORMS, data),

  loadReports: (): PlatformReport[] => safeRead(KEYS.REPORTS, []),
  saveReports: (data: PlatformReport[]) => safeWrite(KEYS.REPORTS, data),

  loadDbVersions: (): DbVersionState =>
    safeRead(KEYS.DB_VERSIONS, { timetableVersion: 202612, towersVersion: 202612, lastCheckedAt: null }),
  saveDbVersions: (data: DbVersionState) => safeWrite(KEYS.DB_VERSIONS, data),

  loadRoadmapDone: (): number[] => safeRead(KEYS.ROADMAP, [1, 2, 3, 4, 5]),
  saveRoadmapDone: (data: number[]) => safeWrite(KEYS.ROADMAP, data),

  loadReversedCoaches: (): Record<number, boolean> => safeRead(KEYS.REVERSED_COACHES, {}),
  saveReversedCoaches: (data: Record<number, boolean>) => safeWrite(KEYS.REVERSED_COACHES, data),

  loadHeroExpanded: (): boolean => safeRead(KEYS.HERO_EXPANDED, false),
  saveHeroExpanded: (expanded: boolean) => safeWrite(KEYS.HERO_EXPANDED, expanded),

  loadSettings: (): UserSettings => ({
    ...DEFAULT_USER_SETTINGS,
    ...safeRead<Partial<UserSettings>>(KEYS.SETTINGS, {}),
  }),
  saveSettings: (data: UserSettings) => safeWrite(KEYS.SETTINGS, data),
};
