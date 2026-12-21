import { useEffect, useState } from 'react';
import { Database, Radio, Search, Settings, Ticket } from 'lucide-react';
import { SearchView } from './components/SearchView';
import { LiveTrackerView } from './components/LiveTrackerView';
import { PnrManagerView } from './components/PnrManagerView';
import { UpdatesBlueprintView } from './components/UpdatesBlueprintView';
import { AboutModal } from './components/AboutModal';
import { SettingsModal } from './components/SettingsModal';
import { getTranslations, isRtlLocale } from './i18n/translations';
import {
  AppTab,
  DbVersionState,
  PlatformData,
  PlatformReport,
  RecentSearch,
  SavedPnr,
  UserSettings,
} from './types/rail';
import { submitPlatformConfirmation } from './utils/platformConsensus';
import { storage } from './utils/storage';

export default function App() {
  const [activeTab, setActiveTab] = useState<AppTab>('search');
  const [selectedTrainNo, setSelectedTrainNo] = useState<number>(12609);
  const [aboutOpen, setAboutOpen] = useState(false);
  const [settingsOpen, setSettingsOpen] = useState(false);

  const [settings, setSettings] = useState<UserSettings>(() => storage.loadSettings());
  const [savedPnrs, setSavedPnrs] = useState<SavedPnr[]>(() => storage.loadPnrs());
  const [recentSearches, setRecentSearches] = useState<RecentSearch[]>(() => storage.loadRecent());
  const [platformData, setPlatformData] = useState<PlatformData[]>(() => storage.loadPlatforms());
  const [pendingReports, setPendingReports] = useState<PlatformReport[]>(() => storage.loadReports());
  const [dbVersions, setDbVersions] = useState<DbVersionState>(() => storage.loadDbVersions());
  const [roadmapDoneIds, setRoadmapDoneIds] = useState<number[]>(() => storage.loadRoadmapDone());
  const [reversedCoaches, setReversedCoaches] = useState<Record<number, boolean>>(() =>
    storage.loadReversedCoaches()
  );
  const [updatingMessage, setUpdatingMessage] = useState<string | null>(null);

  const t = getTranslations(settings.locale);

  useEffect(() => storage.saveSettings(settings), [settings]);
  useEffect(() => storage.savePnrs(savedPnrs), [savedPnrs]);
  useEffect(() => storage.saveRecent(recentSearches), [recentSearches]);
  useEffect(() => storage.savePlatforms(platformData), [platformData]);
  useEffect(() => storage.saveReports(pendingReports), [pendingReports]);
  useEffect(() => storage.saveDbVersions(dbVersions), [dbVersions]);
  useEffect(() => storage.saveRoadmapDone(roadmapDoneIds), [roadmapDoneIds]);
  useEffect(() => storage.saveReversedCoaches(reversedCoaches), [reversedCoaches]);

  // Apply RTL / LTR direction & locale attribute globally
  useEffect(() => {
    const html = document.documentElement;
    html.lang = settings.locale;
    html.dir = isRtlLocale(settings.locale) ? 'rtl' : 'ltr';
  }, [settings.locale]);

  // Apply Light / Pure OLED Dark (#000000) / System Default theme globally
  useEffect(() => {
    const html = document.documentElement;
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const apply = () => {
      const useOled =
        settings.themeMode === 'oled' || (settings.themeMode === 'system' && mq.matches);
      html.classList.toggle('theme-oled', useOled);
    };
    apply();
    if (settings.themeMode === 'system') {
      mq.addEventListener('change', apply);
      return () => mq.removeEventListener('change', apply);
    }
    return undefined;
  }, [settings.themeMode]);

  const navItems: { id: AppTab; label: string; shortLabel: string; icon: typeof Search }[] = [
    { id: 'search', label: t.navSearch, shortLabel: t.navSearch, icon: Search },
    { id: 'live', label: t.navLive, shortLabel: t.navLiveShort, icon: Radio },
    { id: 'pnr', label: t.navPnrs, shortLabel: t.navPnrsShort, icon: Ticket },
    { id: 'updates', label: t.navUpdates, shortLabel: t.navUpdates, icon: Database },
  ];

  const handleRecordSearch = (entry: Omit<RecentSearch, 'id' | 'searched_at'>) => {
    setRecentSearches((prev) => {
      const deduped = prev.filter(
        (item) => !(item.query_type === entry.query_type && item.query_value === entry.query_value)
      );
      return [{ ...entry, id: Date.now(), searched_at: Date.now() }, ...deduped].slice(0, 6);
    });
  };

  const handleSelectTrain = (trainNo: number) => {
    setSelectedTrainNo(trainNo);
    setActiveTab('live');
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const handleSubmitPlatform = (trainNo: number, stationCode: string, platformNo: string) => {
    const result = submitPlatformConfirmation(
      platformData,
      pendingReports,
      trainNo,
      stationCode,
      platformNo
    );
    setPlatformData(result.nextData);
    setPendingReports(result.nextReports);
    return { promoted: result.promoted, reportCount: result.reportCount };
  };

  const handleToggleCoachReverse = (trainNo: number) => {
    setReversedCoaches((prev) => ({ ...prev, [trainNo]: !prev[trainNo] }));
  };

  const handleCheckUpdates = () => {
    if (updatingMessage) return;
    setUpdatingMessage('Fetching manifest.json from GitHub Pages...');
    window.setTimeout(() => {
      setUpdatingMessage('Downloading timetable.db.gz & verifying temp file...');
      window.setTimeout(() => {
        setUpdatingMessage('Swapping timetable.db and towers.db atomically (user_data.db untouched)...');
        window.setTimeout(() => {
          setDbVersions((prev) => ({
            timetableVersion: prev.timetableVersion + 1,
            towersVersion: prev.towersVersion + 1,
            lastCheckedAt: Date.now(),
          }));
          setUpdatingMessage(null);
        }, 700);
      }, 700);
    }, 650);
  };

  const handleTogglePhase = (phaseId: number) => {
    setRoadmapDoneIds((prev) =>
      prev.includes(phaseId) ? prev.filter((id) => id !== phaseId) : [...prev, phaseId]
    );
  };

  return (
    <div className="min-h-screen flex flex-col bg-[#F6F7F8] text-[#0F172A]">
      {/* Compact 3-Zone Top Bar (52px mobile, 64px desktop) */}
      <header className="sticky top-0 z-30 h-[52px] md:h-16 bg-white/95 backdrop-blur-md border-b border-[#E2E6EA]">
        <div className="max-w-7xl mx-auto h-full px-4 sm:px-6 flex items-center justify-between gap-4 sm:gap-8">
          {/* Zone 1: Brand Wordmark */}
          <button
            type="button"
            onClick={() => setActiveTab('search')}
            className="font-display text-lg font-extrabold tracking-tight text-[#0F172A] whitespace-nowrap shrink-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#0B4F9C] rounded"
          >
            {t.appName}
          </button>

          {/* Zone 2: 4 Clean Single-Line Text Nav Links */}
          <nav className="hidden md:flex items-center gap-7" aria-label="Primary navigation">
            {navItems.map((item) => {
              const isActive = activeTab === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => setActiveTab(item.id)}
                  className={`text-sm font-medium whitespace-nowrap shrink-0 py-1 border-b-2 transition-colors ${
                    isActive
                      ? 'text-[#0B4F9C] border-[#0B4F9C]'
                      : 'text-[#475569] border-transparent hover:text-[#0F172A]'
                  }`}
                >
                  {item.label}
                </button>
              );
            })}
          </nav>

          {/* Zone 3: Settings gear + About button */}
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              id="header-settings-btn"
              onClick={() => setSettingsOpen(true)}
              aria-label={t.settings}
              title={t.settings}
              className="h-9 w-9 rounded-lg border border-[#CBD5E1] bg-white hover:bg-[#F8FAFC] flex items-center justify-center text-[#0F172A] shrink-0"
            >
              <Settings className="w-4 h-4" />
            </button>
            <button
              type="button"
              onClick={() => setAboutOpen(true)}
              className="px-3.5 py-2 rounded-lg border border-[#CBD5E1] bg-white hover:bg-[#F8FAFC] text-xs font-semibold text-[#0F172A] whitespace-nowrap shrink-0 min-h-[36px]"
            >
              {t.about}
            </button>
          </div>
        </div>
      </header>

      {/* Main Content */}
      <main className="flex-1 w-full max-w-7xl mx-auto px-4 sm:px-6 py-5 sm:py-7 pb-24 md:pb-12">
        {activeTab === 'search' && (
          <SearchView
            t={t}
            recentSearches={recentSearches}
            onRecordSearch={handleRecordSearch}
            onClearRecent={() => setRecentSearches([])}
            onSelectTrain={handleSelectTrain}
            onOpenPnrTab={() => setActiveTab('pnr')}
          />
        )}

        {activeTab === 'live' && (
          <LiveTrackerView
            selectedTrainNo={selectedTrainNo}
            onSelectTrain={(no) => setSelectedTrainNo(no)}
            platformData={platformData}
            pendingReports={pendingReports}
            coachReversed={Boolean(reversedCoaches[selectedTrainNo])}
            onToggleCoachReverse={handleToggleCoachReverse}
            onSubmitPlatform={handleSubmitPlatform}
          />
        )}

        {activeTab === 'pnr' && (
          <PnrManagerView
            savedPnrs={savedPnrs}
            onAddPnr={(pnr) => setSavedPnrs((prev) => [pnr, ...prev])}
            onDeletePnr={(pnrNo) =>
              setSavedPnrs((prev) => prev.filter((p) => p.pnr_number !== pnrNo))
            }
            onTogglePin={(pnrNo) =>
              setSavedPnrs((prev) =>
                prev.map((p) => (p.pnr_number === pnrNo ? { ...p, is_pinned: !p.is_pinned } : p))
              )
            }
            onUpdateStatus={(pnrNo, status) =>
              setSavedPnrs((prev) =>
                prev.map((p) =>
                  p.pnr_number === pnrNo
                    ? { ...p, last_status: status, last_checked_at: Date.now() }
                    : p
                )
              )
            }
            onTrackTrain={handleSelectTrain}
          />
        )}

        {activeTab === 'updates' && (
          <UpdatesBlueprintView
            dbVersions={dbVersions}
            savedPnrCount={savedPnrs.length}
            roadmapDoneIds={roadmapDoneIds}
            onCheckUpdates={handleCheckUpdates}
            updatingMessage={updatingMessage}
            onTogglePhase={handleTogglePhase}
            onOpenSettings={() => setSettingsOpen(true)}
            t={t}
          />
        )}
      </main>

      {/* Quiet Footer with Mandatory Disclaimer & Attribution */}
      <footer className="hidden md:block border-t border-[#E2E6EA] bg-white">
        <div className="max-w-7xl mx-auto px-6 py-5 flex flex-wrap items-center justify-between gap-4 text-xs text-[#64748B]">
          <span>{t.appName} · {t.disclaimer}</span>
          <div className="flex items-center gap-4">
            <span>Data: OpenCelliD (CC BY-SA 4.0) · OpenStreetMap / HOT (HDX)</span>
            <button
              type="button"
              onClick={() => setAboutOpen(true)}
              className="text-[#0B4F9C] font-medium hover:underline"
            >
              Permissions &amp; Privacy
            </button>
          </div>
        </div>
      </footer>

      {/* Mobile Fixed Bottom Tab Bar */}
      <nav
        aria-label="Mobile navigation"
        className="md:hidden fixed bottom-0 left-0 right-0 z-40 h-[58px] bg-white/95 backdrop-blur-md border-t border-[#E2E6EA] grid grid-cols-4 items-center"
      >
        {navItems.map((item) => {
          const Icon = item.icon;
          const isActive = activeTab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => {
                setActiveTab(item.id);
                window.scrollTo({ top: 0, behavior: 'smooth' });
              }}
              className={`h-full flex flex-col items-center justify-center gap-0.5 transition-colors ${
                isActive ? 'text-[#0B4F9C]' : 'text-[#64748B]'
              }`}
            >
              <Icon className="w-5 h-5" />
              <span className="text-[11px] font-medium leading-none">{item.shortLabel}</span>
            </button>
          );
        })}
      </nav>

      <AboutModal open={aboutOpen} t={t} onClose={() => setAboutOpen(false)} />
      <SettingsModal
        open={settingsOpen}
        settings={settings}
        t={t}
        onChange={setSettings}
        onClearRecent={() => setRecentSearches([])}
        onClearPnrs={() => setSavedPnrs([])}
        onClose={() => setSettingsOpen(false)}
      />
    </div>
  );
}
