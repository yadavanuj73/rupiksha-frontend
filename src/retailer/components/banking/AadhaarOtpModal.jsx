import React, { useState, useEffect, useRef } from 'react';
import { motion } from 'framer-motion';
import {
    KeyRound,
    ShieldCheck,
    Smartphone,
    AlertCircle,
    RotateCw,
    X,
    ArrowRight,
    Lock,
    Coins,
    Building
} from 'lucide-react';

export default function AadhaarOtpModal({
    isOpen,
    onClose,
    onVerifySuccess,
    onResendOtp,
    txnDetails = {},
    loading = false,
    error = '',
    fpTransactionId = '',
    threshold = 4000
}) {
    const [otp, setOtp] = useState(['', '', '', '', '', '']);
    const [timer, setTimer] = useState(60);
    const [isTimerActive, setIsTimerActive] = useState(true);
    const [localError, setLocalError] = useState('');
    const inputRefs = useRef([]);

    // Reset timer and clear sensitive OTP fields whenever modal opens or closes
    useEffect(() => {
        if (isOpen) {
            setOtp(['', '', '', '', '', '']);
            setTimer(60);
            setIsTimerActive(true);
            setLocalError('');
            const focusTimer = setTimeout(() => {
                if (inputRefs.current[0]) {
                    inputRefs.current[0].focus();
                }
            }, 150);
            return () => clearTimeout(focusTimer);
        } else {
            setOtp(['', '', '', '', '', '']);
            setLocalError('');
        }
    }, [isOpen]);

    // Timer countdown
    useEffect(() => {
        if (!isOpen) return undefined;
        let interval = null;
        if (isTimerActive && timer > 0) {
            interval = setInterval(() => {
                setTimer((prev) => prev - 1);
            }, 1000);
        } else if (timer === 0) {
            setIsTimerActive(false);
        }
        return () => {
            if (interval) clearInterval(interval);
        };
    }, [isOpen, isTimerActive, timer]);

    if (!isOpen) return null;

    const handleOtpChange = (index, value) => {
        const val = value.replace(/\D/g, '');
        setLocalError('');
        if (!val) {
            const newOtp = [...otp];
            newOtp[index] = '';
            setOtp(newOtp);
            return;
        }

        const newOtp = [...otp];
        // Handle paste/autofill of multiple digits
        if (val.length > 1) {
            const digits = val.slice(0, 6).split('');
            for (let i = 0; i < 6; i++) {
                newOtp[i] = digits[i] || '';
            }
            setOtp(newOtp);
            const nextIdx = Math.min(digits.length, 5);
            inputRefs.current[nextIdx]?.focus();
            return;
        }

        newOtp[index] = val.slice(-1);
        setOtp(newOtp);

        if (index < 5 && val) {
            inputRefs.current[index + 1]?.focus();
        }
    };

    const handleKeyDown = (index, e) => {
        if (e.key === 'Backspace' && !otp[index] && index > 0) {
            inputRefs.current[index - 1]?.focus();
        } else if (e.key === 'ArrowLeft' && index > 0) {
            e.preventDefault();
            inputRefs.current[index - 1]?.focus();
        } else if (e.key === 'ArrowRight' && index < 5) {
            e.preventDefault();
            inputRefs.current[index + 1]?.focus();
        }
    };

    const handlePaste = (e) => {
        e.preventDefault();
        const pastedData = e.clipboardData.getData('text').replace(/\D/g, '').slice(0, 6);
        if (pastedData) {
            setLocalError('');
            const newOtp = [...otp];
            for (let i = 0; i < 6; i++) {
                newOtp[i] = pastedData[i] || '';
            }
            setOtp(newOtp);
            const focusIndex = Math.min(pastedData.length, 5);
            inputRefs.current[focusIndex]?.focus();
        }
    };

    const handleResend = () => {
        if (isTimerActive || loading) return;
        setOtp(['', '', '', '', '', '']);
        setTimer(60);
        setIsTimerActive(true);
        setLocalError('');
        if (onResendOtp) {
            onResendOtp();
        }
        inputRefs.current[0]?.focus();
    };

    const handleClose = () => {
        setOtp(['', '', '', '', '', '']);
        setLocalError('');
        if (onClose) onClose();
    };

    const handleSubmit = (e) => {
        e.preventDefault();
        setLocalError('');
        const fullOtp = otp.join('');
        if (!/^\d{6}$/.test(fullOtp)) {
            setLocalError('Please enter a valid 6-digit numeric Aadhaar OTP.');
            return;
        }
        if (!fpTransactionId) {
            setLocalError('Waiting for OTP reference from Fingpay. Please wait or click Resend OTP.');
            return;
        }
        if (onVerifySuccess) {
            onVerifySuccess(fullOtp);
        }
    };

    const formattedAmount = txnDetails.amount
        ? parseFloat(txnDetails.amount).toLocaleString('en-IN', { minimumFractionDigits: 2 })
        : '0.00';
    const maskedAadhaar = txnDetails.aadhar
        ? `XXXX-XXXX-${txnDetails.aadhar.slice(-4)}`
        : 'XXXX-XXXX-XXXX';
    const isOtpComplete = /^\d{6}$/.test(otp.join(''));

    return (
        <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="aadhaar-otp-modal-title"
            className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/70 backdrop-blur-md font-['Inter',sans-serif] overflow-hidden p-2.5 sm:p-4 pt-[max(0.75rem,env(safe-area-inset-top))] pb-[max(0.75rem,env(safe-area-inset-bottom))] pl-[max(0.625rem,env(safe-area-inset-left))] pr-[max(0.625rem,env(safe-area-inset-right))]"
        >
            <motion.div
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.96, y: 8 }}
                transition={{ duration: 0.18, ease: 'easeOut' }}
                className="bg-white rounded-2xl sm:rounded-3xl w-full max-w-[calc(100vw-1.25rem)] sm:max-w-md max-h-[calc(100dvh-1.5rem)] sm:max-h-[90dvh] flex flex-col overflow-hidden shadow-2xl border border-slate-200 relative text-black text-left"
            >
                {/* Ambient glow accent */}
                <div className="pointer-events-none absolute -top-16 -right-16 w-40 h-40 rounded-full bg-gradient-to-br from-blue-500/15 to-indigo-500/20 blur-2xl" />

                {/* Fixed Header (never clipped on short viewports or open virtual keyboard) */}
                <div className="shrink-0 px-4 pt-3.5 pb-2.5 sm:px-6 sm:pt-5 sm:pb-3.5 border-b border-slate-200 relative bg-white/95">
                    <button
                        type="button"
                        onClick={handleClose}
                        aria-label="Close OTP modal"
                        className="absolute right-3 top-3 sm:right-4 sm:top-4 text-slate-500 hover:text-black p-1.5 rounded-full hover:bg-slate-100 transition cursor-pointer"
                    >
                        <X size={18} />
                    </button>

                    <div className="flex items-start gap-2.5 sm:gap-3 pr-8">
                        <div className="w-9 h-9 sm:w-10 sm:h-10 rounded-xl sm:rounded-2xl bg-gradient-to-tr from-blue-600 to-indigo-700 text-white flex items-center justify-center shadow-md shadow-blue-500/20 shrink-0">
                            <KeyRound size={18} className="drop-shadow" />
                        </div>
                        <div className="min-w-0">
                            <div className="flex items-center gap-1.5 flex-wrap">
                                <h3
                                    id="aadhaar-otp-modal-title"
                                    className="text-xs sm:text-sm font-black uppercase tracking-tight text-black"
                                >
                                    Aadhaar OTP Entry
                                </h3>
                                <span className="px-2 py-0.5 bg-blue-100 border border-blue-300 text-blue-950 rounded-full text-[9px] font-black uppercase tracking-wider whitespace-nowrap">
                                    &gt; ₹{Number(threshold).toLocaleString('en-IN')} Mandate
                                </span>
                            </div>
                            <p className="text-[11px] text-slate-600 font-bold mt-0.5 leading-snug break-words">
                                OTP is sent to the customer's Aadhaar-linked mobile and validated by the bank with your biometric scan.
                            </p>
                        </div>
                    </div>
                </div>

                {/* Form wrapping scrollable body + always-accessible footer */}
                <form onSubmit={handleSubmit} className="flex-1 min-h-0 flex flex-col">
                    {/* Scrollable Body */}
                    <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain px-4 py-3 sm:px-6 sm:py-4 space-y-3 sm:space-y-4">
                        {/* Transaction Summary Card */}
                        <div className="bg-slate-50 border border-slate-200 rounded-2xl p-2.5 sm:p-3 space-y-2">
                            <div className="flex justify-between items-center gap-2 pb-1.5 border-b border-slate-200">
                                <span className="text-[11px] font-bold text-slate-600 flex items-center gap-1 shrink-0">
                                    <Coins size={12} className="text-blue-600" />
                                    Amount:
                                </span>
                                <strong className="text-sm sm:text-base font-black text-black tracking-tight truncate">
                                    ₹ {formattedAmount}
                                </strong>
                            </div>

                            <div className="grid grid-cols-1 min-[340px]:grid-cols-2 gap-1.5 sm:gap-2 text-[11px] font-bold text-slate-700">
                                <div className="flex items-center gap-1 min-w-0">
                                    <Smartphone size={11} className="text-slate-500 shrink-0" />
                                    <span className="truncate">Mob: <strong className="text-black">{txnDetails.mobile || 'N/A'}</strong></span>
                                </div>
                                <div className="flex items-center gap-1 min-w-0 min-[340px]:justify-end">
                                    <ShieldCheck size={11} className="text-emerald-600 shrink-0" />
                                    <span className="truncate"><strong className="text-black">{maskedAadhaar}</strong></span>
                                </div>
                                {txnDetails.bankName && (
                                    <div className="min-[340px]:col-span-2 flex items-center gap-1 min-w-0 text-slate-600">
                                        <Building size={11} className="text-slate-500 shrink-0" />
                                        <span className="truncate">Bank: <strong className="text-black">{txnDetails.bankName}</strong></span>
                                    </div>
                                )}
                            </div>
                        </div>

                        {/* 6 Digit OTP Input Grid */}
                        <div className="space-y-1.5">
                            <div className="flex flex-wrap justify-between items-center gap-1">
                                <label className="text-[11px] sm:text-xs font-black text-black flex items-center gap-1">
                                    <Lock size={12} className="text-blue-600 shrink-0" />
                                    Enter 6-Digit Aadhaar OTP
                                </label>
                                <span className="text-[10px] font-bold text-slate-500">
                                    Sent to Aadhaar-linked mobile
                                </span>
                            </div>

                            <div className="grid grid-cols-6 gap-1.5 sm:gap-2" onPaste={handlePaste}>
                                {otp.map((digit, idx) => (
                                    <input
                                        key={idx}
                                        ref={(el) => (inputRefs.current[idx] = el)}
                                        type="password"
                                        inputMode="numeric"
                                        autoComplete={idx === 0 ? 'one-time-code' : 'off'}
                                        pattern="[0-9]*"
                                        maxLength={1}
                                        aria-label={`OTP digit ${idx + 1}`}
                                        value={digit}
                                        onChange={(e) => handleOtpChange(idx, e.target.value)}
                                        onKeyDown={(e) => handleKeyDown(idx, e)}
                                        className="w-full min-w-0 h-10 sm:h-12 rounded-xl sm:rounded-2xl border-2 border-slate-300 text-center text-base sm:text-xl font-black text-black focus:outline-none focus:ring-2 focus:ring-blue-500 focus:border-blue-600 transition bg-slate-50 shadow-xs"
                                        required
                                    />
                                ))}
                            </div>
                        </div>

                        {/* Timer & Resend Button */}
                        <div className="flex flex-wrap items-center justify-between gap-2 text-xs font-bold px-0.5">
                            <span className="text-slate-600 text-[11px]">
                                {isTimerActive ? (
                                    <span className="text-slate-700 font-extrabold">
                                        Resend OTP in <strong className="text-blue-600 font-mono font-black">{timer}s</strong>
                                    </span>
                                ) : (
                                    <span className="text-amber-800 font-bold">Didn't receive OTP?</span>
                                )}
                            </span>

                            <button
                                type="button"
                                onClick={handleResend}
                                disabled={isTimerActive || loading}
                                className={`flex items-center gap-1 text-[11px] font-black uppercase tracking-wider transition ${
                                    isTimerActive || loading
                                        ? 'text-slate-400 cursor-not-allowed'
                                        : 'text-blue-700 hover:text-blue-900 cursor-pointer underline'
                                }`}
                            >
                                <RotateCw size={12} className={loading ? 'animate-spin' : ''} />
                                <span>Resend OTP</span>
                            </button>
                        </div>

                        {/* Alert / Errors */}
                        {(error || localError) && (
                            <div className="bg-rose-100 border border-rose-300 text-rose-950 text-xs p-2.5 rounded-2xl flex items-center gap-2 font-black">
                                <AlertCircle className="text-rose-700 shrink-0" size={15} />
                                <span className="text-[11px] leading-tight font-black break-words">{error || localError}</span>
                            </div>
                        )}
                    </div>

                    {/* Fixed Footer (always reachable) */}
                    <div className="shrink-0 px-4 pt-2.5 pb-3.5 sm:px-6 sm:pt-3 sm:pb-5 border-t border-slate-100 bg-white space-y-2">
                        <motion.button
                            type="submit"
                            disabled={loading || !isOtpComplete || !fpTransactionId}
                            whileHover={{ scale: (loading || !isOtpComplete || !fpTransactionId) ? 1 : 1.01 }}
                            whileTap={{ scale: (loading || !isOtpComplete || !fpTransactionId) ? 1 : 0.98 }}
                            className={`w-full py-2.5 sm:py-3 px-4 rounded-2xl font-black uppercase tracking-wider text-xs transition flex items-center justify-center gap-2 cursor-pointer shadow-md ${
                                isOtpComplete && !loading && fpTransactionId
                                    ? 'bg-black hover:bg-slate-900 text-white shadow-black/20'
                                    : 'bg-slate-200 text-slate-400 cursor-not-allowed shadow-none'
                            }`}
                        >
                            {loading ? (
                                <>
                                    <RotateCw className="animate-spin" size={14} />
                                    <span>Generating OTP Reference...</span>
                                </>
                            ) : (
                                <>
                                    <span>Continue to Biometric</span>
                                    <ArrowRight size={14} />
                                </>
                            )}
                        </motion.button>

                        <button
                            type="button"
                            onClick={handleClose}
                            className="w-full py-2 px-3 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded-xl text-xs font-bold transition cursor-pointer"
                        >
                            Cancel
                        </button>
                    </div>
                </form>
            </motion.div>
        </div>
    );
}
