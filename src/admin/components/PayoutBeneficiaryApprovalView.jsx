import React, { useState, useEffect, useCallback, useMemo } from 'react';
import { payoutService } from '../../services/apiService';
import {
    CheckCircle2, XCircle, Clock, Search, RefreshCw, AlertTriangle,
    X, Building2, Check, Copy
} from 'lucide-react';

/**
 * Shared Payout Bank Beneficiary Approval management view.
 * Reused by both the Admin sidebar section (variant="page") and the
 * LiveDashboard KPI modal (variant="modal") so approval logic stays unified.
 */
export default function PayoutBeneficiaryApprovalView({
    variant = 'page',
    onClose = null,
    onStatsChange = null,
}) {
    const [beneStats, setBeneStats] = useState({ pending: 0, approved: 0, rejected: 0, total: 0 });
    const [beneList, setBeneList] = useState([]);
    const [beneLoading, setBeneLoading] = useState(false);
    const [beneFilter, setBeneFilter] = useState('ALL');
    const [beneSearch, setBeneSearch] = useState('');
    const [rejectTargetBene, setRejectTargetBene] = useState(null);
    const [rejectReason, setRejectReason] = useState('');
    const [actionLoadingId, setActionLoadingId] = useState(null);
    const [copiedField, setCopiedField] = useState('');

    const fetchBeneData = useCallback(async () => {
        setBeneLoading(true);
        try {
            const [stats, list] = await Promise.all([
                payoutService.getAdminBeneficiaryStats().catch(() => null),
                payoutService.getAdminBeneficiaries().catch(() => null),
            ]);
            if (stats) {
                setBeneStats(stats);
                onStatsChange?.(stats);
            }
            if (Array.isArray(list)) {
                setBeneList(list);
            }
        } catch (e) {
            console.warn('Failed to load admin beneficiary data', e);
        } finally {
            setBeneLoading(false);
        }
    }, [onStatsChange]);

    useEffect(() => {
        fetchBeneData();
    }, [fetchBeneData]);

    const handleApproveBene = async (id) => {
        setActionLoadingId(id);
        try {
            await payoutService.adminApproveBeneficiary(id);
            await fetchBeneData();
        } catch (err) {
            alert(err?.message || 'Failed to approve beneficiary');
        } finally {
            setActionLoadingId(null);
        }
    };

    const handleRejectBene = async (e) => {
        if (e) e.preventDefault();
        if (!rejectTargetBene) return;
        setActionLoadingId(rejectTargetBene.id);
        try {
            await payoutService.adminRejectBeneficiary(rejectTargetBene.id, rejectReason);
            setRejectTargetBene(null);
            setRejectReason('');
            await fetchBeneData();
        } catch (err) {
            alert(err?.message || 'Failed to reject beneficiary');
        } finally {
            setActionLoadingId(null);
        }
    };

    const handleCopy = (text, key) => {
        if (!text) return;
        navigator.clipboard.writeText(text);
        setCopiedField(key);
        setTimeout(() => setCopiedField(''), 1500);
    };

    const filteredBeneList = useMemo(() => {
        let list = beneList;
        if (beneFilter !== 'ALL') {
            list = list.filter(b => b.status === beneFilter);
        }
        if (beneSearch.trim()) {
            const q = beneSearch.toLowerCase();
            list = list.filter(b =>
                (b.userPartyCode && b.userPartyCode.toLowerCase().includes(q)) ||
                (b.userFullName && b.userFullName.toLowerCase().includes(q)) ||
                (b.userEmail && b.userEmail.toLowerCase().includes(q)) ||
                (b.userMobile && b.userMobile.includes(q)) ||
                (b.beneficiaryName && b.beneficiaryName.toLowerCase().includes(q)) ||
                (b.accountNumber && b.accountNumber.includes(q)) ||
                (b.ifsc && b.ifsc.toLowerCase().includes(q)) ||
                (b.bankName && b.bankName.toLowerCase().includes(q))
            );
        }
        return list;
    }, [beneList, beneFilter, beneSearch]);

    const isModal = variant === 'modal';

    const content = (
        <div
            className={
                isModal
                    ? 'bg-white rounded-3xl border border-slate-300 shadow-2xl w-full max-w-[960px] max-h-[92dvh] my-auto flex flex-col overflow-hidden'
                    : 'bg-white rounded-3xl border border-slate-200/80 shadow-sm w-full flex flex-col overflow-hidden'
            }
        >
            {/* Header */}
            <div className="px-4 sm:px-6 py-4 bg-slate-50 border-b border-slate-200 flex items-center justify-between flex-wrap gap-3">
                <div className="flex items-center gap-2.5 min-w-0">
                    <div className="w-9 h-9 rounded-xl bg-emerald-50 border border-emerald-200 text-emerald-600 flex items-center justify-center shrink-0">
                        <Building2 size={19} />
                    </div>
                    <div className="min-w-0">
                        <h3 className="text-sm sm:text-base font-black text-slate-900 leading-tight">
                            Payout Bank Beneficiary Approvals
                        </h3>
                        <p className="text-[11px] text-slate-500 font-semibold">
                            Review and approve retailer bank beneficiaries for instant payouts
                        </p>
                    </div>
                </div>

                <div className="flex items-center gap-2 shrink-0">
                    <button
                        type="button"
                        onClick={fetchBeneData}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white border border-slate-300 text-[11px] font-extrabold text-slate-700 hover:bg-slate-50 cursor-pointer transition-colors"
                    >
                        <RefreshCw size={13} className={beneLoading ? 'animate-spin' : ''} />
                        Refresh
                    </button>
                    {isModal && onClose && (
                        <button
                            type="button"
                            onClick={() => {
                                setRejectTargetBene(null);
                                onClose();
                            }}
                            aria-label="Close approvals modal"
                            className="bg-slate-100 hover:bg-slate-200 rounded-full w-8 h-8 flex items-center justify-center cursor-pointer text-slate-500 transition-colors"
                        >
                            <X size={18} />
                        </button>
                    )}
                </div>
            </div>

            {/* Filter Tabs & Search Bar */}
            <div className="px-4 sm:px-6 py-3 border-b border-slate-100 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                <div className="flex items-center gap-1.5 flex-wrap">
                    {[
                        { key: 'ALL', label: 'All', count: beneList.length, color: '#6366f1' },
                        { key: 'PENDING', label: 'Pending Review', count: beneStats.pending, color: '#f59e0b' },
                        { key: 'APPROVED', label: 'Approved', count: beneStats.approved, color: '#10b981' },
                        { key: 'REJECTED', label: 'Rejected', count: beneStats.rejected, color: '#ef4444' },
                    ].map(tab => (
                        <button
                            key={tab.key}
                            type="button"
                            onClick={() => setBeneFilter(tab.key)}
                            style={{
                                border: beneFilter === tab.key ? `2px solid ${tab.color}` : '1px solid #e2e8f0',
                                background: beneFilter === tab.key ? `${tab.color}15` : '#ffffff',
                                color: beneFilter === tab.key ? tab.color : '#64748b',
                            }}
                            className="px-3 py-1.5 rounded-xl text-[11px] font-extrabold cursor-pointer flex items-center gap-1.5 transition-all"
                        >
                            <span>{tab.label}</span>
                            <span
                                style={{
                                    background: beneFilter === tab.key ? tab.color : '#f1f5f9',
                                    color: beneFilter === tab.key ? '#ffffff' : '#475569',
                                }}
                                className="px-1.5 py-0.5 rounded-full text-[10px]"
                            >
                                {tab.count}
                            </span>
                        </button>
                    ))}
                </div>

                <div className="relative w-full sm:w-[240px] shrink-0">
                    <Search size={14} className="absolute left-2.5 top-1/2 -translate-y-1/2 text-slate-400" />
                    <input
                        type="text"
                        placeholder="Search party code, email, A/C..."
                        value={beneSearch}
                        onChange={(e) => setBeneSearch(e.target.value)}
                        className="w-full pl-8 pr-3 py-1.5 rounded-xl border border-slate-300 text-xs font-bold text-slate-800 outline-none bg-slate-50 focus:bg-white focus:border-indigo-400"
                    />
                </div>
            </div>

            {/* List Content */}
            <div className={`p-4 sm:p-6 flex flex-col gap-3.5 ${isModal ? 'overflow-y-auto flex-1' : ''}`}>
                {filteredBeneList.length === 0 ? (
                    <div className="text-center py-12 text-slate-400">
                        <Building2 size={36} className="mx-auto mb-3 opacity-50" />
                        <div className="text-sm font-extrabold text-slate-600">No Beneficiary Records Found</div>
                        <p className="text-[11px] mt-1">No beneficiary requests match the selected filter</p>
                    </div>
                ) : (
                    filteredBeneList.map((bene) => {
                        const isPending = bene.status === 'PENDING';
                        const isApproved = bene.status === 'APPROVED';
                        const isRejected = bene.status === 'REJECTED';
                        const isProcessing = actionLoadingId === bene.id;

                        return (
                            <div
                                key={bene.id}
                                className={`rounded-2xl p-4 flex flex-col gap-3 shadow-xs border ${
                                    isPending
                                        ? 'bg-amber-50/70 border-amber-300'
                                        : 'bg-white border-slate-200'
                                }`}
                            >
                                {/* Top Row: User Meta + Status Badge */}
                                <div className="flex flex-wrap justify-between items-start gap-2">
                                    <div className="flex flex-wrap items-center gap-2.5 min-w-0">
                                        <div className="px-2.5 py-1 rounded-lg bg-blue-50 border border-blue-200 text-blue-700 text-[11px] font-black font-mono shrink-0">
                                            {bene.userPartyCode || 'RETAILER'}
                                        </div>
                                        <div className="min-w-0">
                                            <div className="text-[13px] font-black text-slate-900 break-words">
                                                {bene.userFullName || bene.beneficiaryName}
                                            </div>
                                            <div className="text-[10.5px] text-slate-500 font-semibold flex flex-wrap gap-x-2.5 gap-y-0.5 mt-0.5">
                                                {bene.userEmail && <span className="break-all">✉ {bene.userEmail}</span>}
                                                {bene.userMobile && <span>📞 {bene.userMobile}</span>}
                                            </div>
                                        </div>
                                    </div>

                                    <div className="flex items-center gap-2 shrink-0">
                                        {isPending && (
                                            <span className="bg-amber-100 text-amber-800 border border-amber-200 text-[10.5px] font-extrabold px-2.5 py-0.5 rounded-full inline-flex items-center gap-1">
                                                <Clock size={12} /> Pending Approval
                                            </span>
                                        )}
                                        {isApproved && (
                                            <span className="bg-emerald-100 text-emerald-800 border border-emerald-200 text-[10.5px] font-extrabold px-2.5 py-0.5 rounded-full inline-flex items-center gap-1">
                                                <CheckCircle2 size={12} /> Approved
                                            </span>
                                        )}
                                        {isRejected && (
                                            <span className="bg-rose-100 text-rose-800 border border-rose-200 text-[10.5px] font-extrabold px-2.5 py-0.5 rounded-full inline-flex items-center gap-1">
                                                <XCircle size={12} /> Rejected
                                            </span>
                                        )}
                                    </div>
                                </div>

                                {/* Bank Account Details Grid */}
                                <div className="bg-slate-50 border border-slate-200 rounded-xl px-3.5 py-2.5 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-2.5 text-[11px]">
                                    <div className="min-w-0">
                                        <div className="text-slate-400 font-bold uppercase text-[9.5px]">Beneficiary Legal Name</div>
                                        <div className="text-slate-900 font-extrabold mt-0.5 break-words">{bene.beneficiaryName}</div>
                                    </div>
                                    <div className="min-w-0">
                                        <div className="text-slate-400 font-bold uppercase text-[9.5px]">Bank Name</div>
                                        <div className="text-slate-900 font-extrabold mt-0.5 break-words">{bene.bankName || 'Bank Transfer'}</div>
                                    </div>
                                    <div className="min-w-0">
                                        <div className="text-slate-400 font-bold uppercase text-[9.5px]">Account Number</div>
                                        <div className="text-slate-900 font-black font-mono mt-0.5 flex items-center gap-1.5 break-all">
                                            <span>{bene.accountNumber}</span>
                                            <button
                                                type="button"
                                                onClick={() => handleCopy(bene.accountNumber, `acc_${bene.id}`)}
                                                className="border-none bg-transparent cursor-pointer text-slate-500 hover:text-slate-800 shrink-0"
                                            >
                                                {copiedField === `acc_${bene.id}` ? <Check size={12} className="text-emerald-600" /> : <Copy size={12} />}
                                            </button>
                                        </div>
                                    </div>
                                    <div className="min-w-0">
                                        <div className="text-slate-400 font-bold uppercase text-[9.5px]">IFSC Code</div>
                                        <div className="text-slate-900 font-black font-mono uppercase mt-0.5 break-all">
                                            {bene.ifsc}
                                        </div>
                                    </div>
                                </div>

                                {/* Rejection Note if Rejected */}
                                {isRejected && bene.rejectionReason && (
                                    <div className="bg-rose-50 border border-rose-200 rounded-lg px-3 py-1.5 text-[11px] text-rose-800 font-bold">
                                        <strong>Rejection Note:</strong> {bene.rejectionReason}
                                    </div>
                                )}

                                {/* Action Buttons */}
                                <div className="flex flex-wrap justify-end items-center gap-2 pt-2 border-t border-slate-100">
                                    {isPending && (
                                        <>
                                            <button
                                                type="button"
                                                onClick={() => { setRejectTargetBene(bene); setRejectReason(''); }}
                                                disabled={isProcessing}
                                                className="px-3.5 py-1.5 rounded-xl bg-rose-100 border border-rose-300 text-rose-800 text-[11px] font-black cursor-pointer inline-flex items-center gap-1 hover:bg-rose-200 transition-colors disabled:opacity-60"
                                            >
                                                <XCircle size={13} />
                                                Reject Request
                                            </button>
                                            <button
                                                type="button"
                                                onClick={() => handleApproveBene(bene.id)}
                                                disabled={isProcessing}
                                                className="px-4 py-1.5 rounded-xl bg-emerald-500 border border-emerald-600 text-white text-[11px] font-black cursor-pointer inline-flex items-center gap-1 shadow-xs hover:bg-emerald-600 transition-colors disabled:opacity-60"
                                            >
                                                {isProcessing ? (
                                                    <RefreshCw size={13} className="animate-spin" />
                                                ) : (
                                                    <CheckCircle2 size={13} />
                                                )}
                                                Approve Beneficiary
                                            </button>
                                        </>
                                    )}

                                    {isRejected && (
                                        <button
                                            type="button"
                                            onClick={() => handleApproveBene(bene.id)}
                                            disabled={isProcessing}
                                            className="px-3.5 py-1.5 rounded-xl bg-emerald-50 border border-emerald-200 text-emerald-700 text-[11px] font-extrabold cursor-pointer inline-flex items-center gap-1 hover:bg-emerald-100 transition-colors disabled:opacity-60"
                                        >
                                            <CheckCircle2 size={13} />
                                            Re-Approve Account
                                        </button>
                                    )}

                                    {isApproved && (
                                        <button
                                            type="button"
                                            onClick={() => { setRejectTargetBene(bene); setRejectReason(''); }}
                                            disabled={isProcessing}
                                            className="px-3 py-1.5 rounded-lg bg-white border border-slate-200 text-rose-500 text-[10.5px] font-bold cursor-pointer hover:bg-rose-50 transition-colors disabled:opacity-60"
                                        >
                                            Revoke / Reject
                                        </button>
                                    )}
                                </div>
                            </div>
                        );
                    })
                )}
            </div>

            {/* Rejection Reason Sub-Dialog */}
            {rejectTargetBene && (
                <div className="fixed inset-0 z-[10000] overflow-y-auto bg-black/50 backdrop-blur-xs flex items-center justify-center p-3 sm:p-4">
                    <form
                        onSubmit={handleRejectBene}
                        className="bg-white rounded-2xl border border-rose-300 shadow-2xl w-full max-w-[440px] max-h-[92dvh] overflow-y-auto my-auto p-4 sm:p-5 flex flex-col gap-3.5"
                    >
                        <div className="flex items-center gap-2.5">
                            <div className="w-9 h-9 rounded-xl bg-rose-100 flex items-center justify-center text-rose-500 shrink-0">
                                <AlertTriangle size={20} />
                            </div>
                            <div className="min-w-0">
                                <div className="text-sm font-black text-slate-900">Reject Payout Beneficiary</div>
                                <div className="text-[10.5px] text-slate-500 font-mono break-all">Account: {rejectTargetBene.accountNumber}</div>
                            </div>
                        </div>

                        <div>
                            <label className="block text-[11px] font-extrabold text-slate-700 mb-1">
                                Rejection Reason *
                            </label>
                            <textarea
                                required
                                rows={3}
                                placeholder="e.g. Account name mismatch with KYC, invalid IFSC, etc."
                                value={rejectReason}
                                onChange={(e) => setRejectReason(e.target.value)}
                                className="w-full p-2.5 rounded-xl border border-slate-300 text-xs font-semibold outline-none focus:border-rose-400 resize-y"
                            />
                        </div>

                        <div className="flex flex-col-reverse sm:flex-row justify-end gap-2">
                            <button
                                type="button"
                                onClick={() => setRejectTargetBene(null)}
                                className="px-3.5 py-2 rounded-xl bg-slate-100 border border-slate-200 text-xs font-bold text-slate-600 cursor-pointer hover:bg-slate-200"
                            >
                                Cancel
                            </button>
                            <button
                                type="submit"
                                className="px-4 py-2 rounded-xl bg-rose-500 border border-rose-600 text-xs font-black text-white cursor-pointer hover:bg-rose-600"
                            >
                                Confirm Rejection
                            </button>
                        </div>
                    </form>
                </div>
            )}
        </div>
    );

    if (isModal) {
        return (
            <div className="fixed inset-0 z-[9999] overflow-y-auto bg-slate-900/75 backdrop-blur-sm flex items-center justify-center p-3 sm:p-4">
                {content}
            </div>
        );
    }

    return content;
}
