export type TrainType = 'SF' | 'EXP' | 'MEMU' | 'LOCAL' | 'VB' | 'SHATABDI';

export type PlatformSource = 'OSM' | 'USER_CONFIRMED' | 'ESTIMATED';

export interface Station {
  id: number;
  code: string;
  name: string;
  lat: number;
  lon: number;
  city?: string;
}

export interface Train {
  train_no: number;
  name: string;
  run_days: number; // 7-bit bitmask: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
  type: TrainType;
}

export interface ScheduleStop {
  train_no: number;
  station_id: number;
  stop_seq: number;
  arrival_min: number; // Minutes since origin day midnight (can exceed 1440 for +1d)
  departure_min: number;
  distance_km: number;
  platform_hint: string;
}

export interface CoachLayout {
  train_no: number;
  composition: string; // e.g., 'ENG,GEN,S1,S2,B1,A1,GEN'
}

export interface PlatformData {
  train_no: number;
  station_code: string;
  platform_no: string;
  source: PlatformSource;
  confidence_count: number;
  last_verified_at: number; // Epoch ms
}

export interface CellTower {
  cid: number;
  lac: number;
  mnc: number; // e.g., 857 (Jio), 45 (Airtel), 86 (Vi), 71 (BSNL)
  route_segment_id: number; // Numeric id combining origin stop/route segment
  offset_km: number; // Distance from segment's starting station
  carrier?: string;
}

export interface CellPing {
  cid: number;
  lac: number;
  mnc: number;
  signalDbm: number;
  routeSegmentId: number;
  offsetKm: number;
  totalTrainKm: number;
  timestamp: number;
}

export interface SavedPnr {
  pnr_number: string; // 10-digit string
  label: string;
  train_no: number | null;
  journey_date: number; // Epoch millis
  from_station: string;
  to_station: string;
  last_status: string;
  last_checked_at: number;
  is_pinned: boolean;
}

export interface RecentSearch {
  id: number;
  query_type: 'TRAIN' | 'ROUTE';
  query_value: string; // '12627' or 'SBC-MYS'
  label: string;
  searched_at: number;
}

export interface PlatformReport {
  train_no: number;
  station_code: string;
  platform_no: string;
  count: number;
  last_reported_at: number;
}

export interface DestinationAlarm {
  id: string;
  train_no: number;
  station_code: string;
  station_name: string;
  station_distance_km: number;
  station_arrival_min: number;
  mode: 'DISTANCE' | 'TIME';
  threshold: number; // km or minutes before arrival
  active: boolean;
  triggered: boolean;
}

export interface ManualOverride {
  train_no: number;
  station_code: string;
  action: 'ARRIVED' | 'DEPARTED';
  distance_km: number;
  timestamp: number;
}

export interface RouteSearchResult {
  train: Train;
  fromStop: ScheduleStop;
  toStop: ScheduleStop;
  fromStation: Station;
  toStation: Station;
  distanceKm: number;
  durationMin: number;
  intermediateStops: number;
}

export interface DbVersionState {
  timetableVersion: number;
  towersVersion: number;
  lastCheckedAt: number | null;
}

export type AppTab = 'search' | 'live' | 'pnr' | 'updates';

export type ThemeMode = 'system' | 'light' | 'oled';

export type LocaleCode =
  | 'en-US'
  | 'es-ES'
  | 'pt-BR'
  | 'hi-IN'
  | 'ar'
  | 'de-DE'
  | 'fr-FR'
  | 'ja-JP'
  | 'ko-KR'
  | 'it-IT'
  | 'id'
  | 'ru-RU'
  | 'tr-TR'
  | 'vi'
  | 'th'
  | 'zh-CN'
  | 'nl-NL'
  | 'bn-BD'
  | 'te-IN'
  | 'ta-IN'
  | 'ml-IN'
  | 'kn-IN';

export interface UserSettings {
  locale: LocaleCode;
  themeMode: ThemeMode;
  defaultAlarmMode: 'DISTANCE' | 'TIME';
  defaultAlarmThreshold: number; // e.g., 5 km or 10 min
  shareLiveStatusDefault: boolean;
}
