import { FormEvent, useMemo, useState } from 'react';
import { ArrowLeftRight, ArrowRight, ChevronDown, Clock, Search, Trash2, X } from 'lucide-react';
import { STATIONS, TRAINS } from '../data/railwayData';
import { RecentSearch, RouteSearchResult, Station } from '../types/rail';
import { storage } from '../utils/storage';
import { TranslationStrings, getTranslations } from '../i18n/translations';
import {
  decodeRunDays,
  formatDuration,
  formatScheduleTime,
  formatTrainNumber,
  resolveStation,
  searchRoutes,
  searchStations,
  searchTrainsByQuery,
} from '../utils/searchEngine';

interface SearchViewProps {
  t?: TranslationStrings;
  recentSearches: RecentSearch[];
  onRecordSearch: (entry: Omit<RecentSearch, 'id' | 'searched_at'>) => void;
  onClearRecent: () => void;
  onSelectTrain: (trainNo: number) => void;
  onOpenPnrTab: () => void;
}

const DAY_FILTERS = [
  { label: 'Any day', value: null },
  { label: 'Mon', value: 0 },
  { label: 'Tue', value: 1 },
  { label: 'Wed', value: 2 },
  { label: 'Thu', value: 3 },
  { label: 'Fri', value: 4 },
  { label: 'Sat', value: 5 },
  { label: 'Sun', value: 6 },
];

const POPULAR_CORRIDORS = [
  { from: 'SBC', to: 'MYS', label: 'SBC → MYS' },
  { from: 'CSMT', to: 'PUNE', label: 'CSMT → PUNE' },
  { from: 'MMCT', to: 'NDLS', label: 'MMCT → NDLS' },
  { from: 'NDLS', to: 'HWH', label: 'NDLS → HWH' },
  { from: 'SC', to: 'VSKP', label: 'SC → VSKP' },
];

export function SearchView({
  t = getTranslations('en-US'),
  recentSearches,
  onRecordSearch,
  onClearRecent,
  onSelectTrain,
  onOpenPnrTab,
}: SearchViewProps) {
  const [mode, setMode] = useState<'route' | 'train'>('route');
  const [fromInput, setFromInput] = useState('SBC');
  const [toInput, setToInput] = useState('MYS');
  const [activeField, setActiveField] = useState<'from' | 'to' | null>(null);
  const [dayFilter, setDayFilter] = useState<number | null>(null);
  const [trainQuery, setTrainQuery] = useState('');
  const [submittedRoute, setSubmittedRoute] = useState<{ from: Station; to: Station } | null>(() => {
    const f = STATIONS.find((s) => s.code === 'SBC') ?? null;
    const t = STATIONS.find((s) => s.code === 'MYS') ?? null;
    return f && t ? { from: f, to: t } : null;
  });
  const [routeError, setRouteError] = useState<string | null>(null);
  const [heroExpanded, setHeroExpanded] = useState<boolean>(() => storage.loadHeroExpanded());

  const setHeroOpen = (open: boolean) => {
    setHeroExpanded(open);
    storage.saveHeroExpanded(open);
  };

  const collapseHero = () => {
    if (heroExpanded) {
      setHeroOpen(false);
    }
  };

  const fromSuggestions = useMemo(() => searchStations(fromInput, STATIONS, 6), [fromInput]);
  const toSuggestions = useMemo(() => searchStations(toInput, STATIONS, 6), [toInput]);

  const routeResults: RouteSearchResult[] = useMemo(() => {
    if (!submittedRoute) return [];
    return searchRoutes(submittedRoute.from.code, submittedRoute.to.code, dayFilter);
  }, [submittedRoute, dayFilter]);

  const trainResults: RouteSearchResult[] = useMemo(() => {
    return searchTrainsByQuery(trainQuery);
  }, [trainQuery]);

  const handleRouteSubmit = (e: FormEvent) => {
    e.preventDefault();
    setActiveField(null);
    collapseHero();
    const fromStation = resolveStation(fromInput);
    const toStation = resolveStation(toInput);

    if (!fromStation) {
      setRouteError('Could not match origin station. Try a code like SBC or city name.');
      return;
    }
    if (!toStation) {
      setRouteError('Could not match destination station. Try a code like MYS or city name.');
      return;
    }
    if (fromStation.code === toStation.code) {
      setRouteError('Origin and destination must be different stations.');
      return;
    }

    setRouteError(null);
    setFromInput(fromStation.code);
    setToInput(toStation.code);
    setSubmittedRoute({ from: fromStation, to: toStation });
    onRecordSearch({
      query_type: 'ROUTE',
      query_value: `${fromStation.code}-${toStation.code}`,
      label: `${fromStation.code} → ${toStation.code}`,
    });
  };

  const handleSwap = () => {
    const nextFrom = toInput;
    const nextTo = fromInput;
    setFromInput(nextFrom);
    setToInput(nextTo);
    setRouteError(null);
    const f = resolveStation(nextFrom);
    const t = resolveStation(nextTo);
    if (f && t && f.code !== t.code) {
      setSubmittedRoute({ from: f, to: t });
    }
  };

  const runCorridor = (fromCode: string, toCode: string) => {
    const f = STATIONS.find((s) => s.code === fromCode);
    const t = STATIONS.find((s) => s.code === toCode);
    if (!f || !t) return;
    collapseHero();
    setMode('route');
    setFromInput(f.code);
    setToInput(t.code);
    setRouteError(null);
    setDayFilter(null);
    setSubmittedRoute({ from: f, to: t });
    onRecordSearch({
      query_type: 'ROUTE',
      query_value: `${f.code}-${t.code}`,
      label: `${f.code} → ${t.code}`,
    });
  };

  const handleRecentClick = (item: RecentSearch) => {
    if (item.query_type === 'ROUTE') {
      const [f, t] = item.query_value.split('-');
      if (f && t) runCorridor(f, t);
    } else {
      const num = Number(item.query_value);
      if (!Number.isNaN(num)) {
        onSelectTrain(num);
      } else {
        setMode('train');
        setTrainQuery(item.query_value);
      }
    }
  };

  const displayResults = mode === 'route' ? routeResults : trainResults;

  return (
    <div className="space-y-5 sm:space-y-6 animate-fade-in">
      {/* Compact Collapsible Hero Intro Bar (Collapsed by Default) */}
      <section className="bg-white border border-[#E2E6EA] rounded-xl overflow-hidden">
        <div className="px-4 py-2.5 flex flex-wrap items-center justify-between gap-x-4 gap-y-1.5">
          <button
            type="button"
            id="hero-intro-toggle"
            aria-expanded={heroExpanded}
            aria-controls="hero-intro-panel"
            onClick={() => setHeroOpen(!heroExpanded)}
            className="flex items-center gap-2 text-left text-xs sm:text-[13px] font-medium text-[#334155] hover:text-[#0F172A] min-h-[36px] min-w-0 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#0B4F9C] rounded"
          >
            <span className="truncate">
              {t.heroToggle}{' '}
              <span className="text-[#64748B] font-normal font-tabular">
                ({STATIONS.length} · {TRAINS.length})
              </span>
            </span>
            <ChevronDown
              className={`w-4 h-4 text-[#64748B] shrink-0 transition-transform duration-200 ${
                heroExpanded ? 'rotate-180' : ''
              }`}
            />
          </button>

          <button
            type="button"
            onClick={onOpenPnrTab}
            className="text-xs font-medium text-[#0B4F9C] hover:underline whitespace-nowrap shrink-0 min-h-[36px] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#0B4F9C] rounded"
          >
            {t.openPnrVault}
          </button>
        </div>

        <div
          id="hero-intro-panel"
          aria-hidden={!heroExpanded}
          className={`grid transition-[grid-template-rows,opacity] duration-200 ease-out ${
            heroExpanded ? 'grid-rows-[1fr] opacity-100' : 'grid-rows-[0fr] opacity-0'
          }`}
        >
          <div className="overflow-hidden">
            <div className="px-4 sm:px-5 pb-5 pt-3 border-t border-[#EEF1F4] flex flex-col gap-3">
              <div>
                <p className="text-xs font-medium text-[#0B4F9C] tracking-wide mb-1.5">
                  {t.heroEyebrow}
                </p>
                <h1 className="text-2xl sm:text-3xl font-bold tracking-tight text-[#0F172A] leading-tight">
                  {t.heroTitle}
                </h1>
                <p className="mt-2 text-sm leading-relaxed text-[#475569] max-w-[68ch]">
                  {t.heroSubtitle}
                </p>
              </div>

              <div className="pt-3 border-t border-[#EEF1F4] flex flex-wrap items-center gap-x-5 gap-y-1.5 text-xs sm:text-sm text-[#475569]">
                <span>
                  <strong className="font-mono font-tabular text-[#0F172A]">{STATIONS.length}</strong> stations indexed
                </span>
                <span aria-hidden="true" className="text-[#CBD5E1]">·</span>
                <span>
                  <strong className="font-mono font-tabular text-[#0F172A]">{TRAINS.length}</strong> trains bundled
                </span>
                <span aria-hidden="true" className="text-[#CBD5E1]">·</span>
                <button
                  type="button"
                  onClick={onOpenPnrTab}
                  className="text-[#0B4F9C] font-medium hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#0B4F9C] rounded"
                >
                  {t.openPnrVault}
                </button>
              </div>
            </div>
          </div>
        </div>
      </section>

      {/* Search Panel (Immediately Above the Fold) */}
      <section className="bg-white border border-[#E2E6EA] rounded-2xl p-5 sm:p-6 flex flex-col justify-between">
          <div>
            {/* Mode Switcher */}
            <div className="grid grid-cols-2 sm:inline-flex items-center p-1 bg-[#EEF1F4] rounded-lg mb-5 w-full sm:w-auto" role="tablist" aria-label="Search mode">
              <button
                type="button"
                role="tab"
                aria-selected={mode === 'route'}
                onClick={() => {
                  setMode('route');
                  setRouteError(null);
                }}
                className={`px-3 sm:px-4 py-2 text-xs sm:text-sm font-medium rounded-md transition-colors whitespace-nowrap shrink-0 min-h-[40px] ${
                  mode === 'route'
                    ? 'bg-white text-[#0F172A] shadow-xs'
                    : 'text-[#475569] hover:text-[#0F172A]'
                }`}
              >
                <span className="sm:hidden">{t.tabStations}</span>
                <span className="hidden sm:inline">{t.tabStationsFull}</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={mode === 'train'}
                onClick={() => {
                  setMode('train');
                  setRouteError(null);
                }}
                className={`px-3 sm:px-4 py-2 text-xs sm:text-sm font-medium rounded-md transition-colors whitespace-nowrap shrink-0 min-h-[40px] ${
                  mode === 'train'
                    ? 'bg-white text-[#0F172A] shadow-xs'
                    : 'text-[#475569] hover:text-[#0F172A]'
                }`}
              >
                <span className="sm:hidden">{t.tabTrainNo}</span>
                <span className="hidden sm:inline">{t.tabTrainNoFull}</span>
              </button>
            </div>

            {mode === 'route' ? (
              <form onSubmit={handleRouteSubmit} className="space-y-4">
                <div className="grid grid-cols-1 sm:grid-cols-[1fr_auto_1fr] gap-3 items-end">
                  {/* Origin Input */}
                  <div className="relative">
                    <label htmlFor="from-station" className="block text-xs font-medium text-[#475569] mb-1.5">
                      {t.fromStation}
                    </label>
                    <input
                      id="from-station"
                      type="text"
                      value={fromInput}
                      onFocus={() => {
                        setActiveField('from');
                        collapseHero();
                      }}
                      onBlur={() => setTimeout(() => setActiveField((prev) => (prev === 'from' ? null : prev)), 150)}
                      onChange={(e) => {
                        setFromInput(e.target.value);
                        setRouteError(null);
                      }}
                      placeholder="e.g. SBC or bengalru"
                      className="w-full h-11 px-3.5 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#0B4F9C] focus:ring-2 focus:ring-[#0B4F9C]/15"
                      autoComplete="off"
                    />
                    {activeField === 'from' && fromSuggestions.length > 0 && (
                      <ul
                        role="listbox"
                        aria-label="Origin station suggestions"
                        className="absolute z-20 left-0 right-0 mt-1 bg-white border border-[#E2E6EA] rounded-xl shadow-lg overflow-hidden max-h-60 overflow-y-auto"
                      >
                        {fromSuggestions.map((s) => (
                          <li key={s.id}>
                            <button
                              type="button"
                              onMouseDown={(e) => {
                                e.preventDefault();
                                setFromInput(s.code);
                                setActiveField(null);
                                setRouteError(null);
                              }}
                              className="w-full px-3.5 py-2.5 text-left hover:bg-[#F1F5F9] flex items-center justify-between gap-2 min-h-[44px]"
                            >
                              <span className="text-sm text-[#0F172A] truncate">{s.name}</span>
                              <span className="font-mono text-xs font-semibold text-[#0B4F9C] shrink-0">{s.code}</span>
                            </button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>

                  {/* Swap Button */}
                  <button
                    type="button"
                    onClick={handleSwap}
                    aria-label="Swap origin and destination stations"
                    className="h-11 w-11 rounded-lg border border-[#CBD5E1] bg-[#F8FAFC] hover:bg-[#EEF1F4] flex items-center justify-center text-[#334155] transition-colors justify-self-center shrink-0"
                  >
                    <ArrowLeftRight className="w-4 h-4" />
                  </button>

                  {/* Destination Input */}
                  <div className="relative">
                    <label htmlFor="to-station" className="block text-xs font-medium text-[#475569] mb-1.5">
                      {t.toStation}
                    </label>
                    <input
                      id="to-station"
                      type="text"
                      value={toInput}
                      onFocus={() => {
                        setActiveField('to');
                        collapseHero();
                      }}
                      onBlur={() => setTimeout(() => setActiveField((prev) => (prev === 'to' ? null : prev)), 150)}
                      onChange={(e) => {
                        setToInput(e.target.value);
                        setRouteError(null);
                      }}
                      placeholder="e.g. MYS or mysur"
                      className="w-full h-11 px-3.5 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#0B4F9C] focus:ring-2 focus:ring-[#0B4F9C]/15"
                      autoComplete="off"
                    />
                    {activeField === 'to' && toSuggestions.length > 0 && (
                      <ul
                        role="listbox"
                        aria-label="Destination station suggestions"
                        className="absolute z-20 left-0 right-0 mt-1 bg-white border border-[#E2E6EA] rounded-xl shadow-lg overflow-hidden max-h-60 overflow-y-auto"
                      >
                        {toSuggestions.map((s) => (
                          <li key={s.id}>
                            <button
                              type="button"
                              onMouseDown={(e) => {
                                e.preventDefault();
                                setToInput(s.code);
                                setActiveField(null);
                                setRouteError(null);
                              }}
                              className="w-full px-3.5 py-2.5 text-left hover:bg-[#F1F5F9] flex items-center justify-between gap-2 min-h-[44px]"
                            >
                              <span className="text-sm text-[#0F172A] truncate">{s.name}</span>
                              <span className="font-mono text-xs font-semibold text-[#0B4F9C] shrink-0">{s.code}</span>
                            </button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>
                </div>

                {routeError && (
                  <p role="alert" className="text-sm text-[#B91C1C]">
                    {routeError}
                  </p>
                )}

                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pt-1">
                  <div className="flex items-center gap-1 overflow-x-auto no-scrollbar">
                    {DAY_FILTERS.map((d) => (
                      <button
                        key={d.label}
                        type="button"
                        onClick={() => setDayFilter(d.value)}
                        className={`px-2.5 py-1.5 text-xs font-medium rounded-md whitespace-nowrap shrink-0 min-h-[34px] transition-colors ${
                          dayFilter === d.value
                            ? 'bg-[#EBF2FA] text-[#0B4F9C]'
                            : 'text-[#64748B] hover:text-[#0F172A] hover:bg-[#F1F5F9]'
                        }`}
                      >
                        {d.label}
                      </button>
                    ))}
                  </div>

                  <button
                    type="submit"
                    className="h-11 px-6 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] text-white text-sm font-semibold flex items-center justify-center gap-2 transition-colors whitespace-nowrap shrink-0"
                  >
                    <Search className="w-4 h-4" />
                    {t.findTrains}
                  </button>
                </div>
              </form>
            ) : (
              <div className="space-y-4">
                <div>
                  <label htmlFor="train-query" className="block text-xs font-medium text-[#475569] mb-1.5">
                    Train number or partial name (supports typos)
                  </label>
                  <div className="relative">
                    <Search className="w-4 h-4 text-[#64748B] absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                    <input
                      id="train-query"
                      type="text"
                      value={trainQuery}
                      onFocus={collapseHero}
                      onChange={(e) => setTrainQuery(e.target.value)}
                      placeholder="Try 12627, 12951, Vande Bharat, or rajdhni"
                      className="w-full h-11 pl-10 pr-10 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] placeholder:text-[#94A3B8] focus:outline-none focus:border-[#0B4F9C] focus:ring-2 focus:ring-[#0B4F9C]/15"
                    />
                    {trainQuery && (
                      <button
                        type="button"
                        onClick={() => setTrainQuery('')}
                        aria-label="Clear train search"
                        className="absolute right-2 top-1/2 -translate-y-1/2 p-1.5 text-[#64748B] hover:text-[#0F172A]"
                      >
                        <X className="w-4 h-4" />
                      </button>
                    )}
                  </div>
                </div>
                <p className="text-xs text-[#64748B]">
                  Instant local lookup across bundled schedules — works in airplane mode and rural corridors.
                </p>
              </div>
            )}
          </div>

          {/* Popular Corridors */}
          <div className="mt-5 pt-4 border-t border-[#EEF1F4] flex flex-wrap items-center gap-x-4 gap-y-2">
            <span className="text-xs text-[#64748B] whitespace-nowrap">{t.popular}</span>
            {POPULAR_CORRIDORS.map((c) => (
              <button
                key={`${c.from}-${c.to}`}
                type="button"
                onClick={() => runCorridor(c.from, c.to)}
                className="text-xs font-medium text-[#0B4F9C] hover:underline whitespace-nowrap shrink-0 min-h-[32px]"
              >
                {c.label}
              </button>
            ))}
          </div>
      </section>

      {/* Results Section */}
      <section aria-labelledby="results-heading" className="space-y-4">
        <div className="flex flex-wrap items-baseline justify-between gap-2 pb-3 border-b border-[#E2E6EA]">
          <h2 id="results-heading" className="text-lg font-semibold text-[#0F172A]">
            {mode === 'route' && submittedRoute
              ? `${submittedRoute.from.name} (${submittedRoute.from.code}) → ${submittedRoute.to.name} (${submittedRoute.to.code})`
              : 'All Bundled Trains'}
          </h2>
          <p className="text-xs text-[#64748B] font-tabular">
            {displayResults.length} {displayResults.length === 1 ? 'train' : 'trains'} found
            {mode === 'route' && dayFilter !== null ? ` · ${DAY_FILTERS.find((d) => d.value === dayFilter)?.label}` : ''}
          </p>
        </div>

        {displayResults.length === 0 ? (
          <div className="bg-white border border-[#E2E6EA] rounded-2xl p-8 text-center">
            <p className="text-base font-medium text-[#0F172A]">No matching offline trains found</p>
            <p className="mt-1 text-sm text-[#64748B]">
              Try clearing the day filter or choosing a nearby hub like SBC, MYS, CSMT, NDLS, or HWH.
            </p>
            <button
              type="button"
              onClick={() => {
                setDayFilter(null);
                if (mode === 'route') runCorridor('SBC', 'MYS');
                else setTrainQuery('');
              }}
              className="mt-4 px-4 py-2 text-sm font-medium rounded-lg border border-[#CBD5E1] text-[#0F172A] hover:bg-[#F8FAFC]"
            >
              Reset search
            </button>
          </div>
        ) : (
          <div className="bg-white border border-[#E2E6EA] rounded-2xl divide-y divide-[#EEF1F4] overflow-hidden">
            {displayResults.map((result) => {
              const dep = formatScheduleTime(result.fromStop.departure_min);
              const arr = formatScheduleTime(result.toStop.arrival_min);
              const relativeDays = arr.dayOffset - dep.dayOffset;

              return (
                <button
                  key={result.train.train_no}
                  type="button"
                  onClick={() => {
                    onRecordSearch({
                      query_type: 'TRAIN',
                      query_value: String(result.train.train_no),
                      label: `${formatTrainNumber(result.train.train_no)} ${result.train.name}`,
                    });
                    onSelectTrain(result.train.train_no);
                  }}
                  className="w-full text-left px-5 py-4 hover:bg-[#F8FAFC] transition-colors flex flex-col md:flex-row md:items-center justify-between gap-4 min-h-[76px] focus-visible:outline-none focus-visible:bg-[#F1F5F9]"
                >
                  {/* Train Name & Unboxed Metadata */}
                  <div className="min-w-0 md:w-5/12">
                    <div className="flex items-baseline gap-2.5">
                      <span className="font-mono font-tabular text-sm font-semibold text-[#0B4F9C] shrink-0">
                        {formatTrainNumber(result.train.train_no)}
                      </span>
                      <span className="text-[15px] font-semibold text-[#0F172A] truncate">
                        {result.train.name}
                      </span>
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-2 text-xs text-[#64748B]">
                      <span>{result.train.type}</span>
                      <span aria-hidden="true">·</span>
                      <span>{decodeRunDays(result.train.run_days)}</span>
                      <span aria-hidden="true">·</span>
                      <span className="font-tabular">
                        {result.intermediateStops === 0
                          ? 'Non-stop'
                          : `${result.intermediateStops} ${result.intermediateStops === 1 ? 'stop' : 'stops'}`}
                      </span>
                    </div>
                  </div>

                  {/* Timetable Times */}
                  <div className="flex items-center gap-4 md:w-5/12 font-tabular">
                    <div className="min-w-[68px]">
                      <div className="font-mono text-base font-semibold text-[#0F172A]">{dep.time}</div>
                      <div className="text-xs text-[#64748B]">{result.fromStation.code}</div>
                    </div>

                    <div className="flex-1 flex flex-col items-center max-w-[140px]">
                      <span className="text-xs text-[#64748B] mb-1">
                        {formatDuration(result.durationMin)} · {result.distanceKm} km
                      </span>
                      <div className="w-full h-px bg-[#CBD5E1] relative">
                        <span className="w-1.5 h-1.5 rounded-full bg-[#64748B] absolute left-0 top-1/2 -translate-y-1/2" />
                        <span className="w-1.5 h-1.5 rounded-full bg-[#0B4F9C] absolute right-0 top-1/2 -translate-y-1/2" />
                      </div>
                    </div>

                    <div className="min-w-[78px] text-right">
                      <div className="font-mono text-base font-semibold text-[#0F172A]">
                        {arr.time}
                        {relativeDays > 0 && (
                          <span className="text-[11px] font-medium text-[#B45309] ml-1">+{relativeDays}d</span>
                        )}
                      </div>
                      <div className="text-xs text-[#64748B]">{result.toStation.code}</div>
                    </div>
                  </div>

                  {/* Track CTA */}
                  <div className="flex items-center justify-end gap-1.5 text-sm font-medium text-[#0B4F9C] md:w-2/12 shrink-0 whitespace-nowrap">
                    <span>{t.trackLive}</span>
                    <ArrowRight className="w-4 h-4 rtl:rotate-180" />
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </section>

      {/* Recent Searches */}
      {recentSearches.length > 0 && (
        <section aria-labelledby="recent-heading" className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 id="recent-heading" className="text-sm font-semibold text-[#334155] flex items-center gap-1.5">
              <Clock className="w-4 h-4 text-[#64748B]" />
              {t.recentSearches}
            </h2>
            <button
              type="button"
              onClick={onClearRecent}
              className="text-xs text-[#64748B] hover:text-[#B91C1C] flex items-center gap-1 min-h-[32px]"
            >
              <Trash2 className="w-3.5 h-3.5" />
              {t.clear}
            </button>
          </div>
          <div className="flex flex-wrap gap-2">
            {recentSearches.map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => handleRecentClick(item)}
                className="px-3.5 py-2 text-xs font-medium rounded-lg bg-white border border-[#E2E6EA] text-[#334155] hover:border-[#0B4F9C] hover:text-[#0B4F9C] transition-colors min-h-[36px] whitespace-nowrap"
              >
                {item.label}
              </button>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}
