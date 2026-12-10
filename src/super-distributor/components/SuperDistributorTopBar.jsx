import React, { useState, useEffect, useRef } from 'react';
import { Plus, RotateCw, Bell, Menu, LogOut, ChevronDown, Wallet, User, BadgeCheck, Clock3, OctagonAlert, Shield, Lock } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { sharedDataService } from '../../services/sharedDataService';
import { dataService } from '../../services/dataService';
import { useAuth } from '../../context/AuthContext';
import { useWallet } from '../../context/WalletContext';
import PgWalletBadge from '../../components/shared/PgWalletBadge';

const SuperDistributorTopBar = ({ onMenuClick }) => {
    const navigate = useNavigate();
    const { lockTimeLeft, logoutTimeLeft } = useAuth();
    const { balance: contextBalance, refreshWallet, isRefreshing: contextRefreshing } = useWallet();
    const [localRefreshing, setLocalRefreshing] = useState(false);
    const isRefreshing = localRefreshing || contextRefreshing;
    const [dist, setDist] = useState(null);
    const [imgError, setImgError] = useState(false);
    const [showProfile, setShowProfile] = useState(false);
    const [showNotif, setShowNotif] = useState(false);
    const profileRef = useRef(null);
    const notifRef = useRef(null);

    const formatTime = (ms) => {
        const totalSecs = Math.floor(ms / 1000);
        const mins = Math.floor(totalSecs / 60);
        const secs = totalSecs % 60;
        return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
    };

    const loadDist = async (syncWallet = true, forceSync = false) => {
        const session = sharedDataService.getCurrentSuperDistributor() || dataService.getCurrentUser();
        if (!session) return;
        const fresh = (session.id && sharedDataService.getSuperDistributorById(session.id)) || session;
        const sdUid = fresh.id || fresh.userId || fresh.username;
        const savedPhoto = sdUid ? localStorage.getItem(`rupiksha_photo_${sdUid}`) : null;
        const photo = fresh.profilePhoto || fresh.photoUrl || savedPhoto || null;

        setDist(prev => ({
            ...(prev || fresh),
            profilePhoto: photo,
            photoUrl: photo
        }));
        setImgError(false);

        if (syncWallet && sdUid) {
            try {
                // Fetch live wallet balance directly from backend database API
                const liveBal = await dataService.getWalletBalance(fresh.id || fresh.userId, forceSync);
                if (liveBal !== undefined && liveBal !== null) {
                    setDist(prev => ({
                        ...(prev || fresh),
                        wallet: { ...(prev?.wallet || {}), balance: liveBal },
                        balance: liveBal
                    }));
                }
            } catch (_) {}
        }
    };

    useEffect(() => {
        loadDist(true, true);
        // Hydrate profile once on initial mount if photo missing
        const session = sharedDataService.getCurrentSuperDistributor() || dataService.getCurrentUser();
        if (session && !session.profilePhoto && !session.photoUrl) {
            dataService.fetchUserProfile().catch(() => {});
        }

        const handleWallet = () => loadDist(true, true);
        const handleProfile = () => loadDist(true, true);

        window.addEventListener('SuperDistributorDataUpdated', handleWallet);
        window.addEventListener('dataUpdated', handleWallet);
        window.addEventListener('walletUpdated', handleWallet);
        window.addEventListener('profileUpdated', handleProfile);
        return () => {
            window.removeEventListener('SuperDistributorDataUpdated', handleWallet);
            window.removeEventListener('dataUpdated', handleWallet);
            window.removeEventListener('walletUpdated', handleWallet);
            window.removeEventListener('profileUpdated', handleProfile);
        };
    }, []);

    const handleManualRefresh = async () => {
        if (isRefreshing) return;
        setLocalRefreshing(true);
        try {
            await Promise.allSettled([
                typeof refreshWallet === 'function' ? refreshWallet() : Promise.resolve(),
                loadDist(true, true)
            ]);
        } catch (err) {
            console.warn('[SuperDistributorTopBar] Refresh error:', err);
        } finally {
            setLocalRefreshing(false);
        }
    };

    // Close dropdowns on outside click
    useEffect(() => {
        const handler = (e) => {
            if (profileRef.current && !profileRef.current.contains(e.target)) setShowProfile(false);
            if (notifRef.current && !notifRef.current.contains(e.target)) setShowNotif(false);
        };
        document.addEventListener('mousedown', handler);
        return () => document.removeEventListener('mousedown', handler);
    }, []);

    const handleLogout = () => {
        sharedDataService.logout();
        navigate('/');
    };

    const sdCurrentUid = dist?.id || dist?.userId || dist?.username;
    const userPhoto = dist?.profilePhoto || dist?.photoUrl || (sdCurrentUid ? localStorage.getItem(`rupiksha_photo_${sdCurrentUid}`) : null);
    const initials = (dist?.name || 'SD').charAt(0).toUpperCase();
    const walletBal = contextBalance !== undefined && contextBalance !== null
        ? parseFloat(contextBalance || 0).toLocaleString('en-IN', { minimumFractionDigits: 2 })
        : (dist?.wallet?.balance ?? dist?.balance ?? '0.00');
    const distName = dist?.name || 'Super Distributor';
    const rawKyc = String(dist?.kycStatus || dist?.profile_kyc_status || '').toUpperCase();
    const kycChip = rawKyc === 'APPROVED' || rawKyc === 'DONE'
        ? { label: 'Approved', className: 'bg-emerald-50 border-emerald-200 text-emerald-700', icon: BadgeCheck }
        : rawKyc === 'REJECTED'
            ? { label: 'Rejected', className: 'bg-rose-50 border-rose-200 text-rose-700', icon: OctagonAlert }
            : { label: 'Pending', className: 'bg-amber-50 border-amber-200 text-amber-700', icon: Clock3 };
    const KycIcon = kycChip.icon;

    const notifications = [
        { msg: 'New distributor registration pending approval', time: '2 min ago', dot: 'bg-amber-400' },
        { msg: 'Wallet credited ₹50,000 by admin', time: '1 hr ago', dot: 'bg-emerald-400' },
        { msg: 'Commission report for current month is ready', time: '3 hr ago', dot: 'bg-blue-400' },
    ];

    return (
        <header className="h-16 bg-white border-b border-slate-200 shadow-sm flex items-center justify-between px-2 sm:px-4 md:px-6 gap-1.5 sm:gap-3 shrink-0 z-40 fixed top-0 left-0 right-0">

            {/* Left: Mobile Menu Toggle & Portal Title */}
            <div className="flex items-center gap-1.5 sm:gap-3 min-w-0 shrink">
                <button type="button" onClick={onMenuClick}
                    aria-label="Open navigation menu"
                    className="lg:hidden p-1.5 sm:p-2 rounded-xl hover:bg-slate-100 text-slate-700 transition-colors border border-slate-200 shrink-0"
                    title="Toggle menu">
                    <Menu size={18} />
                </button>
                <div className="flex items-center gap-2 min-w-0">
                    <span className="text-slate-800 text-xs min-[380px]:text-[14px] font-black tracking-wide truncate">Super Distributor Portal</span>
                </div>
            </div>

            {/* Right: Security Countdown, KYC, Wallet, Notifications & Profile */}
            <div className="flex items-center gap-1.5 sm:gap-3 shrink-0">
                {/* Clean Session & Security Monitor Pill */}
                <div className="hidden lg:flex items-center gap-2.5 bg-slate-50 border border-slate-200/90 rounded-xl px-3 py-1.5 text-[10px] font-bold text-slate-500 shadow-xs">
                    <div className="flex items-center gap-1.5" title="Master Auth Lock Countdown">
                        <span className="w-1.5 h-1.5 rounded-full bg-amber-500 animate-pulse" />
                        <span className="text-[9px] font-black text-amber-600 uppercase tracking-tight">PIN Lock</span>
                        <span className="font-mono text-slate-700 font-bold bg-white px-1.5 py-0.5 rounded border border-slate-200/60">{formatTime(lockTimeLeft)}</span>
                    </div>
                    <span className="text-slate-200">|</span>
                    <div className="flex items-center gap-1.5" title="Auto Logout Countdown">
                        <Lock size={11} className="text-slate-400" />
                        <span className="text-[9px] font-black text-slate-500 uppercase tracking-tight">Auto Logout</span>
                        <span className="font-mono text-slate-600 italic">{formatTime(logoutTimeLeft)}</span>
                    </div>
                    <span className="text-slate-200">|</span>
                    <div className="flex items-center gap-1 text-emerald-600 font-black text-[9px] uppercase tracking-wider">
                        <Shield size={11} /> Active
                    </div>
                </div>

                <div className={`hidden sm:flex items-center gap-1.5 border rounded-full px-2.5 py-1 ${kycChip.className}`}>
                    <KycIcon size={12} />
                    <span className="text-[9px] font-black uppercase tracking-[0.15em]">KYC {kycChip.label}</span>
                </div>

                {/* Wallet Chip */}
                <div className="flex items-center gap-1 sm:gap-2 bg-slate-50 border border-slate-200 rounded-xl px-1.5 sm:px-3 py-1 sm:py-1.5">
                    <Wallet size={12} className="text-amber-500 shrink-0 hidden min-[350px]:block" />
                    <div className="text-right min-w-0">
                        <p className="hidden sm:block text-[9px] font-black text-slate-500 uppercase tracking-tight leading-none">Wallet</p>
                        <p className="text-[10px] sm:text-[11px] font-black text-amber-600 sm:mt-0.5 whitespace-nowrap">₹ {walletBal}</p>
                    </div>
                    <div className="flex items-center gap-1 sm:gap-1.5 shrink-0">
                        <button
                            type="button"
                            onClick={() => navigate('/super-distributor/transactions/add-money')}
                            title="Add Money"
                            aria-label="Add Money"
                            className="bg-amber-500 hover:bg-amber-400 active:scale-95 text-white rounded-lg p-1 sm:p-1.5 transition-all shadow-sm shadow-amber-500/30 cursor-pointer"
                        >
                            <Plus size={12} />
                        </button>
                        <button
                            type="button"
                            onClick={handleManualRefresh}
                            disabled={isRefreshing}
                            title={isRefreshing ? "Refreshing balance..." : "Refresh wallet balance"}
                            aria-label="Refresh Balance"
                            className={`p-1 sm:p-1.5 rounded-lg border border-slate-200 bg-white hover:bg-amber-50 text-slate-600 hover:text-amber-600 transition-all shadow-xs cursor-pointer ${
                                isRefreshing ? 'opacity-70 cursor-not-allowed' : 'active:scale-95'
                            }`}
                        >
                            <RotateCw size={12} className={isRefreshing ? "animate-spin text-amber-500" : "text-slate-600"} />
                        </button>
                    </div>
                </div>

                <PgWalletBadge compact />

                {/* Notifications */}
                <div className="relative" ref={notifRef}>
                    <button type="button" aria-label="Notifications" onClick={() => setShowNotif(v => !v)}
                        className="relative p-1.5 sm:p-2 rounded-xl text-slate-500 hover:text-blue-600 hover:bg-blue-50 transition-all">
                        <Bell size={17} />
                        <span className="absolute top-1.5 right-1.5 w-2 h-2 bg-red-500 rounded-full border border-white" />
                    </button>
                    {showNotif && (
                        <div className="fixed sm:absolute right-2 sm:right-0 top-[62px] sm:top-12 w-[calc(100vw-1rem)] sm:w-80 max-w-[320px] bg-white rounded-2xl shadow-2xl border border-slate-100 overflow-hidden z-50">
                            <div className="px-4 py-3 border-b border-slate-50 flex justify-between items-center">
                                <p className="text-[10px] font-black text-slate-600 uppercase tracking-widest">Notifications</p>
                                <span className="text-[8px] font-black bg-amber-500 text-white px-2 py-0.5 rounded-full">{notifications.length} NEW</span>
                            </div>
                            {notifications.map((n, i) => (
                                <div key={i} className="px-4 py-3 border-b border-slate-50 hover:bg-slate-50 flex items-start gap-3 cursor-pointer transition-colors">
                                    <span className={`w-2 h-2 rounded-full mt-1.5 shrink-0 ${n.dot}`} />
                                    <div>
                                        <p className="text-xs font-bold text-slate-700 leading-snug">{n.msg}</p>
                                        <p className="text-[9px] text-slate-400 font-bold mt-0.5">{n.time}</p>
                                    </div>
                                </div>
                            ))}
                            <button className="w-full py-3 text-[9px] font-black text-amber-600 uppercase tracking-widest hover:bg-amber-50 transition-colors">
                                View All
                            </button>
                        </div>
                    )}
                </div>

                {/* Profile Dropdown */}
                <div className="relative" ref={profileRef}>
                    <button onClick={() => setShowProfile(v => !v)}
                        className="flex items-center gap-2 p-1.5 pr-2.5 rounded-xl hover:bg-slate-50 border border-transparent hover:border-slate-200 transition-all">
                        <div className="w-8 h-8 rounded-full overflow-hidden bg-gradient-to-br from-amber-400 to-orange-500 flex items-center justify-center text-white text-[11px] font-black shadow-md shadow-amber-500/30 shrink-0 border border-amber-200">
                            {userPhoto && !imgError ? (
                                <img
                                    src={userPhoto}
                                    alt="Profile"
                                    className="w-full h-full object-cover"
                                    onError={() => setImgError(true)}
                                />
                            ) : (
                                <span>{initials}</span>
                            )}
                        </div>
                        <div className="hidden md:block text-left">
                            <p className="text-[10px] font-black text-slate-800 leading-none uppercase tracking-tight max-w-[100px] truncate">{distName}</p>
                            <p className="text-[8px] font-bold text-emerald-500 mt-0.5 uppercase tracking-widest">● Online</p>
                        </div>
                        <ChevronDown size={12} className={`text-slate-400 transition-transform hidden md:block ${showProfile ? 'rotate-180' : ''}`} />
                    </button>

                    {showProfile && (
                        <div className="fixed sm:absolute right-2 sm:right-0 top-[62px] sm:top-12 w-[calc(100vw-1rem)] sm:w-60 max-w-[280px] bg-white rounded-2xl shadow-2xl border border-slate-100 overflow-hidden z-50">
                            <div className="p-4 bg-gradient-to-br from-amber-50 to-orange-50 border-b border-amber-100 flex items-center gap-3">
                                <div className="w-10 h-10 rounded-full overflow-hidden bg-gradient-to-br from-amber-400 to-orange-500 flex items-center justify-center text-white text-[12px] font-black shadow-sm shrink-0 border border-amber-200">
                                    {userPhoto && !imgError ? (
                                        <img src={userPhoto} alt="Profile" className="w-full h-full object-cover" />
                                    ) : (
                                        <span>{initials}</span>
                                    )}
                                </div>
                                <div className="min-w-0 flex-1">
                                    <p className="text-[11px] font-black text-slate-800 uppercase tracking-tight truncate">{distName}</p>
                                    <p className="text-[9px] font-bold text-slate-400 mt-0.5 truncate">{dist?.partyCode ? `ID: ${dist.partyCode}` : (dist?.mobile ? `+91 ${dist.mobile}` : 'Super Distributor')}</p>
                                    <p className="text-[10px] font-black text-amber-600 mt-0.5">Wallet: ₹ {walletBal}</p>
                                </div>
                            </div>
                            <button onClick={() => { setShowProfile(false); navigate('/super-distributor/profile'); }}
                                className="w-full flex items-center gap-3 px-4 py-3 text-[10px] font-black text-slate-600 hover:bg-slate-50 hover:text-amber-600 transition-colors uppercase tracking-wider">
                                <User size={14} /> My Profile
                            </button>
                            <button onClick={handleLogout}
                                className="w-full flex items-center gap-3 px-4 py-3 text-[10px] font-black text-red-500 hover:bg-red-50 transition-colors uppercase tracking-wider border-t border-slate-50">
                                <LogOut size={14} /> Logout
                            </button>
                        </div>
                    )}
                </div>
            </div>
        </header>
    );
};

export default SuperDistributorTopBar;
