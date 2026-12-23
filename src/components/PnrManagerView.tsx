import { FormEvent, useMemo, useState } from 'react';
import {
  Archive,
  Check,
  Copy,
  Lock,
  Pin,
  Plus,
  ShieldCheck,
  Trash2,
  TrainFront,
  X,
} from 'lucide-react';
import { STATIONS, TRAINS } from '../data/railwayData';
import { SavedPnr } from '../types/rail';
import {
  formatJourneyDate,
  getDepartureReminderText,
  isPnrArchived,
  sortSavedPnrs,
  validatePnrNumber,
} from '../utils/pnrUtils';
import { formatTrainNumber } from '../utils/searchEngine';

interface PnrManagerViewProps {
  savedPnrs: SavedPnr[];
  onAddPnr: (pnr: SavedPnr) => void;
  onDeletePnr: (pnrNumber: string) => void;
  onTogglePin: (pnrNumber: string) => void;
  onUpdateStatus: (pnrNumber: string, status: string) => void;
  onTrackTrain: (trainNo: number) => void;
}

export function PnrManagerView({
  savedPnrs,
  onAddPnr,
  onDeletePnr,
  onTogglePin,
  onUpdateStatus,
  onTrackTrain,
}: PnrManagerViewProps) {
  const [tab, setTab] = useState<'active' | 'past'>('active');
  const [showAddForm, setShowAddForm] = useState(false);

  // Add PNR Form State
  const [pnrInput, setPnrInput] = useState('');
  const [labelInput, setLabelInput] = useState('');
  const [trainNoInput, setTrainNoInput] = useState<string>('12609');
  const [fromCode, setFromCode] = useState('SBC');
  const [toCode, setToCode] = useState('MYS');
  const [journeyDateInput, setJourneyDateInput] = useState(() => {
    const tomorrow = new Date(Date.now() + 86_400_000);
    return tomorrow.toISOString().split('T')[0];
  });
  const [statusInput, setStatusInput] = useState('');
  const [formError, setFormError] = useState<string | null>(null);

  // Autofill Portal State (models Android WebView evaluateJavascript)
  const [portalPnrField, setPortalPnrField] = useState('');
  const [portalCaptchaField, setPortalCaptchaField] = useState('');
  const [portalNotice, setPortalNotice] = useState<string | null>(null);
  const [copiedPnr, setCopiedPnr] = useState<string | null>(null);
  const [editingStatusPnr, setEditingStatusPnr] = useState<string | null>(null);
  const [editStatusDraft, setEditStatusDraft] = useState('');

  const { activePnrs, pastPnrs } = useMemo(() => {
    const sorted = sortSavedPnrs(savedPnrs);
    return {
      activePnrs: sorted.filter((p) => !isPnrArchived(p)),
      pastPnrs: sorted.filter((p) => isPnrArchived(p)),
    };
  }, [savedPnrs]);

  const displayedPnrs = tab === 'active' ? activePnrs : pastPnrs;

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    const validation = validatePnrNumber(pnrInput);
    if (!validation.valid) {
      setFormError(validation.error);
      return;
    }
    if (savedPnrs.some((p) => p.pnr_number === validation.cleaned)) {
      setFormError('This PNR is already saved on this device.');
      return;
    }
    const journeyMs = new Date(`${journeyDateInput}T09:00:00`).getTime();
    if (Number.isNaN(journeyMs)) {
      setFormError('Select a valid journey date.');
      return;
    }

    onAddPnr({
      pnr_number: validation.cleaned,
      label: labelInput.trim() || 'Saved Trip',
      train_no: trainNoInput ? Number(trainNoInput) : null,
      journey_date: journeyMs,
      from_station: fromCode,
      to_station: toCode,
      last_status: statusInput.trim() || 'Not checked yet',
      last_checked_at: Date.now(),
      is_pinned: false,
    });

    setPnrInput('');
    setLabelInput('');
    setStatusInput('');
    setFormError(null);
    setShowAddForm(false);
    setTab(isPnrArchived({
      pnr_number: validation.cleaned,
      label: '',
      train_no: null,
      journey_date: journeyMs,
      from_station: fromCode,
      to_station: toCode,
      last_status: '',
      last_checked_at: Date.now(),
      is_pinned: false,
    }) ? 'past' : 'active');
  };

  const handleAutofill = (pnrNumber: string) => {
    setPortalPnrField(pnrNumber);
    setPortalCaptchaField('');
    setPortalNotice(`Filled ${pnrNumber} into the PNR field only. Complete captcha manually below.`);
  };

  const handleCopy = async (pnrNumber: string) => {
    try {
      await navigator.clipboard.writeText(pnrNumber);
    } catch {
      // Clipboard API may not be permitted in sandboxed frames
    }
    setCopiedPnr(pnrNumber);
    window.setTimeout(() => setCopiedPnr(null), 2000);
  };

  return (
    <div className="space-y-6 animate-fade-in">
      {/* Header */}
      <section className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 pb-5 border-b border-[#E2E6EA]">
        <div>
          <p className="text-xs font-medium text-[#15803D] flex items-center gap-1.5 mb-1">
            <ShieldCheck className="w-3.5 h-3.5" />
            100% On-Device Storage (user_data.db) · Never Uploaded
          </p>
          <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-[#0F172A]">
            Saved PNR Manager
          </h1>
          <p className="mt-1 text-sm text-[#475569]">
            Save upcoming journeys locally, auto-archive past trips after 48 hours, and autofill official PNR lookups in one tap.
          </p>
        </div>

        <button
          type="button"
          onClick={() => setShowAddForm((prev) => !prev)}
          className="h-10 px-4 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] text-white text-sm font-semibold flex items-center justify-center gap-2 whitespace-nowrap shrink-0"
        >
          {showAddForm ? <X className="w-4 h-4" /> : <Plus className="w-4 h-4" />}
          {showAddForm ? 'Cancel' : 'Add PNR'}
        </button>
      </section>

      {/* Add PNR Form */}
      {showAddForm && (
        <form
          onSubmit={handleSubmit}
          className="bg-white border border-[#E2E6EA] rounded-2xl p-5 sm:p-6 space-y-4 animate-sheet-up"
        >
          <h2 className="text-base font-semibold text-[#0F172A]">Save a new PNR locally</h2>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
            <div>
              <label htmlFor="pnr-number-input" className="block text-xs font-medium text-[#475569] mb-1">
                10-digit PNR number *
              </label>
              <input
                id="pnr-number-input"
                type="text"
                inputMode="numeric"
                maxLength={10}
                value={pnrInput}
                onChange={(e) => {
                  setPnrInput(e.target.value.replace(/\D/g, '').slice(0, 10));
                  setFormError(null);
                }}
                placeholder="e.g. 4521896340"
                className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] font-mono text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
              />
            </div>

            <div>
              <label htmlFor="pnr-label-input" className="block text-xs font-medium text-[#475569] mb-1">
                Trip label
              </label>
              <input
                id="pnr-label-input"
                type="text"
                value={labelInput}
                onChange={(e) => setLabelInput(e.target.value)}
                placeholder="e.g. Home Trip"
                className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
              />
            </div>

            <div>
              <label htmlFor="pnr-train-select" className="block text-xs font-medium text-[#475569] mb-1">
                Linked train (for live tracking)
              </label>
              <select
                id="pnr-train-select"
                value={trainNoInput}
                onChange={(e) => setTrainNoInput(e.target.value)}
                className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
              >
                {TRAINS.map((t) => (
                  <option key={t.train_no} value={t.train_no}>
                    {formatTrainNumber(t.train_no)} — {t.name}
                  </option>
                ))}
              </select>
            </div>

            <div>
              <label htmlFor="pnr-from" className="block text-xs font-medium text-[#475569] mb-1">
                From station
              </label>
              <select
                id="pnr-from"
                value={fromCode}
                onChange={(e) => setFromCode(e.target.value)}
                className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
              >
                {STATIONS.map((s) => (
                  <option key={s.code} value={s.code}>{s.code} — {s.name}</option>
                ))}
              </select>
            </div>

            <div>
              <label htmlFor="pnr-to" className="block text-xs font-medium text-[#475569] mb-1">
                To station
              </label>
              <select
                id="pnr-to"
                value={toCode}
                onChange={(e) => setToCode(e.target.value)}
                className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
              >
                {STATIONS.map((s) => (
                  <option key={s.code} value={s.code}>{s.code} — {s.name}</option>
                ))}
              </select>
            </div>

            <div>
              <label htmlFor="pnr-date" className="block text-xs font-medium text-[#475569] mb-1">
                Journey date
              </label>
              <input
                id="pnr-date"
                type="date"
                value={journeyDateInput}
                onChange={(e) => setJourneyDateInput(e.target.value)}
                className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
              />
            </div>
          </div>

          <div>
            <label htmlFor="pnr-status-input" className="block text-xs font-medium text-[#475569] mb-1">
              Cached booking note (optional)
            </label>
            <input
              id="pnr-status-input"
              type="text"
              value={statusInput}
              onChange={(e) => setStatusInput(e.target.value)}
              placeholder="e.g. CNF / B2 / 24 (Lower)"
              className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
            />
          </div>

          {formError && (
            <p role="alert" className="text-sm text-[#B91C1C]">
              {formError}
            </p>
          )}

          <div className="flex items-center justify-end gap-2.5">
            <button
              type="button"
              onClick={() => {
                setShowAddForm(false);
                setFormError(null);
              }}
              className="h-10 px-4 rounded-lg border border-[#CBD5E1] text-sm text-[#334155] hover:bg-[#F8FAFC]"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="h-10 px-5 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] text-white text-sm font-semibold"
            >
              Save PNR Locally
            </button>
          </div>
        </form>
      )}

      {/* 2-Column Layout: Saved PNRs + Sandboxed Autofill Portal */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        <div className="lg:col-span-7 space-y-4">
          {/* Active vs Past Tabs */}
          <div className="inline-flex items-center p-1 bg-[#EEF1F4] rounded-lg" role="tablist" aria-label="PNR archive tabs">
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'active'}
              onClick={() => setTab('active')}
              className={`px-4 py-2 text-sm font-medium rounded-md transition-colors whitespace-nowrap min-h-[38px] ${
                tab === 'active' ? 'bg-white text-[#0F172A] shadow-xs' : 'text-[#475569] hover:text-[#0F172A]'
              }`}
            >
              Active Trips ({activePnrs.length})
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'past'}
              onClick={() => setTab('past')}
              className={`px-4 py-2 text-sm font-medium rounded-md transition-colors whitespace-nowrap min-h-[38px] flex items-center gap-1.5 ${
                tab === 'past' ? 'bg-white text-[#0F172A] shadow-xs' : 'text-[#475569] hover:text-[#0F172A]'
              }`}
            >
              <Archive className="w-3.5 h-3.5" />
              Past Trips ({pastPnrs.length})
            </button>
          </div>

          {displayedPnrs.length === 0 ? (
            <div className="bg-white border border-[#E2E6EA] rounded-2xl p-8 text-center">
              <p className="text-base font-medium text-[#0F172A]">
                {tab === 'active' ? 'No active PNRs saved' : 'No archived trips yet'}
              </p>
              <p className="mt-1 text-sm text-[#64748B]">
                {tab === 'active'
                  ? 'Add a 10-digit PNR to keep it handy for offline lookup and one-tap autofill.'
                  : 'Journeys older than 48 hours automatically move here.'}
              </p>
            </div>
          ) : (
            <div className="space-y-3">
              {displayedPnrs.map((pnr) => {
                const isEditing = editingStatusPnr === pnr.pnr_number;
                return (
                  <article
                    key={pnr.pnr_number}
                    className="bg-white border border-[#E2E6EA] rounded-2xl p-5 space-y-3.5"
                  >
                    <div className="flex items-start justify-between gap-3">
                      <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-x-2 text-xs text-[#64748B]">
                          <span className="font-semibold text-[#0F172A] text-sm">{pnr.label}</span>
                          {pnr.is_pinned && (
                            <span className="text-[#0B4F9C] font-medium">Pinned</span>
                          )}
                          <span aria-hidden="true">·</span>
                          <span>{pnr.from_station} → {pnr.to_station}</span>
                          {pnr.train_no && (
                            <>
                              <span aria-hidden="true">·</span>
                              <span className="font-mono">{formatTrainNumber(pnr.train_no)}</span>
                            </>
                          )}
                        </div>
                        <div className="mt-1 font-mono font-tabular text-xl font-semibold tracking-wider text-[#0F172A]">
                          {pnr.pnr_number}
                        </div>
                        <div className="mt-1 flex flex-wrap items-center gap-x-2 text-xs text-[#64748B]">
                          <span>{formatJourneyDate(pnr.journey_date)}</span>
                          <span aria-hidden="true">·</span>
                          <span>{getDepartureReminderText(pnr.journey_date)}</span>
                        </div>
                      </div>

                      <div className="flex items-center gap-1 shrink-0">
                        <button
                          type="button"
                          onClick={() => onTogglePin(pnr.pnr_number)}
                          aria-label={pnr.is_pinned ? `Unpin ${pnr.label}` : `Pin ${pnr.label}`}
                          className={`p-2 rounded-lg transition-colors min-h-[38px] min-w-[38px] flex items-center justify-center ${
                            pnr.is_pinned ? 'text-[#0B4F9C] bg-[#EBF2FA]' : 'text-[#64748B] hover:bg-[#F1F5F9]'
                          }`}
                        >
                          <Pin className="w-4 h-4" />
                        </button>
                        <button
                          type="button"
                          onClick={() => onDeletePnr(pnr.pnr_number)}
                          aria-label={`Delete PNR ${pnr.pnr_number}`}
                          className="p-2 rounded-lg text-[#64748B] hover:text-[#B91C1C] hover:bg-[#FEF2F2] min-h-[38px] min-w-[38px] flex items-center justify-center"
                        >
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </div>
                    </div>

                    {/* Cached Status Note */}
                    <div className="flex items-center justify-between gap-2 py-2 px-3 rounded-lg bg-[#F6F7F8] text-xs">
                      {isEditing ? (
                        <div className="flex-1 flex items-center gap-2">
                          <input
                            type="text"
                            value={editStatusDraft}
                            onChange={(e) => setEditStatusDraft(e.target.value)}
                            className="flex-1 h-8 px-2 rounded border border-[#CBD5E1] bg-white text-xs text-[#0F172A]"
                            aria-label="Update cached status"
                          />
                          <button
                            type="button"
                            onClick={() => {
                              onUpdateStatus(pnr.pnr_number, editStatusDraft.trim() || pnr.last_status);
                              setEditingStatusPnr(null);
                            }}
                            className="px-2.5 py-1 rounded bg-[#0B4F9C] text-white font-medium"
                          >
                            Save
                          </button>
                        </div>
                      ) : (
                        <>
                          <span className="text-[#334155] font-medium truncate">
                            Cached status: <span className="font-mono text-[#0F172A]">{pnr.last_status}</span>
                          </span>
                          <button
                            type="button"
                            onClick={() => {
                              setEditingStatusPnr(pnr.pnr_number);
                              setEditStatusDraft(pnr.last_status);
                            }}
                            className="text-[#0B4F9C] hover:underline shrink-0"
                          >
                            Edit note
                          </button>
                        </>
                      )}
                    </div>

                    {/* Actions */}
                    <div className="flex flex-wrap items-center gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => handleAutofill(pnr.pnr_number)}
                        className="px-3.5 py-2 rounded-lg bg-[#0F172A] hover:bg-[#1E293B] text-white text-xs font-medium min-h-[36px] whitespace-nowrap"
                      >
                        Autofill Portal
                      </button>

                      <button
                        type="button"
                        onClick={() => handleCopy(pnr.pnr_number)}
                        className="px-3 py-2 rounded-lg border border-[#CBD5E1] text-[#334155] hover:bg-[#F8FAFC] text-xs font-medium flex items-center gap-1.5 min-h-[36px] whitespace-nowrap"
                      >
                        {copiedPnr === pnr.pnr_number ? (
                          <>
                            <Check className="w-3.5 h-3.5 text-[#15803D]" />
                            Copied
                          </>
                        ) : (
                          <>
                            <Copy className="w-3.5 h-3.5" />
                            Copy
                          </>
                        )}
                      </button>

                      {pnr.train_no && (
                        <button
                          type="button"
                          onClick={() => onTrackTrain(pnr.train_no!)}
                          className="px-3 py-2 rounded-lg border border-[#CBD5E1] text-[#0B4F9C] hover:bg-[#EBF2FA] text-xs font-medium flex items-center gap-1.5 min-h-[36px] whitespace-nowrap"
                        >
                          <TrainFront className="w-3.5 h-3.5" />
                          Track Train Live
                        </button>
                      )}
                    </div>
                  </article>
                );
              })}
            </div>
          )}
        </div>

        {/* Right: Sandboxed One-Tap Autofill Portal Preview */}
        <section className="lg:col-span-5 bg-white border border-[#E2E6EA] rounded-2xl overflow-hidden">
          <div className="px-5 py-3.5 bg-[#F6F7F8] border-b border-[#E2E6EA] flex items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-xs font-medium text-[#334155] min-w-0">
              <Lock className="w-3.5 h-3.5 text-[#15803D] shrink-0" />
              <span className="truncate font-mono">indianrail.gov.in · Sandboxed WebView</span>
            </div>
          </div>

          <div className="p-5 space-y-4">
            <div>
              <h2 className="text-sm font-semibold text-[#0F172A]">One-Tap Saved PNR Chips</h2>
              <p className="text-xs text-[#64748B] mt-0.5">
                Tap a chip to inject only the 10-digit number via <code className="font-mono">evaluateJavascript()</code>.
              </p>
              <div className="mt-2.5 flex flex-wrap gap-2">
                {activePnrs.map((p) => (
                  <button
                    key={p.pnr_number}
                    type="button"
                    onClick={() => handleAutofill(p.pnr_number)}
                    className={`px-3 py-1.5 rounded-lg border text-xs font-mono font-medium transition-colors min-h-[34px] ${
                      portalPnrField === p.pnr_number
                        ? 'border-[#0B4F9C] bg-[#EBF2FA] text-[#0B4F9C]'
                        : 'border-[#CBD5E1] bg-white text-[#334155] hover:border-[#0B4F9C]'
                    }`}
                  >
                    {p.pnr_number}
                  </button>
                ))}
              </div>
            </div>

            <div className="p-4 rounded-xl border border-[#E2E6EA] bg-[#FAFBFC] space-y-3">
              <div className="text-xs font-semibold text-[#334155]">Official PNR Enquiry Form (Preview)</div>

              <div>
                <label htmlFor="portal-pnr-input" className="block text-xs text-[#475569] mb-1">
                  Enter PNR No.
                </label>
                <input
                  id="portal-pnr-input"
                  type="text"
                  maxLength={10}
                  value={portalPnrField}
                  onChange={(e) => setPortalPnrField(e.target.value.replace(/\D/g, '').slice(0, 10))}
                  placeholder="10-digit PNR"
                  className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white font-mono text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
                />
              </div>

              <div>
                <label htmlFor="portal-captcha-input" className="block text-xs text-[#475569] mb-1">
                  Captcha (user enters manually)
                </label>
                <input
                  id="portal-captcha-input"
                  type="text"
                  value={portalCaptchaField}
                  onChange={(e) => setPortalCaptchaField(e.target.value)}
                  placeholder="Solve captcha in real WebView"
                  className="w-full h-10 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
                />
              </div>

              {portalNotice && (
                <p className="text-xs text-[#15803D] font-medium">{portalNotice}</p>
              )}

              <button
                type="button"
                onClick={() => {
                  const v = validatePnrNumber(portalPnrField);
                  if (!v.valid) {
                    setPortalNotice(v.error);
                  } else if (!portalCaptchaField.trim()) {
                    setPortalNotice('Enter the captcha manually — this app never auto-solves captchas or scrapes IRCTC.');
                  } else {
                    setPortalNotice('Ready to submit inside the Android WebView to the official portal.');
                  }
                }}
                className="w-full h-10 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] text-white text-sm font-medium"
              >
                Verify Form Readiness
              </button>
            </div>

            <p className="text-[11px] text-[#64748B] leading-relaxed">
              No background scraping or captcha bypass. Your saved PNRs stay strictly in local storage and are excluded from analytics and crash logs.
            </p>
          </div>
        </section>
      </div>
    </div>
  );
}
