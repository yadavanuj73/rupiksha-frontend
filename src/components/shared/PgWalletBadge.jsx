import React, { useState } from 'react';
import { Wallet, Plus, RotateCw } from 'lucide-react';
import { useWallet } from '../../context/WalletContext';
import PgWalletModal from './PgWalletModal';

export default function PgWalletBadge({ onViewHistory, compact = false }) {
  const { pgBalance, isPgLoading, refreshPgWallet } = useWallet();
  const [modalOpen, setModalOpen] = useState(false);
  const [isRefreshing, setIsRefreshing] = useState(false);

  const handleManualRefresh = async (e) => {
    e.stopPropagation();
    if (isRefreshing) return;
    setIsRefreshing(true);
    try {
      await refreshPgWallet();
    } finally {
      setIsRefreshing(false);
    }
  };

  return (
    <>
      <div
        onClick={() => setModalOpen(true)}
        className="flex items-center gap-1 sm:gap-2 bg-slate-50 border border-slate-200 rounded-xl px-1.5 sm:px-3 py-1 sm:py-1.5 min-w-0 cursor-pointer hover:bg-slate-100/70 transition-colors shrink-0"
        title="PG Wallet (Secondary • Non-withdrawable) — Click to Add Money"
      >
        <Wallet size={12} className="text-indigo-500 shrink-0 hidden min-[350px]:block" />
        <div className="text-right min-w-0">
          <p className="hidden sm:block text-[9px] font-black text-slate-500 uppercase leading-none">
            {compact ? 'PG' : 'PG Wallet'}
          </p>
          {isPgLoading && !isRefreshing ? (
            <div className="h-3 w-12 sm:w-16 bg-slate-200 rounded animate-pulse sm:mt-1" />
          ) : (
            <p className="text-[10px] sm:text-[11px] font-black text-indigo-600 sm:mt-0.5 whitespace-nowrap leading-tight">
              ₹ {Number(pgBalance || 0).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}
            </p>
          )}
        </div>

        <div className="flex items-center gap-1 sm:gap-1.5 shrink-0">
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              setModalOpen(true);
            }}
            className="bg-indigo-600 hover:bg-indigo-500 active:scale-95 text-white rounded-lg p-1 sm:p-1.5 transition-all shadow-sm shadow-indigo-500/30 cursor-pointer"
            title="Add Money to PG Wallet"
            aria-label="Add Money to PG Wallet"
          >
            <Plus size={12} />
          </button>
          <button
            type="button"
            onClick={handleManualRefresh}
            disabled={isRefreshing}
            title={isRefreshing ? 'Refreshing PG balance...' : 'Refresh PG wallet balance'}
            aria-label="Refresh PG Balance"
            className={`p-1 sm:p-1.5 rounded-lg border border-slate-200 bg-white hover:bg-indigo-50 text-slate-600 hover:text-indigo-600 transition-all shadow-xs cursor-pointer ${
              isRefreshing ? 'opacity-70 cursor-not-allowed' : 'active:scale-95'
            }`}
          >
            <RotateCw size={12} className={isRefreshing ? 'animate-spin text-indigo-500' : 'text-slate-600'} />
          </button>
        </div>
      </div>

      <PgWalletModal
        isOpen={modalOpen}
        onClose={() => setModalOpen(false)}
        onViewHistory={onViewHistory}
      />
    </>
  );
}
