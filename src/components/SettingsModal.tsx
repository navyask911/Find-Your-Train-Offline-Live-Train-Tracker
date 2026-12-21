import { useState } from 'react';
import { Bell, Check, Globe, Moon, Monitor, Sun, Trash2, X } from 'lucide-react';
import {
  SUPPORTED_LOCALES,
  TranslationStrings,
  isRtlLocale,
} from '../i18n/translations';
import { LocaleCode, ThemeMode, UserSettings } from '../types/rail';

interface SettingsModalProps {
  open: boolean;
  settings: UserSettings;
  t: TranslationStrings;
  onChange: (next: UserSettings) => void;
  onClearRecent: () => void;
  onClearPnrs: () => void;
  onClose: () => void;
}

const ALARM_PRESETS: { mode: 'DISTANCE' | 'TIME'; threshold: number; labelKey: 'alarmKm' | 'alarmMin' }[] = [
  { mode: 'DISTANCE', threshold: 5, labelKey: 'alarmKm' },
  { mode: 'DISTANCE', threshold: 10, labelKey: 'alarmKm' },
  { mode: 'DISTANCE', threshold: 15, labelKey: 'alarmKm' },
  { mode: 'TIME', threshold: 10, labelKey: 'alarmMin' },
  { mode: 'TIME', threshold: 20, labelKey: 'alarmMin' },
];

export function SettingsModal({
  open,
  settings,
  t,
  onChange,
  onClearRecent,
  onClearPnrs,
  onClose,
}: SettingsModalProps) {
  const [recentCleared, setRecentCleared] = useState(false);
  const [pnrCleared, setPnrCleared] = useState(false);

  if (!open) return null;

  const update = (patch: Partial<UserSettings>) => {
    onChange({ ...settings, ...patch });
  };

  const themes: { id: ThemeMode; label: string; icon: typeof Sun }[] = [
    { id: 'system', label: t.themeSystem, icon: Monitor },
    { id: 'light', label: t.themeLight, icon: Sun },
    { id: 'oled', label: t.themeOled, icon: Moon },
  ];

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/55 backdrop-blur-[2px]"
      onClick={onClose}
      role="dialog"
      aria-modal="true"
      aria-labelledby="settings-modal-title"
    >
      <div
        className="w-full max-w-lg max-h-[88vh] overflow-y-auto bg-white border border-[#E2E6EA] rounded-2xl p-5 sm:p-6 space-y-5 animate-sheet-up"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-start justify-between gap-4 pb-3 border-b border-[#EEF1F4]">
          <div>
            <h2 id="settings-modal-title" className="text-lg font-bold text-[#0F172A]">
              {t.settingsTitle}
            </h2>
            <p className="text-xs text-[#64748B] mt-0.5">{t.settingsSubtitle}</p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close settings"
            className="h-9 w-9 rounded-lg hover:bg-[#F1F5F9] flex items-center justify-center text-[#475569] shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Language Selector (22 Locales) */}
        <section className="space-y-2">
          <label
            htmlFor="settings-language-select"
            className="text-xs font-semibold text-[#334155] flex items-center gap-1.5"
          >
            <Globe className="w-3.5 h-3.5 text-[#0B4F9C]" />
            {t.languageLabel} (22)
          </label>
          <select
            id="settings-language-select"
            value={settings.locale}
            onChange={(e) => update({ locale: e.target.value as LocaleCode })}
            className="w-full h-11 px-3 rounded-lg border border-[#CBD5E1] bg-white text-sm text-[#0F172A] focus:outline-none focus:border-[#0B4F9C]"
          >
            {SUPPORTED_LOCALES.map((loc) => (
              <option key={loc.code} value={loc.code}>
                {loc.nativeName} — {loc.englishName} ({loc.code})
              </option>
            ))}
          </select>
          {isRtlLocale(settings.locale) && (
            <p className="text-xs text-[#0B4F9C] font-medium">{t.rtlNotice}</p>
          )}
        </section>

        {/* Theme Switcher: System / Light / Pure OLED Dark */}
        <section className="space-y-2">
          <div className="text-xs font-semibold text-[#334155] flex items-center gap-1.5">
            <Moon className="w-3.5 h-3.5 text-[#0B4F9C]" />
            {t.themeLabel}
          </div>
          <div className="grid grid-cols-3 gap-2 p-1 rounded-xl bg-[#EEF1F4]" role="radiogroup" aria-label={t.themeLabel}>
            {themes.map((item) => {
              const Icon = item.icon;
              const active = settings.themeMode === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  role="radio"
                  aria-checked={active}
                  onClick={() => update({ themeMode: item.id })}
                  className={`py-2.5 px-2 rounded-lg text-xs font-medium flex items-center justify-center gap-1.5 transition-colors whitespace-nowrap min-h-[40px] ${
                    active
                      ? 'bg-white text-[#0F172A] shadow-xs'
                      : 'text-[#475569] hover:text-[#0F172A]'
                  }`}
                >
                  <Icon className="w-3.5 h-3.5 shrink-0" />
                  <span>{item.label}</span>
                </button>
              );
            })}
          </div>
        </section>

        {/* Default Destination Alarm Threshold */}
        <section className="space-y-2">
          <div className="text-xs font-semibold text-[#334155] flex items-center gap-1.5">
            <Bell className="w-3.5 h-3.5 text-[#0B4F9C]" />
            {t.alarmDefaultLabel}
          </div>
          <div className="flex flex-wrap gap-2">
            {ALARM_PRESETS.map((preset) => {
              const selected =
                settings.defaultAlarmMode === preset.mode &&
                settings.defaultAlarmThreshold === preset.threshold;
              return (
                <button
                  key={`${preset.mode}-${preset.threshold}`}
                  type="button"
                  onClick={() =>
                    update({
                      defaultAlarmMode: preset.mode,
                      defaultAlarmThreshold: preset.threshold,
                    })
                  }
                  className={`px-3 py-2 rounded-lg text-xs font-medium border transition-colors min-h-[36px] ${
                    selected
                      ? 'bg-[#EBF2FA] border-[#0B4F9C] text-[#0B4F9C]'
                      : 'bg-white border-[#CBD5E1] text-[#475569] hover:text-[#0F172A]'
                  }`}
                >
                  {preset.threshold} {t[preset.labelKey]}
                </button>
              );
            })}
          </div>
        </section>

        {/* Opt-in Live Status Sharing Default */}
        <section className="flex items-start justify-between gap-4 pt-3 border-t border-[#EEF1F4]">
          <div className="min-w-0">
            <div className="text-xs font-semibold text-[#0F172A]">{t.shareDefaultLabel}</div>
            <p className="text-xs text-[#64748B] mt-0.5 leading-relaxed">{t.shareDefaultDesc}</p>
          </div>
          <button
            type="button"
            role="switch"
            aria-checked={settings.shareLiveStatusDefault}
            aria-label={t.shareDefaultLabel}
            onClick={() => update({ shareLiveStatusDefault: !settings.shareLiveStatusDefault })}
            className={`relative inline-flex h-6 w-11 shrink-0 rounded-full transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#0B4F9C] ${
              settings.shareLiveStatusDefault ? 'bg-[#0B4F9C]' : 'bg-[#CBD5E1]'
            }`}
          >
            <span
              className={`inline-block h-5 w-5 rounded-full bg-white shadow transform transition-transform mt-0.5 ${
                settings.shareLiveStatusDefault
                  ? isRtlLocale(settings.locale)
                    ? '-translate-x-5'
                    : 'translate-x-5'
                  : isRtlLocale(settings.locale)
                  ? '-translate-x-0.5'
                  : 'translate-x-0.5'
              }`}
            />
          </button>
        </section>

        {/* Local Data Controls */}
        <section className="space-y-2.5 pt-3 border-t border-[#EEF1F4]">
          <div className="text-xs font-semibold text-[#334155]">{t.dataControlsLabel}</div>
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            <button
              type="button"
              onClick={() => {
                onClearRecent();
                setRecentCleared(true);
                window.setTimeout(() => setRecentCleared(false), 2000);
              }}
              className="h-10 px-3 rounded-lg border border-[#CBD5E1] text-xs font-medium text-[#334155] hover:text-[#B91C1C] hover:border-[#B91C1C] flex items-center justify-center gap-1.5"
            >
              {recentCleared ? (
                <>
                  <Check className="w-3.5 h-3.5 text-[#15803D]" />
                  {t.clearedFeedback}
                </>
              ) : (
                <>
                  <Trash2 className="w-3.5 h-3.5" />
                  {t.clearRecentBtn}
                </>
              )}
            </button>
            <button
              type="button"
              onClick={() => {
                onClearPnrs();
                setPnrCleared(true);
                window.setTimeout(() => setPnrCleared(false), 2000);
              }}
              className="h-10 px-3 rounded-lg border border-[#CBD5E1] text-xs font-medium text-[#334155] hover:text-[#B91C1C] hover:border-[#B91C1C] flex items-center justify-center gap-1.5"
            >
              {pnrCleared ? (
                <>
                  <Check className="w-3.5 h-3.5 text-[#15803D]" />
                  {t.clearedFeedback}
                </>
              ) : (
                <>
                  <Trash2 className="w-3.5 h-3.5" />
                  {t.clearPnrBtn}
                </>
              )}
            </button>
          </div>
        </section>

        <div className="pt-2 flex justify-end">
          <button
            type="button"
            onClick={onClose}
            className="h-10 px-5 rounded-lg bg-[#0B4F9C] hover:bg-[#083D7A] text-white text-sm font-semibold"
          >
            {t.done}
          </button>
        </div>
      </div>
    </div>
  );
}
