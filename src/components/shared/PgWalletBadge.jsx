import React, { useState } from 'react';
import { CreditCard, Plus } from 'lucide-react';
import { useWallet } from '../../context/WalletContext';
import PgWalletModal from './PgWalletModal';

export default function PgWalletBadge({ onViewHistory, compact = false }) {
  const { pgBalance } = useWallet();
  const [modalOpen, setModalOpen] = useState(false);

  return (
    <>
      <div
        onClick={() => setModalOpen(true)}
        className="flex items-center bg-indigo-50/70 border border-indigo-200/80 rounded-full h-7 sm:h-8 px-2 sm:px-2.5 shadow-xs gap-1.5 sm:gap-2 cursor-pointer hover:bg-indigo-100/70 transition-colors shrink-0"
        title="PG Wallet (Secondary • Non-withdrawable) — Click to Add Money"
      >
        <div className="flex items-center gap-1">
          <CreditCard className="w-3.5 h-3.5 text-indigo-600 shrink-0" />
          <span className="text-[9px] sm:text-[10px] font-extrabold text-indigo-700 uppercase tracking-tight">
            {compact ? 'PG' : 'PG Wallet'}
          </span>
        </div>

        <span className="text-[11px] sm:text-xs font-black text-slate-900 whitespace-nowrap">
          ₹ {Number(pgBalance || 0).toFixed(2)}
        </span>

        <button
          type="button"
          onClick={(e) => {
            e.stopPropagation();
            setModalOpen(true);
          }}
          className="w-5 h-5 rounded-full bg-indigo-600 hover:bg-indigo-700 text-white flex items-center justify-center transition-colors shrink-0 cursor-pointer"
          title="Add Money to PG Wallet"
          aria-label="Add Money to PG Wallet"
        >
          <Plus className="w-3 h-3" />
        </button>
      </div>

      <PgWalletModal
        isOpen={modalOpen}
        onClose={() => setModalOpen(false)}
        onViewHistory={onViewHistory}
      />
    </>
  );
}
