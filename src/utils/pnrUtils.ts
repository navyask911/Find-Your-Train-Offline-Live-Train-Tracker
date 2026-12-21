import { SavedPnr } from '../types/rail';

export const PNR_ARCHIVE_THRESHOLD_MS = 48 * 3_600_000; // 48 hours past journey date

export function validatePnrNumber(raw: string): { valid: boolean; cleaned: string; error: string | null } {
  const cleaned = raw.replace(/\s+/g, '');
  if (!cleaned) {
    return { valid: false, cleaned, error: 'Enter a 10-digit PNR number.' };
  }
  if (!/^\d+$/.test(cleaned)) {
    return { valid: false, cleaned, error: 'PNR must contain digits only.' };
  }
  if (cleaned.length !== 10) {
    return { valid: false, cleaned, error: `PNR must be exactly 10 digits (${cleaned.length}/10).` };
  }
  return { valid: true, cleaned, error: null };
}

export function isPnrArchived(pnr: SavedPnr, nowMs: number = Date.now()): boolean {
  return nowMs - pnr.journey_date > PNR_ARCHIVE_THRESHOLD_MS;
}

export function formatJourneyDate(epochMs: number): string {
  return new Date(epochMs).toLocaleDateString('en-IN', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
  });
}

export function getDepartureReminderText(journeyDateMs: number, nowMs: number = Date.now()): string {
  const diffMs = journeyDateMs - nowMs;
  if (diffMs < -PNR_ARCHIVE_THRESHOLD_MS) return 'Archived';
  if (diffMs < 0) return 'Journey underway or completed';
  const diffHrs = Math.floor(diffMs / 3_600_000);
  if (diffHrs <= 3) return 'Reminder active · Departs within 3h';
  if (diffHrs < 24) return `Departs in ${diffHrs}h · Reminder set 3h before`;
  const days = Math.floor(diffHrs / 24);
  return `In ${days}d · Reminder set 3h before`;
}

export function sortSavedPnrs(pnrs: SavedPnr[]): SavedPnr[] {
  return [...pnrs].sort((a, b) => {
    if (a.is_pinned !== b.is_pinned) return a.is_pinned ? -1 : 1;
    return a.journey_date - b.journey_date;
  });
}
