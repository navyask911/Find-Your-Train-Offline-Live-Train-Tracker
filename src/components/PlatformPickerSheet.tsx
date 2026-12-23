import { X, ArrowLeftRight } from 'lucide-react';
import { PlatformReport } from '../types/rail';
import { CONSENSUS_THRESHOLD } from '../utils/platformConsensus';

interface PlatformPickerSheetProps {
  open: boolean;
  trainNo: number;
  stationCode: string;
  stationName: string;
  currentPlatform: string;
  coachReversed: boolean;
  pendingReports: PlatformReport[];
  onToggleCoachReverse: () => void;
  onSelectPlatform: (platformNo: string) => void;
  onClose: () => void;
}

const PLATFORM_OPTIONS = ['1', '2', '3', '4', '5', '6', '7', '8+'];

export function PlatformPickerSheet({
  open,
  trainNo,
  stationCode,
  stationName,
  currentPlatform,
  coachReversed,
  pendingReports,
  onToggleCoachReverse,
  onSelectPlatform,
  onClose,
}: PlatformPickerSheetProps) {
  if (!open) return null;

  const getPendingCount = (pf: string) =>
    pendingReports.find(
      (r) => r.train_no === trainNo && r.station_code === stationCode && r.platform_no === pf
    )?.count ?? 0;

  return (
    <div
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/40 backdrop-blur-[2px]"
      onClick={onClose}
      role="dialog"
      aria-modal="true"
      aria-labelledby="pf-picker-title"
    >
      <div
        className="w-full sm:max-w-md bg-white rounded-t-3xl sm:rounded-2xl border border-[#E2E6EA] p-6 animate-sheet-up"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="w-10 h-1 bg-[#CBD5E1] rounded-full mx-auto mb-4 sm:hidden" />

        <div className="flex items-start justify-between gap-4 mb-4">
          <div>
            <h3 id="pf-picker-title" className="text-lg font-semibold text-[#0F172A]">
              Confirm platform at {stationCode}
            </h3>
            <p className="text-xs text-[#64748B] mt-0.5">
              {stationName} · Currently showing PF {currentPlatform}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close platform picker"
            className="h-9 w-9 rounded-lg hover:bg-[#F1F5F9] flex items-center justify-center text-[#475569]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="grid grid-cols-4 gap-2.5 mb-5">
          {PLATFORM_OPTIONS.map((pf) => {
            const isCurrent = pf === currentPlatform;
            const pending = getPendingCount(pf);
            return (
              <button
                key={pf}
                type="button"
                onClick={() => onSelectPlatform(pf)}
                className={`min-h-[52px] rounded-xl border text-sm font-mono font-semibold flex flex-col items-center justify-center transition-colors ${
                  isCurrent
                    ? 'border-[#15803D] bg-[#F0FDF4] text-[#15803D]'
                    : 'border-[#CBD5E1] bg-white text-[#0F172A] hover:border-[#0B4F9C] hover:bg-[#EBF2FA]'
                }`}
              >
                <span>{pf}</span>
                {isCurrent && <span className="text-[10px] font-sans font-medium">Current</span>}
                {!isCurrent && pending > 0 && (
                  <span className="text-[10px] font-sans font-medium text-[#B45309]">
                    {pending}/{CONSENSUS_THRESHOLD}
                  </span>
                )}
              </button>
            );
          })}
        </div>

        <div className="flex items-center justify-between py-3 px-3.5 rounded-xl bg-[#F6F7F8] border border-[#E2E6EA] mb-4">
          <div className="text-xs text-[#334155]">
            <span className="font-medium block text-[#0F172A]">Coach direction</span>
            <span>{coachReversed ? 'Reverse (Rear → ENG)' : 'Normal (ENG → GEN)'}</span>
          </div>
          <button
            type="button"
            onClick={onToggleCoachReverse}
            className="px-3 py-2 text-xs font-medium rounded-lg border border-[#CBD5E1] bg-white hover:bg-[#F8FAFC] text-[#0F172A] flex items-center gap-1.5 min-h-[38px]"
          >
            <ArrowLeftRight className="w-3.5 h-3.5" />
            Flip
          </button>
        </div>

        <div className="flex items-center justify-between gap-3">
          <p className="text-[11px] text-[#64748B] leading-snug">
            Changes need {CONSENSUS_THRESHOLD} matching rider reports before updating the offline timetable.
          </p>
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-2.5 text-sm font-medium rounded-lg border border-[#CBD5E1] text-[#334155] hover:bg-[#F8FAFC] shrink-0 min-h-[40px]"
          >
            Skip
          </button>
        </div>
      </div>
    </div>
  );
}
