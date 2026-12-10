import React, { useState, useEffect } from 'react';
import { NavLink, useLocation } from 'react-router-dom';
import { menuItems } from '../data/menuItems';
import {
    ChevronDown, ChevronRight, Phone, Smartphone, LayoutGrid, Users, Lock, Unlock,
    History, Coins, FileChartColumn, Headset, X
} from 'lucide-react';
import { motion, AnimatePresence } from 'framer-motion';
import { sharedDataService } from '../../services/sharedDataService';
import { dataService } from '../../services/dataService';
import logo from '../../assets/logo rupiksha transprent.png';
import { useMediaQuery } from '../../hooks/useMediaQuery';

const DistributorSidebar = ({
    showMobile,
    onClose,
    isSidebarLocked,
    toggleSidebarLock,
    isSidebarHovered,
    setIsSidebarHovered,
    isExpanded
}) => {
    const isDesktop = useMediaQuery('(min-width: 1024px)');
    const [openMenus, setOpenMenus] = useState({});
    const [dist, setDist] = useState(null);
    const location = useLocation();

    useEffect(() => {
        const loadUser = () => {
            const currentDist = sharedDataService.getCurrentDistributor() || dataService.getCurrentUser();
            setDist(currentDist);
        };
        loadUser();
        window.addEventListener('distributorDataUpdated', loadUser);
        window.addEventListener('dataUpdated', loadUser);
        window.addEventListener('profileUpdated', loadUser);
        return () => {
            window.removeEventListener('distributorDataUpdated', loadUser);
            window.removeEventListener('dataUpdated', loadUser);
            window.removeEventListener('profileUpdated', loadUser);
        };
    }, []);

    const toggleMenu = (title) => setOpenMenus((prev) => ({ ...prev, [title]: !prev[title] }));

    const isPathActive = (path, item) => {
        if (location.pathname === path) return true;
        if (path !== '/distributor' && location.pathname.startsWith(path)) return true;
        if (item?.submenu && item.submenu.some(sub => location.pathname === sub.path || location.pathname.startsWith(sub.path))) return true;
        return false;
    };

    const getInitials = () => {
        if (dist?.name) {
            return dist.name.split(' ').map(n => n[0]).join('').slice(0, 2).toUpperCase();
        }
        return dist?.mobile?.slice(-2) || 'DS';
    };

    return (
        <>
            {/* Mobile backdrop */}
            <AnimatePresence>
                {showMobile && !isDesktop && (
                    <motion.div
                        initial={{ opacity: 0 }}
                        animate={{ opacity: 1 }}
                        exit={{ opacity: 0 }}
                        onClick={onClose}
                        className="fixed inset-0 bg-slate-900/50 backdrop-blur-sm z-[65] lg:hidden"
                    />
                )}
            </AnimatePresence>

            {/* Collapsible & Lockable Sidebar — Exact Retailer Panel Styling */}
            <motion.aside
                onMouseEnter={() => isDesktop && setIsSidebarHovered && setIsSidebarHovered(true)}
                onMouseLeave={() => isDesktop && setIsSidebarHovered && setIsSidebarHovered(false)}
                initial={false}
                animate={{
                    width: isDesktop ? (isExpanded ? 220 : 58) : 256,
                    x: isDesktop ? 0 : (showMobile ? 0 : -270)
                }}
                transition={{ type: 'spring', stiffness: 400, damping: 35 }}
                aria-hidden={!isDesktop && !showMobile}
                className={`fixed top-0 left-0 flex-shrink-0 border-r border-slate-300 flex flex-col h-dvh font-['Inter',sans-serif] z-[70] lg:z-40 transition-colors duration-300 lg:top-16 lg:h-[calc(100dvh-64px)] bg-slate-50 shadow-md max-w-[82vw] ${
                    !isDesktop && !showMobile ? 'pointer-events-none' : 'pointer-events-auto'
                } ${
                    !isSidebarLocked && isSidebarHovered ? 'shadow-2xl ring-1 ring-black/5 lg:z-50' : ''
                }`}
            >
                {/* Header / Lock Area */}
                <div className={`shrink-0 border-b border-slate-200 transition-all duration-300 ${
                    isExpanded ? 'px-3 py-3' : 'px-2 py-2.5'
                }`}>
                    {isExpanded ? (
                        <motion.div
                            initial={{ opacity: 0 }}
                            animate={{ opacity: 1 }}
                            className="flex items-center justify-between w-full gap-2"
                        >
                            <div className="flex-1 flex justify-center items-center py-1 min-w-0">
                                <img
                                    src={logo}
                                    alt="Rupiksha"
                                    className="h-24 sm:h-28 lg:h-32 w-auto object-contain max-w-[155px]"
                                />
                            </div>
                            {isDesktop ? (
                                <button
                                    type="button"
                                    onClick={toggleSidebarLock}
                                    className={`p-1.5 rounded-lg transition cursor-pointer flex items-center gap-1 shrink-0 ${
                                        isSidebarLocked
                                            ? 'bg-slate-900 text-white hover:bg-slate-800'
                                            : 'bg-slate-200 text-slate-700 hover:bg-slate-300'
                                    }`}
                                    title={isSidebarLocked ? "Sidebar locked open. Click to enable auto-slide." : "Sidebar slideable. Click to lock open."}
                                >
                                    {isSidebarLocked ? <Lock size={13} /> : <Unlock size={13} />}
                                </button>
                            ) : (
                                <button
                                    type="button"
                                    onClick={onClose}
                                    aria-label="Close navigation menu"
                                    className="p-2 rounded-xl bg-slate-200/80 text-slate-700 hover:bg-slate-300 transition cursor-pointer shrink-0"
                                >
                                    <X size={16} />
                                </button>
                            )}
                        </motion.div>
                    ) : (
                        <div className="w-full flex flex-col items-center gap-2">
                            <img
                                src={logo}
                                alt="R"
                                className="w-7 h-7 object-contain rounded"
                            />
                            <button
                                type="button"
                                onClick={toggleSidebarLock}
                                className="p-1.5 rounded-lg bg-slate-200 text-slate-700 hover:bg-slate-300 transition cursor-pointer"
                                title="Click to lock sidebar open"
                            >
                                <Unlock size={13} />
                            </button>
                        </div>
                    )}
                </div>

                {/* Navigation Links List */}
                <div className="flex-1 overflow-y-auto py-1.5 scrollbar-none px-1.5 space-y-0.5">
                    {/* Dashboard Item */}
                    <NavLink
                        to="/distributor"
                        end
                        onClick={onClose}
                        title={!isExpanded ? "Dashboard" : undefined}
                        className={({ isActive }) =>
                            `flex items-center ${isExpanded ? 'justify-between px-2.5' : 'justify-center px-0'} py-2 my-1 cursor-pointer group transition-all duration-200 rounded-xl relative border ${
                                isActive
                                    ? 'bg-slate-950 text-white border-slate-900 shadow-sm'
                                    : 'border-transparent text-slate-950 hover:bg-gradient-to-r hover:from-blue-50/90 hover:via-indigo-50/80 hover:to-purple-50/80 hover:text-indigo-950 hover:border-indigo-100/80 hover:shadow-xs'
                            }`
                        }
                    >
                        {({ isActive }) => (
                            <div className={`flex items-center ${isExpanded ? 'space-x-2.5' : 'justify-center'} relative z-10 w-full min-w-0`}>
                                <div className={`shrink-0 transition-all duration-200 ${isActive ? 'text-white' : 'text-slate-950 group-hover:text-blue-600'} group-hover:scale-105`}>
                                    <LayoutGrid size={18} strokeWidth={isActive ? 2.5 : 2.2} />
                                </div>
                                {isExpanded && (
                                    <span className={`font-black text-[13px] tracking-tight truncate flex-1 ${isActive ? 'text-white' : 'text-slate-950 group-hover:text-indigo-950'}`}>
                                        Dashboard
                                    </span>
                                )}
                            </div>
                        )}
                    </NavLink>

                    {/* Dynamic menu items */}
                    {menuItems.map((item) => {
                        const isActive = isPathActive(item.path, item);
                        const isOpen = openMenus[item.title];

                        return (
                            <div key={item.title}>
                                {item.submenu ? (
                                    <div>
                                        <div
                                            onClick={() => {
                                                if (!isExpanded && setIsSidebarHovered) setIsSidebarHovered(true);
                                                toggleMenu(item.title);
                                            }}
                                            title={!isExpanded ? item.title : undefined}
                                            className={`flex items-center ${isExpanded ? 'justify-between px-2.5' : 'justify-center px-0'} py-2 my-1 cursor-pointer group transition-all duration-200 rounded-xl relative border ${
                                                isActive
                                                    ? 'bg-slate-950 text-white border-slate-900 shadow-sm'
                                                    : 'border-transparent text-slate-950 hover:bg-gradient-to-r hover:from-blue-50/90 hover:via-indigo-50/80 hover:to-purple-50/80 hover:text-indigo-950 hover:border-indigo-100/80 hover:shadow-xs'
                                            }`}
                                        >
                                            <div className={`flex items-center ${isExpanded ? 'space-x-2.5' : 'justify-center'} relative z-10 w-full min-w-0`}>
                                                <div className={`shrink-0 transition-all duration-200 ${isActive ? 'text-white' : 'text-slate-950 group-hover:text-blue-600'} group-hover:scale-105`}>
                                                    <item.icon size={18} strokeWidth={isActive ? 2.5 : 2.2} />
                                                </div>
                                                {isExpanded && (
                                                    <span className={`font-black text-[13px] tracking-tight truncate flex-1 ${isActive ? 'text-white' : 'text-slate-950 group-hover:text-indigo-950'}`}>
                                                        {item.title}
                                                    </span>
                                                )}
                                            </div>

                                            {isExpanded && (
                                                <div className="relative z-10 shrink-0 ml-1">
                                                    <div className={`transition-transform duration-300 ${isOpen ? 'rotate-180' : 'rotate-0'}`}>
                                                        <ChevronDown size={14} className={isActive ? 'text-white' : 'text-slate-700 group-hover:text-indigo-600'} />
                                                    </div>
                                                </div>
                                            )}
                                        </div>

                                        {/* Submenu */}
                                        <AnimatePresence>
                                            {isOpen && isExpanded && (
                                                <motion.div
                                                    initial={{ height: 0, opacity: 0 }}
                                                    animate={{ height: 'auto', opacity: 1 }}
                                                    exit={{ height: 0, opacity: 0 }}
                                                    transition={{ duration: 0.2, ease: 'easeInOut' }}
                                                    className="ml-5 pl-2.5 border-l-2 border-indigo-100/90 overflow-hidden space-y-1 my-1"
                                                >
                                                    {item.submenu.map((sub) => {
                                                        const isSubActive = location.pathname === sub.path;
                                                        return (
                                                            <NavLink
                                                                key={sub.path}
                                                                to={sub.path}
                                                                onClick={onClose}
                                                                className={`block w-full text-left px-2.5 py-1.5 text-[12px] font-bold transition-all duration-200 rounded-lg cursor-pointer truncate ${
                                                                    isSubActive
                                                                        ? 'bg-gradient-to-r from-blue-600 via-indigo-600 to-purple-600 text-white font-black shadow-xs'
                                                                        : 'text-slate-900 hover:bg-gradient-to-r hover:from-blue-50 hover:via-indigo-50/90 hover:to-purple-50 hover:text-blue-700 hover:font-black hover:translate-x-1 hover:shadow-2xs'
                                                                }`}
                                                            >
                                                                {sub.title}
                                                            </NavLink>
                                                        );
                                                    })}
                                                </motion.div>
                                            )}
                                        </AnimatePresence>
                                    </div>
                                ) : (
                                    <NavLink
                                        to={item.path}
                                        end
                                        onClick={onClose}
                                        title={!isExpanded ? item.title : undefined}
                                        className={({ isActive }) =>
                                            `flex items-center ${isExpanded ? 'justify-between px-2.5' : 'justify-center px-0'} py-2 my-1 cursor-pointer group transition-all duration-200 rounded-xl relative border ${
                                                isActive
                                                    ? 'bg-slate-950 text-white border-slate-900 shadow-sm'
                                                    : 'border-transparent text-slate-950 hover:bg-gradient-to-r hover:from-blue-50/90 hover:via-indigo-50/80 hover:to-purple-50/80 hover:text-indigo-950 hover:border-indigo-100/80 hover:shadow-xs'
                                            }`
                                        }
                                    >
                                        {({ isActive }) => (
                                            <div className={`flex items-center ${isExpanded ? 'space-x-2.5' : 'justify-center'} relative z-10 w-full min-w-0`}>
                                                <div className={`shrink-0 transition-all duration-200 ${isActive ? 'text-white' : 'text-slate-950 group-hover:text-blue-600'} group-hover:scale-105`}>
                                                    <item.icon size={18} strokeWidth={isActive ? 2.5 : 2.2} />
                                                </div>
                                                {isExpanded && (
                                                    <span className={`font-black text-[13px] tracking-tight truncate flex-1 ${isActive ? 'text-white' : 'text-slate-950 group-hover:text-indigo-950'}`}>
                                                        {item.title}
                                                    </span>
                                                )}
                                            </div>
                                        )}
                                    </NavLink>
                                )}
                            </div>
                        );
                    })}
                </div>

                {/* Footer Profile */}
                <div className="p-2 border-t border-slate-200">
                    <div className={`flex items-center ${isExpanded ? 'justify-between' : 'justify-center'} px-1 py-1`}>
                        <div className="flex items-center gap-2">
                            <div className="w-8 h-8 rounded-full bg-white flex items-center justify-center border border-slate-300 overflow-hidden shrink-0 shadow-xs">
                                {(() => {
                                    const distSideUid = dist?.id || dist?.userId || dist?.username;
                                    const distSidePhoto = dist?.profilePhoto || dist?.photoUrl || (distSideUid ? localStorage.getItem(`rupiksha_photo_${distSideUid}`) : null);
                                    return distSidePhoto ? (
                                        <img src={distSidePhoto} alt="U" className="w-full h-full object-cover" />
                                    ) : (
                                        <span className="text-[10px] font-black text-black">{getInitials()}</span>
                                    );
                                })()}
                            </div>
                            {isExpanded && (
                                <div className="flex flex-col min-w-0">
                                    <span className="text-xs font-black text-black truncate">{dist?.name || 'Distributor'}</span>
                                    <span className="text-[9.5px] text-slate-500 font-bold">Distributor Node</span>
                                </div>
                            )}
                        </div>
                    </div>
                </div>
            </motion.aside>
        </>
    );
};

export default DistributorSidebar;
