import { SCHEDULES, STATIONS, STATION_BY_ID, TRAINS } from '../data/railwayData';
import { RouteSearchResult, ScheduleStop, Station, Train } from '../types/rail';

const DAY_LABELS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

export function formatTrainNumber(trainNo: number): string {
  return String(trainNo).padStart(5, '0');
}

export function formatScheduleTime(minutesSinceMidnight: number): { time: string; dayOffset: number } {
  const dayOffset = Math.floor(minutesSinceMidnight / 1440);
  const minsInDay = ((minutesSinceMidnight % 1440) + 1440) % 1440;
  const hh = String(Math.floor(minsInDay / 60)).padStart(2, '0');
  const mm = String(minsInDay % 60).padStart(2, '0');
  return { time: `${hh}:${mm}`, dayOffset };
}

export function formatDuration(durationMin: number): string {
  const safe = Math.max(0, Math.round(durationMin));
  const h = Math.floor(safe / 60);
  const m = safe % 60;
  if (h === 0) return `${m}m`;
  if (m === 0) return `${h}h`;
  return `${h}h ${m}m`;
}

export function decodeRunDays(bitmask: number): string {
  if (bitmask === 127) return 'Daily';
  if (bitmask === 63) return 'Mon–Sat';
  const active = DAY_LABELS.filter((_, i) => (bitmask & (1 << i)) !== 0);
  if (active.length === 6) {
    const missing = DAY_LABELS.find((_, i) => (bitmask & (1 << i)) === 0);
    return missing ? `Except ${missing}` : 'Mon–Sat';
  }
  return active.join(', ');
}

export function runsOnDayIndex(bitmask: number, dayIndexMon0: number): boolean {
  if (dayIndexMon0 < 0 || dayIndexMon0 > 6) return true;
  return (bitmask & (1 << dayIndexMon0)) !== 0;
}

export function levenshteinDistance(a: string, b: string): number {
  const m = a.length;
  const n = b.length;
  if (m === 0) return n;
  if (n === 0) return m;

  const prev = new Array<number>(n + 1);
  const curr = new Array<number>(n + 1);

  for (let j = 0; j <= n; j++) prev[j] = j;

  for (let i = 1; i <= m; i++) {
    curr[0] = i;
    for (let j = 1; j <= n; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      curr[j] = Math.min(
        prev[j] + 1,
        curr[j - 1] + 1,
        prev[j - 1] + cost
      );
    }
    for (let j = 0; j <= n; j++) prev[j] = curr[j];
  }
  return prev[n];
}

// Typo-tolerant offline FTS5-style station search
export function searchStations(query: string, stations: Station[] = STATIONS, limit = 6): Station[] {
  const trimmed = query.trim().toLowerCase();
  if (!trimmed) return stations.slice(0, limit);

  const stopCounts = new Map<number, number>();
  for (const stop of SCHEDULES) {
    stopCounts.set(stop.station_id, (stopCounts.get(stop.station_id) ?? 0) + 1);
  }

  const scored = stations
    .map((station) => {
      const code = station.code.toLowerCase();
      const name = station.name.toLowerCase();
      const city = (station.city ?? '').toLowerCase();

      if (code === trimmed) return { station, score: 0 };
      if (code.startsWith(trimmed)) return { station, score: 1 };
      if (name.startsWith(trimmed) || city.startsWith(trimmed)) return { station, score: 2 };
      if (name.includes(trimmed) || city.includes(trimmed)) return { station, score: 3 };

      // Check fuzzy match against tokens in name/city/code
      const tokens = `${code} ${name} ${city}`.split(/\s+/).filter(Boolean);
      let bestDist = Infinity;
      for (const token of tokens) {
        const compareTarget = token.slice(0, Math.max(trimmed.length + 1, 3));
        const d1 = levenshteinDistance(trimmed, token);
        const d2 = levenshteinDistance(trimmed, compareTarget);
        bestDist = Math.min(bestDist, d1, d2);
      }

      const maxAllowed = trimmed.length <= 4 ? 1 : 2;
      if (bestDist <= maxAllowed) {
        return { station, score: 4 + bestDist };
      }

      return null;
    })
    .filter((entry): entry is { station: Station; score: number } => entry !== null)
    .sort(
      (a, b) =>
        a.score - b.score ||
        (stopCounts.get(b.station.id) ?? 0) - (stopCounts.get(a.station.id) ?? 0) ||
        a.station.name.localeCompare(b.station.name)
    );

  return scored.slice(0, limit).map((e) => e.station);
}

export function resolveStation(input: string, stations: Station[] = STATIONS): Station | null {
  const cleaned = input.trim();
  if (!cleaned) return null;
  const codeMatch = cleaned.match(/^([A-Z]{2,5})\b/i);
  if (codeMatch) {
    const exact = stations.find((s) => s.code.toLowerCase() === codeMatch[1].toLowerCase());
    if (exact) return exact;
  }
  const matches = searchStations(cleaned, stations, 1);
  return matches[0] ?? null;
}

export function getTrainSchedule(trainNo: number, schedules: ScheduleStop[] = SCHEDULES): ScheduleStop[] {
  return schedules
    .filter((s) => s.train_no === trainNo)
    .sort((a, b) => a.stop_seq - b.stop_seq);
}

export function searchRoutes(
  fromCode: string,
  toCode: string,
  dayFilterIndex: number | null = null,
  trains: Train[] = TRAINS,
  schedules: ScheduleStop[] = SCHEDULES,
  stationMap: Record<number, Station> = STATION_BY_ID
): RouteSearchResult[] {
  const fromNorm = fromCode.trim().toUpperCase();
  const toNorm = toCode.trim().toUpperCase();
  if (!fromNorm || !toNorm || fromNorm === toNorm) return [];

  const results: RouteSearchResult[] = [];

  for (const train of trains) {
    if (dayFilterIndex !== null && !runsOnDayIndex(train.run_days, dayFilterIndex)) {
      continue;
    }

    const stops = getTrainSchedule(train.train_no, schedules);
    const fromStop = stops.find((s) => stationMap[s.station_id]?.code === fromNorm);
    const toStop = stops.find((s) => stationMap[s.station_id]?.code === toNorm);

    if (fromStop && toStop && fromStop.stop_seq < toStop.stop_seq) {
      results.push({
        train,
        fromStop,
        toStop,
        fromStation: stationMap[fromStop.station_id],
        toStation: stationMap[toStop.station_id],
        distanceKm: Number((toStop.distance_km - fromStop.distance_km).toFixed(1)),
        durationMin: toStop.arrival_min - fromStop.departure_min,
        intermediateStops: toStop.stop_seq - fromStop.stop_seq - 1,
      });
    }
  }

  return results.sort(
    (a, b) => (a.fromStop.departure_min % 1440) - (b.fromStop.departure_min % 1440)
  );
}

export function searchTrainsByQuery(
  query: string,
  trains: Train[] = TRAINS,
  schedules: ScheduleStop[] = SCHEDULES,
  stationMap: Record<number, Station> = STATION_BY_ID
): RouteSearchResult[] {
  const q = query.trim().toLowerCase();
  const matchedTrains = q
    ? trains.filter((t) => {
        const num = formatTrainNumber(t.train_no);
        const name = t.name.toLowerCase();
        if (num.includes(q) || name.includes(q)) return true;
        return name
          .split(/\s+/)
          .some((word) => word.length > 2 && levenshteinDistance(q, word) <= (q.length <= 4 ? 1 : 2));
      })
    : trains;

  return matchedTrains
    .map((train) => {
      const stops = getTrainSchedule(train.train_no, schedules);
      if (stops.length < 2) return null;
      const fromStop = stops[0];
      const toStop = stops[stops.length - 1];
      return {
        train,
        fromStop,
        toStop,
        fromStation: stationMap[fromStop.station_id],
        toStation: stationMap[toStop.station_id],
        distanceKm: Number((toStop.distance_km - fromStop.distance_km).toFixed(1)),
        durationMin: toStop.arrival_min - fromStop.departure_min,
        intermediateStops: stops.length - 2,
      };
    })
    .filter((item): item is RouteSearchResult => item !== null);
}
