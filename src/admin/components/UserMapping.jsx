import React, { useState, useEffect, useRef, useCallback, useMemo } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import confetti from 'canvas-confetti';
import {
    Network,
    Search,
    UserCheck,
    Users,
    Shield,
    Building2,
    Briefcase,
    CheckCircle2,
    AlertCircle,
    RefreshCw,
    X,
    ChevronLeft,
    ChevronRight,
    HelpCircle,
    MapPin,
    Phone,
    FileText,
    History,
    GitBranch
} from 'lucide-react';
import { userMappingService } from '../../services/apiService';

const USER_TYPE_CONFIG = {
    RETAILER: {
        id: 'RETAILER',
        label: 'Retailer',
        desc: 'Map Retailer under Admin, Distributor, Super Distributor or Employee',
        searchPlaceholder: 'Search Retailer by Mobile number, Party code, Name or User ID...',
        permittedParents: ['ADMIN', 'DISTRIBUTOR', 'SUPER_DISTRIBUTOR', 'EMPLOYEE'],
    },
    DISTRIBUTOR: {
        id: 'DISTRIBUTOR',
        label: 'Distributor',
        desc: 'Map Distributor under Admin, Super Distributor or Employee',
        searchPlaceholder: 'Search Distributor by Mobile number, Party code, Name or User ID...',
        permittedParents: ['ADMIN', 'SUPER_DISTRIBUTOR', 'EMPLOYEE'],
    },
    SUPER_DISTRIBUTOR: {
        id: 'SUPER_DISTRIBUTOR',
        label: 'Super Distributor',
        desc: 'Map Super Distributor under Admin or Employee',
        searchPlaceholder: 'Search Super Distributor by Mobile number, Party code, Name or User ID...',
        permittedParents: ['ADMIN', 'EMPLOYEE'],
    },
};

const PARENT_OPTION_CONFIG = {
    ADMIN: { id: 'ADMIN', label: 'Admin', icon: Shield, desc: 'Direct Admin mapping' },
    DISTRIBUTOR: { id: 'DISTRIBUTOR', label: 'Distributor', icon: Building2, desc: 'Assign under Distributor' },
    SUPER_DISTRIBUTOR: { id: 'SUPER_DISTRIBUTOR', label: 'Super Distributor', icon: Users, desc: 'Assign under Super Distributor' },
    EMPLOYEE: { id: 'EMPLOYEE', label: 'Employee', icon: Briefcase, desc: 'National / State / Zonal Head' },
};

const EMPLOYEE_ROLE_FILTERS = [
    { id: 'ALL', label: 'All Heads' },
    { id: 'NATIONAL_HEADER', label: 'National Head' },
    { id: 'STATE_HEADER', label: 'State Head' },
    { id: 'REGIONAL_HEADER', label: 'Zonal Head' },
];

const formatRoleLabel = (role) => {
    const r = String(role || '').toUpperCase();
    if (r === 'RETAILER') return 'Retailer';
    if (r === 'DISTRIBUTOR') return 'Distributor';
    if (r === 'SUPER_DISTRIBUTOR') return 'Super Distributor';
    if (r === 'ADMIN') return 'Admin';
    if (r === 'EMPLOYEE') return 'Employee';
    return role || '—';
};

const UserMapping = () => {
    // ── Form State ──
    const [selectedUserType, setSelectedUserType] = useState('RETAILER');

    // Step 1: Source User Search & Selection (Retailer / Distributor / Super Distributor)
    const [userSearch, setUserSearch] = useState('');
    const [userSuggestions, setUserSuggestions] = useState([]);
    const [userSearching, setUserSearching] = useState(false);
    const [userSearchError, setUserSearchError] = useState(null);
    const [selectedUser, setSelectedUser] = useState(null);
    const [showUserDropdown, setShowUserDropdown] = useState(false);
    const userAbortRef = useRef(null);

    // Step 2: Target Parent Role & Parent Selection
    const [targetRole, setTargetRole] = useState('ADMIN');
    const [parentSearch, setParentSearch] = useState('');
    const [parentSuggestions, setParentSuggestions] = useState([]);
    const [parentSearching, setParentSearching] = useState(false);
    const [parentSearchError, setParentSearchError] = useState(null);
    const [selectedParent, setSelectedParent] = useState(null);
    const [showParentDropdown, setShowParentDropdown] = useState(false);
    const parentAbortRef = useRef(null);

    // Employee filter state inside Step 2 when targetRole === 'EMPLOYEE'
    const [employeeRoleFilter, setEmployeeRoleFilter] = useState('ALL');
    const [employeeReloadTick, setEmployeeReloadTick] = useState(0);

    // Step 3: Remarks & Confirmation
    const [reason, setReason] = useState('');
    const [showConfirmModal, setShowConfirmModal] = useState(false);
    const [mappingSubmitting, setMappingSubmitting] = useState(false);
    const [mappingError, setMappingError] = useState(null);
    const [mappingSuccess, setMappingSuccess] = useState(null);

    // ── Section 2: Audit History Table State ──
    const [tableSearch, setTableSearch] = useState('');
    const [debouncedTableSearch, setDebouncedTableSearch] = useState('');
    const [tablePage, setTablePage] = useState(0);
    const [tableSize, setTableSize] = useState(10);
    const [tableLoading, setTableLoading] = useState(false);
    const [tableData, setTableData] = useState({ content: [], totalElements: 0, totalPages: 0 });
    const [tableError, setTableError] = useState(null);

    // Details Modal
    const [detailsModalUser, setDetailsModalUser] = useState(null);
    const [detailsLoading, setDetailsLoading] = useState(false);
    const [detailsData, setDetailsData] = useState(null);

    const formRef = useRef(null);
    const userInputRef = useRef(null);
    const parentInputRef = useRef(null);

    const currentUserTypeMeta = USER_TYPE_CONFIG[selectedUserType] || USER_TYPE_CONFIG.RETAILER;
    const permittedParentOptions = useMemo(
        () => currentUserTypeMeta.permittedParents.map((key) => PARENT_OPTION_CONFIG[key]),
        [currentUserTypeMeta]
    );

    // Ensure targetRole stays within permitted parents when switching user type
    useEffect(() => {
        if (!currentUserTypeMeta.permittedParents.includes(targetRole)) {
            setTargetRole('ADMIN');
            setSelectedParent(null);
            setParentSearch('');
            setParentSuggestions([]);
        }
    }, [currentUserTypeMeta, targetRole]);

    const triggerConfetti = () => {
        try {
            confetti({
                particleCount: 80,
                spread: 70,
                origin: { y: 0.6 }
            });
        } catch (_) {}
    };

    // ─── Step 1 Autocomplete Search (Debounced & Cancellable) ───
    useEffect(() => {
        const query = userSearch.trim();
        if (query.length < 2) {
            setUserSuggestions([]);
            setShowUserDropdown(false);
            setUserSearching(false);
            return;
        }

        const timer = setTimeout(() => {
            if (userAbortRef.current) {
                userAbortRef.current.abort();
            }
            const controller = new AbortController();
            userAbortRef.current = controller;

            setUserSearching(true);
            setUserSearchError(null);

            userMappingService.searchUsers(
                { role: selectedUserType, query, page: 0, size: 12 },
                controller.signal
            )
                .then(res => {
                    const list = res?.content || res?.data?.content || (Array.isArray(res) ? res : []);
                    setUserSuggestions(list);
                    setShowUserDropdown(true);
                })
                .catch(err => {
                    if (err.name !== 'AbortError') {
                        setUserSearchError(err?.message || `Failed to search ${currentUserTypeMeta.label.toLowerCase()}s`);
                    }
                })
                .finally(() => {
                    setUserSearching(false);
                });
        }, 300);

        return () => clearTimeout(timer);
    }, [userSearch, selectedUserType, currentUserTypeMeta.label]);

    // ─── Step 2 Parent Autocomplete Search (Partner & Employee) ───
    useEffect(() => {
        if (targetRole === 'ADMIN') {
            setParentSuggestions([]);
            setShowParentDropdown(false);
            setParentSearching(false);
            setParentSearchError(null);
            return;
        }

        const query = parentSearch.trim();
        if (targetRole !== 'EMPLOYEE' && query.length < 2) {
            setParentSuggestions([]);
            setShowParentDropdown(false);
            setParentSearching(false);
            return;
        }

        const delayMs = targetRole === 'EMPLOYEE' && query.length === 0 ? 0 : 280;
        const timer = setTimeout(() => {
            if (parentAbortRef.current) {
                parentAbortRef.current.abort();
            }
            const controller = new AbortController();
            parentAbortRef.current = controller;

            setParentSearching(true);
            setParentSearchError(null);

            let promise;
            if (targetRole === 'EMPLOYEE') {
                promise = userMappingService.searchEmployees(
                    {
                        query,
                        employeeRole: employeeRoleFilter,
                        userId: selectedUser?.id || '',
                        page: 0,
                        size: 30,
                    },
                    controller.signal
                );
            } else if (targetRole === 'DISTRIBUTOR') {
                promise = userMappingService.searchDistributors(query, 0, 12, controller.signal);
            } else {
                promise = userMappingService.searchSuperDistributors(query, 0, 12, controller.signal);
            }

            promise
                .then(res => {
                    const list = res?.content || res?.data?.content || (Array.isArray(res) ? res : []);
                    const filtered = targetRole !== 'EMPLOYEE' && selectedUser?.id
                        ? list.filter(item => item.id !== selectedUser.id)
                        : list;
                    setParentSuggestions(filtered);
                    if (targetRole !== 'EMPLOYEE') {
                        setShowParentDropdown(true);
                    }
                })
                .catch(err => {
                    if (err.name !== 'AbortError') {
                        setParentSearchError(err?.message || 'Failed to load eligible parents');
                    }
                })
                .finally(() => {
                    setParentSearching(false);
                });
        }, delayMs);

        return () => clearTimeout(timer);
    }, [parentSearch, targetRole, employeeRoleFilter, selectedUser?.id, employeeReloadTick]);

    // ─── Debounce Table Search Input (300ms) ───
    useEffect(() => {
        const timer = setTimeout(() => {
            setDebouncedTableSearch(tableSearch.trim());
        }, 300);
        return () => clearTimeout(timer);
    }, [tableSearch]);

    // ─── Fetch Audit History Data ───
    const fetchTableData = useCallback(() => {
        setTableLoading(true);
        setTableError(null);

        userMappingService.getMappingHistory({
            search: debouncedTableSearch,
            page: tablePage,
            size: tableSize
        })
            .then(res => {
                setTableData({
                    content: res?.content || [],
                    totalElements: res?.totalElements || 0,
                    totalPages: res?.totalPages || 0
                });
            })
            .catch(err => {
                setTableError(err?.message || 'Failed to load mapping history');
            })
            .finally(() => setTableLoading(false));
    }, [debouncedTableSearch, tablePage, tableSize]);

    useEffect(() => {
        fetchTableData();
    }, [fetchTableData]);

    // ─── Handlers ───
    const handleSelectUserType = (userTypeId) => {
        if (userTypeId === selectedUserType) return;
        setSelectedUserType(userTypeId);
        setSelectedUser(null);
        setUserSearch('');
        setUserSuggestions([]);
        setUserSearchError(null);
        setShowUserDropdown(false);
        setTargetRole('ADMIN');
        setSelectedParent(null);
        setParentSearch('');
        setParentSuggestions([]);
        setParentSearchError(null);
        setEmployeeRoleFilter('ALL');
        setMappingError(null);
    };

    const handleSelectUser = (item) => {
        setSelectedUser(item);
        setUserSearch('');
        setShowUserDropdown(false);
        setMappingError(null);
        // Clear any previously selected parent if self or territory could mismatch
        setSelectedParent(null);
    };

    const handleSelectParent = (parent) => {
        if (targetRole === 'EMPLOYEE' && selectedUser && parent.territoryEligible === false) {
            setMappingError(parent.eligibilityReason || 'Selected Employee territory does not cover this user.');
            return;
        }
        setSelectedParent(parent);
        if (targetRole !== 'EMPLOYEE') {
            setParentSearch('');
        }
        setShowParentDropdown(false);
        setMappingError(null);
    };

    const handleResetForm = () => {
        setSelectedUser(null);
        setUserSearch('');
        setUserSuggestions([]);
        setTargetRole('ADMIN');
        setSelectedParent(null);
        setParentSearch('');
        setParentSuggestions([]);
        setEmployeeRoleFilter('ALL');
        setReason('');
        setMappingError(null);
    };

    const handleViewDetails = (userId) => {
        if (!userId) return;
        setDetailsModalUser(userId);
        setDetailsLoading(true);
        setDetailsData(null);
        userMappingService.getMappingDetails(userId)
            .then(data => setDetailsData(data))
            .catch(err => console.error(err))
            .finally(() => setDetailsLoading(false));
    };

    const mappingActionLabel = useMemo(() => {
        if (!selectedUser) return 'Initial Mapping';
        const ownerRole = String(selectedUser.currentOwnerRole || '').toUpperCase();
        if (!selectedUser.currentOwnerName || ownerRole === 'ADMIN' && selectedUser.currentOwnerName.includes('Direct')) {
            return 'Initial / Direct Reassignment';
        }
        return 'Hierarchy Reassignment';
    }, [selectedUser]);

    const handleConfirmMapping = async () => {
        if (!selectedUser) return;
        if (targetRole !== 'ADMIN' && !selectedParent) {
            setMappingError(`Please select a ${formatRoleLabel(targetRole)} parent.`);
            setShowConfirmModal(false);
            return;
        }

        setMappingSubmitting(true);
        setMappingError(null);

        try {
            const payload = {
                userId: selectedUser.id,
                retailerId: selectedUser.id,
                sourceRole: selectedUserType,
                targetRole,
                targetParentId: targetRole === 'ADMIN' ? null : selectedParent?.id,
                reason: reason.trim() || undefined
            };

            const res = await userMappingService.mapUser(payload);
            setShowConfirmModal(false);
            triggerConfetti();

            const parentDisplayName = targetRole === 'ADMIN'
                ? 'System Admin'
                : targetRole === 'EMPLOYEE'
                    ? `${selectedParent?.fullName} (${selectedParent?.roleDisplayName || 'Employee'})`
                    : selectedParent?.fullName;

            setMappingSuccess({
                message: res?.message || `${currentUserTypeMeta.label} mapped successfully under ${formatRoleLabel(targetRole)}!`,
                user: `${selectedUser.fullName} (${currentUserTypeMeta.label})`,
                parent: parentDisplayName,
                downlinePreservedCount: res?.downlinePreservedCount || 0,
            });

            setTimeout(() => setMappingSuccess(null), 7000);
            window.dispatchEvent(new Event('membersUpdated'));
            fetchTableData();

            // Update selected user card live so consecutive checks reflect new parent
            setSelectedUser(prev => prev ? ({
                ...prev,
                currentOwnerId: res?.parentId || null,
                currentOwnerName: res?.parentName || (targetRole === 'ADMIN' ? 'System Admin' : selectedParent?.fullName),
                currentOwnerPartyCode: res?.parentPartyCode || (targetRole === 'ADMIN' ? 'RPADM' : (selectedParent?.employeeCode || selectedParent?.partyCode)),
                currentOwnerRole: targetRole,
                currentOwnerSubRole: res?.parentSubRole || (targetRole === 'EMPLOYEE' ? selectedParent?.roleDisplayName : null),
                currentOwnerTerritory: res?.parentTerritory || (targetRole === 'EMPLOYEE' ? selectedParent?.territoryLabel : null),
                assignedEmployeeId: targetRole === 'EMPLOYEE' ? selectedParent?.id : (targetRole === 'ADMIN' ? null : prev.assignedEmployeeId),
                assignedEmployeeName: targetRole === 'EMPLOYEE' ? selectedParent?.fullName : (targetRole === 'ADMIN' ? null : prev.assignedEmployeeName),
                assignedEmployeeCode: targetRole === 'EMPLOYEE' ? selectedParent?.employeeCode : (targetRole === 'ADMIN' ? null : prev.assignedEmployeeCode),
                assignedEmployeeRole: targetRole === 'EMPLOYEE' ? selectedParent?.roleDisplayName : (targetRole === 'ADMIN' ? null : prev.assignedEmployeeRole),
            }) : null);
            setSelectedParent(null);
            setParentSearch('');
            setReason('');
        } catch (err) {
            setShowConfirmModal(false);
            setMappingError(err?.message || 'Failed to update mapping hierarchy.');
        } finally {
            setMappingSubmitting(false);
        }
    };

    const getRoleBadgeStyle = (role) => {
        const r = (role || '').toUpperCase();
        if (r === 'ADMIN') return 'bg-blue-50 text-blue-700 border-blue-200';
        if (r === 'DISTRIBUTOR') return 'bg-amber-50 text-amber-700 border-amber-200';
        if (r === 'SUPER_DISTRIBUTOR') return 'bg-purple-50 text-purple-700 border-purple-200';
        if (r === 'EMPLOYEE' || r === 'NATIONAL_HEADER' || r === 'STATE_HEADER' || r === 'REGIONAL_HEADER') {
            return 'bg-emerald-50 text-emerald-700 border-emerald-200';
        }
        return 'bg-slate-50 text-slate-700 border-slate-200';
    };

    const isReadyToConfirm = Boolean(selectedUser) && (targetRole === 'ADMIN' || Boolean(selectedParent));

    return (
        <div className="space-y-6 sm:space-y-8 animate-in fade-in duration-200" ref={formRef}>
            {/* ── Page Header ── */}
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 bg-white p-5 sm:p-6 rounded-3xl border border-slate-100 shadow-[0_4px_25px_rgb(0,0,0,0.02)]">
                <div className="flex items-center gap-4 min-w-0">
                    <div className="w-12 h-12 sm:w-13 sm:h-13 rounded-2xl bg-indigo-600 flex items-center justify-center text-white shadow-lg shadow-indigo-600/20 shrink-0">
                        <Network size={24} className="sm:hidden" />
                        <Network size={26} className="hidden sm:block" />
                    </div>
                    <div className="min-w-0">
                        <div className="flex flex-wrap items-center gap-2">
                            <h1 className="text-xl sm:text-2xl font-black text-slate-900 tracking-tight">User Mapping</h1>
                            <span className="px-2.5 py-0.5 rounded-full text-[10px] font-black uppercase tracking-wider bg-indigo-50 text-indigo-700 border border-indigo-200">
                                Hierarchy Engine
                            </span>
                        </div>
                        <p className="text-xs font-semibold text-slate-500 mt-1">
                            Map Retailers, Distributors, and Super Distributors under Admin, Partner Hierarchy, or Eligible Employees.
                        </p>
                    </div>
                </div>

                <div className="flex items-center gap-3 self-end sm:self-auto shrink-0">
                    <button
                        onClick={() => {
                            fetchTableData();
                            if (targetRole === 'EMPLOYEE') setEmployeeReloadTick((t) => t + 1);
                        }}
                        className="px-4 py-2.5 bg-slate-50 hover:bg-slate-100 text-slate-700 rounded-2xl border border-slate-200 text-xs font-bold transition-all flex items-center gap-2 cursor-pointer"
                        title="Refresh data"
                    >
                        <RefreshCw size={14} className={tableLoading ? 'animate-spin text-indigo-600' : ''} />
                        <span>Refresh</span>
                    </button>
                </div>
            </div>

            {/* ── Success Notification Banner ── */}
            <AnimatePresence>
                {mappingSuccess && (
                    <motion.div
                        initial={{ opacity: 0, y: -10 }}
                        animate={{ opacity: 1, y: 0 }}
                        exit={{ opacity: 0, y: -10 }}
                        className="bg-emerald-50 border border-emerald-200 text-emerald-900 p-4 rounded-2xl flex items-center justify-between gap-3 shadow-sm"
                    >
                        <div className="flex items-start sm:items-center gap-3 min-w-0">
                            <CheckCircle2 size={20} className="text-emerald-600 shrink-0 mt-0.5 sm:mt-0" />
                            <div className="min-w-0">
                                <p className="text-xs font-black uppercase tracking-wider break-words">{mappingSuccess.message}</p>
                                <p className="text-xs text-emerald-700 font-medium break-words">
                                    <strong>{mappingSuccess.user}</strong> is now mapped under <strong>{mappingSuccess.parent}</strong>.
                                    {mappingSuccess.downlinePreservedCount > 0 && (
                                        <span> ({mappingSuccess.downlinePreservedCount} connected downline members preserved and propagated.)</span>
                                    )}
                                </p>
                            </div>
                        </div>
                        <button onClick={() => setMappingSuccess(null)} className="text-emerald-600 hover:text-emerald-800 p-1 cursor-pointer shrink-0">
                            <X size={16} />
                        </button>
                    </motion.div>
                )}
            </AnimatePresence>

            {/* ── Error Banner ── */}
            <AnimatePresence>
                {mappingError && (
                    <motion.div
                        initial={{ opacity: 0, y: -10 }}
                        animate={{ opacity: 1, y: 0 }}
                        exit={{ opacity: 0, y: -10 }}
                        className="bg-rose-50 border border-rose-200 text-rose-900 p-4 rounded-2xl flex items-center justify-between gap-3 shadow-sm"
                    >
                        <div className="flex items-start sm:items-center gap-3 min-w-0">
                            <AlertCircle size={20} className="text-rose-600 shrink-0 mt-0.5 sm:mt-0" />
                            <p className="text-xs font-bold break-words">{mappingError}</p>
                        </div>
                        <button onClick={() => setMappingError(null)} className="text-rose-600 hover:text-rose-800 p-1 cursor-pointer shrink-0">
                            <X size={16} />
                        </button>
                    </motion.div>
                )}
            </AnimatePresence>

            {/* ── SECTION 1: MAPPING FORM ── */}
            <div className="bg-white rounded-3xl border border-slate-100 shadow-[0_4px_25px_rgb(0,0,0,0.02)] p-5 sm:p-6 md:p-8 space-y-6 sm:space-y-8">
                {/* User Type Selection */}
                <div className="space-y-3">
                    <label className="text-[11px] font-black uppercase tracking-wider text-slate-500 block">
                        Select User Type to Map
                    </label>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                        {Object.values(USER_TYPE_CONFIG).map((ut) => (
                            <button
                                key={ut.id}
                                type="button"
                                onClick={() => handleSelectUserType(ut.id)}
                                className={`text-left p-4 rounded-2xl border transition-all cursor-pointer ${
                                    selectedUserType === ut.id
                                        ? 'border-indigo-600 bg-indigo-50/50 shadow-sm ring-2 ring-indigo-600/10'
                                        : 'border-slate-200 bg-slate-50/60 hover:bg-slate-100/70 hover:border-slate-300'
                                }`}
                            >
                                <div className="flex items-center justify-between mb-1">
                                    <span className="text-sm font-black text-slate-800">{ut.label}</span>
                                    {selectedUserType === ut.id && (
                                        <CheckCircle2 size={16} className="text-indigo-600 shrink-0" />
                                    )}
                                </div>
                                <p className="text-[11px] text-slate-500 font-medium">{ut.desc}</p>
                            </button>
                        ))}
                    </div>
                </div>

                {/* ── VERTICAL STACK: STEP 1 -> STEP 2 -> STEP 3 ── */}
                <div className="border-t border-slate-100 pt-6 space-y-8">
                    {/* ── STEP 1: Select User (Retailer / Distributor / Super Distributor) ── */}
                    <div className="space-y-4">
                        <div className="flex items-center justify-between gap-2">
                            <div className="flex items-center gap-2 min-w-0">
                                <span className="w-6 h-6 rounded-full bg-indigo-600 text-white text-xs font-black flex items-center justify-center shrink-0">
                                    1
                                </span>
                                <h3 className="text-sm font-black text-slate-900 uppercase tracking-tight">
                                    Select {currentUserTypeMeta.label}
                                </h3>
                            </div>
                            {selectedUser && (
                                <button
                                    type="button"
                                    onClick={() => setSelectedUser(null)}
                                    className="text-xs font-bold text-indigo-600 hover:text-indigo-800 transition-colors cursor-pointer shrink-0"
                                >
                                    Change {currentUserTypeMeta.label}
                                </button>
                            )}
                        </div>

                        {!selectedUser ? (
                            <div className="relative" ref={userInputRef}>
                                <div className="relative">
                                    <input
                                        type="text"
                                        value={userSearch}
                                        onChange={(e) => setUserSearch(e.target.value)}
                                        onFocus={() => {
                                            if (userSuggestions.length > 0) setShowUserDropdown(true);
                                        }}
                                        placeholder={currentUserTypeMeta.searchPlaceholder}
                                        className="w-full pl-11 pr-10 py-3.5 bg-slate-50/70 border border-slate-200 rounded-2xl text-xs font-semibold text-slate-800 outline-none focus:border-indigo-600 focus:bg-white focus:ring-4 focus:ring-indigo-600/10 transition-all placeholder:text-slate-400"
                                    />
                                    <Search size={18} className="absolute left-4 top-1/2 -translate-y-1/2 text-slate-400" />
                                    {userSearching && (
                                        <RefreshCw size={16} className="absolute right-3.5 top-1/2 -translate-y-1/2 text-indigo-600 animate-spin" />
                                    )}
                                    {userSearch && !userSearching && (
                                        <button
                                            type="button"
                                            onClick={() => { setUserSearch(''); setUserSuggestions([]); setShowUserDropdown(false); }}
                                            className="absolute right-3.5 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600 cursor-pointer"
                                        >
                                            <X size={16} />
                                        </button>
                                    )}
                                </div>

                                <AnimatePresence>
                                    {showUserDropdown && (
                                        <motion.div
                                            initial={{ opacity: 0, y: 5 }}
                                            animate={{ opacity: 1, y: 0 }}
                                            exit={{ opacity: 0, y: 5 }}
                                            className="absolute z-30 left-0 right-0 mt-2 bg-white border border-slate-200 rounded-2xl shadow-xl max-h-72 overflow-y-auto divide-y divide-slate-100"
                                        >
                                            {userSuggestions.length > 0 ? (
                                                userSuggestions.map((item) => (
                                                    <div
                                                        key={item.id}
                                                        onClick={() => handleSelectUser(item)}
                                                        className="p-3.5 hover:bg-indigo-50/60 cursor-pointer transition-colors flex flex-col sm:flex-row sm:items-start justify-between gap-3"
                                                    >
                                                        <div className="space-y-1 flex-1 min-w-0">
                                                            <div className="flex flex-wrap items-center gap-2">
                                                                <span className="text-xs font-black text-slate-900">{item.fullName}</span>
                                                                <span className="text-[10px] font-mono font-bold text-indigo-600 bg-indigo-50 px-1.5 py-0.5 rounded border border-indigo-100">
                                                                    {item.partyCode || '—'}
                                                                </span>
                                                                <span className={`text-[9px] px-1.5 py-0.5 rounded font-black border ${getRoleBadgeStyle(item.role)}`}>
                                                                    {item.role}
                                                                </span>
                                                            </div>
                                                            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-slate-500 font-medium">
                                                                <span className="flex items-center gap-1">
                                                                    <Phone size={11} className="text-slate-400" />
                                                                    {item.mobile}
                                                                </span>
                                                                <span className="flex items-center gap-1 min-w-0">
                                                                    <MapPin size={11} className="text-slate-400 shrink-0" />
                                                                    <span className="truncate">{item.address}</span>
                                                                </span>
                                                            </div>
                                                            <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[10px] text-slate-400 font-medium">
                                                                <span>
                                                                    Current Parent: <span className="font-bold text-slate-600">{item.currentOwnerName}</span> ({item.currentOwnerRole}{item.currentOwnerSubRole ? ` · ${item.currentOwnerSubRole}` : ''})
                                                                </span>
                                                                {(item.downlineDistributorCount > 0 || item.downlineRetailerCount > 0) && (
                                                                    <span className="text-indigo-600 font-bold">
                                                                        Downline: {item.downlineDistributorCount > 0 ? `${item.downlineDistributorCount} Dist · ` : ''}{item.downlineRetailerCount || 0} Retailers
                                                                    </span>
                                                                )}
                                                            </div>
                                                        </div>
                                                        <button
                                                            type="button"
                                                            className="self-start px-3 py-1 bg-indigo-600 text-white text-[10px] font-bold rounded-lg hover:bg-indigo-700 shrink-0 cursor-pointer"
                                                        >
                                                            Select
                                                        </button>
                                                    </div>
                                                ))
                                            ) : (
                                                <div className="p-6 text-center text-xs text-slate-400">
                                                    No {currentUserTypeMeta.label.toLowerCase()} found matching "{userSearch}"
                                                </div>
                                            )}
                                        </motion.div>
                                    )}
                                </AnimatePresence>
                                {userSearchError && (
                                    <p className="text-[11px] font-bold text-rose-500 mt-1">{userSearchError}</p>
                                )}
                            </div>
                        ) : (
                            /* Selected Source User Card */
                            <div className="bg-indigo-50/50 border-2 border-indigo-200/80 rounded-2xl p-4 sm:p-5 space-y-3 shadow-sm">
                                <div className="flex flex-col sm:flex-row sm:items-start justify-between gap-3">
                                    <div className="flex items-center gap-3 min-w-0">
                                        <div className="w-10 h-10 rounded-xl bg-indigo-600 text-white font-black text-sm flex items-center justify-center shadow-md shrink-0">
                                            {selectedUser.fullName?.charAt(0) || currentUserTypeMeta.label.charAt(0)}
                                        </div>
                                        <div className="min-w-0">
                                            <div className="flex flex-wrap items-center gap-2">
                                                <h4 className="text-sm font-black text-slate-900 break-words">{selectedUser.fullName}</h4>
                                                <span className={`px-2 py-0.5 rounded text-[9px] font-black uppercase border ${getRoleBadgeStyle(selectedUser.role || selectedUserType)}`}>
                                                    {selectedUser.role || selectedUserType}
                                                </span>
                                            </div>
                                            <div className="flex flex-wrap items-center gap-2 mt-0.5">
                                                <span className="text-[11px] font-mono font-bold text-indigo-700 bg-white px-1.5 py-0.5 rounded border border-indigo-200">
                                                    {selectedUser.partyCode || '—'}
                                                </span>
                                                <span className="text-xs text-slate-600 font-semibold">{selectedUser.mobile}</span>
                                                {selectedUser.id && (
                                                    <span className="text-[10px] font-mono text-slate-400 break-all">
                                                        ID: {selectedUser.id}
                                                    </span>
                                                )}
                                            </div>
                                        </div>
                                    </div>
                                    <span className="self-start px-2.5 py-0.5 bg-emerald-100 text-emerald-800 text-[10px] font-black rounded-full uppercase shrink-0">
                                        Selected
                                    </span>
                                </div>

                                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs pt-2 border-t border-indigo-100/80 text-slate-600 font-medium">
                                    <div className="min-w-0">
                                        <span className="text-[10px] font-black uppercase text-indigo-400 block tracking-wider">Location &amp; Address</span>
                                        <span className="block break-words">
                                            {selectedUser.stateName ? `${selectedUser.city ? `${selectedUser.city}, ` : ''}${selectedUser.stateName}` : (selectedUser.address || '—')}
                                        </span>
                                    </div>
                                    <div className="min-w-0">
                                        <span className="text-[10px] font-black uppercase text-indigo-400 block tracking-wider">Current Parent Hierarchy</span>
                                        <span className="font-bold text-slate-800 block break-words">
                                            {selectedUser.currentOwnerName || 'Admin / Direct'}
                                            {selectedUser.currentOwnerRole ? ` (${selectedUser.currentOwnerRole}${selectedUser.currentOwnerSubRole ? ` · ${selectedUser.currentOwnerSubRole}` : ''})` : ''}
                                        </span>
                                        {selectedUser.currentOwnerPartyCode && selectedUser.currentOwnerPartyCode !== '—' && (
                                            <span className="text-[10px] font-mono text-slate-500">{selectedUser.currentOwnerPartyCode}</span>
                                        )}
                                    </div>
                                    <div className="min-w-0">
                                        <span className="text-[10px] font-black uppercase text-indigo-400 block tracking-wider">
                                            {selectedUserType === 'RETAILER' ? 'Employee Assignment' : 'Connected Downline'}
                                        </span>
                                        {selectedUserType === 'RETAILER' ? (
                                            <span className="font-semibold text-slate-700 block">
                                                {selectedUser.assignedEmployeeName
                                                    ? `${selectedUser.assignedEmployeeName} (${selectedUser.assignedEmployeeCode || 'EMP'})`
                                                    : 'Direct / Partner Upline Only'}
                                            </span>
                                        ) : (
                                            <span className="font-bold text-indigo-700 flex items-center gap-1.5">
                                                <GitBranch size={13} className="shrink-0" />
                                                {selectedUserType === 'SUPER_DISTRIBUTOR'
                                                    ? `${selectedUser.downlineDistributorCount || 0} Distributors · ${selectedUser.downlineRetailerCount || 0} Retailers`
                                                    : `${selectedUser.downlineRetailerCount || 0} Retailers`}
                                            </span>
                                        )}
                                    </div>
                                </div>
                            </div>
                        )}
                    </div>

                    {/* ── STEP 2: Select Target Parent ── */}
                    <div className="space-y-4 pt-6 border-t border-slate-100">
                        <div className="flex items-center gap-2">
                            <span className="w-6 h-6 rounded-full bg-indigo-600 text-white text-xs font-black flex items-center justify-center shrink-0">
                                2
                            </span>
                            <h3 className="text-sm font-black text-slate-900 uppercase tracking-tight">
                                Map To (Target Parent)
                            </h3>
                        </div>

                        {/* Permitted Parent Role Cards */}
                        <div className={`grid grid-cols-1 gap-3 ${
                            permittedParentOptions.length === 4
                                ? 'sm:grid-cols-2 lg:grid-cols-4'
                                : permittedParentOptions.length === 3
                                    ? 'sm:grid-cols-3'
                                    : 'sm:grid-cols-2'
                        }`}>
                            {permittedParentOptions.map((opt) => (
                                <button
                                    key={opt.id}
                                    type="button"
                                    onClick={() => {
                                        setTargetRole(opt.id);
                                        setSelectedParent(null);
                                        setParentSearch('');
                                        setParentSuggestions([]);
                                        setMappingError(null);
                                    }}
                                    className={`p-3.5 rounded-2xl border text-center transition-all cursor-pointer flex flex-col items-center justify-center gap-1.5 ${
                                        targetRole === opt.id
                                            ? 'border-indigo-600 bg-indigo-600 text-white shadow-md ring-2 ring-indigo-600/20'
                                            : 'border-slate-200 bg-slate-50/60 text-slate-700 hover:bg-slate-100 hover:border-slate-300'
                                    }`}
                                >
                                    <opt.icon size={20} className={targetRole === opt.id ? 'text-white' : 'text-slate-500'} />
                                    <span className="text-xs font-black">{opt.label}</span>
                                    <span className={`text-[10px] font-medium ${targetRole === opt.id ? 'text-indigo-100' : 'text-slate-400'}`}>
                                        {opt.desc}
                                    </span>
                                </button>
                            ))}
                        </div>

                        {/* Target Option: ADMIN */}
                        {targetRole === 'ADMIN' && (
                            <div className="bg-slate-50/80 border border-slate-200 rounded-2xl p-4 text-xs space-y-1.5">
                                <div className="flex items-center gap-2 text-indigo-700 font-black">
                                    <Shield size={16} />
                                    <span>Direct Admin Mapping</span>
                                </div>
                                <p className="text-slate-600 font-medium">
                                    The selected <strong>{currentUserTypeMeta.label}</strong> will be mapped directly under <strong>System Admin</strong>.
                                    {selectedUserType !== 'RETAILER'
                                        ? ' All existing connected downlines remain attached to this partner and previous partner/employee access will be updated.'
                                        : ' Any previous Distributor, Super Distributor, or Employee upline link will be replaced cleanly.'}
                                </p>
                            </div>
                        )}

                        {/* Target Option: DISTRIBUTOR or SUPER_DISTRIBUTOR */}
                        {(targetRole === 'DISTRIBUTOR' || targetRole === 'SUPER_DISTRIBUTOR') && (
                            <div className="space-y-3">
                                {!selectedParent ? (
                                    <div className="relative" ref={parentInputRef}>
                                        <label className="text-[10px] font-black uppercase text-slate-400 block mb-1 tracking-wider">
                                            Search Active {formatRoleLabel(targetRole)}
                                        </label>
                                        <div className="relative">
                                            <input
                                                type="text"
                                                value={parentSearch}
                                                onChange={(e) => setParentSearch(e.target.value)}
                                                onFocus={() => {
                                                    if (parentSuggestions.length > 0) setShowParentDropdown(true);
                                                }}
                                                placeholder={`Search ${formatRoleLabel(targetRole)} by Mobile, Party code, Name or User ID...`}
                                                className="w-full pl-11 pr-10 py-3.5 bg-slate-50/70 border border-slate-200 rounded-2xl text-xs font-semibold text-slate-800 outline-none focus:border-indigo-600 focus:bg-white focus:ring-4 focus:ring-indigo-600/10 transition-all placeholder:text-slate-400"
                                            />
                                            <Search size={18} className="absolute left-4 top-1/2 -translate-y-1/2 text-slate-400" />
                                            {parentSearching && (
                                                <RefreshCw size={16} className="absolute right-3.5 top-1/2 -translate-y-1/2 text-indigo-600 animate-spin" />
                                            )}
                                        </div>

                                        <AnimatePresence>
                                            {showParentDropdown && (
                                                <motion.div
                                                    initial={{ opacity: 0, y: 5 }}
                                                    animate={{ opacity: 1, y: 0 }}
                                                    exit={{ opacity: 0, y: 5 }}
                                                    className="absolute z-30 left-0 right-0 mt-2 bg-white border border-slate-200 rounded-2xl shadow-xl max-h-72 overflow-y-auto divide-y divide-slate-100"
                                                >
                                                    {parentSuggestions.length > 0 ? (
                                                        parentSuggestions.map((item) => (
                                                            <div
                                                                key={item.id}
                                                                onClick={() => handleSelectParent(item)}
                                                                className="p-3.5 hover:bg-indigo-50/60 cursor-pointer transition-colors flex flex-col sm:flex-row sm:items-start justify-between gap-3"
                                                            >
                                                                <div className="space-y-1 flex-1 min-w-0">
                                                                    <div className="flex flex-wrap items-center gap-2">
                                                                        <span className="text-xs font-black text-slate-900">{item.fullName}</span>
                                                                        <span className="text-[10px] font-mono font-bold text-indigo-600 bg-indigo-50 px-1.5 py-0.5 rounded border border-indigo-100">
                                                                            {item.partyCode || '—'}
                                                                        </span>
                                                                        <span className="text-[9px] px-1.5 py-0.5 rounded font-black bg-emerald-50 text-emerald-700 border border-emerald-200">
                                                                            {item.status}
                                                                        </span>
                                                                    </div>
                                                                    <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-slate-500 font-medium">
                                                                        <span className="flex items-center gap-1">
                                                                            <Phone size={11} className="text-slate-400" />
                                                                            {item.mobile}
                                                                        </span>
                                                                        <span className="flex items-center gap-1 min-w-0">
                                                                            <MapPin size={11} className="text-slate-400 shrink-0" />
                                                                            <span className="truncate">{item.address}</span>
                                                                        </span>
                                                                    </div>
                                                                    {item.assignedEmployeeName && (
                                                                        <div className="text-[10px] text-emerald-700 font-semibold">
                                                                            Employee Hierarchy: {item.assignedEmployeeName} ({item.assignedEmployeeCode})
                                                                        </div>
                                                                    )}
                                                                </div>
                                                                <button
                                                                    type="button"
                                                                    className="self-start px-3 py-1 bg-indigo-600 text-white text-[10px] font-bold rounded-lg hover:bg-indigo-700 shrink-0 cursor-pointer"
                                                                >
                                                                    Select
                                                                </button>
                                                            </div>
                                                        ))
                                                    ) : (
                                                        <div className="p-6 text-center text-xs text-slate-400">
                                                            No eligible {formatRoleLabel(targetRole).toLowerCase()} found matching "{parentSearch}"
                                                        </div>
                                                    )}
                                                </motion.div>
                                            )}
                                        </AnimatePresence>
                                        {parentSearchError && (
                                            <p className="text-[11px] font-bold text-rose-500 mt-1">{parentSearchError}</p>
                                        )}
                                    </div>
                                ) : (
                                    <div className="bg-slate-50 border-2 border-indigo-200 rounded-2xl p-4 space-y-2">
                                        <div className="flex items-start justify-between gap-2">
                                            <div className="flex items-center gap-3 min-w-0">
                                                <div className="w-10 h-10 rounded-xl bg-indigo-600 text-white font-black text-sm flex items-center justify-center shrink-0">
                                                    {selectedParent.fullName?.charAt(0) || 'P'}
                                                </div>
                                                <div className="min-w-0">
                                                    <h4 className="text-xs font-black text-slate-900 break-words">{selectedParent.fullName}</h4>
                                                    <div className="flex flex-wrap items-center gap-2 mt-0.5">
                                                        <span className="text-[10px] font-mono font-bold text-indigo-700 bg-white px-1.5 py-0.5 rounded border border-indigo-200">
                                                            {selectedParent.partyCode}
                                                        </span>
                                                        <span className="text-xs text-slate-600 font-semibold">{selectedParent.mobile}</span>
                                                    </div>
                                                </div>
                                            </div>
                                            <button
                                                type="button"
                                                onClick={() => setSelectedParent(null)}
                                                className="text-xs font-bold text-indigo-600 hover:text-indigo-800 cursor-pointer shrink-0"
                                            >
                                                Change
                                            </button>
                                        </div>
                                        <p className="text-[11px] text-slate-500 break-words pt-1 border-t border-slate-200/60">
                                            <MapPin size={11} className="inline mr-1 text-slate-400" />
                                            {selectedParent.address}
                                        </p>
                                    </div>
                                )}
                            </div>
                        )}

                        {/* Target Option: EMPLOYEE (National Head, State Head, Zonal Head) */}
                        {targetRole === 'EMPLOYEE' && (
                            <div className="space-y-4">
                                {!selectedParent ? (
                                    <div className="bg-slate-50/70 border border-slate-200 rounded-2xl p-4 space-y-3">
                                        <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
                                            <label className="text-[10px] font-black uppercase text-slate-500 tracking-wider">
                                                Select Eligible Employee (National Head / State Head / Zonal Head)
                                            </label>
                                            <div className="flex flex-wrap gap-1.5">
                                                {EMPLOYEE_ROLE_FILTERS.map((erf) => (
                                                    <button
                                                        key={erf.id}
                                                        type="button"
                                                        onClick={() => setEmployeeRoleFilter(erf.id)}
                                                        className={`px-2.5 py-1 rounded-xl text-[11px] font-bold transition-all cursor-pointer border ${
                                                            employeeRoleFilter === erf.id
                                                                ? 'bg-indigo-600 text-white border-indigo-600 shadow-sm'
                                                                : 'bg-white text-slate-600 border-slate-200 hover:bg-slate-100'
                                                        }`}
                                                    >
                                                        {erf.label}
                                                    </button>
                                                ))}
                                            </div>
                                        </div>

                                        <div className="relative">
                                            <input
                                                type="text"
                                                value={parentSearch}
                                                onChange={(e) => setParentSearch(e.target.value)}
                                                placeholder="Search active Employee by Name, Employee Code (EMP-...), Mobile, State or Zone..."
                                                className="w-full pl-11 pr-10 py-3 bg-white border border-slate-200 rounded-2xl text-xs font-semibold text-slate-800 outline-none focus:border-indigo-600 focus:ring-4 focus:ring-indigo-600/10 transition-all placeholder:text-slate-400"
                                            />
                                            <Search size={17} className="absolute left-4 top-1/2 -translate-y-1/2 text-slate-400" />
                                            {parentSearching && (
                                                <RefreshCw size={15} className="absolute right-3.5 top-1/2 -translate-y-1/2 text-indigo-600 animate-spin" />
                                            )}
                                        </div>

                                        {parentSearchError && (
                                            <div className="p-3 bg-rose-50 border border-rose-200 rounded-xl text-xs font-bold text-rose-700 flex items-center justify-between">
                                                <span>{parentSearchError}</span>
                                                <button
                                                    type="button"
                                                    onClick={() => setEmployeeReloadTick((t) => t + 1)}
                                                    className="underline cursor-pointer"
                                                >
                                                    Retry
                                                </button>
                                            </div>
                                        )}

                                        <div className="bg-white border border-slate-200 rounded-2xl max-h-80 overflow-y-auto divide-y divide-slate-100">
                                            {parentSearching && parentSuggestions.length === 0 ? (
                                                <div className="p-6 text-center text-xs text-slate-400 flex items-center justify-center gap-2">
                                                    <RefreshCw size={15} className="animate-spin text-indigo-600" />
                                                    <span>Loading eligible active employees...</span>
                                                </div>
                                            ) : parentSuggestions.length > 0 ? (
                                                parentSuggestions.map((emp) => {
                                                    const isEligible = !selectedUser || emp.territoryEligible !== false;
                                                    return (
                                                        <div
                                                            key={emp.id}
                                                            onClick={() => isEligible && handleSelectParent(emp)}
                                                            className={`p-3.5 transition-colors flex flex-col sm:flex-row sm:items-center justify-between gap-3 ${
                                                                isEligible
                                                                    ? 'hover:bg-indigo-50/60 cursor-pointer'
                                                                    : 'bg-slate-50/80 opacity-65 cursor-not-allowed'
                                                            }`}
                                                        >
                                                            <div className="space-y-1 flex-1 min-w-0">
                                                                <div className="flex flex-wrap items-center gap-2">
                                                                    <span className="text-xs font-black text-slate-900">{emp.fullName}</span>
                                                                    <span className="text-[10px] font-mono font-bold text-indigo-700 bg-indigo-50 px-1.5 py-0.5 rounded border border-indigo-100">
                                                                        {emp.employeeCode}
                                                                    </span>
                                                                    <span className={`text-[9px] px-2 py-0.5 rounded font-black uppercase border ${getRoleBadgeStyle(emp.employeeRole)}`}>
                                                                        {emp.roleDisplayName || emp.employeeRole}
                                                                    </span>
                                                                </div>
                                                                <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-slate-500 font-medium">
                                                                    <span className="flex items-center gap-1">
                                                                        <Phone size={11} className="text-slate-400" />
                                                                        {emp.mobile}
                                                                    </span>
                                                                    <span className="flex items-center gap-1">
                                                                        <MapPin size={11} className="text-slate-400" />
                                                                        Territory: <strong className="text-slate-700">{emp.territoryLabel || 'All India'}</strong>
                                                                    </span>
                                                                    {emp.reportingManagerName && (
                                                                        <span className="text-[10px] text-slate-400">
                                                                            Reports to: {emp.reportingManagerName} ({emp.reportingManagerCode})
                                                                        </span>
                                                                    )}
                                                                </div>
                                                                {selectedUser && emp.eligibilityReason && (
                                                                    <div className={`text-[10px] font-bold ${isEligible ? 'text-emerald-700' : 'text-rose-600'}`}>
                                                                        {emp.eligibilityReason}
                                                                    </div>
                                                                )}
                                                            </div>
                                                            <button
                                                                type="button"
                                                                disabled={!isEligible}
                                                                onClick={(e) => {
                                                                    e.stopPropagation();
                                                                    if (isEligible) handleSelectParent(emp);
                                                                }}
                                                                className={`self-start sm:self-center px-3 py-1.5 text-[10px] font-black rounded-lg shrink-0 ${
                                                                    isEligible
                                                                        ? 'bg-indigo-600 text-white hover:bg-indigo-700 cursor-pointer'
                                                                        : 'bg-slate-200 text-slate-500 cursor-not-allowed'
                                                                }`}
                                                            >
                                                                {isEligible ? 'Select' : 'Out of Scope'}
                                                            </button>
                                                        </div>
                                                    );
                                                })
                                            ) : (
                                                <div className="p-6 text-center text-xs text-slate-400">
                                                    No active employees found matching filter/query.
                                                </div>
                                            )}
                                        </div>
                                    </div>
                                ) : (
                                    /* Selected Employee Card */
                                    <div className="bg-emerald-50/40 border-2 border-emerald-200 rounded-2xl p-4 space-y-2.5">
                                        <div className="flex items-start justify-between gap-3">
                                            <div className="flex items-center gap-3 min-w-0">
                                                <div className="w-10 h-10 rounded-xl bg-emerald-600 text-white font-black text-sm flex items-center justify-center shrink-0">
                                                    {selectedParent.fullName?.charAt(0) || 'E'}
                                                </div>
                                                <div className="min-w-0">
                                                    <div className="flex flex-wrap items-center gap-2">
                                                        <h4 className="text-xs font-black text-slate-900">{selectedParent.fullName}</h4>
                                                        <span className={`text-[9px] px-2 py-0.5 rounded font-black uppercase border ${getRoleBadgeStyle(selectedParent.employeeRole)}`}>
                                                            {selectedParent.roleDisplayName || selectedParent.employeeRole}
                                                        </span>
                                                    </div>
                                                    <div className="flex flex-wrap items-center gap-2 mt-0.5">
                                                        <span className="text-[10px] font-mono font-bold text-indigo-700 bg-white px-1.5 py-0.5 rounded border border-indigo-200">
                                                            {selectedParent.employeeCode}
                                                        </span>
                                                        <span className="text-xs text-slate-600 font-semibold">{selectedParent.mobile}</span>
                                                    </div>
                                                </div>
                                            </div>
                                            <button
                                                type="button"
                                                onClick={() => setSelectedParent(null)}
                                                className="text-xs font-bold text-indigo-600 hover:text-indigo-800 cursor-pointer shrink-0"
                                            >
                                                Change
                                            </button>
                                        </div>
                                        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-600 pt-2 border-t border-emerald-200/60">
                                            <span>
                                                <MapPin size={11} className="inline mr-1 text-emerald-600" />
                                                Assigned Territory: <strong>{selectedParent.territoryLabel || 'All India'}</strong>
                                            </span>
                                            {selectedParent.reportingManagerName && (
                                                <span>
                                                    Reporting Manager: <strong>{selectedParent.reportingManagerName}</strong> ({selectedParent.reportingManagerCode})
                                                </span>
                                            )}
                                        </div>
                                    </div>
                                )}
                            </div>
                        )}
                    </div>

                    {/* ── STEP 3: Confirm & Save ── */}
                    <div className="space-y-4 pt-6 border-t border-slate-100">
                        <div className="flex items-center gap-2">
                            <span className="w-6 h-6 rounded-full bg-indigo-600 text-white text-xs font-black flex items-center justify-center shrink-0">
                                3
                            </span>
                            <h3 className="text-sm font-black text-slate-900 uppercase tracking-tight">
                                Confirm and Save Mapping
                            </h3>
                        </div>

                        {/* Reason / Remarks Field */}
                        <div className="space-y-1">
                            <label className="text-[10px] font-black uppercase text-slate-400 block tracking-wider">
                                Reason / Remarks (Optional)
                            </label>
                            <input
                                type="text"
                                value={reason}
                                onChange={(e) => setReason(e.target.value)}
                                placeholder="e.g. Territory realignment, partner onboarding reassignment..."
                                className="w-full px-4 py-2.5 bg-slate-50/70 border border-slate-200 rounded-xl text-xs font-medium text-slate-800 outline-none focus:border-indigo-600 focus:bg-white"
                            />
                        </div>

                        {/* Inline Step 3 Review Preview when both selections are ready */}
                        {isReadyToConfirm && (
                            <div className="bg-slate-50/80 border border-slate-200 rounded-2xl p-4 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3 text-xs">
                                <div className="min-w-0">
                                    <span className="text-[10px] font-black uppercase text-slate-400 block">Selected {currentUserTypeMeta.label}</span>
                                    <span className="font-bold text-slate-900 block break-words">{selectedUser.fullName}</span>
                                    <span className="text-[10px] font-mono text-indigo-600">{selectedUser.partyCode || selectedUser.mobile}</span>
                                </div>
                                <div className="min-w-0">
                                    <span className="text-[10px] font-black uppercase text-slate-400 block">Current Parent</span>
                                    <span className="font-bold text-slate-700 block break-words">{selectedUser.currentOwnerName || 'Admin / Direct'}</span>
                                    <span className="text-[10px] text-slate-500">{selectedUser.currentOwnerRole || 'ADMIN'}</span>
                                </div>
                                <div className="min-w-0">
                                    <span className="text-[10px] font-black uppercase text-indigo-500 block">Selected New Parent</span>
                                    <span className="font-black text-indigo-700 block break-words">
                                        {targetRole === 'ADMIN'
                                            ? 'System Admin (Direct)'
                                            : selectedParent?.fullName}
                                    </span>
                                    <span className="text-[10px] font-mono text-slate-600">
                                        {targetRole === 'EMPLOYEE'
                                            ? `${selectedParent?.roleDisplayName} · ${selectedParent?.employeeCode}`
                                            : targetRole === 'ADMIN'
                                                ? 'ADMIN'
                                                : `${targetRole} · ${selectedParent?.partyCode || ''}`}
                                    </span>
                                </div>
                                <div className="min-w-0">
                                    <span className="text-[10px] font-black uppercase text-slate-400 block">Mapping Type</span>
                                    <span className="font-bold text-slate-800 block">{mappingActionLabel}</span>
                                    {selectedUserType !== 'RETAILER' && (
                                        <span className="text-[10px] text-emerald-700 font-semibold">Downline remains connected</span>
                                    )}
                                </div>
                            </div>
                        )}

                        {/* Submit Actions */}
                        <div className="pt-1 flex flex-col sm:flex-row items-stretch sm:items-center gap-3">
                            <button
                                type="button"
                                onClick={() => setShowConfirmModal(true)}
                                disabled={!isReadyToConfirm || mappingSubmitting}
                                className={`flex-1 py-3.5 px-6 rounded-2xl font-black text-xs uppercase tracking-wider transition-all flex items-center justify-center gap-2 ${
                                    !isReadyToConfirm || mappingSubmitting
                                        ? 'bg-slate-100 text-slate-400 cursor-not-allowed border border-slate-200'
                                        : 'bg-indigo-600 hover:bg-indigo-700 text-white shadow-lg shadow-indigo-600/20 active:scale-[0.99] cursor-pointer'
                                }`}
                            >
                                {mappingSubmitting ? (
                                    <>
                                        <RefreshCw size={15} className="animate-spin" />
                                        <span>Mapping User...</span>
                                    </>
                                ) : (
                                    <>
                                        <UserCheck size={16} />
                                        <span>Confirm &amp; Map User</span>
                                    </>
                                )}
                            </button>

                            {(selectedUser || selectedParent) && (
                                <button
                                    type="button"
                                    onClick={handleResetForm}
                                    className="py-3.5 px-4 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded-2xl text-xs font-bold transition-all cursor-pointer"
                                >
                                    Reset
                                </button>
                            )}
                        </div>
                    </div>
                </div>
            </div>

            {/* ── SECTION 2: AUDIT HISTORY TABLE ── */}
            <div className="bg-white rounded-3xl border border-slate-100 shadow-[0_4px_25px_rgb(0,0,0,0.02)] overflow-hidden space-y-4">
                <div className="p-4 sm:p-6 border-b border-slate-100 space-y-4">
                    <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
                        <div className="flex items-center gap-3 min-w-0">
                            <div className="w-10 h-10 rounded-2xl bg-indigo-50 border border-indigo-100 flex items-center justify-center text-indigo-600 shrink-0">
                                <History size={20} />
                            </div>
                            <div className="min-w-0">
                                <div className="flex flex-wrap items-center gap-2">
                                    <h2 className="text-base font-black text-slate-900 tracking-tight">Audit History</h2>
                                    <span className="px-2 py-0.5 rounded-full text-[10px] font-black uppercase tracking-wider bg-slate-100 text-slate-600">
                                        {tableData.totalElements} records
                                    </span>
                                </div>
                                <p className="text-xs text-slate-500 font-medium mt-0.5">
                                    Immutable historical log of all Retailer, Distributor, and Super Distributor hierarchy mapping actions.
                                </p>
                            </div>
                        </div>

                        <div className="flex flex-wrap items-center gap-3">
                            <div className="relative min-w-[200px] flex-1 sm:flex-initial">
                                <input
                                    type="text"
                                    value={tableSearch}
                                    onChange={(e) => { setTableSearch(e.target.value); setTablePage(0); }}
                                    placeholder="Filter by name, party code, employee..."
                                    className="w-full pl-9 pr-8 py-2 bg-slate-50 border border-slate-200 rounded-xl text-xs font-medium text-slate-800 outline-none focus:border-indigo-600 focus:bg-white"
                                />
                                <Search size={14} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
                                {tableSearch && (
                                    <button
                                        type="button"
                                        onClick={() => { setTableSearch(''); setTablePage(0); }}
                                        className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600 cursor-pointer"
                                    >
                                        <X size={14} />
                                    </button>
                                )}
                            </div>

                            <select
                                value={tableSize}
                                onChange={(e) => { setTableSize(Number(e.target.value)); setTablePage(0); }}
                                className="bg-slate-50 border border-slate-200 text-xs font-bold text-slate-700 py-2 px-2.5 rounded-xl outline-none cursor-pointer"
                            >
                                <option value={10}>10 / page</option>
                                <option value={25}>25 / page</option>
                                <option value={50}>50 / page</option>
                            </select>
                        </div>
                    </div>
                </div>

                {tableError && (
                    <div className="mx-4 sm:mx-6 p-3 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-xs font-bold">
                        {tableError}
                    </div>
                )}

                <div className="overflow-x-auto">
                    <table className="w-full text-left border-collapse min-w-[880px]">
                        <thead>
                            <tr className="bg-slate-50 text-[10px] font-black text-slate-500 uppercase tracking-wider border-y border-slate-200">
                                <th className="px-4 py-3 text-center">#</th>
                                <th className="px-4 py-3">Date &amp; Time</th>
                                <th className="px-4 py-3">Mapped User</th>
                                <th className="px-4 py-3">Party Code</th>
                                <th className="px-4 py-3">Mobile</th>
                                <th className="px-4 py-3">Previous Parent</th>
                                <th className="px-4 py-3">New Parent</th>
                                <th className="px-4 py-3">Action Type</th>
                                <th className="px-4 py-3">Admin</th>
                                <th className="px-4 py-3">Reason</th>
                                <th className="px-4 py-3 text-center">Audit Status</th>
                                <th className="px-4 py-3 text-right">Actions</th>
                            </tr>
                        </thead>
                        <tbody className="divide-y divide-slate-100 text-xs">
                            {tableLoading ? (
                                [...Array(5)].map((_, i) => (
                                    <tr key={i} className="animate-pulse">
                                        <td colSpan={12} className="px-4 py-4 text-center text-slate-300">
                                            Loading audit history...
                                        </td>
                                    </tr>
                                ))
                            ) : tableData.content.length > 0 ? (
                                tableData.content.map((item, index) => {
                                    const uName = item.userName || item.retailerName;
                                    const uRole = item.userRole || 'RETAILER';
                                    const uParty = item.userPartyCode || item.retailerPartyCode;
                                    const uMobile = item.userMobile || item.retailerMobile;
                                    const targetId = item.userId || item.retailerId;

                                    return (
                                        <tr key={item.mappingId || index} className="hover:bg-slate-50/70 transition-colors">
                                            <td className="px-4 py-3.5 text-center font-mono font-bold text-slate-400">
                                                {tablePage * tableSize + index + 1}
                                            </td>
                                            <td className="px-4 py-3.5 text-slate-600 font-mono text-[11px] whitespace-nowrap">
                                                {item.createdAt ? new Date(item.createdAt).toLocaleDateString('en-IN', {
                                                    day: '2-digit', month: 'short', year: 'numeric',
                                                    hour: '2-digit', minute: '2-digit'
                                                }) : '—'}
                                            </td>
                                            <td className="px-4 py-3.5">
                                                <div className="font-bold text-slate-900">{uName}</div>
                                                <span className={`inline-block mt-0.5 px-1.5 py-0.2 rounded text-[9px] font-black uppercase border ${getRoleBadgeStyle(uRole)}`}>
                                                    {uRole}
                                                </span>
                                            </td>
                                            <td className="px-4 py-3.5 font-mono text-indigo-600 font-bold">
                                                {uParty || '—'}
                                            </td>
                                            <td className="px-4 py-3.5 text-slate-600 font-medium">
                                                {uMobile || '—'}
                                            </td>
                                            <td className="px-4 py-3.5 text-slate-600">
                                                {item.previousParentName ? (
                                                    <div>
                                                        <span className="font-semibold text-slate-800">{item.previousParentName}</span>
                                                        <span className="block text-[10px] text-slate-400 font-mono">
                                                            {item.previousParentRole || ''}
                                                            {item.previousParentSubRole ? ` · ${item.previousParentSubRole}` : ''}
                                                            {item.previousParentPartyCode ? ` (${item.previousParentPartyCode})` : ''}
                                                        </span>
                                                    </div>
                                                ) : (
                                                    <span className="text-slate-400 italic">None / Initial</span>
                                                )}
                                            </td>
                                            <td className="px-4 py-3.5">
                                                <div className="font-bold text-slate-900">{item.newParentName}</div>
                                                <div className="flex flex-wrap items-center gap-1 mt-0.5">
                                                    <span className={`px-2 py-0.2 rounded text-[9px] font-black uppercase border ${getRoleBadgeStyle(item.newParentRole)}`}>
                                                        {item.newParentRole}
                                                    </span>
                                                    {item.newParentSubRole && (
                                                        <span className="text-[10px] text-slate-500 font-semibold">
                                                            {item.newParentSubRole}
                                                        </span>
                                                    )}
                                                    {item.newParentPartyCode && (
                                                        <span className="text-[10px] font-mono text-slate-400">
                                                            {item.newParentPartyCode}
                                                        </span>
                                                    )}
                                                </div>
                                            </td>
                                            <td className="px-4 py-3.5 font-semibold text-slate-700">
                                                {item.actionType}
                                            </td>
                                            <td className="px-4 py-3.5 font-mono font-bold text-slate-600">
                                                {item.mappedByAdminUsername || 'admin'}
                                            </td>
                                            <td className="px-4 py-3.5 text-slate-500 italic max-w-[150px] truncate" title={item.reason}>
                                                {item.reason || '—'}
                                            </td>
                                            <td className="px-4 py-3.5 text-center">
                                                <span className={`px-2 py-0.5 rounded-full text-[9px] font-black uppercase ${
                                                    item.status === 'ACTIVE'
                                                        ? 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                                                        : 'bg-slate-100 text-slate-500'
                                                }`}>
                                                    {item.status}
                                                </span>
                                            </td>
                                            <td className="px-4 py-3.5 text-right">
                                                {targetId ? (
                                                    <button
                                                        type="button"
                                                        onClick={() => handleViewDetails(targetId)}
                                                        className="px-2.5 py-1 bg-slate-100 hover:bg-indigo-50 hover:text-indigo-600 text-slate-700 rounded-lg text-[11px] font-bold transition-all cursor-pointer"
                                                        title="View Details"
                                                    >
                                                        Details
                                                    </button>
                                                ) : (
                                                    <span className="text-slate-400 text-xs">—</span>
                                                )}
                                            </td>
                                        </tr>
                                    );
                                })
                            ) : (
                                <tr>
                                    <td colSpan={12} className="p-12 text-center text-slate-400">
                                        <History size={36} className="mx-auto text-slate-300 mb-2" />
                                        <p className="font-bold text-sm text-slate-600">No mapping audit history found</p>
                                        <p className="text-xs text-slate-400 mt-1">Changes made to user hierarchies will appear here.</p>
                                    </td>
                                </tr>
                            )}
                        </tbody>
                    </table>
                </div>

                {tableData.totalPages > 1 && (
                    <div className="p-4 border-t border-slate-100 flex flex-col sm:flex-row items-center justify-between gap-3">
                        <span className="text-xs text-slate-500 font-medium">
                            Showing page <strong>{tablePage + 1}</strong> of <strong>{tableData.totalPages}</strong> ({tableData.totalElements} items)
                        </span>

                        <div className="flex items-center gap-1.5">
                            <button
                                type="button"
                                onClick={() => setTablePage(p => Math.max(0, p - 1))}
                                disabled={tablePage === 0}
                                className="p-2 rounded-xl border border-slate-200 text-slate-600 hover:bg-slate-50 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
                            >
                                <ChevronLeft size={16} />
                            </button>
                            <span className="px-3 py-1 bg-slate-100 rounded-xl text-xs font-black text-slate-700">
                                {tablePage + 1}
                            </span>
                            <button
                                type="button"
                                onClick={() => setTablePage(p => Math.min(tableData.totalPages - 1, p + 1))}
                                disabled={tablePage >= tableData.totalPages - 1}
                                className="p-2 rounded-xl border border-slate-200 text-slate-600 hover:bg-slate-50 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
                            >
                                <ChevronRight size={16} />
                            </button>
                        </div>
                    </div>
                )}
            </div>

            {/* ── CONFIRMATION MODAL ── */}
            <AnimatePresence>
                {showConfirmModal && selectedUser && (
                    <div className="fixed inset-0 z-50 overflow-y-auto flex items-center justify-center p-3 sm:p-4 bg-black/60 backdrop-blur-sm">
                        <motion.div
                            initial={{ opacity: 0, scale: 0.95 }}
                            animate={{ opacity: 1, scale: 1 }}
                            exit={{ opacity: 0, scale: 0.95 }}
                            className="bg-white rounded-3xl max-w-lg w-full p-4 sm:p-6 space-y-5 sm:space-y-6 shadow-2xl border border-slate-100 max-h-[92dvh] overflow-y-auto my-auto"
                        >
                            <div className="flex items-center gap-3">
                                <div className="w-12 h-12 rounded-2xl bg-amber-500 text-white flex items-center justify-center shrink-0">
                                    <HelpCircle size={24} />
                                </div>
                                <div>
                                    <h3 className="text-base font-black text-slate-900">Confirm Hierarchy Mapping</h3>
                                    <p className="text-xs text-slate-500 font-medium">Review the hierarchy details carefully before saving.</p>
                                </div>
                            </div>

                            <div className="bg-slate-50 rounded-2xl p-4 space-y-3 text-xs border border-slate-200">
                                <div className="flex items-center justify-between gap-2 pb-2 border-b border-slate-200">
                                    <span className="text-slate-500 font-semibold">{currentUserTypeMeta.label}:</span>
                                    <span className="font-bold text-slate-900 text-right">{selectedUser.fullName} ({selectedUser.partyCode || selectedUser.mobile})</span>
                                </div>
                                <div className="flex items-center justify-between gap-2 pb-2 border-b border-slate-200">
                                    <span className="text-slate-500 font-semibold">Current Parent:</span>
                                    <span className="font-bold text-slate-700 text-right">
                                        {selectedUser.currentOwnerName || 'Admin / Direct'} ({selectedUser.currentOwnerRole || 'ADMIN'})
                                    </span>
                                </div>
                                <div className="flex items-center justify-between gap-2 pb-2 border-b border-slate-200 text-indigo-700 font-black">
                                    <span>New Target Parent:</span>
                                    <span className="text-right">
                                        {targetRole === 'ADMIN'
                                            ? 'System Admin (Direct)'
                                            : targetRole === 'EMPLOYEE'
                                                ? `${selectedParent?.fullName} (${selectedParent?.roleDisplayName || 'Employee'} · ${selectedParent?.employeeCode})`
                                                : `${selectedParent?.fullName} (${targetRole})`}
                                    </span>
                                </div>
                                <div className="flex items-center justify-between gap-2">
                                    <span className="text-slate-500 font-semibold">Mapping Type:</span>
                                    <span className="font-bold text-slate-800">{mappingActionLabel}</span>
                                </div>
                                {reason && (
                                    <div className="flex items-center justify-between gap-2 pt-2 border-t border-slate-200 text-slate-600 font-medium">
                                        <span>Remarks:</span>
                                        <span className="italic text-right">{reason}</span>
                                    </div>
                                )}
                            </div>

                            <div className="bg-amber-50 border border-amber-200 text-amber-900 rounded-xl p-3 text-[11px] font-medium">
                                <strong>Hierarchy &amp; Audit Notice:</strong>{' '}
                                {selectedUserType === 'RETAILER'
                                    ? 'Future transactions will follow the updated upline hierarchy while historical transactions remain intact.'
                                    : 'Existing connected downlines remain attached to this partner and will inherit the updated hierarchy visibility automatically.'}
                            </div>

                            <div className="flex flex-col sm:flex-row items-center gap-3 pt-2">
                                <button
                                    type="button"
                                    onClick={() => setShowConfirmModal(false)}
                                    className="w-full sm:flex-1 py-3 px-4 rounded-xl border border-slate-200 text-slate-700 font-bold text-xs hover:bg-slate-50 transition-all cursor-pointer"
                                >
                                    Cancel
                                </button>
                                <button
                                    type="button"
                                    onClick={handleConfirmMapping}
                                    disabled={mappingSubmitting}
                                    className="w-full sm:flex-1 py-3 px-4 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white font-black text-xs uppercase tracking-wider transition-all flex items-center justify-center gap-2 cursor-pointer shadow-lg shadow-indigo-600/20"
                                >
                                    {mappingSubmitting ? (
                                        <>
                                            <RefreshCw size={14} className="animate-spin" />
                                            <span>Processing...</span>
                                        </>
                                    ) : (
                                        <span>Confirm &amp; Map</span>
                                    )}
                                </button>
                            </div>
                        </motion.div>
                    </div>
                )}
            </AnimatePresence>

            {/* ── DETAILS MODAL ── */}
            <AnimatePresence>
                {detailsModalUser && (
                    <div className="fixed inset-0 z-50 overflow-y-auto flex items-center justify-center p-3 sm:p-4 bg-black/60 backdrop-blur-sm">
                        <motion.div
                            initial={{ opacity: 0, scale: 0.95 }}
                            animate={{ opacity: 1, scale: 1 }}
                            exit={{ opacity: 0, scale: 0.95 }}
                            className="bg-white rounded-3xl max-w-md w-full p-4 sm:p-6 space-y-5 shadow-2xl border border-slate-100 max-h-[92dvh] overflow-y-auto my-auto"
                        >
                            <div className="flex items-center justify-between pb-3 border-b border-slate-100">
                                <div className="flex items-center gap-2">
                                    <FileText size={18} className="text-indigo-600" />
                                    <h3 className="text-sm font-black text-slate-900 uppercase">Mapping Details</h3>
                                </div>
                                <button
                                    type="button"
                                    onClick={() => setDetailsModalUser(null)}
                                    className="text-slate-400 hover:text-slate-600 p-1 cursor-pointer"
                                >
                                    <X size={18} />
                                </button>
                            </div>

                            {detailsLoading ? (
                                <div className="py-8 text-center text-xs text-slate-400 flex flex-col items-center gap-2">
                                    <RefreshCw size={20} className="animate-spin text-indigo-600" />
                                    <span>Loading details...</span>
                                </div>
                            ) : detailsData ? (
                                <div className="space-y-4 text-xs">
                                    <div className="bg-slate-50 p-4 rounded-2xl space-y-2 border border-slate-100">
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-500 font-semibold">User:</span>
                                            <span className="font-black text-slate-900 text-right">{detailsData.retailerName}</span>
                                        </div>
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-500 font-semibold">User Role:</span>
                                            <span className={`px-2 py-0.2 rounded text-[10px] font-black uppercase border ${getRoleBadgeStyle(detailsData.userRole)}`}>
                                                {detailsData.userRole || 'RETAILER'}
                                            </span>
                                        </div>
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-500 font-semibold">Party Code:</span>
                                            <span className="font-mono font-bold text-indigo-600">{detailsData.partyCode || '—'}</span>
                                        </div>
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-500 font-semibold">Mobile:</span>
                                            <span className="font-semibold text-slate-800">{detailsData.mobile}</span>
                                        </div>
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-500 font-semibold">Location:</span>
                                            <span className="text-slate-700 text-right break-words max-w-[220px]">{detailsData.address}</span>
                                        </div>
                                    </div>

                                    <div className="bg-indigo-50/60 p-4 rounded-2xl space-y-2 border border-indigo-100">
                                        <p className="text-[10px] font-black uppercase text-indigo-600 tracking-wider">
                                            Current Assigned Upline
                                        </p>
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-600 font-medium">Mapped Under:</span>
                                            <span className="font-bold text-indigo-900 text-right">
                                                {detailsData.currentOwnerRole}
                                                {detailsData.currentOwnerSubRole ? ` (${detailsData.currentOwnerSubRole})` : ''}
                                            </span>
                                        </div>
                                        <div className="flex justify-between gap-2">
                                            <span className="text-slate-600 font-medium">Parent Name:</span>
                                            <span className="font-bold text-slate-900 text-right">{detailsData.currentOwnerName}</span>
                                        </div>
                                        {detailsData.currentOwnerPartyCode && (
                                            <div className="flex justify-between gap-2">
                                                <span className="text-slate-600 font-medium">Parent Code:</span>
                                                <span className="font-mono font-semibold text-slate-700">{detailsData.currentOwnerPartyCode}</span>
                                            </div>
                                        )}
                                        {detailsData.currentOwnerTerritory && (
                                            <div className="flex justify-between gap-2">
                                                <span className="text-slate-600 font-medium">Territory:</span>
                                                <span className="font-semibold text-slate-700 text-right">{detailsData.currentOwnerTerritory}</span>
                                            </div>
                                        )}
                                        {detailsData.currentOwnerMobile && (
                                            <div className="flex justify-between gap-2">
                                                <span className="text-slate-600 font-medium">Parent Mobile:</span>
                                                <span className="font-semibold text-slate-700">{detailsData.currentOwnerMobile}</span>
                                            </div>
                                        )}
                                        {detailsData.assignedEmployeeName && detailsData.currentOwnerRole !== 'EMPLOYEE' && (
                                            <div className="flex justify-between gap-2 pt-1.5 border-t border-indigo-100">
                                                <span className="text-slate-600 font-medium">Employee Hierarchy:</span>
                                                <span className="font-semibold text-emerald-700 text-right">
                                                    {detailsData.assignedEmployeeName} ({detailsData.assignedEmployeeCode})
                                                </span>
                                            </div>
                                        )}
                                    </div>

                                    {(detailsData.downlineDistributorCount > 0 || detailsData.downlineRetailerCount > 0) && (
                                        <div className="bg-emerald-50/60 p-3 rounded-2xl border border-emerald-100 flex justify-between text-[11px]">
                                            <span className="font-bold text-emerald-800">Connected Downline:</span>
                                            <span className="font-black text-emerald-900">
                                                {detailsData.downlineDistributorCount > 0 ? `${detailsData.downlineDistributorCount} Distributors · ` : ''}
                                                {detailsData.downlineRetailerCount || 0} Retailers
                                            </span>
                                        </div>
                                    )}

                                    <div className="text-[11px] text-slate-500 space-y-1">
                                        <div className="flex justify-between">
                                            <span>Last Updated:</span>
                                            <span className="font-semibold text-slate-700">
                                                {detailsData.lastMappedAt ? new Date(detailsData.lastMappedAt).toLocaleString('en-IN') : '—'}
                                            </span>
                                        </div>
                                        <div className="flex justify-between">
                                            <span>Action By:</span>
                                            <span className="font-semibold text-slate-700">{detailsData.lastMappedByAdmin || 'admin'}</span>
                                        </div>
                                        <div className="flex justify-between">
                                            <span>Total Mapping Changes:</span>
                                            <span className="font-bold text-indigo-600">{detailsData.mappingHistoryCount}</span>
                                        </div>
                                    </div>
                                </div>
                            ) : null}

                            <button
                                type="button"
                                onClick={() => setDetailsModalUser(null)}
                                className="w-full py-2.5 bg-slate-900 hover:bg-black text-white text-xs font-black uppercase tracking-wider rounded-xl transition-all cursor-pointer"
                            >
                                Close
                            </button>
                        </motion.div>
                    </div>
                )}
            </AnimatePresence>
        </div>
    );
};

export default UserMapping;
