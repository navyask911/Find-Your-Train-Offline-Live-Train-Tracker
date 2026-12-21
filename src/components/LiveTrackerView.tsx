import { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeftRight,
  Bell,
  BellRing,
  CheckCircle2,
  ChevronRight,
  Pause,
  Play,
  Radio,
  RotateCcw,
  Share2,
  SignalZero,
  TrainFront,
  Volume2,
} from 'lucide-react';
import {
  COACH_LAYOUTS,
  STATION_BY_ID,
  TRAINS,
  getTowersForTrain,
} from '../data/railwayData';
import {
  CellPing,
  DestinationAlarm,
  ManualOverride,
  PlatformData,
  PlatformReport,
} from '../types/rail';
import {
  decodeRunDays,
  formatDuration,
  formatScheduleTime,
  formatTrainNumber,
  getTrainSchedule,
} from '../utils/searchEngine';
import {
  analyzeCellSequence,
  estimateMinutesRemaining,
  evaluateDestinationAlarm,
  extrapolateDeadReckoningKm,
  getAverageSegmentSpeed,
  pushCellPing,
  resolveTowerAbsoluteKm,
} from '../utils/trackingEngine';
import { getPlatformTrustInfo } from '../utils/platformConsensus';
import { PlatformPickerSheet } from './PlatformPickerSheet';

interface LiveTrackerViewProps {
  selectedTrainNo: number;
  onSelectTrain: (trainNo: number) => void;
  platformData: PlatformData[];
  pendingReports: PlatformReport[];
  coachReversed: boolean;
  onToggleCoachReverse: (trainNo: number) => void;
  onSubmitPlatform: (trainNo: number, stationCode: string, platformNo: string) => {
    promoted: boolean;
    reportCount: number;
  };
}

function playGentleChime() {
  try {
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();
    const now = ctx.currentTime;
    const notes = [523.25, 659.25, 783.99];
    notes.forEach((freq, idx) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(freq, now + idx * 0.16);
      gain.gain.setValueAtTime(0.001, now + idx * 0.16);
      gain.gain.exponentialRampToValueAtTime(0.12, now + idx * 0.16 + 0.03);
      gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.16 + 0.35);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + idx * 0.16);
      osc.stop(now + idx * 0.16 + 0.38);
    });
  } catch {
    // Audio playback may be blocked in headless environments
  }
}

export function LiveTrackerView({
  selectedTrainNo,
  onSelectTrain,
  platformData,
  pendingReports,
  coachReversed,
  onToggleCoachReverse,
  onSubmitPlatform,
}: LiveTrackerViewProps) {
  const train = useMemo(
    () => TRAINS.find((t) => t.train_no === selectedTrainNo) ?? TRAINS[0],
    [selectedTrainNo]
  );

  const stops = useMemo(() => getTrainSchedule(train.train_no), [train.train_no]);
  const towers = useMemo(() => getTowersForTrain(train.train_no), [train.train_no]);
  const maxRouteKm = stops[stops.length - 1]?.distance_km ?? 0;

  const coachesRaw = useMemo(() => {
    const layout = COACH_LAYOUTS.find((c) => c.train_no === train.train_no);
    return (layout?.composition ?? 'ENG,GEN,S1,S2,B1,A1,GEN').split(',');
  }, [train.train_no]);

  const coaches = useMemo(
    () => (coachReversed ? [...coachesRaw].reverse() : coachesRaw),
    [coachesRaw, coachReversed]
  );

  const [towerIndex, setTowerIndex] = useState(0);
  const [cellBuffer, setCellBuffer] = useState<CellPing[]>([]);
  const [isPlaying, setIsPlaying] = useState(false);
  const [deadZoneActive, setDeadZoneActive] = useState(false);
  const [deadZoneMinutes, setDeadZoneMinutes] = useState(0);
  const [lastKnownTowerKm, setLastKnownTowerKm] = useState(0);
  const [shareLiveStatus, setShareLiveStatus] = useState(false);
  const [manualOverride, setManualOverride] = useState<ManualOverride | null>(null);
  const [selectedCoach, setSelectedCoach] = useState<string | null>(null);
  const [feedbackBanner, setFeedbackBanner] = useState<string | null>(null);

  // Destination alarm state (free tier: 1 active alarm slot)
  const [alarm, setAlarm] = useState<DestinationAlarm | null>(null);
  const [alarmStationCode, setAlarmStationCode] = useState('');
  const [alarmMode, setAlarmMode] = useState<'DISTANCE' | 'TIME'>('DISTANCE');
  const [alarmThreshold, setAlarmThreshold] = useState(15);

  // Platform picker bottom sheet
  const [pickerTarget, setPickerTarget] = useState<{
    stationCode: string;
    stationName: string;
    currentPlatform: string;
  } | null>(null);

  const feedbackTimerRef = useRef<number | null>(null);
  const showFeedback = (msg: string) => {
    setFeedbackBanner(msg);
    if (feedbackTimerRef.current) window.clearTimeout(feedbackTimerRef.current);
    feedbackTimerRef.current = window.setTimeout(() => setFeedbackBanner(null), 4500);
  };

  // Reset tracking state when switching trains
  useEffect(() => {
    const firstTower = towers[0];
    const startTs = Date.now();
    const initialPing: CellPing[] = firstTower
      ? [
          {
            cid: firstTower.cid,
            lac: firstTower.lac,
            mnc: firstTower.mnc,
            signalDbm: -74,
            routeSegmentId: firstTower.route_segment_id,
            offsetKm: firstTower.offset_km,
            totalTrainKm: resolveTowerAbsoluteKm(firstTower, stops),
            timestamp: startTs,
          },
        ]
      : [];

    setTowerIndex(0);
    setCellBuffer(initialPing);
    setLastKnownTowerKm(initialPing[0]?.totalTrainKm ?? 0);
    setDeadZoneActive(false);
    setDeadZoneMinutes(0);
    setIsPlaying(false);
    setManualOverride(null);
    setSelectedCoach(null);

    const lastStop = stops[stops.length - 1];
    const lastStation = lastStop ? STATION_BY_ID[lastStop.station_id] : null;
    setAlarmStationCode(lastStation?.code ?? '');
    setAlarm(null);
  }, [train.train_no, stops, towers]);

  const advanceNextTower = () => {
    if (towerIndex >= towers.length - 1) {
      setIsPlaying(false);
      showFeedback('Reached final station tower segment.');
      return;
    }

    const nextIdx = towerIndex + 1;
    const nextTower = towers[nextIdx];
    const absKm = resolveTowerAbsoluteKm(nextTower, stops);
    const prevKm = cellBuffer[cellBuffer.length - 1]?.totalTrainKm ?? 0;
    const segSpeed = getAverageSegmentSpeed(stops, prevKm);
    const deltaKm = Math.max(1, absKm - prevKm);
    const realisticElapsedMs = Math.round((deltaKm / segSpeed) * 3_600_000);
    const lastTs = cellBuffer[cellBuffer.length - 1]?.timestamp ?? Date.now();

    const ping: CellPing = {
      cid: nextTower.cid,
      lac: nextTower.lac,
      mnc: nextTower.mnc,
      signalDbm: -68 - ((nextIdx * 7) % 24),
      routeSegmentId: nextTower.route_segment_id,
      offsetKm: nextTower.offset_km,
      totalTrainKm: absKm,
      timestamp: lastTs + realisticElapsedMs,
    };

    setTowerIndex(nextIdx);
    setDeadZoneActive(false);
    setDeadZoneMinutes(0);
    setLastKnownTowerKm(absKm);
    setManualOverride(null);
    setCellBuffer((prev) => pushCellPing(prev, ping));
  };

  // Auto-simulate loop when user starts trip playback
  useEffect(() => {
    if (!isPlaying) return;
    const id = window.setInterval(() => {
      if (deadZoneActive) {
        setDeadZoneMinutes((m) => m + 5);
      } else {
        setTowerIndex((currentIdx) => {
          if (currentIdx >= towers.length - 1) {
            setIsPlaying(false);
            return currentIdx;
          }
          const nextIdx = currentIdx + 1;
          const nextTower = towers[nextIdx];
          const absKm = resolveTowerAbsoluteKm(nextTower, stops);
          setLastKnownTowerKm(absKm);
          setManualOverride(null);
          setCellBuffer((prev) => {
            const prevKm = prev[prev.length - 1]?.totalTrainKm ?? 0;
            const segSpeed = getAverageSegmentSpeed(stops, prevKm);
            const deltaKm = Math.max(1, absKm - prevKm);
            const elapsedMs = Math.round((deltaKm / segSpeed) * 3_600_000);
            const lastTs = prev[prev.length - 1]?.timestamp ?? Date.now();
            return pushCellPing(prev, {
              cid: nextTower.cid,
              lac: nextTower.lac,
              mnc: nextTower.mnc,
              signalDbm: -70 - ((nextIdx * 5) % 22),
              routeSegmentId: nextTower.route_segment_id,
              offsetKm: nextTower.offset_km,
              totalTrainKm: absKm,
              timestamp: lastTs + elapsedMs,
            });
          });
          return nextIdx;
        });
      }
    }, 1800);
    return () => window.clearInterval(id);
  }, [isPlaying, deadZoneActive, towers, stops]);

  const sequence = useMemo(
    () => analyzeCellSequence(cellBuffer, getAverageSegmentSpeed(stops, lastKnownTowerKm)),
    [cellBuffer, stops, lastKnownTowerKm]
  );

  const avgSegSpeed = useMemo(
    () => getAverageSegmentSpeed(stops, lastKnownTowerKm),
    [stops, lastKnownTowerKm]
  );

  const currentKm = useMemo(() => {
    if (manualOverride) return manualOverride.distance_km;
    if (deadZoneActive) {
      return extrapolateDeadReckoningKm(lastKnownTowerKm, deadZoneMinutes, avgSegSpeed, maxRouteKm);
    }
    return sequence.currentKm;
  }, [manualOverride, deadZoneActive, lastKnownTowerKm, deadZoneMinutes, avgSegSpeed, maxRouteKm, sequence.currentKm]);

  const trackingModeLabel = manualOverride
    ? 'Manual Report'
    : deadZoneActive
    ? 'Dead-Reckoning'
    : 'Cell Handover';

  // Evaluate destination alarm automatically whenever currentKm updates
  const alarmStatus = useMemo(() => {
    if (!alarm) return null;
    return evaluateDestinationAlarm(alarm, currentKm, sequence.speedKmh || avgSegSpeed);
  }, [alarm, currentKm, sequence.speedKmh, avgSegSpeed]);

  useEffect(() => {
    if (alarm && alarm.active && !alarm.triggered && alarmStatus?.shouldTrigger) {
      setAlarm((prev) => (prev ? { ...prev, triggered: true } : null));
      setIsPlaying(false);
      playGentleChime();
    }
  }, [alarm, alarmStatus]);

  const currentStopIndex = useMemo(() => {
    let idx = 0;
    for (let i = 0; i < stops.length; i++) {
      if (currentKm >= stops[i].distance_km - 1) {
        idx = i;
      }
    }
    return idx;
  }, [stops, currentKm]);

  const nextStop = stops[Math.min(currentStopIndex + 1, stops.length - 1)];
  const nextStation = nextStop ? STATION_BY_ID[nextStop.station_id] : null;
  const distToNextKm = nextStop ? Number(Math.max(0, nextStop.distance_km - currentKm).toFixed(1)) : 0;
  const etaToNextMin = nextStop
    ? estimateMinutesRemaining(currentKm, nextStop.distance_km, sequence.speedKmh || avgSegSpeed)
    : 0;

  const progressPct = maxRouteKm > 0 ? Math.min(100, Math.round((currentKm / maxRouteKm) * 100)) : 0;

  const handleSetAlarm = () => {
    const stop = stops.find((s) => STATION_BY_ID[s.station_id]?.code === alarmStationCode);
    const station = stop ? STATION_BY_ID[stop.station_id] : null;
    if (!stop || !station) return;

    setAlarm({
      id: `${train.train_no}-${station.code}`,
      train_no: train.train_no,
      station_code: station.code,
      station_name: station.name,
      station_distance_km: stop.distance_km,
      station_arrival_min: stop.arrival_min,
      mode: alarmMode,
      threshold: alarmThreshold,
      active: true,
      triggered: false,
    });
    showFeedback(
      `Destination alarm set for ${station.code} (${alarmThreshold} ${alarmMode === 'DISTANCE' ? 'km' : 'min'} before arrival).`
    );
  };

  const handleManualStationReport = (action: 'ARRIVED' | 'DEPARTED') => {
    const targetStop = stops[action === 'ARRIVED' ? Math.min(currentStopIndex + 1, stops.length - 1) : currentStopIndex];
    const station = targetStop ? STATION_BY_ID[targetStop.station_id] : null;
    if (!targetStop || !station) return;

    setDeadZoneActive(false);
    setDeadZoneMinutes(0);
    setManualOverride({
      train_no: train.train_no,
      station_code: station.code,
      action,
      distance_km: targetStop.distance_km,
      timestamp: Date.now(),
    });
    setLastKnownTowerKm(targetStop.distance_km);

    // Sync tower index forward to match reported stop
    const matchingTowerIdx = towers.findIndex(
      (tw) => resolveTowerAbsoluteKm(tw, stops) >= targetStop.distance_km
    );
    if (matchingTowerIdx >= 0) setTowerIndex(matchingTowerIdx);

    showFeedback(`Reported ${action.toLowerCase()} at ${station.name} (${station.code}).`);
  };

  const handleResetTrip = () => {
    setIsPlaying(false);
    setDeadZoneActive(false);
    setDeadZoneMinutes(0);
    setManualOverride(null);
    setTowerIndex(0);
    const firstTower = towers[0];
    if (firstTower) {
      const startKm = resolveTowerAbsoluteKm(firstTower, stops);
      setLastKnownTowerKm(startKm);
      setCellBuffer([
        {
          cid: firstTower.cid,
          lac: firstTower.lac,
          mnc: firstTower.mnc,
          signalDbm: -74,
          routeSegmentId: firstTower.route_segment_id,
          offsetKm: firstTower.offset_km,
          totalTrainKm: startKm,
          timestamp: Date.now(),
        },
      ]);
    }
    if (alarm) setAlarm({ ...alarm, triggered: false });
  };

  const handlePlatformPicked = (platformNo: string) => {
    if (!pickerTarget) return;
    const res = onSubmitPlatform(train.train_no, pickerTarget.stationCode, platformNo);
    setPickerTarget(null);
    if (res.promoted) {
      showFeedback(`PF ${platformNo} verified at ${pickerTarget.stationCode} (${res.reportCount} rider confirmations).`);
    } else {
      showFeedback(
        `Report logged for PF ${platformNo} at ${pickerTarget.stationCode} (${res.reportCount}/3 confirmations needed).`
      );
    }
  };

  return (
    <div className="space-y-6 animate-fade-in">
      {/* Train Selector & Trip Summary Bar */}
      <section className="bg-white border border-[#E2E6EA] rounded-2xl p-5 sm:p-6">
        <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-x-2 text-xs text-[#64748B] mb-1">
              <span className="font-mono font-semibold text-[#0B4F9C]">
                {formatTrainNumber(train.train_no)}
              </span>
              <span aria-hidden="true">·</span>
              <span>{train.type}</span>
              <span aria-hidden="true">·</span>
              <span>{decodeRunDays(train.run_days)}</span>
              <span aria-hidden="true">·</span>
              <span className="text-[#0F172A] font-medium">{trackingModeLabel}</span>
            </div>
            <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-[#0F172A]">
              {train.name}
            </h1>
            {nextStation && (
              <p className="mt-1 text-sm text-[#475569] font-tabular">
                {progressPct >= 100 ? (
                  <span>Arrived at terminal station {nextStation.name} ({nextStation.code})</span>
                ) : (
                  <span>
                    Next stop: <strong className="text-[#0F172A]">{nextStation.name} ({nextStation.code})</strong> · {distToNextKm} km away · ETA ~{formatDuration(etaToNextMin)}
                  </span>
                )}
              </p>
            )}
          </div>

          <div className="flex flex-wrap items-center gap-2.5 shrink-0">
            <label htmlFor="live-train-select" className="sr-only">
              Switch train
            </label>
            <select
              id="live-train-select"
              value={train.train_no}
              onChange={(e) => onSelectTrain(Number(e.target.value))}
              className="h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
            >
              {TRAINS.map((t) => (
                <option key={t.train_no} value={t.train_no}>
                  {formatTrainNumber(t.train_no)} — {t.name}
                </option>
              ))}
            </select>

            <button
              type="button"
              onClick={() => setIsPlaying((p) => !p)}
              className="h-10 px-4 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] text-white text-sm font-medium flex items-center gap-2 transition-colors whitespace-nowrap shrink-0"
            >
              {isPlaying ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4" />}
              {isPlaying ? 'Pause Trip' : 'Simulate Trip'}
            </button>
          </div>
        </div>

        {/* Full-Width 4-Column Metric Strip */}
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-4 mt-5 pt-5 border-t border-[#EEF1F4] font-tabular">
          <div>
            <div className="text-xs text-[#64748B]">Distance covered</div>
            <div className="mt-0.5 text-lg font-mono font-semibold text-[#0F172A]">
              {currentKm.toFixed(1)} <span className="text-xs font-sans font-normal text-[#64748B]">/ {maxRouteKm} km</span>
            </div>
          </div>
          <div>
            <div className="text-xs text-[#64748B]">Estimated speed</div>
            <div className="mt-0.5 text-lg font-mono font-semibold text-[#0F172A]">
              {deadZoneActive ? avgSegSpeed : sequence.speedKmh} <span className="text-xs font-sans font-normal text-[#64748B]">km/h</span>
            </div>
          </div>
          <div>
            <div className="text-xs text-[#64748B]">Direction confidence</div>
            <div className="mt-0.5 text-lg font-semibold text-[#0F172A] capitalize">
              {sequence.direction.toLowerCase()}
              <span className="text-xs font-normal text-[#64748B] ml-1.5">· {sequence.confidence.toLowerCase()}</span>
            </div>
          </div>
          <div>
            <div className="text-xs text-[#64748B]">Route progress</div>
            <div className="mt-1.5 flex items-center gap-2.5">
              <div className="flex-1 h-2 rounded-full bg-[#EEF1F4] overflow-hidden">
                <div
                  className="h-full bg-[#0B4F9C] rounded-full transition-transform duration-300 origin-left"
                  style={{ transform: `scaleX(${progressPct / 100})` }}
                />
              </div>
              <span className="font-mono text-sm font-semibold text-[#0F172A]">{progressPct}%</span>
            </div>
          </div>
        </div>
      </section>

      {/* Triggered Destination Alarm Alert Banner */}
      {alarm?.triggered && (
        <div
          role="alert"
          className="bg-[#FEF2F2] border border-[#FECACA] rounded-2xl p-4 sm:p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4"
        >
          <div className="flex items-start gap-3">
            <BellRing className="w-5 h-5 text-[#B91C1C] shrink-0 mt-0.5" />
            <div>
              <h2 className="text-base font-semibold text-[#7F1D1D]">
                Destination alarm: Approaching {alarm.station_name} ({alarm.station_code})
              </h2>
              <p className="text-sm text-[#991B1B] mt-0.5 font-tabular">
                Approximately {alarmStatus?.remainingKm ?? 0} km ({alarmStatus?.remainingMin ?? 0} min) remaining. Prepare to alight.
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={playGentleChime}
              className="px-3.5 py-2 text-xs font-medium rounded-lg border border-[#FCA5A5] bg-white text-[#991B1B] hover:bg-[#FEF2F2] flex items-center gap-1.5 min-h-[38px]"
            >
              <Volume2 className="w-3.5 h-3.5" />
              Replay chime
            </button>
            <button
              type="button"
              onClick={() => setAlarm(null)}
              className="px-4 py-2 text-xs font-semibold rounded-lg bg-[#B91C1C] text-white hover:bg-[#991B1B] min-h-[38px]"
            >
              Dismiss
            </button>
          </div>
        </div>
      )}

      {/* Subtle Action Feedback Banner */}
      {feedbackBanner && (
        <div role="status" className="bg-[#EBF2FA] border border-[#BFDBFE] text-[#0B4F9C] rounded-xl px-4 py-3 text-sm font-medium">
          {feedbackBanner}
        </div>
      )}

      {/* Main 2-Column Workspace: Timeline + Offline Controls */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Left: Station Corridor Timeline & Coach Layout */}
        <div className="lg:col-span-7 space-y-5">
          {/* Coach Composition Strip */}
          <section className="bg-white border border-[#E2E6EA] rounded-2xl p-5">
            <div className="flex items-center justify-between gap-3 mb-3">
              <div>
                <h2 className="text-sm font-semibold text-[#0F172A]">Coach Position Layout</h2>
                <p className="text-xs text-[#64748B]">
                  {coachReversed ? 'Showing reversed orientation (Rear → Engine)' : 'Engine at front (ENG → Rear)'}
                  {selectedCoach ? ` · Selected: ${selectedCoach}` : ''}
                </p>
              </div>
              <button
                type="button"
                onClick={() => onToggleCoachReverse(train.train_no)}
                className="px-3 py-1.5 text-xs font-medium rounded-lg border border-[#CBD5E1] text-[#334155] hover:border-[#0B4F9C] hover:text-[#0B4F9C] flex items-center gap-1.5 min-h-[36px] whitespace-nowrap shrink-0"
              >
                <ArrowLeftRight className="w-3.5 h-3.5" />
                Reverse
              </button>
            </div>
            <div className="flex items-center gap-1.5 overflow-x-auto no-scrollbar pb-1">
              {coaches.map((coach, idx) => {
                const isEng = coach === 'ENG';
                const isSelected = selectedCoach === `${coach}-${idx}`;
                return (
                  <button
                    key={`${coach}-${idx}`}
                    type="button"
                    onClick={() => setSelectedCoach(`${coach}-${idx}`)}
                    className={`px-2.5 py-2 rounded-lg text-xs font-mono font-semibold border shrink-0 min-w-[48px] transition-colors ${
                      isEng
                        ? 'bg-[#0F172A] text-white border-[#0F172A]'
                        : isSelected
                        ? 'bg-[#EBF2FA] text-[#0B4F9C] border-[#0B4F9C]'
                        : 'bg-[#F8FAFC] text-[#334155] border-[#E2E6EA] hover:border-[#94A3B8]'
                    }`}
                  >
                    {coach}
                  </button>
                );
              })}
            </div>
          </section>

          {/* Vertical Railway Corridor Timeline */}
          <section className="bg-white border border-[#E2E6EA] rounded-2xl overflow-hidden" aria-label="Station schedule timeline">
            <div className="px-5 py-3.5 border-b border-[#EEF1F4] flex items-center justify-between text-xs font-medium text-[#64748B]">
              <span>Station & Platform</span>
              <span className="font-tabular">Arr / Dep · Distance</span>
            </div>

            <div className="divide-y divide-[#EEF1F4]">
              {stops.map((stop, idx) => {
                const station = STATION_BY_ID[stop.station_id];
                if (!station) return null;
                const arr = formatScheduleTime(stop.arrival_min);
                const dep = formatScheduleTime(stop.departure_min);
                const isPassed = currentKm >= stop.distance_km + 0.5;
                const isAtStation = Math.abs(currentKm - stop.distance_km) <= 2.5;
                const isLast = idx === stops.length - 1;
                const isFirst = idx === 0;
                const haltMin = stop.departure_min - stop.arrival_min;
                const pfRecord = platformData.find(
                  (p) => p.train_no === train.train_no && p.station_code === station.code
                );
                const trust = getPlatformTrustInfo(pfRecord, stop.platform_hint);
                const isAlarmTarget = alarm?.station_code === station.code && alarm.active;

                return (
                  <div
                    key={stop.stop_seq}
                    className={`px-5 py-3.5 flex items-start gap-4 transition-colors ${
                      isAtStation ? 'bg-[#EBF2FA]/60' : ''
                    }`}
                  >
                    {/* Track Node */}
                    <div className="relative flex flex-col items-center self-stretch pt-1.5 w-6 shrink-0">
                      <span
                        className={`w-3.5 h-3.5 rounded-full border-2 flex items-center justify-center z-10 ${
                          isAtStation
                            ? 'bg-[#0B4F9C] border-[#0B4F9C] ring-4 ring-[#0B4F9C]/15'
                            : isPassed
                            ? 'bg-[#0B4F9C] border-[#0B4F9C]'
                            : 'bg-white border-[#94A3B8]'
                        }`}
                      >
                        {isAtStation && <TrainFront className="w-2 h-2 text-white" />}
                      </span>
                      {!isLast && (
                        <span
                          className={`w-0.5 flex-1 mt-1 -mb-4 ${
                            isPassed ? 'bg-[#0B4F9C]' : 'bg-[#CBD5E1]'
                          }`}
                        />
                      )}
                    </div>

                    {/* Station Details */}
                    <div className="flex-1 min-w-0">
                      <div className="flex flex-wrap items-baseline gap-x-2">
                        <span className={`text-[15px] font-semibold ${isPassed || isAtStation ? 'text-[#0F172A]' : 'text-[#334155]'}`}>
                          {station.name}
                        </span>
                        <span className="font-mono text-xs text-[#64748B]">{station.code}</span>
                        {isAlarmTarget && (
                          <span className="text-xs font-medium text-[#B45309] inline-flex items-center gap-1">
                            <Bell className="w-3 h-3" /> Alarm
                          </span>
                        )}
                      </div>

                      {/* Platform Trust & Quick Confirmation Flow */}
                      <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs">
                        <span
                          className={`inline-flex items-center gap-1 font-medium ${
                            trust.isVerifiedRecent ? 'text-[#15803D]' : 'text-[#64748B]'
                          }`}
                        >
                          {trust.isVerifiedRecent && <CheckCircle2 className="w-3.5 h-3.5" />}
                          <span className="font-mono">{trust.label}</span>
                          <span>· {trust.badgeText}</span>
                        </span>

                        <button
                          type="button"
                          aria-label={
                            isAtStation
                              ? `Confirm platform ${trust.platformNo} at ${station.name}`
                              : `Report wrong platform for ${station.name}`
                          }
                          onClick={() =>
                            setPickerTarget({
                              stationCode: station.code,
                              stationName: station.name,
                              currentPlatform: trust.platformNo,
                            })
                          }
                          className="text-[#0B4F9C] font-medium hover:underline min-h-[28px] inline-flex items-center"
                        >
                          {isAtStation ? `Confirm PF ${trust.platformNo}` : 'Wrong?'}
                        </button>

                        {haltMin > 0 && (
                          <span className="text-[#64748B]">Halt {haltMin}m</span>
                        )}
                      </div>
                    </div>

                    {/* Times & Distance */}
                    <div className="text-right shrink-0 font-tabular">
                      <div className="font-mono text-sm font-semibold text-[#0F172A]">
                        {isFirst ? dep.time : arr.time}
                        {!isFirst && arr.dayOffset > 0 && (
                          <span className="text-[10px] font-medium text-[#B45309] ml-0.5">+{arr.dayOffset}d</span>
                        )}
                      </div>
                      {!isFirst && !isLast && (
                        <div className="font-mono text-xs text-[#64748B]">Dep {dep.time}</div>
                      )}
                      <div className="text-xs text-[#64748B] mt-0.5">{stop.distance_km} km</div>
                    </div>
                  </div>
                );
              })}
            </div>
          </section>
        </div>

        {/* Right: Cell Tower Fingerprinting, Dead-Reckoning & Destination Alarm */}
        <div className="lg:col-span-5 space-y-5">
          {/* Offline Cell Tower Tracker Panel */}
          <section className="bg-white border border-[#E2E6EA] rounded-2xl p-5 space-y-4">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h2 className="text-base font-semibold text-[#0F172A] flex items-center gap-2">
                  {deadZoneActive ? (
                    <SignalZero className="w-4 h-4 text-[#B45309]" />
                  ) : (
                    <Radio className="w-4 h-4 text-[#0B4F9C]" />
                  )}
                  Offline Cell-ID Tracker
                </h2>
                <p className="text-xs text-[#64748B] mt-0.5">
                  Reads cellular tower metadata without GPS or mobile data.
                </p>
              </div>
              <button
                type="button"
                onClick={handleResetTrip}
                aria-label="Reset simulated trip"
                className="p-2 rounded-lg text-[#64748B] hover:text-[#0F172A] hover:bg-[#F1F5F9]"
              >
                <RotateCcw className="w-4 h-4" />
              </button>
            </div>

            {/* Primary Controls */}
            <div className="grid grid-cols-2 gap-2.5">
              <button
                type="button"
                onClick={advanceNextTower}
                disabled={towerIndex >= towers.length - 1}
                className="h-10 px-3 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] disabled:opacity-50 disabled:cursor-not-allowed text-white text-xs font-semibold flex items-center justify-center gap-1 transition-colors"
              >
                Next Cell Tower
                <ChevronRight className="w-3.5 h-3.5" />
              </button>

              <button
                type="button"
                onClick={() => {
                  if (deadZoneActive) {
                    setDeadZoneActive(false);
                    setDeadZoneMinutes(0);
                    showFeedback('Cellular signal restored. Resumed Cell-ID matching.');
                  } else {
                    setDeadZoneActive(true);
                    setDeadZoneMinutes((m) => m + 8);
                    showFeedback('No cell towers in range — using dead-reckoning fallback.');
                  }
                }}
                className={`h-10 px-3 rounded-lg border text-xs font-semibold transition-colors ${
                  deadZoneActive
                    ? 'border-[#B45309] bg-[#FFFBEB] text-[#B45309]'
                    : 'border-[#CBD5E1] bg-white text-[#334155] hover:bg-[#F8FAFC]'
                }`}
              >
                {deadZoneActive ? `Dead Zone (+${deadZoneMinutes}m)` : 'Enter Dead Zone'}
              </button>
            </div>

            {/* Dead-reckoning step when active */}
            {deadZoneActive && (
              <div className="p-3 rounded-xl bg-[#FFFBEB] border border-[#FDE68A] flex items-center justify-between gap-3">
                <div className="text-xs text-[#92400E]">
                  Extrapolating at {avgSegSpeed} km/h from {lastKnownTowerKm.toFixed(1)} km.
                </div>
                <button
                  type="button"
                  onClick={() => setDeadZoneMinutes((m) => m + 5)}
                  className="px-2.5 py-1.5 rounded-md bg-white border border-[#FCD34D] text-xs font-medium text-[#92400E] hover:bg-[#FEF3C7] shrink-0"
                >
                  +5 min
                </button>
              </div>
            )}

            {/* Rolling 5-Cell Buffer Table */}
            <div>
              <div className="flex items-center justify-between text-xs text-[#64748B] mb-2">
                <span className="font-medium text-[#334155]">Rolling 5-Cell Handover Buffer</span>
                <span className="font-mono font-tabular">{cellBuffer.length}/5 pings</span>
              </div>
              <div className="border border-[#E2E6EA] rounded-xl overflow-hidden">
                <table className="w-full text-xs font-tabular">
                  <thead className="bg-[#F6F7F8] text-[#64748B] text-left">
                    <tr>
                      <th className="py-2 px-3 font-medium">CID</th>
                      <th className="py-2 px-2 font-medium">LAC</th>
                      <th className="py-2 px-2 font-medium">MNC</th>
                      <th className="py-2 px-3 font-medium text-right">Offset</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[#EEF1F4] font-mono">
                    {cellBuffer.length === 0 ? (
                      <tr>
                        <td colSpan={4} className="py-4 px-3 text-center font-sans text-[#64748B]">
                          No cell pings captured yet.
                        </td>
                      </tr>
                    ) : (
                      [...cellBuffer].reverse().map((ping, idx) => (
                        <tr key={`${ping.cid}-${ping.timestamp}`} className={idx === 0 ? 'bg-[#EBF2FA]/50' : ''}>
                          <td className="py-2 px-3 text-[#0F172A] font-medium">{ping.cid}</td>
                          <td className="py-2 px-2 text-[#475569]">{ping.lac}</td>
                          <td className="py-2 px-2 text-[#475569]">{ping.mnc}</td>
                          <td className="py-2 px-3 text-right text-[#0F172A]">{ping.totalTrainKm.toFixed(1)} km</td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>
            </div>

            {/* Manual Reporting & Opt-In Sharing */}
            <div className="pt-3 border-t border-[#EEF1F4] space-y-3">
              <div className="flex items-center justify-between gap-2">
                <span className="text-xs font-medium text-[#334155]">Manual station report</span>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => handleManualStationReport('ARRIVED')}
                    className="px-3 py-1.5 text-xs font-medium rounded-lg border border-[#CBD5E1] text-[#0F172A] hover:border-[#0B4F9C] min-h-[34px]"
                  >
                    Arrived
                  </button>
                  <button
                    type="button"
                    onClick={() => handleManualStationReport('DEPARTED')}
                    className="px-3 py-1.5 text-xs font-medium rounded-lg border border-[#CBD5E1] text-[#0F172A] hover:border-[#0B4F9C] min-h-[34px]"
                  >
                    Departed
                  </button>
                </div>
              </div>

              <label className="flex items-start justify-between gap-3 cursor-pointer">
                <div className="flex items-start gap-2">
                  <Share2 className="w-4 h-4 text-[#64748B] shrink-0 mt-0.5" />
                  <div>
                    <span className="text-xs font-medium text-[#0F172A] block">
                      I'm on this train (Share live status)
                    </span>
                    <span className="text-[11px] text-[#64748B]">
                      Opt-in anonymized (CID, LAC, train_no) ping only. PNRs are never shared.
                    </span>
                  </div>
                </div>
                <input
                  type="checkbox"
                  checked={shareLiveStatus}
                  onChange={(e) => {
                    setShareLiveStatus(e.target.checked);
                    showFeedback(
                      e.target.checked
                        ? 'Live status sharing enabled (anonymized tower IDs only).'
                        : 'Live status sharing paused.'
                    );
                  }}
                  className="mt-1 h-4 w-4 accent-[#0B4F9C] shrink-0"
                />
              </label>
            </div>
          </section>

          {/* Destination Alarm Card */}
          <section className="bg-white border border-[#E2E6EA] rounded-2xl p-5 space-y-4">
            <div className="flex items-center justify-between">
              <div>
                <h2 className="text-base font-semibold text-[#0F172A] flex items-center gap-2">
                  <Bell className="w-4 h-4 text-[#0B4F9C]" />
                  Destination Alarm
                </h2>
                <p className="text-xs text-[#64748B] mt-0.5">
                  Alert before reaching your stop even with zero mobile data.
                </p>
              </div>
              <button
                type="button"
                onClick={playGentleChime}
                className="text-xs text-[#0B4F9C] font-medium hover:underline whitespace-nowrap"
              >
                Test chime
              </button>
            </div>

            <div className="space-y-3">
              <div>
                <label htmlFor="alarm-station" className="block text-xs font-medium text-[#475569] mb-1">
                  Target station
                </label>
                <select
                  id="alarm-station"
                  value={alarmStationCode}
                  onChange={(e) => setAlarmStationCode(e.target.value)}
                  className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
                >
                  {stops.slice(1).map((stop) => {
                    const st = STATION_BY_ID[stop.station_id];
                    if (!st) return null;
                    return (
                      <option key={st.code} value={st.code}>
                        {st.name} ({st.code}) — {stop.distance_km} km
                      </option>
                    );
                  })}
                </select>
              </div>

              <div className="grid grid-cols-2 gap-2.5">
                <div>
                  <span className="block text-xs font-medium text-[#475569] mb-1">Trigger by</span>
                  <div className="grid grid-cols-2 p-1 bg-[#EEF1F4] rounded-lg">
                    <button
                      type="button"
                      onClick={() => {
                        setAlarmMode('DISTANCE');
                        setAlarmThreshold(15);
                      }}
                      className={`py-1.5 text-xs font-medium rounded-md transition-colors ${
                        alarmMode === 'DISTANCE' ? 'bg-white text-[#0F172A] shadow-xs' : 'text-[#475569]'
                      }`}
                    >
                      Distance
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setAlarmMode('TIME');
                        setAlarmThreshold(20);
                      }}
                      className={`py-1.5 text-xs font-medium rounded-md transition-colors ${
                        alarmMode === 'TIME' ? 'bg-white text-[#0F172A] shadow-xs' : 'text-[#475569]'
                      }`}
                    >
                      Time
                    </button>
                  </div>
                </div>

                <div>
                  <label htmlFor="alarm-threshold" className="block text-xs font-medium text-[#475569] mb-1">
                    {alarmMode === 'DISTANCE' ? 'Before (km)' : 'Before (min)'}
                  </label>
                  <select
                    id="alarm-threshold"
                    value={alarmThreshold}
                    onChange={(e) => setAlarmThreshold(Number(e.target.value))}
                    className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm font-mono text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
                  >
                    {(alarmMode === 'DISTANCE' ? [5, 10, 15, 25, 40] : [10, 15, 20, 30, 45]).map((v) => (
                      <option key={v} value={v}>
                        {v} {alarmMode === 'DISTANCE' ? 'km' : 'min'}
                      </option>
                    ))}
                  </select>
                </div>
              </div>

              <div className="flex items-center gap-2 pt-1">
                <button
                  type="button"
                  onClick={handleSetAlarm}
                  className="flex-1 h-10 px-4 rounded-lg bg-[#0F172A] hover:bg-[#1E293B] text-white text-sm font-medium transition-colors"
                >
                  {alarm ? 'Update Alarm' : 'Set Destination Alarm'}
                </button>
                {alarm && (
                  <button
                    type="button"
                    onClick={() => setAlarm(null)}
                    className="h-10 px-3.5 rounded-lg border border-[#CBD5E1] text-sm text-[#475569] hover:text-[#B91C1C]"
                  >
                    Clear
                  </button>
                )}
              </div>

              {alarm && !alarm.triggered && alarmStatus && (
                <div className="text-xs text-[#334155] bg-[#F6F7F8] rounded-lg px-3 py-2 font-tabular">
                  Active for <strong className="text-[#0F172A]">{alarm.station_code}</strong> · Rings at{' '}
                  {alarm.threshold} {alarm.mode === 'DISTANCE' ? 'km' : 'min'} before arrival ({alarmStatus.remainingKm} km / ~{alarmStatus.remainingMin} min left).
                </div>
              )}

              <p className="text-[11px] text-[#64748B]">
                Free tier includes 1 active destination alarm. Simultaneous multi-stop alarms are planned for the Pro Pass (₹99–₹299/yr).
              </p>
            </div>
          </section>
        </div>
      </div>

      <PlatformPickerSheet
        open={pickerTarget !== null}
        trainNo={train.train_no}
        stationCode={pickerTarget?.stationCode ?? ''}
        stationName={pickerTarget?.stationName ?? ''}
        currentPlatform={pickerTarget?.currentPlatform ?? ''}
        coachReversed={coachReversed}
        pendingReports={pendingReports}
        onToggleCoachReverse={() => onToggleCoachReverse(train.train_no)}
        onSelectPlatform={handlePlatformPicked}
        onClose={() => setPickerTarget(null)}
      />
    </div>
  );
}
