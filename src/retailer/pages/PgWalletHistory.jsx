import React, { useState, useEffect, useCallback } from 'react';
import { Wallet, Search, Plus, RefreshCw, ChevronLeft, ChevronRight, ArrowDownLeft, ArrowUpRight, ShieldAlert } from 'lucide-react';
import { pgWalletService } from '../../services/apiService';
import { useWallet } from '../../context/WalletContext';
import PgWalletModal from '../../components/shared/PgWalletModal';

export default function PgWalletHistory() {
  const { pgBalance, balance: mainBalance, refreshPgWallet } = useWallet();
  const [entries, setEntries] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [modalOpen, setModalOpen] = useState(false);

  // Filters & pagination
  const [entryType, setEntryType] = useState('ALL');
  const [status, setStatus] = useState('ALL');
  const [search, setSearch] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const pageSize = 15;

  const fetchHistory = useCallback(async (targetPage = page) => {
    setLoading(true);
    setError(null);
    try {
      const res = await pgWalletService.getHistory({
        entryType: entryType !== 'ALL' ? entryType : undefined,
        status: status !== 'ALL' ? status : undefined,
        search: search.trim() || undefined,
        startDate: startDate || undefined,
        endDate: endDate || undefined,
        page: targetPage,
        size: pageSize,
      });
      setEntries(res?.content || []);
      setTotalPages(res?.totalPages || 0);
      setTotalElements(res?.totalElements || 0);
    } catch (err) {
      setError(err?.message || 'Failed to load PG Wallet transaction history.');
      setEntries([]);
    } finally {
      setLoading(false);
    }
  }, [entryType, status, search, startDate, endDate, page]);

  useEffect(() => {
    fetchHistory(page);
  }, [fetchHistory, page]);

  useEffect(() => {
    const onUpdate = () => fetchHistory(page);
    window.addEventListener('pgWalletUpdated', onUpdate);
    return () => window.removeEventListener('pgWalletUpdated', onUpdate);
  }, [fetchHistory, page]);

  const handleFilterSubmit = (e) => {
    e.preventDefault();
    setPage(0);
    fetchHistory(0);
  };

  const resetFilters = () => {
    setEntryType('ALL');
    setStatus('ALL');
    setSearch('');
    setStartDate('');
    setEndDate('');
    setPage(0);
  };

  return (
    <div className="p-3 sm:p-5 max-w-7xl mx-auto space-y-4">
      {/* Header Card */}
      <div className="bg-white rounded-2xl border border-slate-200 p-4 sm:p-5 shadow-xs flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div className="flex items-start gap-3">
          <div className="w-11 h-11 rounded-xl bg-indigo-50 border border-indigo-100 flex items-center justify-center text-indigo-600 shrink-0">
            <Wallet className="w-5 h-5" />
          </div>
          <div>
            <h1 className="text-base sm:text-lg font-black text-slate-900">PG Wallet Transaction History</h1>
            <p className="text-xs text-slate-500 mt-0.5">
              Separate ledger for Razorpay Add Money, eligible service debits, and source-aware refunds.
            </p>
            <div className="flex flex-wrap items-center gap-3 mt-2 text-xs">
              <span className="px-2.5 py-1 rounded-lg bg-indigo-50 text-indigo-800 font-bold border border-indigo-100">
                PG Balance: ₹ {Number(pgBalance || 0).toFixed(2)}
              </span>
              <span className="px-2.5 py-1 rounded-lg bg-slate-100 text-slate-700 font-semibold">
                Main Balance: ₹ {Number(mainBalance || 0).toFixed(2)}
              </span>
            </div>
          </div>
        </div>

        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={() => { refreshPgWallet(); fetchHistory(page); }}
            className="px-3 py-2 rounded-xl border border-slate-200 bg-white hover:bg-slate-50 text-slate-700 text-xs font-bold flex items-center gap-1.5 cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? 'animate-spin' : ''}`} />
            <span>Refresh</span>
          </button>
          <button
            type="button"
            onClick={() => setModalOpen(true)}
            className="px-3.5 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-black flex items-center gap-1.5 shadow-xs cursor-pointer"
          >
            <Plus className="w-3.5 h-3.5" />
            <span>Add Money</span>
          </button>
        </div>
      </div>

      {/* Notice */}
      <div className="flex items-center gap-2 rounded-xl bg-amber-50 border border-amber-200 px-3.5 py-2 text-[11px] text-amber-900">
        <ShieldAlert className="w-4 h-4 text-amber-600 shrink-0" />
        <span>
          PG Wallet funds are non-withdrawable and non-transferable. Eligible services always debit Main Wallet first and use PG Wallet only for any remaining amount.
        </span>
      </div>

      {/* Filters */}
      <form onSubmit={handleFilterSubmit} className="bg-white rounded-2xl border border-slate-200 p-3.5 sm:p-4 shadow-xs">
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-6 gap-2.5">
          <div className="relative lg:col-span-2">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search ref, order ID, txn ref..."
              className="w-full pl-9 pr-3 py-2 rounded-xl border border-slate-200 text-xs focus:border-indigo-500 outline-none"
            />
          </div>

          <select
            value={entryType}
            onChange={(e) => { setEntryType(e.target.value); setPage(0); }}
            className="px-3 py-2 rounded-xl border border-slate-200 text-xs font-semibold text-slate-700 bg-white outline-none"
          >
            <option value="ALL">All Types (Credit &amp; Debit)</option>
            <option value="CREDIT">Credit (Add Money)</option>
            <option value="DEBIT">Debit (Service)</option>
            <option value="REVERSAL">Reversal / Refund</option>
          </select>

          <select
            value={status}
            onChange={(e) => { setStatus(e.target.value); setPage(0); }}
            className="px-3 py-2 rounded-xl border border-slate-200 text-xs font-semibold text-slate-700 bg-white outline-none"
          >
            <option value="ALL">All Statuses</option>
            <option value="SUCCESS">Success</option>
            <option value="PENDING">Pending</option>
            <option value="FAILED">Failed</option>
          </select>

          <input
            type="date"
            value={startDate}
            onChange={(e) => { setStartDate(e.target.value); setPage(0); }}
            className="px-3 py-2 rounded-xl border border-slate-200 text-xs text-slate-700 outline-none"
            aria-label="Start Date"
          />

          <div className="flex gap-2">
            <input
              type="date"
              value={endDate}
              onChange={(e) => { setEndDate(e.target.value); setPage(0); }}
              className="flex-1 min-w-0 px-3 py-2 rounded-xl border border-slate-200 text-xs text-slate-700 outline-none"
              aria-label="End Date"
            />
            <button
              type="button"
              onClick={resetFilters}
              className="px-2.5 py-2 rounded-xl border border-slate-200 text-xs font-bold text-slate-600 hover:bg-slate-50 cursor-pointer shrink-0"
            >
              Reset
            </button>
          </div>
        </div>
      </form>

      {/* Error */}
      {error && (
        <div className="p-3 rounded-xl bg-rose-50 border border-rose-200 text-xs font-semibold text-rose-700">
          {error}
        </div>
      )}

      {/* Desktop Table */}
      <div className="hidden md:block bg-white rounded-2xl border border-slate-200 shadow-xs overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-left border-collapse">
            <thead>
              <tr className="bg-slate-50 border-b border-slate-200 text-[10px] font-black uppercase tracking-wider text-slate-500">
                <th className="py-3 px-4">Date &amp; Time</th>
                <th className="py-3 px-4">Reference / Order</th>
                <th className="py-3 px-4">Type / Source</th>
                <th className="py-3 px-4">Description &amp; Split</th>
                <th className="py-3 px-4 text-right">Amount</th>
                <th className="py-3 px-4 text-right">Opening</th>
                <th className="py-3 px-4 text-right">Closing</th>
                <th className="py-3 px-4 text-center">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 text-xs">
              {loading ? (
                <tr>
                  <td colSpan={8} className="py-10 text-center text-slate-400">Loading PG Wallet transactions...</td>
                </tr>
              ) : entries.length === 0 ? (
                <tr>
                  <td colSpan={8} className="py-10 text-center text-slate-400">No PG Wallet transactions found.</td>
                </tr>
              ) : (
                entries.map((row) => {
                  const isCredit = row.entryType === 'CREDIT' || row.entryType === 'REVERSAL';
                  return (
                    <tr key={row.id} className="hover:bg-slate-50/70">
                      <td className="py-3 px-4 whitespace-nowrap text-slate-600">
                        {new Date(row.createdAt).toLocaleString()}
                      </td>
                      <td className="py-3 px-4">
                        <div className="font-bold text-slate-900">{row.referenceId}</div>
                        {row.linkedBusinessTxnRef && (
                          <div className="text-[10px] text-slate-500">Txn: {row.linkedBusinessTxnRef}</div>
                        )}
                        {row.razorpayOrderId && (
                          <div className="text-[10px] text-indigo-600">Order: {row.razorpayOrderId}</div>
                        )}
                      </td>
                      <td className="py-3 px-4">
                        <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-bold ${
                          isCredit ? 'bg-emerald-50 text-emerald-700' : 'bg-rose-50 text-rose-700'
                        }`}>
                          {row.entryType}
                        </span>
                        <div className="text-[10px] text-slate-400 mt-0.5">{row.transactionSource}</div>
                      </td>
                      <td className="py-3 px-4 max-w-xs">
                        <div className="text-slate-800 font-medium break-words">{row.description}</div>
                        {row.mainWalletPortion !== null && row.pgWalletPortion !== null && (
                          <div className="text-[10px] text-indigo-700 font-semibold mt-0.5">
                            Split: Main ₹{Number(row.mainWalletPortion).toFixed(2)} + PG ₹{Number(row.pgWalletPortion).toFixed(2)}
                          </div>
                        )}
                      </td>
                      <td className={`py-3 px-4 text-right font-black whitespace-nowrap ${
                        isCredit ? 'text-emerald-600' : 'text-rose-600'
                      }`}>
                        {isCredit ? '+' : '-'}₹{Number(row.amount).toFixed(2)}
                      </td>
                      <td className="py-3 px-4 text-right text-slate-600 whitespace-nowrap">
                        ₹{Number(row.openingBalance).toFixed(2)}
                      </td>
                      <td className="py-3 px-4 text-right font-bold text-slate-900 whitespace-nowrap">
                        ₹{Number(row.closingBalance).toFixed(2)}
                      </td>
                      <td className="py-3 px-4 text-center">
                        <span className="px-2 py-0.5 rounded-full text-[10px] font-bold bg-emerald-50 text-emerald-700 border border-emerald-200">
                          {row.status}
                        </span>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Mobile Cards */}
      <div className="md:hidden space-y-2.5">
        {loading ? (
          <div className="bg-white rounded-2xl border border-slate-200 p-6 text-center text-xs text-slate-400">
            Loading PG Wallet transactions...
          </div>
        ) : entries.length === 0 ? (
          <div className="bg-white rounded-2xl border border-slate-200 p-6 text-center text-xs text-slate-400">
            No PG Wallet transactions found.
          </div>
        ) : (
          entries.map((row) => {
            const isCredit = row.entryType === 'CREDIT' || row.entryType === 'REVERSAL';
            return (
              <div key={row.id} className="bg-white rounded-2xl border border-slate-200 p-3.5 space-y-2 shadow-xs">
                <div className="flex items-start justify-between gap-2">
                  <div className="flex items-center gap-2 min-w-0">
                    <div className={`w-8 h-8 rounded-lg flex items-center justify-center shrink-0 ${
                      isCredit ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-700'
                    }`}>
                      {isCredit ? <ArrowDownLeft className="w-4 h-4" /> : <ArrowUpRight className="w-4 h-4" />}
                    </div>
                    <div className="min-w-0">
                      <div className="text-xs font-black text-slate-900 truncate">{row.referenceId}</div>
                      <div className="text-[10px] text-slate-400">{new Date(row.createdAt).toLocaleString()}</div>
                    </div>
                  </div>
                  <div className="text-right shrink-0">
                    <div className={`text-sm font-black ${isCredit ? 'text-emerald-600' : 'text-rose-600'}`}>
                      {isCredit ? '+' : '-'}₹{Number(row.amount).toFixed(2)}
                    </div>
                    <span className="text-[10px] font-bold text-emerald-700">{row.status}</span>
                  </div>
                </div>
                <p className="text-xs text-slate-700 break-words">{row.description}</p>
                {row.mainWalletPortion !== null && row.pgWalletPortion !== null && (
                  <p className="text-[10px] font-semibold text-indigo-700 bg-indigo-50 px-2 py-1 rounded-lg">
                    Split Funding: Main ₹{Number(row.mainWalletPortion).toFixed(2)} + PG ₹{Number(row.pgWalletPortion).toFixed(2)}
                  </p>
                )}
                <div className="flex items-center justify-between text-[11px] text-slate-500 pt-1.5 border-t border-slate-100">
                  <span>Open: ₹{Number(row.openingBalance).toFixed(2)}</span>
                  <span className="font-bold text-slate-800">Close: ₹{Number(row.closingBalance).toFixed(2)}</span>
                </div>
              </div>
            );
          })
        )}
      </div>

      {/* Pagination */}
      <div className="flex items-center justify-between bg-white rounded-2xl border border-slate-200 px-4 py-3 text-xs">
        <span className="text-slate-500 font-medium">
          Showing {entries.length} of {totalElements} entries
        </span>
        <div className="flex items-center gap-2">
          <button
            type="button"
            disabled={page <= 0}
            onClick={() => setPage((p) => Math.max(0, p - 1))}
            className="p-1.5 rounded-lg border border-slate-200 disabled:opacity-40 hover:bg-slate-50 cursor-pointer"
            aria-label="Previous page"
          >
            <ChevronLeft className="w-4 h-4" />
          </button>
          <span className="font-bold text-slate-700">
            Page {totalPages === 0 ? 0 : page + 1} of {totalPages}
          </span>
          <button
            type="button"
            disabled={page + 1 >= totalPages}
            onClick={() => setPage((p) => p + 1)}
            className="p-1.5 rounded-lg border border-slate-200 disabled:opacity-40 hover:bg-slate-50 cursor-pointer"
            aria-label="Next page"
          >
            <ChevronRight className="w-4 h-4" />
          </button>
        </div>
      </div>

      <PgWalletModal isOpen={modalOpen} onClose={() => setModalOpen(false)} />
    </div>
  );
}
