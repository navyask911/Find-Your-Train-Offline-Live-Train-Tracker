import { ShieldCheck, X } from 'lucide-react';
import { PERMISSIONS_COMPLIANCE } from '../data/railwayData';
import { TranslationStrings, getTranslations } from '../i18n/translations';

interface AboutModalProps {
  open: boolean;
  t?: TranslationStrings;
  onClose: () => void;
}

export function AboutModal({ open, t = getTranslations('en-US'), onClose }: AboutModalProps) {
  if (!open) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/45 backdrop-blur-[2px]"
      onClick={onClose}
      role="dialog"
      aria-modal="true"
      aria-labelledby="about-modal-title"
    >
      <div
        className="w-full max-w-2xl max-h-[88vh] overflow-y-auto bg-white rounded-2xl border border-[#E2E6EA] p-6 space-y-6 animate-sheet-up"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-start justify-between gap-4 pb-4 border-b border-[#EEF1F4]">
          <div>
            <h2 id="about-modal-title" className="text-xl font-bold text-[#0F172A]">
              {t.about} {t.appName} — Privacy &amp; Compliance
            </h2>
            <p className="text-sm text-[#475569] mt-1">
              {t.disclaimer}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close about dialog"
            className="h-9 w-9 rounded-lg hover:bg-[#F1F5F9] flex items-center justify-center text-[#475569] shrink-0"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Data Safety & Privacy Guarantee */}
        <section className="space-y-2">
          <h3 className="text-sm font-semibold text-[#0F172A] flex items-center gap-1.5">
            <ShieldCheck className="w-4 h-4 text-[#15803D]" />
            Data Safety & Privacy Commitments
          </h3>
          <p className="text-sm text-[#475569] leading-relaxed">
            Your saved PNRs (<code className="font-mono text-xs">saved_pnrs</code>) are declared as <strong>not collected</strong>. They remain 100% on-device, never uploaded to any server, and never logged to analytics. No IRCTC/NTES scraping or captcha automation is performed.
          </p>
        </section>

        {/* Permissions Table */}
        <section className="space-y-2.5">
          <h3 className="text-sm font-semibold text-[#0F172A]">Required Android Permissions</h3>
          <div className="border border-[#E2E6EA] rounded-xl overflow-hidden overflow-x-auto">
            <table className="w-full text-xs text-left">
              <thead className="bg-[#F6F7F8] text-[#64748B]">
                <tr>
                  <th className="py-2 px-3 font-medium">Permission</th>
                  <th className="py-2 px-3 font-medium">Purpose</th>
                  <th className="py-2 px-3 font-medium">Compliance Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#EEF1F4]">
                {PERMISSIONS_COMPLIANCE.map((row) => (
                  <tr key={row.permission}>
                    <td className="py-2.5 px-3 font-mono text-[#0F172A] whitespace-nowrap">{row.permission}</td>
                    <td className="py-2.5 px-3 text-[#475569]">{row.purpose}</td>
                    <td className="py-2.5 px-3 text-[#475569]">{row.action}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        {/* Open Data Attribution */}
        <section className="space-y-2">
          <h3 className="text-sm font-semibold text-[#0F172A]">Open Data Attribution</h3>
          <p className="text-sm text-[#475569] leading-relaxed">
            Cell-tower corridor indexing is derived from <strong>OpenCelliD</strong> (licensed under <strong>CC BY-SA 4.0</strong>). Railway track polylines, stations, and platform tags originate from <strong>OpenStreetMap</strong> contributors and the <strong>Humanitarian OpenStreetMap Team (HOT)</strong> via HDX (ODbL).
          </p>
        </section>

        {/* Monetization Overview */}
        <section className="p-4 rounded-xl bg-[#F6F7F8] border border-[#E2E6EA] grid grid-cols-1 sm:grid-cols-2 gap-4 text-xs">
          <div>
            <div className="font-semibold text-[#0F172A] mb-1">Free Tier</div>
            <p className="text-[#475569] leading-relaxed">
              Full offline search, Cell-ID live tracking, 1 active destination alarm, local PNR autofill, and non-intrusive banners (never during alarms).
            </p>
          </div>
          <div>
            <div className="font-semibold text-[#0F172A] mb-1">Pro / Ad-Free Pass (₹99–₹299/yr)</div>
            <p className="text-[#475569] leading-relaxed">
              Removes ads, unlocks multiple simultaneous destination alarms, and provides priority offline DB update mirrors.
            </p>
          </div>
        </section>
      </div>
    </div>
  );
}
