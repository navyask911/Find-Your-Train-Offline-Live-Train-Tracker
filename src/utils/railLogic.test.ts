import test from 'node:test';
import assert from 'node:assert/strict';
import {
  decodeRunDays,
  formatDuration,
  formatScheduleTime,
  formatTrainNumber,
  searchRoutes,
  searchStations,
  searchTrainsByQuery,
} from './searchEngine';
import {
  analyzeCellSequence,
  evaluateDestinationAlarm,
  extrapolateDeadReckoningKm,
  pushCellPing,
  ROLLING_BUFFER_SIZE,
} from './trackingEngine';
import { isPnrArchived, validatePnrNumber } from './pnrUtils';
import {
  CONSENSUS_THRESHOLD,
  getPlatformTrustInfo,
  submitPlatformConfirmation,
} from './platformConsensus';
import { CellPing, DestinationAlarm, PlatformData, SavedPnr } from '../types/rail';

test('searchStations handles exact codes and typos', () => {
  assert.equal(searchStations('SBC')[0].code, 'SBC');
  assert.equal(searchStations('bengalru')[0].city, 'Bengaluru');
  assert.equal(searchStations('mysur')[0].code, 'MYS');
  assert.equal(searchStations('chenai')[0].code, 'MAS');
});

test('searchRoutes returns trains ordered by stop_seq and departure', () => {
  const sbcToMys = searchRoutes('SBC', 'MYS');
  assert.ok(sbcToMys.length >= 2);
  for (const r of sbcToMys) {
    assert.ok(r.fromStop.stop_seq < r.toStop.stop_seq);
    assert.ok(r.distanceKm > 0);
  }
  const reverse = searchRoutes('MYS', 'SBC');
  assert.ok(reverse.some((r) => r.train.train_no === 16022));
  assert.ok(reverse.some((r) => r.train.train_no === 16216));
  // Train 12609 goes MAS -> SBC -> MYS, so it must NOT appear in MYS -> SBC
  assert.ok(!reverse.some((r) => r.train.train_no === 12609));
});

test('searchTrainsByQuery pads MEMU numbers and supports fuzzy name lookup', () => {
  assert.equal(formatTrainNumber(6519), '06519');
  assert.ok(searchTrainsByQuery('06519').some((r) => r.train.train_no === 6519));
  assert.ok(searchTrainsByQuery('karnatka').some((r) => r.train.train_no === 12627));
});

test('formatScheduleTime and decodeRunDays decode offsets and bitmasks accurately', () => {
  assert.deepEqual(formatScheduleTime(1160), { time: '19:20', dayOffset: 0 });
  assert.deepEqual(formatScheduleTime(1505), { time: '01:05', dayOffset: 1 });
  assert.equal(formatDuration(165), '2h 45m');
  assert.equal(decodeRunDays(127), 'Daily');
  assert.equal(decodeRunDays(63), 'Mon–Sat');
  assert.equal(decodeRunDays(125), 'Except Tue');
});

test('rolling 5-cell buffer caps size and detects forward motion', () => {
  let buffer: CellPing[] = [];
  const baseTs = 1_700_000_000_000;
  for (let i = 0; i < 7; i++) {
    buffer = pushCellPing(buffer, {
      cid: 20000 + i,
      lac: 4040,
      mnc: 857,
      signalDbm: -80,
      routeSegmentId: 1260901,
      offsetKm: i * 10,
      totalTrainKm: i * 10,
      timestamp: baseTs + i * 10 * 60_000, // 10 km every 10 min = 60 km/h
    });
  }
  assert.equal(buffer.length, ROLLING_BUFFER_SIZE);
  const analysis = analyzeCellSequence(buffer);
  assert.equal(analysis.direction, 'FORWARD');
  assert.equal(analysis.speedKmh, 60);
  assert.equal(analysis.confidence, 'HIGH');
  assert.equal(analysis.currentKm, 60);
});

test('dead-reckoning fallback extrapolates position within route bounds', () => {
  assert.equal(extrapolateDeadReckoningKm(100, 30, 60, 200), 130);
  assert.equal(extrapolateDeadReckoningKm(190, 30, 60, 200), 200);
});

test('destination alarm evaluates distance and time thresholds correctly', () => {
  const distAlarm: DestinationAlarm = {
    id: 'a1',
    train_no: 12609,
    station_code: 'MYS',
    station_name: 'Mysuru Jn',
    station_distance_km: 499.6,
    station_arrival_min: 1380,
    mode: 'DISTANCE',
    threshold: 15,
    active: true,
    triggered: false,
  };
  assert.equal(evaluateDestinationAlarm(distAlarm, 470, 60).shouldTrigger, false);
  assert.equal(evaluateDestinationAlarm(distAlarm, 486, 60).shouldTrigger, true);

  const timeAlarm: DestinationAlarm = { ...distAlarm, mode: 'TIME', threshold: 20 };
  assert.equal(evaluateDestinationAlarm(timeAlarm, 460, 60).shouldTrigger, false); // ~40 min away
  assert.equal(evaluateDestinationAlarm(timeAlarm, 485, 60).shouldTrigger, true); // ~15 min away
});

test('PNR validator and 48h auto-archiving follow blueprint rules', () => {
  assert.equal(validatePnrNumber('4128956320').valid, true);
  assert.equal(validatePnrNumber('41289').valid, false);
  assert.equal(validatePnrNumber('41289ABC20').valid, false);

  const now = 1_700_000_000_000;
  const recent: SavedPnr = {
    pnr_number: '1111111111',
    label: 'Recent',
    train_no: 12609,
    journey_date: now - 24 * 3_600_000,
    from_station: 'SBC',
    to_station: 'MYS',
    last_status: 'CNF',
    last_checked_at: now,
    is_pinned: false,
  };
  const old: SavedPnr = {
    ...recent,
    pnr_number: '2222222222',
    journey_date: now - 72 * 3_600_000,
  };
  assert.equal(isPnrArchived(recent, now), false);
  assert.equal(isPnrArchived(old, now), true);
});

test('platform consensus requires 3 matching reports before promoting a new platform', () => {
  const now = 1_700_000_000_000;
  let data: PlatformData[] = [
    {
      train_no: 12609,
      station_code: 'MYS',
      platform_no: '4',
      source: 'OSM',
      confidence_count: 2,
      last_verified_at: now - 10 * 86_400_000,
    },
  ];
  let reports: Parameters<typeof submitPlatformConfirmation>[1] = [];

  assert.equal(getPlatformTrustInfo(data[0], '4', now).isVerifiedRecent, false);

  // Report 1 & 2 should not overwrite platform 4 yet
  let res = submitPlatformConfirmation(data, reports, 12609, 'MYS', '6', now);
  data = res.nextData;
  reports = res.nextReports;
  assert.equal(res.promoted, false);
  assert.equal(res.reportCount, 1);
  assert.equal(data[0].platform_no, '4');

  res = submitPlatformConfirmation(data, reports, 12609, 'MYS', '6', now);
  data = res.nextData;
  reports = res.nextReports;
  assert.equal(res.promoted, false);
  assert.equal(res.reportCount, 2);
  assert.equal(data[0].platform_no, '4');

  // Report 3 promotes platform 6 to USER_CONFIRMED
  res = submitPlatformConfirmation(data, reports, 12609, 'MYS', '6', now);
  data = res.nextData;
  assert.equal(res.promoted, true);
  assert.equal(res.reportCount, CONSENSUS_THRESHOLD);
  assert.equal(data[0].platform_no, '6');
  assert.equal(getPlatformTrustInfo(data[0], '4', now).isVerifiedRecent, true);
});

test('expanded pan-India dataset covers 54 stations, 24 trains, and cell towers for every train', async () => {
  const { STATIONS, TRAINS, SCHEDULES, getTowersForTrain } = await import('../data/railwayData');
  assert.equal(STATIONS.length, 54);
  assert.equal(TRAINS.length, 24);
  assert.ok(SCHEDULES.length >= 140);

  for (const train of TRAINS) {
    const towers = getTowersForTrain(train.train_no);
    assert.ok(towers.length >= 2, `Missing towers for train ${train.train_no}`);
  }

  assert.ok(searchRoutes('CSMT', 'PUNE').some((r) => r.train.train_no === 12123));
  assert.ok(searchRoutes('MMCT', 'NDLS').some((r) => r.train.train_no === 12951));
  assert.ok(searchRoutes('NDLS', 'HWH').some((r) => r.train.train_no === 12302));
  assert.ok(searchRoutes('SC', 'VSKP').some((r) => r.train.train_no === 20834));
  assert.ok(searchRoutes('MS', 'MDU').some((r) => r.train.train_no === 12637));
});

test('i18n covers all 22 requested locales with RTL solely on Arabic and non-empty keys', async () => {
  const { SUPPORTED_LOCALES, TRANSLATIONS, isRtlLocale, getTranslations } = await import(
    '../i18n/translations'
  );
  const expectedCodes = [
    'en-US', 'es-ES', 'pt-BR', 'hi-IN', 'ar', 'de-DE', 'fr-FR', 'ja-JP', 'ko-KR', 'it-IT',
    'id', 'ru-RU', 'tr-TR', 'vi', 'th', 'zh-CN', 'nl-NL', 'bn-BD', 'te-IN', 'ta-IN', 'ml-IN', 'kn-IN',
  ];
  assert.equal(SUPPORTED_LOCALES.length, 22);
  assert.deepEqual(
    SUPPORTED_LOCALES.map((l) => l.code),
    expectedCodes
  );

  assert.equal(isRtlLocale('ar'), true);
  for (const locale of SUPPORTED_LOCALES) {
    assert.equal(isRtlLocale(locale.code), locale.code === 'ar');
    assert.ok(locale.nativeName.trim().length > 0);
    const dict = TRANSLATIONS[locale.code];
    assert.ok(dict, `Missing translation dictionary for ${locale.code}`);
    for (const [k, v] of Object.entries(dict)) {
      assert.equal(typeof v, 'string', `${locale.code}.${k} must be a string`);
      assert.ok(v.trim().length > 0, `${locale.code}.${k} must not be empty`);
    }
  }
  assert.equal(getTranslations('ar').navSearch, 'بحث');
  assert.equal(getTranslations('hi-IN').navSearch, 'खोजें');
});

