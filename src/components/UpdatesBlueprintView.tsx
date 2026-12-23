import { useState } from 'react';
import {
  Check,
  CheckSquare,
  Copy,
  Database,
  Download,
  RefreshCw,
  Settings,
  Square,
} from 'lucide-react';
import { TranslationStrings, getTranslations } from '../i18n/translations';
import {
  BLUEPRINT_MANIFEST_JSON,
  BLUEPRINT_PIPELINE_PY,
  BLUEPRINT_SCHEMA_SQL,
  ROADMAP_PHASES,
  SCHEDULES,
  STATIONS,
  TOTAL_SEEDED_TOWERS,
  TRAINS,
} from '../data/railwayData';
import { DbVersionState } from '../types/rail';

interface UpdatesBlueprintViewProps {
  dbVersions: DbVersionState;
  savedPnrCount: number;
  roadmapDoneIds: number[];
  onCheckUpdates: () => void;
  updatingMessage: string | null;
  onTogglePhase: (phaseId: number) => void;
  onOpenSettings?: () => void;
  t?: TranslationStrings;
}

type CodeTab = 'manifest' | 'schema' | 'pipeline';

export function UpdatesBlueprintView({
  dbVersions,
  savedPnrCount,
  roadmapDoneIds,
  onCheckUpdates,
  updatingMessage,
  onTogglePhase,
  onOpenSettings,
  t = getTranslations('en-US'),
}: UpdatesBlueprintViewProps) {
  const [codeTab, setCodeTab] = useState<CodeTab>('manifest');
  const [copiedTab, setCopiedTab] = useState<CodeTab | null>(null);

  const activeSnippet =
    codeTab === 'manifest'
      ? BLUEPRINT_MANIFEST_JSON
      : codeTab === 'schema'
      ? BLUEPRINT_SCHEMA_SQL
      : BLUEPRINT_PIPELINE_PY;

  const handleCopySnippet = async () => {
    try {
      await navigator.clipboard.writeText(activeSnippet);
    } catch {
      // Fallback ignored in sandbox
    }
    setCopiedTab(codeTab);
    window.setTimeout(() => setCopiedTab(null), 2000);
  };

  const completedCount = roadmapDoneIds.length;

  return (
    <div className="space-y-8 animate-fade-in">
      {/* Header */}
      <section className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 pb-5 border-b border-[#E2E6EA]">
        <div>
          <p className="text-xs font-medium text-[#0B4F9C] mb-1">
            Zero-Cost Delta Hosting · GitHub Pages + Releases
          </p>
          <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-[#0F172A]">
            {t.updatesTitle}
          </h1>
          <p className="mt-1 text-sm text-[#475569]">
            Three isolated databases let timetable and cell-tower maps update via atomic swaps without touching saved PNRs.
          </p>
        </div>

        <div className="flex items-center gap-2 shrink-0">
          {onOpenSettings && (
            <button
              type="button"
              onClick={onOpenSettings}
              className="h-10 px-3.5 rounded-lg border border-[#CBD5E1] bg-white hover:bg-[#F8FAFC] text-sm font-medium text-[#0F172A] flex items-center justify-center gap-1.5 whitespace-nowrap"
            >
              <Settings className="w-4 h-4" />
              {t.settings}
            </button>
          )}
          <button
            type="button"
            disabled={updatingMessage !== null}
            onClick={onCheckUpdates}
            className="h-10 px-4 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] disabled:opacity-60 text-white text-sm font-semibold flex items-center justify-center gap-2 whitespace-nowrap shrink-0"
          >
            <RefreshCw className={`w-4 h-4 ${updatingMessage ? 'animate-spin' : ''}`} />
            {updatingMessage ? 'Updating...' : t.checkUpdates}
          </button>
        </div>
      </section>

      {updatingMessage && (
        <div role="status" className="bg-[#EBF2FA] border border-[#BFDBFE] text-[#0B4F9C] rounded-xl px-4 py-3 text-sm font-medium flex items-center gap-2">
          <Download className="w-4 h-4 shrink-0" />
          {updatingMessage}
        </div>
      )}

      {/* 3-Database Split Overview */}
      <section className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="bg-white border border-[#E2E6EA] rounded-2xl p-5 space-y-3">
          <div className="flex items-center justify-between">
            <span className="font-mono text-sm font-semibold text-[#0F172A]">timetable.db</span>
            <Database className="w-4 h-4 text-[#0B4F9C]" />
          </div>
          <div className="font-mono font-tabular text-2xl font-bold text-[#0F172A]">
            v{dbVersions.timetableVersion}
          </div>
          <p className="text-xs text-[#64748B] font-tabular">
            Read-only · {STATIONS.length} stations, {TRAINS.length} trains, {SCHEDULES.length} schedule stops
          </p>
          <p className="text-xs text-[#475569]">
            Delta updated via <code className="font-mono">timetable.db.gz</code>
          </p>
        </div>

        <div className="bg-white border border-[#E2E6EA] rounded-2xl p-5 space-y-3">
          <div className="flex items-center justify-between">
            <span className="font-mono text-sm font-semibold text-[#0F172A]">towers.db</span>
            <Database className="w-4 h-4 text-[#0B4F9C]" />
          </div>
          <div className="font-mono font-tabular text-2xl font-bold text-[#0F172A]">
            v{dbVersions.towersVersion}
          </div>
          <p className="text-xs text-[#64748B] font-tabular">
            Read-only · {TOTAL_SEEDED_TOWERS} mapped corridor tower fingerprints
          </p>
          <p className="text-xs text-[#475569]">
            Filtered from OpenCelliD MCC 404/405 (2–3 km rail buffer)
          </p>
        </div>

        <div className="bg-white border border-[#E2E6EA] rounded-2xl p-5 space-y-3">
          <div className="flex items-center justify-between">
            <span className="font-mono text-sm font-semibold text-[#0F172A]">user_data.db</span>
            <Database className="w-4 h-4 text-[#15803D]" />
          </div>
          <div className="font-mono font-tabular text-2xl font-bold text-[#0F172A]">
            {savedPnrCount} <span className="text-sm font-sans font-normal text-[#64748B]">PNRs</span>
          </div>
          <p className="text-xs text-[#15803D] font-medium">
            Local read/write · Never overwritten
          </p>
          <p className="text-xs text-[#475569]">
            Persisted strictly on-device with 48h trip auto-archiving
          </p>
        </div>
      </section>

      {dbVersions.lastCheckedAt && (
        <p className="text-xs text-[#64748B]">
          Last manifest check: {new Date(dbVersions.lastCheckedAt).toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })} · Saved PNRs preserved intact.
        </p>
      )}

      {/* 2-Column: Interactive Phase Roadmap + Blueprint Code Viewer */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
        {/* Phase-by-Phase Checklist */}
        <section className="lg:col-span-6 bg-white border border-[#E2E6EA] rounded-2xl overflow-hidden">
          <div className="px-5 py-4 border-b border-[#EEF1F4] flex items-center justify-between">
            <div>
              <h2 className="text-base font-semibold text-[#0F172A]">Build Roadmap (Phases 1–7)</h2>
              <p className="text-xs text-[#64748B] mt-0.5">Track progress as you build the Android companion</p>
            </div>
            <span className="font-mono font-tabular text-xs font-semibold text-[#0B4F9C]">
              {completedCount}/{ROADMAP_PHASES.length} done
            </span>
          </div>

          <div className="divide-y divide-[#EEF1F4]">
            {ROADMAP_PHASES.map((phase) => {
              const checked = roadmapDoneIds.includes(phase.id);
              return (
                <button
                  key={phase.id}
                  type="button"
                  onClick={() => onTogglePhase(phase.id)}
                  className="w-full text-left px-5 py-3.5 hover:bg-[#F8FAFC] transition-colors flex items-start gap-3 min-h-[56px]"
                >
                  {checked ? (
                    <CheckSquare className="w-4 h-4 text-[#15803D] shrink-0 mt-0.5" />
                  ) : (
                    <Square className="w-4 h-4 text-[#94A3B8] shrink-0 mt-0.5" />
                  )}
                  <div className="min-w-0">
                    <div className={`text-sm font-medium ${checked ? 'text-[#64748B] line-through' : 'text-[#0F172A]'}`}>
                      {phase.title}
                    </div>
                    <p className="text-xs text-[#64748B] mt-0.5 leading-relaxed">
                      {phase.summary}
                    </p>
                  </div>
                </button>
              );
            })}
          </div>
        </section>

        {/* Blueprint Specs & Copyable Snippets */}
        <section className="lg:col-span-6 bg-white border border-[#E2E6EA] rounded-2xl overflow-hidden">
          <div className="px-5 py-3.5 border-b border-[#EEF1F4] flex flex-wrap items-center justify-between gap-3">
            <div className="inline-flex items-center p-1 bg-[#EEF1F4] rounded-lg" role="tablist" aria-label="Blueprint reference files">
              {[
                { id: 'manifest' as const, label: 'manifest.json' },
                { id: 'schema' as const, label: 'SQL Schema' },
                { id: 'pipeline' as const, label: 'Python Filter' },
              ].map((t) => (
                <button
                  key={t.id}
                  type="button"
                  role="tab"
                  aria-selected={codeTab === t.id}
                  onClick={() => setCodeTab(t.id)}
                  className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap ${
                    codeTab === t.id ? 'bg-white text-[#0F172A] shadow-xs' : 'text-[#475569]'
                  }`}
                >
                  {t.label}
                </button>
              ))}
            </div>

            <button
              type="button"
              onClick={handleCopySnippet}
              className="px-3 py-1.5 rounded-lg border border-[#CBD5E1] text-xs font-medium text-[#334155] hover:bg-[#F8FAFC] flex items-center gap-1.5 whitespace-nowrap"
            >
              {copiedTab === codeTab ? (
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
          </div>

          <pre className="p-5 bg-[#0F172A] text-[#E2E8F0] text-[11.5px] font-mono leading-relaxed overflow-x-auto whitespace-pre-wrap break-all max-h-[420px]">
            <code>{activeSnippet}</code>
          </pre>
        </section>
      </div>

      {/* Zero-Cost Infrastructure Table */}
      <section className="bg-white border border-[#E2E6EA] rounded-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-[#EEF1F4]">
          <h2 className="text-base font-semibold text-[#0F172A]">Zero-Cost Stack Summary</h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm text-left">
            <thead className="bg-[#F6F7F8] text-xs text-[#64748B]">
              <tr>
                <th className="py-2.5 px-5 font-medium">Layer</th>
                <th className="py-2.5 px-5 font-medium">Tool / Service</th>
                <th className="py-2.5 px-5 font-medium text-right">Cost</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#EEF1F4] text-[13px]">
              {[
                ['Android App', 'Kotlin, Jetpack Compose, Room, Coroutines', 'Free'],
                ['Local Search', 'SQLite FTS5 (full-text + typo tolerance)', 'Free'],
                ['Offline DB Hosting', 'GitHub Releases (.db.gz assets)', '₹0 (No card)'],
                ['Update Manifest', 'GitHub Pages (manifest.json)', '₹0 (No card)'],
                ['Initial Cell Map', 'OpenCelliD CSV dump (MCC 404 / 405)', '₹0 (CC BY-SA 4.0)'],
                ['Track & Platforms', 'OpenStreetMap railway polylines & platform tags', '₹0'],
                ['Crowdsourcing (MVP)', 'Supabase Free (or Firebase Spark)', '₹0 (No card)'],
              ].map(([layer, tool, cost]) => (
                <tr key={layer}>
                  <td className="py-3 px-5 font-medium text-[#0F172A]">{layer}</td>
                  <td className="py-3 px-5 text-[#475569]">{tool}</td>
                  <td className="py-3 px-5 text-right font-mono font-tabular text-[#15803D] whitespace-nowrap">{cost}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
