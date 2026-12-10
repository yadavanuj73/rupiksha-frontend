import React, { useState, useEffect, useCallback } from 'react';
import { X, Wallet, Plus, ShieldAlert, CheckCircle2, AlertCircle, Loader2, ArrowUpRight, ArrowDownLeft, RefreshCw } from 'lucide-react';
import { pgWalletService } from '../../services/apiService';
import { useWallet } from '../../context/WalletContext';

function loadRazorpayScript() {
  return new Promise((resolve) => {
    if (window.Razorpay) {
      resolve(true);
      return;
    }
    const script = document.createElement('script');
    script.src = 'https://checkout.razorpay.com/v1/checkout.js';
    script.onload = () => resolve(true);
    script.onerror = () => resolve(false);
    document.body.appendChild(script);
  });
}

export default function PgWalletModal({ isOpen, onClose, onViewHistory }) {
  const { pgBalance, balance: mainBalance, combinedAvailableBalance, refreshPgWallet } = useWallet();
  const [amount, setAmount] = useState('');
  const [loading, setLoading] = useState(false);
  const [statusMsg, setStatusMsg] = useState(null); // { type: 'success' | 'error' | 'pending', text: string }
  const [recentTxns, setRecentTxns] = useState([]);
  const [loadingTxns, setLoadingTxns] = useState(false);
  const [mockOrder, setMockOrder] = useState(null);

  const fetchRecent = useCallback(async () => {
    setLoadingTxns(true);
    try {
      const res = await pgWalletService.getHistory({ page: 0, size: 5 });
      setRecentTxns(res?.content || []);
    } catch (_) {
      setRecentTxns([]);
    } finally {
      setLoadingTxns(false);
    }
  }, []);

  useEffect(() => {
    if (isOpen) {
      setStatusMsg(null);
      setMockOrder(null);
      refreshPgWallet();
      fetchRecent();
    }
  }, [isOpen, refreshPgWallet, fetchRecent]);

  if (!isOpen) return null;

  const handleAddMoney = async (e) => {
    e.preventDefault();
    const num = parseFloat(amount);
    if (isNaN(num) || num < 1) {
      setStatusMsg({ type: 'error', text: 'Please enter a valid amount (minimum ₹1.00).' });
      return;
    }

    setLoading(true);
    setStatusMsg(null);

    try {
      const orderRes = await pgWalletService.createAddMoneyOrder(num);
      if (!orderRes?.success || !orderRes?.orderId) {
        throw new Error(orderRes?.message || 'Failed to create Razorpay order');
      }

      if (orderRes.orderId.startsWith('order_mock_')) {
        setMockOrder(orderRes);
        setLoading(false);
        return;
      }

      const loaded = await loadRazorpayScript();
      if (!loaded) {
        throw new Error('Failed to load Razorpay checkout SDK. Please check your internet connection.');
      }

      const options = {
        key: orderRes.razorpayKeyId,
        amount: Math.round(Number(orderRes.amount) * 100),
        currency: orderRes.currency || 'INR',
        name: 'Rupiksha Services Private Limited',
        description: 'PG Wallet Add Money',
        order_id: orderRes.orderId,
        image: '/logo rupiksha.png',
        prefill: {
          name: orderRes.fullName || '',
          email: orderRes.email || '',
          contact: orderRes.mobile || '',
        },
        theme: { color: '#2563EB' },
        modal: {
          ondismiss: async () => {
            try {
              await pgWalletService.cancelAddMoneyOrder(orderRes.orderId, 'Checkout dismissed by user');
            } catch (_) {}
            setLoading(false);
            setStatusMsg({ type: 'error', text: 'Payment cancelled before completion.' });
          },
        },
        handler: async (response) => {
          setStatusMsg({ type: 'pending', text: 'Verifying payment with server...' });
          try {
            const verifyRes = await pgWalletService.verifyAddMoneyPayment({
              razorpayOrderId: response.razorpay_order_id,
              razorpayPaymentId: response.razorpay_payment_id,
              razorpaySignature: response.razorpay_signature,
            });
            if (verifyRes?.success) {
              setStatusMsg({
                type: 'success',
                text: `₹${Number(verifyRes.creditedAmount || num).toFixed(2)} credited to PG Wallet! Ref: ${verifyRes.referenceId || ''}`,
              });
              setAmount('');
              await refreshPgWallet();
              window.dispatchEvent(new CustomEvent('pgWalletUpdated'));
              fetchRecent();
            } else {
              setStatusMsg({ type: 'error', text: verifyRes?.message || 'Payment verification failed.' });
            }
          } catch (err) {
            setStatusMsg({ type: 'error', text: err?.message || 'Verification failed on server.' });
          } finally {
            setLoading(false);
          }
        },
      };

      const rzp = new window.Razorpay(options);
      rzp.on('payment.failed', async (resp) => {
        try {
          await pgWalletService.cancelAddMoneyOrder(orderRes.orderId, resp?.error?.description || 'Payment failed');
        } catch (_) {}
        setLoading(false);
        setStatusMsg({ type: 'error', text: resp?.error?.description || 'Razorpay payment failed.' });
      });
      rzp.open();
    } catch (err) {
      setLoading(false);
      setStatusMsg({ type: 'error', text: err?.message || 'Unable to initiate payment.' });
    }
  };

  const handleMockConfirm = async () => {
    if (!mockOrder) return;
    setLoading(true);
    try {
      const verifyRes = await pgWalletService.verifyAddMoneyPayment({
        razorpayOrderId: mockOrder.orderId,
        razorpayPaymentId: `pay_mock_${Date.now()}`,
        razorpaySignature: 'mock_signature',
      });
      if (verifyRes?.success) {
        setMockOrder(null);
        setAmount('');
        setStatusMsg({ type: 'success', text: `₹${Number(mockOrder.amount).toFixed(2)} credited to PG Wallet (Dev Mode).` });
        await refreshPgWallet();
        window.dispatchEvent(new CustomEvent('pgWalletUpdated'));
        fetchRecent();
      } else {
        setStatusMsg({ type: 'error', text: verifyRes?.message || 'Verification failed.' });
      }
    } catch (err) {
      setStatusMsg({ type: 'error', text: err?.message || 'Mock verification failed.' });
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="fixed inset-0 z-[9999] flex items-center justify-center p-3 sm:p-4 bg-slate-950/60 backdrop-blur-sm">
      <div className="bg-white rounded-2xl shadow-2xl border border-slate-200 w-full max-w-md max-h-[90vh] overflow-y-auto">
        {/* Header */}
        <div className="sticky top-0 z-10 bg-white border-b border-slate-100 px-4 sm:px-5 py-3.5 flex items-center justify-between">
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="w-9 h-9 rounded-xl bg-indigo-50 border border-indigo-100 flex items-center justify-center text-indigo-600 shrink-0">
              <Wallet className="w-4 h-4" />
            </div>
            <div className="min-w-0">
              <h2 className="text-sm font-black text-slate-900 truncate">PG Wallet (Secondary)</h2>
              <p className="text-[10px] font-semibold text-slate-500 truncate">Payment Gateway Spending Wallet</p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 hover:bg-slate-100 transition-colors cursor-pointer"
            aria-label="Close PG Wallet modal"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-4 sm:p-5 space-y-4">
          {/* Balances Summary */}
          <div className="rounded-xl bg-gradient-to-br from-indigo-600 to-blue-700 text-white p-4 shadow-md">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[10px] font-bold uppercase tracking-wider text-indigo-100">PG Wallet Balance</span>
              <button
                type="button"
                onClick={() => { refreshPgWallet(); fetchRecent(); }}
                className="p-1 rounded-md hover:bg-white/15 transition-colors cursor-pointer"
                title="Refresh PG Wallet"
              >
                <RefreshCw className="w-3.5 h-3.5" />
              </button>
            </div>
            <div className="text-2xl font-black mt-1 tracking-tight">₹ {Number(pgBalance || 0).toFixed(2)}</div>
            <div className="mt-3 pt-2.5 border-t border-white/15 grid grid-cols-2 gap-2 text-[11px]">
              <div>
                <span className="text-indigo-100 block text-[10px]">Main Wallet</span>
                <span className="font-bold">₹ {Number(mainBalance || 0).toFixed(2)}</span>
              </div>
              <div className="text-right">
                <span className="text-indigo-100 block text-[10px]">Combined Spendable</span>
                <span className="font-bold">₹ {Number(combinedAvailableBalance || 0).toFixed(2)}</span>
              </div>
            </div>
          </div>

          {/* Non-withdrawable rule notice */}
          <div className="flex items-start gap-2.5 rounded-xl bg-amber-50 border border-amber-200 px-3 py-2.5 text-[11px] text-amber-900">
            <ShieldAlert className="w-4 h-4 text-amber-600 shrink-0 mt-0.5" />
            <p className="leading-relaxed">
              <strong>Non-withdrawable &amp; Non-transferable:</strong> PG Wallet can only be loaded via Razorpay and used for eligible platform services (Recharge &amp; BBPS) after Main Wallet is used first.
            </p>
          </div>

          {/* Status Message */}
          {statusMsg && (
            <div className={`flex items-start gap-2 rounded-xl px-3 py-2.5 text-xs font-medium border ${
              statusMsg.type === 'success' ? 'bg-emerald-50 border-emerald-200 text-emerald-800' :
              statusMsg.type === 'pending' ? 'bg-blue-50 border-blue-200 text-blue-800' :
              'bg-rose-50 border-rose-200 text-rose-800'
            }`}>
              {statusMsg.type === 'success' && <CheckCircle2 className="w-4 h-4 shrink-0 mt-0.5 text-emerald-600" />}
              {statusMsg.type === 'pending' && <Loader2 className="w-4 h-4 shrink-0 mt-0.5 animate-spin text-blue-600" />}
              {statusMsg.type === 'error' && <AlertCircle className="w-4 h-4 shrink-0 mt-0.5 text-rose-600" />}
              <span>{statusMsg.text}</span>
            </div>
          )}

          {/* Dev Mock Order Confirmation */}
          {mockOrder ? (
            <div className="rounded-xl border border-indigo-200 bg-indigo-50 p-3.5 space-y-2.5">
              <p className="text-xs font-bold text-indigo-900">Dev/Sandbox Razorpay Order Created</p>
              <p className="text-[11px] text-indigo-700 break-all">
                Order: {mockOrder.orderId} • Amount: ₹{Number(mockOrder.amount).toFixed(2)}
              </p>
              <div className="flex gap-2">
                <button
                  type="button"
                  disabled={loading}
                  onClick={handleMockConfirm}
                  className="flex-1 py-2 px-3 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold cursor-pointer disabled:opacity-50"
                >
                  {loading ? 'Verifying...' : 'Simulate Payment Success'}
                </button>
                <button
                  type="button"
                  disabled={loading}
                  onClick={async () => {
                    await pgWalletService.cancelAddMoneyOrder(mockOrder.orderId, 'Cancelled');
                    setMockOrder(null);
                  }}
                  className="py-2 px-3 rounded-lg bg-white border border-slate-200 text-slate-700 text-xs font-bold cursor-pointer"
                >
                  Cancel
                </button>
              </div>
            </div>
          ) : (
            /* Add Money Form */
            <form onSubmit={handleAddMoney} className="space-y-3">
              <div>
                <label className="block text-xs font-bold text-slate-700 mb-1.5">Add Money via Razorpay</label>
                <div className="relative">
                  <span className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400 font-bold text-sm">₹</span>
                  <input
                    type="number"
                    min="1"
                    max="500000"
                    step="0.01"
                    value={amount}
                    onChange={(e) => setAmount(e.target.value)}
                    placeholder="Enter amount (e.g. 500)"
                    className="w-full pl-7 pr-3 py-2.5 rounded-xl border border-slate-200 focus:border-indigo-500 focus:ring-2 focus:ring-indigo-100 outline-none text-sm font-bold text-slate-900"
                    required
                  />
                </div>
                <div className="grid grid-cols-4 gap-1.5 mt-2">
                  {[500, 1000, 2000, 5000].map((preset) => (
                    <button
                      key={preset}
                      type="button"
                      onClick={() => setAmount(String(preset))}
                      className="py-1.5 rounded-lg border border-slate-200 hover:border-indigo-300 hover:bg-indigo-50 text-[11px] font-bold text-slate-700 transition-colors cursor-pointer"
                    >
                      +₹{preset}
                    </button>
                  ))}
                </div>
              </div>

              <button
                type="submit"
                disabled={loading}
                className="w-full py-2.5 px-4 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-black uppercase tracking-wider shadow-sm flex items-center justify-center gap-2 transition-colors cursor-pointer disabled:opacity-60"
              >
                {loading ? <Loader2 className="w-4 h-4 animate-spin" /> : <Plus className="w-4 h-4" />}
                <span>{loading ? 'Processing...' : 'Add Money to PG Wallet'}</span>
              </button>
            </form>
          )}

          {/* Recent Transactions */}
          <div className="pt-2 border-t border-slate-100">
            <div className="flex items-center justify-between mb-2">
              <span className="text-xs font-bold text-slate-800">Recent PG Wallet Activity</span>
              {onViewHistory && (
                <button
                  type="button"
                  onClick={() => { onClose(); onViewHistory(); }}
                  className="text-[11px] font-bold text-indigo-600 hover:underline cursor-pointer"
                >
                  View Full History
                </button>
              )}
            </div>

            {loadingTxns ? (
              <div className="py-4 text-center text-xs text-slate-400">Loading recent entries...</div>
            ) : recentTxns.length === 0 ? (
              <div className="py-4 text-center text-xs text-slate-400 bg-slate-50 rounded-xl">
                No PG Wallet transactions yet.
              </div>
            ) : (
              <div className="space-y-1.5">
                {recentTxns.map((t) => {
                  const isCredit = t.entryType === 'CREDIT' || t.entryType === 'REVERSAL';
                  return (
                    <div key={t.id} className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-slate-50 border border-slate-100">
                      <div className="flex items-center gap-2 min-w-0">
                        <div className={`w-7 h-7 rounded-lg flex items-center justify-center shrink-0 ${
                          isCredit ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-700'
                        }`}>
                          {isCredit ? <ArrowDownLeft className="w-3.5 h-3.5" /> : <ArrowUpRight className="w-3.5 h-3.5" />}
                        </div>
                        <div className="min-w-0">
                          <p className="text-[11px] font-bold text-slate-800 truncate">{t.description}</p>
                          <p className="text-[10px] text-slate-400 truncate">
                            {t.referenceId} • {new Date(t.createdAt).toLocaleString()}
                          </p>
                        </div>
                      </div>
                      <div className="text-right shrink-0">
                        <span className={`text-xs font-black ${isCredit ? 'text-emerald-600' : 'text-rose-600'}`}>
                          {isCredit ? '+' : '-'}₹{Number(t.amount).toFixed(2)}
                        </span>
                        <span className="block text-[9px] font-semibold text-slate-400">
                          Bal: ₹{Number(t.closingBalance).toFixed(2)}
                        </span>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
