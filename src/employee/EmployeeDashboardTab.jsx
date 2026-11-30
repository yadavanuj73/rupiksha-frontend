import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Activity,
  ArrowUpRight,
  Building2,
  CheckCircle2,
  Clock,
  Clock3,
  CreditCard,
  Eye,
  Filter,
  Landmark,
  Layers,
  Link2,
  Search,
  Send,
  ShieldCheck,
  Smartphone,
  Users,
  Wallet,
  X,
  XCircle,
  Zap,
} from 'lucide-react';
import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { employeePortalService } from '../services/employeeApiService';

const SERVICE_CARD_VISUALS = {
  AEPS: { label: 'AEPS Banking', icon: Landmark, accent: '#4f46e5', priority: true },
  PAYOUT: { label: 'Payout', icon: Send, accent: '#059669', priority: false },
  CMS: { label: 'CMS Collections', icon: Zap, accent: '#d97706', priority: false },
  DMT: { label: 'Money Transfer (DMT)', icon: Smartphone, accent: '#dc2626', priority: true },
  BHARAT_CONNECT: { label: 'Bharat Connect', icon: Link2, accent: '#0284c7', priority: false },
  OTHER: { label: 'Other Services', icon: Layers, accent: '#7c3aed', priority: false },
};

function fmtCount(n) {
  return new Intl.NumberFormat('en-IN').format(Number(n || 0));
}

function fmtCompactAmt(n) {
  const num = Number(n || 0);
  if (!Number.isFinite(num)) return '₹0';
  return `₹${new Intl.NumberFormat('en-IN', { maximumFractionDigits: 2 }).format(num)}`;
}

function fmtExactCur(n) {
  const num = Number(n || 0);
  if (!Number.isFinite(num)) return '₹0.00';
  return `₹${new Intl.NumberFormat('en-IN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(num)}`;
}

function LiveClockDisplay({ lastUpdated }) {
  const [now, setNow] = useState(() => new Date());

  useEffect(() => {
    const id = setInterval(() => setNow(new Date()), 1000);
    return () => clearInterval(id);
  }, []);

  const timeStr = useMemo(
    () =>
      now.toLocaleTimeString('en-IN', {
        timeZone: 'Asia/Kolkata',
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
        hour12: true,
      }),
    [now]
  );

  const dateStr = useMemo(
    () =>
      now.toLocaleDateString('en-IN', {
        timeZone: 'Asia/Kolkata',
        weekday: 'short',
        day: '2-digit',
        month: 'short',
        year: 'numeric',
      }),
    [now]
  );

  const updatedLabel = useMemo(() => {
    const src = lastUpdated ? new Date(lastUpdated) : now;
    if (Number.isNaN(src.getTime())) return timeStr;
    return src.toLocaleTimeString('en-IN', {
      timeZone: 'Asia/Kolkata',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hour12: true,
    });
  }, [lastUpdated, now, timeStr]);

  return (
    <div className="flex flex-wrap items-center gap-2 shrink-0">
      <div className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-emerald-50 border border-emerald-200/80 text-[11px] font-extrabold text-emerald-700">
        <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
        LIVE
        <span className="font-medium text-slate-500 ml-1">Updated {updatedLabel}</span>
      </div>
      <div className="bg-slate-50 border border-slate-200/90 rounded-xl px-3 py-1.5 text-right shrink-0">
        <div className="text-xs font-extrabold text-slate-900 font-mono tabular-nums leading-tight">
          {timeStr}
        </div>
        <div className="text-[10px] font-semibold text-slate-500 leading-tight">{dateStr}</div>
      </div>
    </div>
  );
}

function DashboardOverviewCard({ title, icon: Icon, accent, children, footer }) {
  return (
    <div
      className="bg-white rounded-2xl p-4 sm:p-5 border border-slate-200/90 shadow-sm hover:shadow-md hover:-translate-y-0.5 transition-all duration-200 flex flex-col justify-between min-w-0"
      style={{ borderTop: `3.5px solid ${accent}` }}
    >
      <div>
        <div className="flex items-center gap-2.5 mb-3">
          <div
            className="w-8 h-8 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: `${accent}15`, color: accent }}
          >
            <Icon className="w-4 h-4" strokeWidth={2.2} />
          </div>
          <h3 className="text-[13px] font-extrabold text-slate-900 leading-snug">{title}</h3>
        </div>
        <div className="divide-y divide-slate-100">{children}</div>
      </div>
      {footer && <div className="mt-3 pt-2.5 border-t border-slate-100">{footer}</div>}
    </div>
  );
}

function StatRow({ label, value, color = '#0f172a' }) {
  return (
    <div className="flex items-center justify-between gap-2 py-1.5 text-xs">
      <span className="text-slate-600 font-semibold truncate">{label}</span>
      <span className="font-extrabold tabular-nums shrink-0" style={{ color }}>
        {value}
      </span>
    </div>
  );
}

function RestrictedNotice({ text }) {
  return (
    <div className="py-4 px-3 rounded-xl bg-slate-50 border border-dashed border-slate-200 text-center">
      <ShieldCheck className="w-4 h-4 text-slate-400 mx-auto mb-1" />
      <p className="text-[11px] font-semibold text-slate-500">{text}</p>
    </div>
  );
}

function ServiceTransactionCard({ card, hasDateFilter }) {
  const cfg = SERVICE_CARD_VISUALS[card.serviceKey] || {
    label: card.label || card.serviceKey,
    icon: Layers,
    accent: '#6366f1',
    priority: false,
  };
  const Icon = cfg.icon;
  const commTodayLabel = card.chargesBased ? 'Today Charges' : 'Today Comm';
  const commMonthlyLabel = card.chargesBased ? 'Monthly Charges' : 'Monthly Comm';
  const amtAllowed = Boolean(card.hasAmountAccess);

  const tiles = [
    ['Today Txn', fmtCount(card.todayTxn)],
    ['Today Amt', amtAllowed ? fmtCompactAmt(card.todayAmt) : 'Restricted'],
    [commTodayLabel, amtAllowed ? fmtExactCur(card.todayCommOrCharge) : 'Restricted'],
    ['Monthly Txn', fmtCount(card.monthlyTxn)],
    ['Monthly Amt', amtAllowed ? fmtCompactAmt(card.monthlyAmt) : 'Restricted'],
    [commMonthlyLabel, amtAllowed ? fmtExactCur(card.monthlyCommOrCharge) : 'Restricted'],
  ];

  return (
    <div
      className="bg-white rounded-2xl p-4 sm:p-5 border border-slate-200/90 shadow-sm hover:shadow-md hover:-translate-y-0.5 transition-all duration-200 min-w-0"
      style={{ borderLeft: `4px solid ${cfg.accent}` }}
    >
      <div className="flex flex-wrap items-center justify-between gap-2 mb-3.5">
        <div className="flex items-center gap-2.5 min-w-0">
          <div
            className="w-8 h-8 rounded-xl flex items-center justify-center shrink-0"
            style={{ backgroundColor: `${cfg.accent}14`, color: cfg.accent }}
          >
            <Icon className="w-4 h-4" strokeWidth={2.2} />
          </div>
          <span className="text-sm font-extrabold text-slate-900 truncate">{card.label || cfg.label}</span>
        </div>

        <div className="flex flex-wrap items-center gap-1.5 shrink-0">
          {cfg.priority && (
            <span
              className="text-[10px] font-extrabold uppercase tracking-wide px-2 py-0.5 rounded-full"
              style={{
                backgroundColor: `${cfg.accent}14`,
                color: cfg.accent,
                border: `1px solid ${cfg.accent}30`,
              }}
            >
              ⚡ Priority
            </span>
          )}
          <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-slate-100 text-slate-600 tabular-nums">
            S:{card.successCount ?? 0} · P:{card.pendingCount ?? 0} · F:{card.failedCount ?? 0}
          </span>
        </div>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
        {tiles.map(([label, val]) => (
          <div
            key={label}
            className="rounded-xl px-2.5 py-2 text-center border min-w-0"
            style={{
              backgroundColor: `${cfg.accent}08`,
              borderColor: `${cfg.accent}1f`,
            }}
          >
            <div className="text-[10px] font-bold text-slate-500 truncate">{label}</div>
            <div
              className="text-xs sm:text-[13px] font-extrabold tabular-nums truncate mt-0.5"
              style={{ color: val === 'Restricted' ? '#94a3b8' : cfg.accent }}
            >
              {val}
            </div>
          </div>
        ))}
      </div>

      {hasDateFilter && (
        <div className="mt-3 pt-2 border-t border-slate-100 flex flex-wrap items-center justify-between gap-2 text-[11px] text-slate-600">
          <span className="font-semibold">
            Filtered Range: <strong className="text-slate-900">{fmtCount(card.totalCount)} txns</strong>
          </span>
          <span className="font-bold text-slate-800 tabular-nums">
            {amtAllowed ? `Vol: ${fmtExactCur(card.totalAmount)}` : 'Volume Restricted'}
          </span>
        </div>
      )}
    </div>
  );
}

function ScopedBeneficiariesModal({
  open,
  onClose,
  beneStats,
  formatDateTime,
}) {
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [items, setItems] = useState([]);
  const [statusFilter, setStatusFilter] = useState('ALL');
  const [search, setSearch] = useState('');

  const loadBeneficiaries = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const res = await employeePortalService.getDashboardBeneficiaries({ status: 'ALL' }, { force: true });
      setItems(Array.isArray(res) ? res : []);
    } catch (err) {
      setError(err?.message || 'Unable to load scoped payout beneficiaries.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (!open) return undefined;
    loadBeneficiaries();
    const onKey = (e) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, loadBeneficiaries, onClose]);

  const filteredItems = useMemo(() => {
    const q = search.trim().toLowerCase();
    return items.filter((b) => {
      if (statusFilter !== 'ALL' && String(b.status || '').toUpperCase() !== statusFilter) {
        return false;
      }
      if (!q) return true;
      return (
        String(b.beneficiaryName || '').toLowerCase().includes(q) ||
        String(b.bankName || '').toLowerCase().includes(q) ||
        String(b.ifsc || '').toLowerCase().includes(q) ||
        String(b.accountNumberMasked || '').toLowerCase().includes(q) ||
        String(b.userName || '').toLowerCase().includes(q) ||
        String(b.userPartyCode || '').toLowerCase().includes(q)
      );
    });
  }, [items, statusFilter, search]);

  if (!open) return null;

  const filterTabs = [
    { key: 'ALL', label: 'All', count: items.length || beneStats?.total || 0 },
    {
      key: 'PENDING',
      label: 'Pending Review',
      count: items.length
        ? items.filter((i) => i.status === 'PENDING').length
        : beneStats?.pending || 0,
    },
    {
      key: 'APPROVED',
      label: 'Approved',
      count: items.length
        ? items.filter((i) => i.status === 'APPROVED').length
        : beneStats?.approved || 0,
    },
    {
      key: 'REJECTED',
      label: 'Rejected',
      count: items.length
        ? items.filter((i) => i.status === 'REJECTED').length
        : beneStats?.rejected || 0,
    },
  ];

  return (
    <div
      className="fixed inset-0 z-50 bg-slate-900/55 backdrop-blur-sm p-3 sm:p-5 flex items-center justify-center"
      onClick={onClose}
    >
      <div
        className="bg-white border border-slate-200 rounded-2xl w-full max-w-4xl max-h-[88dvh] flex flex-col shadow-2xl overflow-hidden"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="px-4 sm:px-6 py-4 border-b border-slate-200 flex items-center justify-between gap-3 bg-slate-50/70">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-10 h-10 rounded-xl bg-emerald-100 text-emerald-700 flex items-center justify-center shrink-0">
              <Building2 className="w-5 h-5" />
            </div>
            <div className="min-w-0">
              <h3 className="text-base font-extrabold text-slate-900 truncate">
                Payout Bank Beneficiary Status
              </h3>
              <p className="text-xs text-slate-600 truncate">
                Read-only view of beneficiaries registered by partners in your authorized hierarchy
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-2 rounded-xl border border-slate-200 bg-white hover:bg-slate-100 text-slate-700 cursor-pointer shrink-0"
            aria-label="Close modal"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="px-4 sm:px-6 py-3 border-b border-slate-100 flex flex-col sm:flex-row sm:items-center justify-between gap-3 bg-white">
          <div className="flex flex-wrap gap-1.5">
            {filterTabs.map((tab) => (
              <button
                key={tab.key}
                type="button"
                onClick={() => setStatusFilter(tab.key)}
                className={`px-3 py-1.5 rounded-lg text-xs font-bold border transition cursor-pointer ${
                  statusFilter === tab.key
                    ? 'bg-slate-900 text-white border-slate-900'
                    : 'bg-slate-50 text-slate-700 border-slate-200 hover:bg-slate-100'
                }`}
              >
                {tab.label} ({tab.count})
              </button>
            ))}
          </div>

          <div className="relative w-full sm:w-64">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search beneficiary, IFSC, partner..."
              className="w-full pl-9 pr-3 py-1.5 rounded-xl border border-slate-300 text-xs bg-white text-slate-900"
            />
          </div>
        </div>

        <div className="flex-1 overflow-y-auto p-4 sm:p-6">
          {loading ? (
            <div className="py-12 text-center text-sm text-slate-500">
              Loading scoped beneficiary records...
            </div>
          ) : error ? (
            <div className="p-4 rounded-xl bg-rose-50 border border-rose-200 text-sm text-rose-800">
              {error}
            </div>
          ) : filteredItems.length === 0 ? (
            <div className="py-12 text-center text-sm text-slate-500 border border-dashed border-slate-200 rounded-xl bg-slate-50/40">
              <Building2 className="w-8 h-8 text-slate-400 mx-auto mb-2" />
              <p className="font-bold text-slate-700">No Beneficiary Records Found</p>
              <p className="text-xs text-slate-500 mt-0.5">
                No scoped bank beneficiaries match the current filter.
              </p>
            </div>
          ) : (
            <div className="space-y-3">
              {filteredItems.map((b) => {
                const st = String(b.status || 'PENDING').toUpperCase();
                const badgeCls =
                  st === 'APPROVED'
                    ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                    : st === 'REJECTED'
                    ? 'bg-rose-50 text-rose-700 border-rose-200'
                    : 'bg-amber-50 text-amber-700 border-amber-200';
                return (
                  <div
                    key={b.id}
                    className="rounded-xl border border-slate-200 p-3.5 sm:p-4 bg-slate-50/40 hover:bg-white transition"
                  >
                    <div className="flex flex-wrap items-start justify-between gap-2 mb-2.5">
                      <div className="min-w-0">
                        <div className="text-sm font-extrabold text-slate-900">
                          {b.beneficiaryName}
                        </div>
                        <div className="text-xs text-slate-600 mt-0.5">
                          Partner: <strong className="text-slate-800">{b.userName}</strong>
                          {b.userPartyCode ? ` (${b.userPartyCode})` : ''} · {b.userRole}
                          {b.userState ? ` · ${[b.userCity, b.userState].filter(Boolean).join(', ')}` : ''}
                        </div>
                      </div>
                      <span
                        className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-bold border ${badgeCls}`}
                      >
                        {st}
                      </span>
                    </div>

                    <div className="grid grid-cols-2 sm:grid-cols-4 gap-2 text-xs">
                      <div className="bg-white border border-slate-200/80 rounded-lg px-2.5 py-1.5">
                        <div className="text-[10px] font-bold uppercase text-slate-400">Account No</div>
                        <div className="font-mono font-bold text-slate-900">{b.accountNumberMasked || '—'}</div>
                      </div>
                      <div className="bg-white border border-slate-200/80 rounded-lg px-2.5 py-1.5">
                        <div className="text-[10px] font-bold uppercase text-slate-400">IFSC Code</div>
                        <div className="font-mono font-bold text-slate-900">{b.ifsc || '—'}</div>
                      </div>
                      <div className="bg-white border border-slate-200/80 rounded-lg px-2.5 py-1.5">
                        <div className="text-[10px] font-bold uppercase text-slate-400">Bank</div>
                        <div className="font-bold text-slate-900 truncate">{b.bankName || '—'}</div>
                      </div>
                      <div className="bg-white border border-slate-200/80 rounded-lg px-2.5 py-1.5">
                        <div className="text-[10px] font-bold uppercase text-slate-400">Added</div>
                        <div className="font-semibold text-slate-700">{formatDateTime(b.createdAt)}</div>
                      </div>
                    </div>

                    {b.rejectionReason && (
                      <div className="mt-2 px-3 py-1.5 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-800">
                        Rejection Reason: {b.rejectionReason}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}
        </div>

        <div className="px-4 sm:px-6 py-2.5 border-t border-slate-200 bg-slate-50 text-[11px] font-semibold text-slate-500 flex items-center justify-between gap-2">
          <span>Bank approvals are managed exclusively by Rupiksha Administration.</span>
          <span>Account numbers are masked for security.</span>
        </div>
      </div>
    </div>
  );
}

export default function EmployeeDashboardTab({
  dashboard,
  designationLabel,
  territoryText,
  permissionsSet,
  loadingTab,
  fromDate,
  toDate,
  onClearDates,
  onNavigateTab,
  onOpenTxDetail,
  formatCurrency,
  formatDateTime,
  TransactionTable,
  StatusBadge,
  EmptyState,
}) {
  const [showBeneModal, setShowBeneModal] = useState(false);

  const networkStats = dashboard?.networkStats;
  const beneStats = dashboard?.beneficiaryStats;
  const kycStats = dashboard?.kycStats;
  const walletOverview = dashboard?.walletOverview;
  const serviceCards = Array.isArray(dashboard?.serviceCards) ? dashboard.serviceCards : [];
  const allowedServiceCards = useMemo(
    () => serviceCards.filter((c) => c?.allowed),
    [serviceCards]
  );

  const hasDateFilter = Boolean(fromDate || toDate);
  const canViewAmounts =
    permissionsSet.has('VIEW_SALES_METRICS') || permissionsSet.has('VIEW_TRANSACTION_METRICS');
  const hasKycPermission =
    permissionsSet.has('VIEW_USER_KYC_STATUS') && Boolean(kycStats?.hasAccess);
  const payoutAllowed = allowedServiceCards.some((c) => c.serviceKey === 'PAYOUT');
  const commServiceAllowed = allowedServiceCards.some((c) => !c.chargesBased);

  if (loadingTab && !dashboard) {
    return (
      <div className="space-y-5 animate-pulse">
        <div className="h-20 bg-white border border-slate-200 rounded-2xl" />
        <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
          {[1, 2, 3, 4].map((i) => (
            <div key={i} className="h-44 bg-white border border-slate-200 rounded-2xl" />
          ))}
        </div>
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          {[1, 2, 3, 4, 5, 6].map((i) => (
            <div key={i} className="h-48 bg-white border border-slate-200 rounded-2xl" />
          ))}
        </div>
      </div>
    );
  }

  return (
    <div className="space-y-5 min-w-0">
      {/* Live Operations Control Header Strip */}
      <div className="bg-gradient-to-r from-white via-slate-50/70 to-indigo-50/50 border border-slate-200 rounded-2xl shadow-sm px-4 py-3.5 flex flex-col 2xl:flex-row 2xl:items-center justify-between gap-3.5 min-w-0">
        <div className="flex flex-wrap items-center gap-3 min-w-0">
          <div className="w-10 h-10 rounded-xl bg-gradient-to-br from-blue-600 to-indigo-600 text-white flex items-center justify-center shadow-sm shadow-indigo-500/20 shrink-0">
            <Landmark className="w-5 h-5" />
          </div>
          <div className="min-w-0">
            <div className="text-xs sm:text-[13px] font-black tracking-wide text-slate-900 uppercase truncate">
              Rupiksha Employee Operations
            </div>
            <div className="text-[11px] font-semibold text-slate-500 truncate">
              {designationLabel}
              {territoryText ? ` · ${territoryText}` : ''} · Live Hierarchy Control
            </div>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between 2xl:justify-end gap-2.5 min-w-0">
          <div className="flex flex-wrap items-center gap-2 min-w-0">
            {networkStats?.hasAccess && (
              <div className="rounded-xl px-3 py-1.5 border border-emerald-200/80 bg-emerald-50/80 min-w-0">
                <div className="text-[9.5px] font-extrabold uppercase tracking-wider text-slate-500">
                  Scoped Network
                </div>
                <div className="text-xs font-extrabold text-emerald-700 tabular-nums">
                  {fmtCount(networkStats.totalRegistered)} ({fmtCount(networkStats.activeApproved)} Approved)
                </div>
              </div>
            )}

            {canViewAmounts && payoutAllowed && (
              <div className="rounded-xl px-3 py-1.5 border border-orange-200/80 bg-orange-50/80">
                <div className="text-[9.5px] font-extrabold uppercase tracking-wider text-slate-500">
                  Charges
                </div>
                <div className="text-xs font-extrabold text-orange-600 tabular-nums">
                  {fmtExactCur(dashboard?.todayCharges ?? 0)}
                </div>
              </div>
            )}

            {canViewAmounts && commServiceAllowed && (
              <div className="rounded-xl px-3 py-1.5 border border-emerald-200/80 bg-emerald-50/80">
                <div className="text-[9.5px] font-extrabold uppercase tracking-wider text-slate-500">
                  Commission
                </div>
                <div className="text-xs font-extrabold text-emerald-600 tabular-nums">
                  {fmtExactCur(dashboard?.todayCommission ?? 0)}
                </div>
              </div>
            )}

            {walletOverview?.hasAccess && (
              <div className="rounded-xl px-3 py-1.5 border border-indigo-200/80 bg-indigo-50/80">
                <div className="text-[9.5px] font-extrabold uppercase tracking-wider text-slate-500">
                  Wallet Balance
                </div>
                <div className="text-xs font-extrabold text-indigo-700 tabular-nums">
                  {formatCurrency(walletOverview.totalNetworkFloat ?? 0)}
                </div>
              </div>
            )}
          </div>

          <LiveClockDisplay lastUpdated={dashboard?.serverTimestamp} />
        </div>
      </div>

      {/* Active Date Filter Indicator */}
      {hasDateFilter && (
        <div className="bg-indigo-50/80 border border-indigo-200 rounded-xl px-4 py-2.5 flex flex-wrap items-center justify-between gap-2 text-xs">
          <div className="flex items-center gap-2 text-indigo-900 font-semibold">
            <Filter className="w-3.5 h-3.5 text-indigo-600 shrink-0" />
            <span>
              Filtered Date Window: <strong>{fromDate || 'Beginning'}</strong> to{' '}
              <strong>{toDate || 'Today'}</strong> · Charts, ledger, and range totals reflect this selection; service cards also retain live IST Today &amp; Month figures.
            </span>
          </div>
          <button
            type="button"
            onClick={onClearDates}
            className="px-2.5 py-1 rounded-lg bg-white border border-indigo-200 text-indigo-700 font-bold hover:bg-indigo-100 cursor-pointer shrink-0"
          >
            Reset Dates
          </button>
        </div>
      )}

      {/* Row 1: 4 Overview KPI Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4">
        {/* Card 1: User Network */}
        <DashboardOverviewCard
          title="User Network"
          icon={Users}
          accent="#06b6d4"
          footer={
            networkStats?.hasAccess ? (
              <div className="flex flex-wrap items-center justify-between gap-1 text-[11px] font-semibold text-slate-500">
                <span>
                  Mix R/D/SD:{' '}
                  <strong className="text-slate-800">
                    {dashboard?.totalRetailers ?? 0}/{dashboard?.totalDistributors ?? 0}/
                    {dashboard?.totalSuperDistributors ?? 0}
                  </strong>
                </span>
                <span>
                  Direct: <strong className="text-slate-800">{dashboard?.directUsersOnboarded ?? 0}</strong>
                  {' · '}
                  Team: <strong className="text-slate-800">{dashboard?.totalSubordinateEmployees ?? 0}</strong>
                </span>
              </div>
            ) : null
          }
        >
          {networkStats?.hasAccess ? (
            <>
              <StatRow label="Total Registered" value={fmtCount(networkStats.totalRegistered)} color="#0f172a" />
              <StatRow label="Active / Approved" value={fmtCount(networkStats.activeApproved)} color="#059669" />
              <StatRow label="Inactive / Pending" value={fmtCount(networkStats.inactivePending)} color="#dc2626" />
            </>
          ) : (
            <RestrictedNotice text="Requires User Statistics permission." />
          )}
        </DashboardOverviewCard>

        {/* Card 2: Payout Bank Beneficiary Status */}
        <DashboardOverviewCard
          title="Payout Bank Beneficiary Status"
          icon={CreditCard}
          accent="#059669"
          footer={
            beneStats?.hasAccess ? (
              beneStats?.canViewDetails ? (
                <div className="flex justify-center">
                  <button
                    type="button"
                    onClick={() => setShowBeneModal(true)}
                    className="inline-flex items-center gap-1.5 px-3.5 py-1 rounded-lg bg-emerald-50 hover:bg-emerald-100 border border-emerald-200 text-emerald-700 text-[11px] font-extrabold transition cursor-pointer"
                  >
                    View Details →
                  </button>
                </div>
              ) : (
                <div className="text-center text-[11px] font-semibold text-slate-400">
                  Details require View User Details permission
                </div>
              )
            ) : null
          }
        >
          {beneStats?.hasAccess ? (
            <>
              <StatRow label="Approved" value={fmtCount(beneStats.approved)} color="#059669" />
              <StatRow label="Pending Review" value={fmtCount(beneStats.pending)} color="#d97706" />
              <StatRow label="Rejected" value={fmtCount(beneStats.rejected)} color="#dc2626" />
            </>
          ) : (
            <RestrictedNotice text="Requires User or Payout View permission." />
          )}
        </DashboardOverviewCard>

        {/* Card 3: Profile KYC */}
        <DashboardOverviewCard title="Profile KYC" icon={ShieldCheck} accent="#6366f1">
          {hasKycPermission ? (
            <>
              <StatRow label="KYC Done" value={fmtCount(kycStats.done)} color="#10b981" />
              <StatRow label="KYC Not Done" value={fmtCount(kycStats.notDone)} color="#dc2626" />
              <StatRow label="KYC Pending" value={fmtCount(kycStats.pending)} color="#d97706" />
            </>
          ) : (
            <RestrictedNotice text="Requires View User KYC Status permission." />
          )}
        </DashboardOverviewCard>

        {/* Card 4: Wallet Overview */}
        <DashboardOverviewCard title="Wallet Overview" icon={Wallet} accent="#f59e0b">
          {walletOverview?.hasAccess ? (
            <>
              <StatRow
                label="Total Network Float"
                value={formatCurrency(walletOverview.totalNetworkFloat ?? 0)}
                color="#d97706"
              />
              <StatRow label="Fund Requests" value={fmtCount(walletOverview.fundRequests)} color="#6366f1" />
              <StatRow
                label="Locked Amount"
                value={formatCurrency(walletOverview.lockedAmount ?? 0)}
                color="#64748b"
              />
            </>
          ) : (
            <RestrictedNotice text="Requires User or Wallet permission." />
          )}
        </DashboardOverviewCard>
      </div>

      {/* Row 2: 6 Service Transaction Cards */}
      <div>
        <div className="flex flex-wrap items-center justify-between gap-2 mb-3">
          <div className="flex items-center gap-2">
            <h2 className="text-sm font-extrabold text-slate-900">Service-Wise Operations</h2>
            <span className="text-[11px] font-semibold text-slate-500">
              Live IST Today &amp; Monthly metrics strictly within your authorized scope
            </span>
          </div>
          {loadingTab && (
            <span className="text-[11px] font-bold text-indigo-600">Refreshing metrics...</span>
          )}
        </div>

        {allowedServiceCards.length > 0 ? (
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
            {allowedServiceCards.map((card) => (
              <ServiceTransactionCard
                key={card.serviceKey}
                card={card}
                hasDateFilter={hasDateFilter}
              />
            ))}
          </div>
        ) : (
          <div className="bg-white border border-dashed border-slate-200 rounded-2xl p-6 text-center text-sm text-slate-500">
            Service transaction cards are hidden because no transaction or sales metrics permissions are assigned to your account.
          </div>
        )}
      </div>

      {/* Row 3: Scoped Transaction Summary Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-3.5">
        <div className="bg-white border border-slate-200 rounded-2xl p-4 min-w-0">
          <div className="text-[11px] font-bold uppercase tracking-wider text-slate-500">
            Total Scoped Transactions
          </div>
          <div className="text-xl font-extrabold text-slate-900 mt-1 tabular-nums">
            {fmtCount(dashboard?.totalTransactions ?? 0)}
          </div>
          <div className="text-xs text-slate-500 mt-0.5">All permitted categories in scope</div>
        </div>

        <div className="bg-white border border-slate-200 rounded-2xl p-4 min-w-0">
          <div className="text-[11px] font-bold uppercase tracking-wider text-slate-500">
            Successful Transactions
          </div>
          <div className="text-xl font-extrabold text-emerald-700 mt-1 tabular-nums">
            {fmtCount(dashboard?.successTransactions ?? 0)}
          </div>
          <div className="text-xs text-slate-500 mt-0.5">Verified completed count</div>
        </div>

        <div className="bg-white border border-slate-200 rounded-2xl p-4 min-w-0">
          <div className="text-[11px] font-bold uppercase tracking-wider text-slate-500">
            Pending / Failed Split
          </div>
          <div className="text-xl font-extrabold text-slate-900 mt-1 tabular-nums">
            <span className="text-amber-600">{fmtCount(dashboard?.pendingTransactions ?? 0)}</span>
            {' / '}
            <span className="text-rose-600">{fmtCount(dashboard?.failedTransactions ?? 0)}</span>
          </div>
          <div className="text-xs text-slate-500 mt-0.5">In-progress vs failed/reversed</div>
        </div>

        <div className="bg-white border border-slate-200 rounded-2xl p-4 min-w-0">
          <div className="text-[11px] font-bold uppercase tracking-wider text-slate-500">
            Total Transaction Volume
          </div>
          <div className="text-xl font-extrabold text-indigo-700 mt-1 tabular-nums break-words">
            {canViewAmounts ? formatCurrency(dashboard?.totalVolume ?? 0) : 'Restricted'}
          </div>
          <div className="text-xs text-slate-500 mt-0.5">Calculated from live database records</div>
        </div>
      </div>

      {/* Row 4: Preserved Charts */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <div className="bg-white border border-slate-200 rounded-2xl p-4 sm:p-5 min-w-0 overflow-hidden shadow-sm">
          <h3 className="text-sm font-extrabold text-slate-900 mb-4">Service-Wise Volume &amp; Counts</h3>
          {dashboard?.serviceBreakdown?.length > 0 ? (
            <div className="h-64 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={dashboard.serviceBreakdown}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="service" tick={{ fontSize: 12, fill: '#334155' }} />
                  <YAxis tick={{ fontSize: 12, fill: '#334155' }} />
                  <Tooltip />
                  <Bar dataKey="totalCount" name="Total Txns" fill="#4f46e5" radius={[6, 6, 0, 0]} />
                  <Bar dataKey="successCount" name="Success" fill="#10b981" radius={[6, 6, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          ) : (
            <EmptyState message="No service transactions recorded in your assigned scope yet." />
          )}
        </div>

        <div className="bg-white border border-slate-200 rounded-2xl p-4 sm:p-5 min-w-0 overflow-hidden shadow-sm">
          <h3 className="text-sm font-extrabold text-slate-900 mb-4">Date-Wise Performance Trend</h3>
          {dashboard?.dailyTrend?.length > 0 ? (
            <div className="h-64 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <AreaChart data={dashboard.dailyTrend}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="date" tick={{ fontSize: 11, fill: '#334155' }} />
                  <YAxis tick={{ fontSize: 11, fill: '#334155' }} />
                  <Tooltip />
                  <Area
                    type="monotone"
                    dataKey="totalVolume"
                    name="Volume (INR)"
                    stroke="#4f46e5"
                    fill="#eef2ff"
                    strokeWidth={2}
                  />
                </AreaChart>
              </ResponsiveContainer>
            </div>
          ) : (
            <EmptyState message="No daily performance data available yet." />
          )}
        </div>
      </div>

      {/* Row 5: Live Activity Feed & Recent Scoped Transactions (VIEW_TRANSACTIONS) */}
      {permissionsSet.has('VIEW_TRANSACTIONS') && (
        <div className="space-y-5 min-w-0">
          {/* Distributor-style Live Activity Feed Strip */}
          <div className="bg-white border border-slate-200 rounded-2xl p-4 sm:p-5 shadow-sm min-w-0">
            <div className="flex flex-wrap items-center justify-between gap-2 mb-3.5">
              <div className="flex items-center gap-2">
                <Activity className="w-4 h-4 text-indigo-600" />
                <h3 className="text-sm font-extrabold text-slate-900">Live Hierarchy Activity Feed</h3>
              </div>
              <span className="text-[11px] font-semibold text-slate-500">
                Latest {dashboard?.recentTransactions?.length || 0} scoped operations
              </span>
            </div>

            {dashboard?.recentTransactions?.length > 0 ? (
              <div className="flex gap-3 overflow-x-auto pb-2">
                {dashboard.recentTransactions.slice(0, 12).map((tx) => {
                  const st = String(tx.status || 'PENDING').toUpperCase();
                  const StatusIcon =
                    st === 'SUCCESS' ? CheckCircle2 : st === 'FAILED' ? XCircle : Clock3;
                  const statusColor =
                    st === 'SUCCESS'
                      ? 'text-emerald-600 bg-emerald-50 border-emerald-200'
                      : st === 'FAILED'
                      ? 'text-rose-600 bg-rose-50 border-rose-200'
                      : 'text-amber-600 bg-amber-50 border-amber-200';
                  return (
                    <div
                      key={`feed-${tx.category}-${tx.id}`}
                      onClick={() => permissionsSet.has('VIEW_TRANSACTION_DETAILS') && onOpenTxDetail(tx.id)}
                      className={`min-w-[245px] max-w-[270px] shrink-0 rounded-xl border border-slate-200/90 bg-slate-50/70 hover:bg-white hover:shadow-sm p-3 transition ${
                        permissionsSet.has('VIEW_TRANSACTION_DETAILS') ? 'cursor-pointer' : ''
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2 mb-1.5">
                        <span className="text-[11px] font-extrabold text-indigo-700 truncate">
                          {tx.serviceType || tx.category}
                        </span>
                        <span
                          className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-bold border shrink-0 ${statusColor}`}
                        >
                          <StatusIcon className="w-3 h-3" />
                          {st}
                        </span>
                      </div>
                      <div className="text-sm font-extrabold text-slate-900 tabular-nums">
                        {formatCurrency(tx.amount)}
                      </div>
                      <div className="text-[11px] font-semibold text-slate-700 truncate mt-1">
                        {tx.userName} {tx.userPartyCode ? `(${tx.userPartyCode})` : ''}
                      </div>
                      <div className="text-[10px] text-slate-500 truncate mt-0.5">
                        {formatDateTime(tx.createdAt)}
                      </div>
                    </div>
                  );
                })}
              </div>
            ) : (
              <div className="py-6 text-center text-xs text-slate-500 border border-dashed border-slate-200 rounded-xl bg-slate-50/40">
                <Clock className="w-5 h-5 text-slate-400 mx-auto mb-1" />
                No live transactions recorded in your assigned scope yet.
              </div>
            )}
          </div>

          {/* Full Recent Scoped Transactions Table */}
          <div className="bg-white border border-slate-200 rounded-2xl p-4 sm:p-5 shadow-sm min-w-0">
            <div className="flex items-center justify-between gap-2 mb-3">
              <h3 className="text-sm font-extrabold text-slate-900">Recent Scoped Transactions</h3>
              <button
                type="button"
                onClick={() => onNavigateTab('transactions')}
                className="inline-flex items-center gap-1 text-xs font-bold text-indigo-600 hover:underline cursor-pointer"
              >
                View Full Ledger <ArrowUpRight className="w-3.5 h-3.5" />
              </button>
            </div>
            {dashboard?.recentTransactions?.length > 0 ? (
              <TransactionTable
                rows={dashboard.recentTransactions}
                canViewDetails={permissionsSet.has('VIEW_TRANSACTION_DETAILS')}
                onSelect={onOpenTxDetail}
              />
            ) : (
              <EmptyState message="No recent transactions found in your scope." />
            )}
          </div>
        </div>
      )}

      {/* Read-Only Payout Bank Beneficiary Modal */}
      <ScopedBeneficiariesModal
        open={showBeneModal}
        onClose={() => setShowBeneModal(false)}
        beneStats={beneStats}
        formatDateTime={formatDateTime}
      />
    </div>
  );
}
