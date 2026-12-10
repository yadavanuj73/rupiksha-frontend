import React, { useState, useEffect, useCallback } from 'react';
import { CreditCard, RefreshCw, Search, ShieldAlert, ChevronLeft, ChevronRight } from 'lucide-react';
import { pgWalletService } from '../../../services/apiService';

export default function AdminPgWalletTab() {
  const [wallets, setWallets] = useState([]);
  const [history, setHistory] = useState([]);
  const [loading, setLoading] = useState(true);
  const [selectedUserId, setSelectedUserId] = useState('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);

  const loadData = useCallback(async (targetPage = page) => {
    setLoading(true);
    try {
      const [wRes, hRes] = await Promise.all([
        pgWalletService.getAdminWallets(),
        pgWalletService.getAdminHistory({
          userId: selectedUserId || undefined,
          search: search.trim() || undefined,
          page: targetPage,
          size: 15,
        }),
      ]);
      setWallets(wRes?.wallets || []);
      setHistory(hRes?.content || []);
      setTotalPages(hRes?.totalPages || 0);
    } catch (_) {
      setWallets([]);
      setHistory([]);
    } finally {
      setLoading(false);
    }
  }, [selectedUserId, search, page]);

  useEffect(() => {
    loadData(page);
  }, [loadData, page]);

  const totalPgFloat = wallets.reduce((acc, w) => acc + Number(w.balance || 0), 0);

  return (
    <div className="space-y-4">
      <div className="bg-white rounded-2xl border border-slate-200 p-4 sm:p-5 flex flex-col sm:flex-row sm:items-center sm:justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className="w-10 h-10 rounded-xl bg-indigo-50 border border-indigo-100 flex items-center justify-center text-indigo-600 shrink-0">
            <CreditCard className="w-5 h-5" />
          </div>
          <div>
            <h2 className="text-base font-black text-slate-900">PG Wallet Reconciliation (Read-Only)</h2>
            <p className="text-xs text-slate-500">
              Total PG Wallet Float: <strong className="text-indigo-700">₹ {totalPgFloat.toFixed(2)}</strong> across {wallets.length} accounts
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={() => loadData(page)}
          className="px-3 py-2 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 flex items-center gap-1.5 cursor-pointer self-start sm:self-auto"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
          <span>Refresh</span>
        </button>
      </div>

      <div className="flex items-center gap-2 rounded-xl bg-amber-50 border border-amber-200 px-3.5 py-2 text-[11px] text-amber-900">
        <ShieldAlert className="w-4 h-4 text-amber-600 shrink-0" />
        <span>
          Manual credits/debits to PG Wallet are strictly disabled by security policy. PG Wallet is funded solely by verified Razorpay Add Money transactions.
        </span>
      </div>

      {/* Filters */}
      <div className="bg-white rounded-2xl border border-slate-200 p-3.5 flex flex-col sm:flex-row gap-2.5">
        <div className="relative flex-1">
          <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
          <input
            type="text"
            value={search}
            onChange={(e) => { setSearch(e.target.value); setPage(0); }}
            placeholder="Search reference, order ID, description..."
            className="w-full pl-9 pr-3 py-2 rounded-xl border border-slate-200 text-xs outline-none focus:border-indigo-500"
          />
        </div>
        <select
          value={selectedUserId}
          onChange={(e) => { setSelectedUserId(e.target.value); setPage(0); }}
          className="px-3 py-2 rounded-xl border border-slate-200 text-xs font-semibold text-slate-700 bg-white outline-none"
        >
          <option value="">All Users ({wallets.length})</option>
          {wallets.map((w) => (
            <option key={w.userId} value={w.userId}>
              {w.fullName || w.username} ({w.role}) — ₹{Number(w.balance || 0).toFixed(2)}
            </option>
          ))}
        </select>
      </div>

      {/* Ledger Table */}
      <div className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse text-xs">
            <thead>
              <tr className="bg-slate-50 border-b border-slate-200 text-[10px] font-black uppercase tracking-wider text-slate-500">
                <th className="py-3 px-4">Date</th>
                <th className="py-3 px-4">Reference</th>
                <th className="py-3 px-4">Type / Source</th>
                <th className="py-3 px-4">Description</th>
                <th className="py-3 px-4 text-right">Amount</th>
                <th className="py-3 px-4 text-right">Closing</th>
                <th className="py-3 px-4 text-center">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {loading ? (
                <tr><td colSpan={7} className="py-8 text-center text-slate-400">Loading PG Wallet ledger...</td></tr>
              ) : history.length === 0 ? (
                <tr><td colSpan={7} className="py-8 text-center text-slate-400">No PG Wallet entries found.</td></tr>
              ) : (
                history.map((row) => {
                  const isCredit = row.entryType === 'CREDIT' || row.entryType === 'REVERSAL';
                  return (
                    <tr key={row.id} className="hover:bg-slate-50">
                      <td className="py-2.5 px-4 whitespace-nowrap text-slate-600">{new Date(row.createdAt).toLocaleString()}</td>
                      <td className="py-2.5 px-4 font-bold text-slate-900">
                        {row.referenceId}
                        {row.razorpayOrderId && <div className="text-[10px] text-indigo-600">{row.razorpayOrderId}</div>}
                      </td>
                      <td className="py-2.5 px-4">
                        <span className={`px-2 py-0.5 rounded-full text-[10px] font-bold ${
                          isCredit ? 'bg-emerald-50 text-emerald-700' : 'bg-rose-50 text-rose-700'
                        }`}>{row.entryType}</span>
                        <div className="text-[10px] text-slate-400">{row.transactionSource}</div>
                      </td>
                      <td className="py-2.5 px-4 max-w-xs break-words text-slate-700">{row.description}</td>
                      <td className={`py-2.5 px-4 text-right font-black ${isCredit ? 'text-emerald-600' : 'text-rose-600'}`}>
                        {isCredit ? '+' : '-'}₹{Number(row.amount).toFixed(2)}
                      </td>
                      <td className="py-2.5 px-4 text-right font-bold text-slate-900">₹{Number(row.closingBalance).toFixed(2)}</td>
                      <td className="py-2.5 px-4 text-center">
                        <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-50 text-emerald-700">{row.status}</span>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
        <div className="flex items-center justify-between px-4 py-2.5 border-t border-slate-100 text-xs">
          <span className="text-slate-500">Page {totalPages === 0 ? 0 : page + 1} of {totalPages}</span>
          <div className="flex gap-1.5">
            <button
              type="button"
              disabled={page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
              className="p-1.5 rounded-lg border border-slate-200 disabled:opacity-40 cursor-pointer"
            >
              <ChevronLeft className="w-4 h-4" />
            </button>
            <button
              type="button"
              disabled={page + 1 >= totalPages}
              onClick={() => setPage((p) => p + 1)}
              className="p-1.5 rounded-lg border border-slate-200 disabled:opacity-40 cursor-pointer"
            >
              <ChevronRight className="w-4 h-4" />
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
