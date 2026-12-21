import { PlatformData, PlatformReport } from '../types/rail';

export const VERIFIED_FRESHNESS_MS = 7 * 86_400_000; // 7 days
export const CONSENSUS_THRESHOLD = 3; // Matching reports required to promote

export interface PlatformTrustInfo {
  platformNo: string;
  isVerifiedRecent: boolean;
  label: string;
  badgeText: string;
}

export function getPlatformTrustInfo(
  platform: PlatformData | undefined,
  fallbackHint: string,
  nowMs: number = Date.now()
): PlatformTrustInfo {
  if (!platform) {
    return {
      platformNo: fallbackHint,
      isVerifiedRecent: false,
      label: `PF ${fallbackHint}`,
      badgeText: 'Est.',
    };
  }

  const isRecent = nowMs - platform.last_verified_at <= VERIFIED_FRESHNESS_MS;
  if (platform.source === 'USER_CONFIRMED' && isRecent) {
    return {
      platformNo: platform.platform_no,
      isVerifiedRecent: true,
      label: `PF ${platform.platform_no}`,
      badgeText: `Verified · ${platform.confidence_count} ${platform.confidence_count === 1 ? 'rider' : 'riders'}`,
    };
  }

  return {
    platformNo: platform.platform_no,
    isVerifiedRecent: false,
    label: `PF ${platform.platform_no}`,
    badgeText: platform.source === 'OSM' ? 'OSM' : 'Est.',
  };
}

export function submitPlatformConfirmation(
  currentData: PlatformData[],
  pendingReports: PlatformReport[],
  trainNo: number,
  stationCode: string,
  chosenPlatform: string,
  nowMs: number = Date.now()
): {
  nextData: PlatformData[];
  nextReports: PlatformReport[];
  promoted: boolean;
  reportCount: number;
} {
  const existingRecord = currentData.find(
    (p) => p.train_no === trainNo && p.station_code === stationCode
  );

  // Confirming the currently displayed platform increments confidence immediately
  if (existingRecord && existingRecord.platform_no === chosenPlatform) {
    const nextData = currentData.map((p) =>
      p.train_no === trainNo && p.station_code === stationCode
        ? {
            ...p,
            source: 'USER_CONFIRMED' as const,
            confidence_count: p.confidence_count + 1,
            last_verified_at: nowMs,
          }
        : p
    );
    return {
      nextData,
      nextReports: pendingReports,
      promoted: true,
      reportCount: existingRecord.confidence_count + 1,
    };
  }

  // Reporting a different platform applies the 3-report consensus anti-spam rule
  const existingReport = pendingReports.find(
    (r) =>
      r.train_no === trainNo &&
      r.station_code === stationCode &&
      r.platform_no === chosenPlatform
  );

  const nextCount = (existingReport?.count ?? 0) + 1;
  const filteredReports = pendingReports.filter(
    (r) =>
      !(
        r.train_no === trainNo &&
        r.station_code === stationCode &&
        r.platform_no === chosenPlatform
      )
  );

  if (nextCount >= CONSENSUS_THRESHOLD) {
    const nextRecord: PlatformData = {
      train_no: trainNo,
      station_code: stationCode,
      platform_no: chosenPlatform,
      source: 'USER_CONFIRMED',
      confidence_count: nextCount,
      last_verified_at: nowMs,
    };
    const nextData = existingRecord
      ? currentData.map((p) =>
          p.train_no === trainNo && p.station_code === stationCode ? nextRecord : p
        )
      : [...currentData, nextRecord];

    return {
      nextData,
      nextReports: filteredReports,
      promoted: true,
      reportCount: nextCount,
    };
  }

  const nextReports: PlatformReport[] = [
    ...filteredReports,
    {
      train_no: trainNo,
      station_code: stationCode,
      platform_no: chosenPlatform,
      count: nextCount,
      last_reported_at: nowMs,
    },
  ];

  return {
    nextData: currentData,
    nextReports,
    promoted: false,
    reportCount: nextCount,
  };
}
