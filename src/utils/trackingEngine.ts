import { CellPing, CellTower, DestinationAlarm, ScheduleStop } from '../types/rail';

export const ROLLING_BUFFER_SIZE = 5;

export function pushCellPing(buffer: CellPing[], nextPing: CellPing): CellPing[] {
  const updated = [...buffer, nextPing];
  if (updated.length > ROLLING_BUFFER_SIZE) {
    return updated.slice(updated.length - ROLLING_BUFFER_SIZE);
  }
  return updated;
}

export function resolveTowerAbsoluteKm(tower: CellTower, stops: ScheduleStop[]): number {
  const stopSeq = tower.route_segment_id % 100;
  const startStop = stops.find((s) => s.stop_seq === stopSeq);
  if (!startStop) return tower.offset_km;
  return Number((startStop.distance_km + tower.offset_km).toFixed(1));
}

export interface SequenceAnalysis {
  direction: 'FORWARD' | 'REVERSE' | 'INDETERMINATE';
  speedKmh: number;
  confidence: 'HIGH' | 'MEDIUM' | 'LOW';
  currentKm: number;
}

export function analyzeCellSequence(buffer: CellPing[], defaultSpeedKmh = 62): SequenceAnalysis {
  if (buffer.length === 0) {
    return {
      direction: 'INDETERMINATE',
      speedKmh: 0,
      confidence: 'LOW',
      currentKm: 0,
    };
  }

  const latest = buffer[buffer.length - 1];
  if (buffer.length === 1) {
    return {
      direction: 'INDETERMINATE',
      speedKmh: defaultSpeedKmh,
      confidence: 'LOW',
      currentKm: latest.totalTrainKm,
    };
  }

  let forwardSteps = 0;
  let reverseSteps = 0;
  let weightedSpeedSum = 0;
  let speedSamples = 0;

  for (let i = 1; i < buffer.length; i++) {
    const prev = buffer[i - 1];
    const curr = buffer[i];
    const deltaKm = curr.totalTrainKm - prev.totalTrainKm;
    const deltaHrs = (curr.timestamp - prev.timestamp) / 3_600_000;

    if (deltaKm > 0.2) forwardSteps++;
    else if (deltaKm < -0.2) reverseSteps++;

    if (deltaHrs > 0 && Math.abs(deltaKm) > 0.1) {
      const sampleSpeed = Math.abs(deltaKm) / deltaHrs;
      if (sampleSpeed >= 10 && sampleSpeed <= 160) {
        weightedSpeedSum += sampleSpeed;
        speedSamples++;
      }
    }
  }

  const direction =
    forwardSteps > reverseSteps
      ? 'FORWARD'
      : reverseSteps > forwardSteps
      ? 'REVERSE'
      : 'INDETERMINATE';

  const speedKmh =
    speedSamples > 0 ? Math.round(weightedSpeedSum / speedSamples) : defaultSpeedKmh;

  const confidence =
    buffer.length >= 4 && (forwardSteps >= 3 || reverseSteps >= 3)
      ? 'HIGH'
      : buffer.length >= 2
      ? 'MEDIUM'
      : 'LOW';

  return {
    direction,
    speedKmh,
    confidence,
    currentKm: latest.totalTrainKm,
  };
}

// Dead-reckoning extrapolation for rural dead zones: (currentTime - lastPingTime) * avgSegmentSpeed
export function extrapolateDeadReckoningKm(
  lastKnownKm: number,
  elapsedMinutes: number,
  avgSegmentSpeedKmh: number,
  maxRouteKm: number
): number {
  const safeElapsed = Math.max(0, elapsedMinutes);
  const safeSpeed = Math.max(20, Math.min(130, avgSegmentSpeedKmh));
  const deltaKm = (safeElapsed / 60) * safeSpeed;
  return Number(Math.min(maxRouteKm, Math.max(0, lastKnownKm + deltaKm)).toFixed(1));
}

export function getAverageSegmentSpeed(stops: ScheduleStop[], currentKm: number): number {
  for (let i = 0; i < stops.length - 1; i++) {
    const start = stops[i];
    const end = stops[i + 1];
    if (currentKm >= start.distance_km && currentKm <= end.distance_km) {
      const dist = end.distance_km - start.distance_km;
      const mins = Math.max(1, end.arrival_min - start.departure_min);
      return Math.round(Math.min(130, Math.max(30, (dist / mins) * 60)));
    }
  }
  return 62;
}

export function estimateMinutesRemaining(
  currentKm: number,
  targetKm: number,
  speedKmh: number
): number {
  const remainingKm = Math.max(0, targetKm - currentKm);
  if (remainingKm === 0) return 0;
  const safeSpeed = Math.max(25, speedKmh);
  return Math.round((remainingKm / safeSpeed) * 60);
}

export function evaluateDestinationAlarm(
  alarm: DestinationAlarm,
  currentKm: number,
  speedKmh: number
): { shouldTrigger: boolean; remainingKm: number; remainingMin: number } {
  const remainingKm = Number(Math.max(0, alarm.station_distance_km - currentKm).toFixed(1));
  const remainingMin = estimateMinutesRemaining(currentKm, alarm.station_distance_km, speedKmh);

  if (!alarm.active || alarm.triggered) {
    return { shouldTrigger: false, remainingKm, remainingMin };
  }

  const shouldTrigger =
    alarm.mode === 'DISTANCE'
      ? remainingKm <= alarm.threshold
      : remainingMin <= alarm.threshold;

  return { shouldTrigger, remainingKm, remainingMin };
}
