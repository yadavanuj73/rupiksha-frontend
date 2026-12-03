import React from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { LayoutGrid, Zap, Smartphone, FileText, Landmark } from 'lucide-react';
import { motion } from 'framer-motion';

const TABS = [
    { id: 'dashboard', label: 'Home', icon: LayoutGrid, path: '/dashboard' },
    { id: 'aeps_services', label: 'Banking', icon: Landmark, path: '/aeps' },
    { id: 'utility', label: 'Utility', icon: Zap, path: '/utility' },
    { id: 'all_services', label: 'Services', icon: Smartphone, path: '/all-services' },
    { id: 'reports', label: 'Reports', icon: FileText, path: '/reports' },
];

export default function MobileBottomNav() {
    const location = useLocation();
    const navigate = useNavigate();

    const isActive = (path) => {
        if (path === '/dashboard') return location.pathname === '/dashboard';
        return location.pathname.startsWith(path);
    };

    return (
        <nav
            aria-label="Mobile quick navigation"
            className="lg:hidden fixed bottom-0 left-0 right-0 z-50 bg-white/95 backdrop-blur-xl border-t border-slate-200/80 shadow-[0_-4px_24px_rgba(0,0,0,0.06)]"
            style={{ paddingBottom: 'env(safe-area-inset-bottom, 0px)' }}
        >
            <div className="flex items-center justify-around px-1 sm:px-2 pt-2.5 pb-2.5 gap-0.5">
                {TABS.map(tab => {
                    const active = isActive(tab.path);
                    const Icon = tab.icon;
                    return (
                        <motion.button
                            key={tab.id}
                            type="button"
                            onClick={() => navigate(tab.path)}
                            whileTap={{ scale: 0.9 }}
                            className="flex flex-col items-center justify-center gap-1 flex-1 min-w-0 relative"
                        >
                            <div
                                className={`flex items-center justify-center w-10 sm:w-12 h-7 sm:h-8 rounded-2xl transition-all duration-300
                                ${active ? 'bg-blue-50 shadow-sm border border-blue-100' : 'bg-transparent'}`}
                            >
                                <Icon
                                    size={18}
                                    strokeWidth={active ? 2.5 : 2}
                                    className={`${active ? 'text-blue-600' : 'text-slate-400 hover:text-slate-600'}`}
                                />
                            </div>
                            <span
                                className={`text-[9px] font-black uppercase tracking-wider sm:tracking-widest truncate max-w-full transition-colors
                                ${active ? 'text-slate-800' : 'text-slate-400'}`}
                            >
                                {tab.label}
                            </span>
                            {active && (
                                <motion.div
                                    layoutId="bottomNavIndicator"
                                    className="absolute -top-2.5 w-7 h-1 rounded-full bg-blue-500 shadow-lg shadow-blue-500/20"
                                />
                            )}
                        </motion.button>
                    );
                })}
            </div>
        </nav>
    );
}
