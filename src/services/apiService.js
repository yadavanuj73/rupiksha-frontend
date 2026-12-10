import { BACKEND_URL } from './config';

// Base API URL - centralized from config
const BASE_URL = BACKEND_URL;

// Token helper — admin path always uses admin token, member imp-tab uses imp token
const getToken = () => {
  const isAdminTab = typeof window !== 'undefined' && window.location.pathname.startsWith('/admin');
  if (isAdminTab) {
    const adminToken = localStorage.getItem('rupiksha_admin_token');
    if (adminToken) return adminToken;
    const savedUserStr = localStorage.getItem('rupiksha_user');
    if (savedUserStr) {
      try {
        const u = JSON.parse(savedUserStr);
        const roles = Array.isArray(u.roles) ? u.roles : [u.role];
        const isAdmin = roles.some(r => ['ADMIN', 'NATIONAL_HEADER', 'STATE_HEADER', 'REGIONAL_HEADER', 'EMPLOYEE'].includes(String(r).toUpperCase()));
        if (isAdmin) return localStorage.getItem('rupiksha_token');
      } catch {}
    }
    return localStorage.getItem('rupiksha_admin_token') || null;
  }
  return localStorage.getItem('rupiksha_imp_token') || localStorage.getItem('rupiksha_distributor_token') || localStorage.getItem('rupiksha_token');
};
const makeIdempotencyKey = () =>
  (globalThis.crypto?.randomUUID?.() || `idem_${Date.now()}_${Math.random().toString(16).slice(2)}`);

// Common fetch with JWT
export const apiFetch = async (endpoint, options = {}) => {
  const isAdminTab = typeof window !== 'undefined' && window.location.pathname.startsWith('/admin');
  const token = getToken();
  const res = await fetch(`${BASE_URL}${endpoint}`, {
    ...options,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...options.headers,
    },
  });
  const isAuthOrPaymentEndpoint = endpoint.startsWith('/auth/') || endpoint.startsWith('/id-payment/');
  if (!isAuthOrPaymentEndpoint && (res.status === 401 || (isAdminTab && res.status === 403))) {
    const isImp = !!localStorage.getItem("rupiksha_imp_token");
    if (!isAdminTab) {
      // Member tab: clear only relevant session keys and redirect
      if (isImp) {
        localStorage.removeItem("rupiksha_imp_token");
        localStorage.removeItem("rupiksha_imp_user");
      } else {
        localStorage.removeItem("rupiksha_token");
        localStorage.removeItem("rupiksha_user");
      }
      window.location.href = "/login";
      return;
    }
    // Admin tab: clear admin token and redirect to admin login
    localStorage.removeItem("rupiksha_admin_token");
    localStorage.removeItem("rupiksha_admin_user");
    sessionStorage.removeItem("admin_auth");
    sessionStorage.removeItem("admin_otp_verified");
    window.location.href = "/admin-login";
    return;
  }
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = null; }
  if (!res.ok) {
    let msg = body?.message || body?.error || `API Error: ${res.status}`;
    if (body?.errors && typeof body.errors === "object") {
      const fieldErrors = Object.entries(body.errors)
        .map(([f, m]) => `${f}: ${m}`)
        .join(", ");
      if (fieldErrors) msg = `${msg} — ${fieldErrors}`;
    }
    throw new Error(msg);
  }
  return body || {};
};

// ─── AUTH ────────────────────────────────────────────────────────────────────
export const authService = {
  login: (username, password, pin) =>
    apiFetch("/auth/login", {
      method: "POST",
      body: JSON.stringify({ username, password, pin }),
    }),
  register: (userData) =>
    apiFetch("/auth/register", {
      method: "POST",
      body: JSON.stringify(userData),
    }),
  forgotPasswordSendOtp: (mobile, role) =>
    apiFetch("/auth/forgot-password/send-otp", {
      method: "POST",
      body: JSON.stringify({ mobile, role }),
    }),
  resetPassword: (mobile, otp, newPassword, role) =>
    apiFetch("/auth/forgot-password/reset", {
      method: "POST",
      body: JSON.stringify({ mobile, otp, newPassword, role }),
    }),
  forgotPinSendOtp: (mobile, role) =>
    apiFetch("/auth/forgot-pin/send-otp", {
      method: "POST",
      body: JSON.stringify({ mobile, role }),
    }),
  resetPin: (mobile, otp, newPin, role) =>
    apiFetch("/auth/forgot-pin/reset", {
      method: "POST",
      body: JSON.stringify({ mobile, otp, newPin, role }),
    }),
  otpLoginRequest: (mobile, role) =>
    apiFetch("/auth/otp-login/request", {
      method: "POST",
      body: JSON.stringify({ mobile, role }),
    }),
  otpLoginVerify: (challengeId, otp, role) =>
    apiFetch("/auth/otp-login/verify", {
      method: "POST",
      body: JSON.stringify({ challengeId, otp, role }),
    }),
  otpLoginResend: (challengeId) =>
    apiFetch("/auth/otp-login/resend", {
      method: "POST",
      body: JSON.stringify({ challengeId }),
    }),
  logout: () => {
    localStorage.removeItem("rupiksha_token");
    localStorage.removeItem("rupiksha_user");
    return Promise.resolve({ success: true });
  },
};

// ─── DASHBOARD STATS (Live data) ──────────────────────────────────────────────
export const dashboardService = {
  // territory = "india" | "UP" | "Lucknow" etc.
  getStats: (territory = "india") =>
    apiFetch(`/dashboard/stats?territory=${territory}`),

  // Top bar data - charges, commission, wallet
  getTopBarData: () => apiFetch("/dashboard/topbar"),
};

// ─── EMPLOYEE / HEADER USER MANAGEMENT ────────────────────────────────────────
export const employeeService = {
  // Sab header users ki list
  getAll: () => apiFetch("/employees"),

  // Ek user ka detail
  getById: (id) => apiFetch(`/employees/${id}`),

  // Naya header user banao
  create: (userData) =>
    apiFetch("/employees/create", {
      method: "POST",
      body: JSON.stringify(userData),
    }),

  // User update karo
  update: (id, userData) =>
    apiFetch(`/employees/${id}`, {
      method: "PUT",
      body: JSON.stringify(userData),
    }),

  // Activate / Deactivate
  toggleStatus: (id) =>
    apiFetch(`/employees/${id}/toggle-status`, { method: "PUT" }),

  // Delete
  delete: (id) =>
    apiFetch(`/employees/${id}`, { method: "DELETE" }),

  // Permissions
  getPermissions: (userId) => apiFetch(`/employees/${userId}/permissions`),
  updatePermissions: (userId, permissions) =>
    apiFetch(`/employees/${userId}/permissions`, {
      method: "PUT",
      body: JSON.stringify({ permissions }),
    }),
};

// ─── PERMISSIONS ──────────────────────────────────────────────────────────────
export const permissionService = {
  // Kisi user ki permissions lo
  getByUserId: (userId) => employeeService.getPermissions(userId),

  // Kisi user ki permissions update karo
  update: (userId, permissions) => employeeService.updatePermissions(userId, permissions),
};

// ─── LIVE LOCATION ────────────────────────────────────────────────────────────
export const locationService = {
  // Apni location bhejo
  updateMyLocation: (lat, lng) =>
    apiFetch("/location/update", {
      method: "PUT",
      body: JSON.stringify({ latitude: lat, longitude: lng, timestamp: new Date().toISOString() }),
    }),

  // Sab users ki location lo (admin ke liye map)
  getAllLocations: () => apiFetch("/location/all"),

  // Ek user ki location
  getUserLocation: (userId) => apiFetch(`/location/${userId}`),
};

// ─── MEMBERS ──────────────────────────────────────────────────────────────────
export const memberService = {
  getAll: (territory) => apiFetch(`/members?territory=${territory}`),
  getRequests: () => apiFetch("/members/requests"),
  getComplaints: () => apiFetch("/members/complaints"),
};

// ─── WALLET ───────────────────────────────────────────────────────────────────
export const walletService = {
  getAll: () => apiFetch("/wallet"),
  getBalance: (userId) => apiFetch(`/wallet/${userId}/balance`),
  getMyBalance: () => apiFetch("/wallet/my-balance"),
  creditFund: (userId, amount) =>
    apiFetch("/wallet/credit", {
      method: "POST",
      body: JSON.stringify({ userId, amount }),
    }),
  debitFund: (userId, amount) =>
    apiFetch("/wallet/debit", {
      method: "POST",
      body: JSON.stringify({ userId, amount }),
    }),
  getPendingRequests: () => apiFetch("/wallet/pending"),
  lockAmount: (userId, amount) =>
    apiFetch("/wallet/lock", {
      method: "POST",
      body: JSON.stringify({ userId, amount }),
    }),
  subscribeWalletEvents: ({ onEvent, onError, onConnect, signal }) => {
    const token = getToken();
    if (!token) return () => {};
    const controller = new AbortController();
    const abortSignal = signal || controller.signal;

    (async () => {
      try {
        const res = await fetch(`${BASE_URL}/wallet/events`, {
          headers: {
            Accept: "text/event-stream",
            Authorization: `Bearer ${token}`,
          },
          signal: abortSignal,
        });

        if (!res.ok) {
          throw new Error(`SSE HTTP error ${res.status}`);
        }

        if (onConnect) onConnect();

        const reader = res.body?.getReader();
        if (!reader) return;

        const decoder = new TextDecoder("utf-8");
        let buffer = "";

        while (true) {
          const { value, done } = await reader.read();
          if (done) break;

          buffer += decoder.decode(value, { stream: true });
          const lines = buffer.split("\n");
          buffer = lines.pop() || "";

          let eventName = "message";
          for (const line of lines) {
            const trimmed = line.trim();
            if (!trimmed || trimmed.startsWith(":")) continue; // comment / keepalive ping

            if (trimmed.startsWith("event:")) {
              eventName = trimmed.substring(6).trim();
            } else if (trimmed.startsWith("data:")) {
              const rawData = trimmed.substring(5).trim();
              try {
                const parsed = JSON.parse(rawData);
                if (onEvent) onEvent(eventName, parsed);
              } catch (_) {
                if (onEvent) onEvent(eventName, rawData);
              }
            }
          }
        }
      } catch (err) {
        if (err.name !== "AbortError" && onError) {
          onError(err);
        }
      }
    })();

    return () => controller.abort();
  },
};

// ─── PG WALLET (SECONDARY PAYMENT GATEWAY WALLET) ────────────────────────────
export const pgWalletService = {
  getMyBalance: () => apiFetch("/pg-wallet/my-balance"),
  createAddMoneyOrder: (amount) =>
    apiFetch("/pg-wallet/add-money/create-order", {
      method: "POST",
      body: JSON.stringify({ amount }),
    }),
  verifyAddMoneyPayment: (payload) =>
    apiFetch("/pg-wallet/add-money/verify", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  cancelAddMoneyOrder: (razorpayOrderId, reason = "Cancelled by user") =>
    apiFetch("/pg-wallet/add-money/cancel", {
      method: "POST",
      body: JSON.stringify({ razorpayOrderId, reason }),
    }),
  getHistory: (params = {}) => {
    const q = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && String(v).trim() !== "") {
        q.set(k, String(v));
      }
    });
    return apiFetch(`/pg-wallet/history?${q.toString()}`);
  },
  getAdminWallets: () => apiFetch("/pg-wallet/admin/wallets"),
  getAdminHistory: (params = {}) => {
    const q = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && String(v).trim() !== "") {
        q.set(k, String(v));
      }
    });
    return apiFetch(`/pg-wallet/admin/history?${q.toString()}`);
  },
};

// ─── WALLET TRANSFER ──────────────────────────────────────────────────────────
export const walletTransferService = {
  searchRecipient: (mobile) =>
    apiFetch(`/wallet-transfer/recipients?mobile=${encodeURIComponent(mobile)}`),
  transfer: (data) => {
    const idempotencyKey = data.idempotencyKey || makeIdempotencyKey();
    return apiFetch("/wallet-transfer", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
  getTransferDetails: (ref) =>
    apiFetch(`/wallet-transfer/${encodeURIComponent(ref)}`),
  getHistory: (filters = {}) => {
    const params = new URLSearchParams();
    Object.entries(filters).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.append(k, v);
      }
    });
    return apiFetch(`/wallet-transfer/history?${params.toString()}`);
  },
};

// ─── BBPS (BHARAT CONNECT) ───────────────────────────────────────────────────
export const bbpsService = {
  getOperators: () => apiFetch("/bbps/operators"),
  getPlans: (billerId, circle) =>
    apiFetch(`/bbps/plans?billerId=${encodeURIComponent(billerId)}&circle=${encodeURIComponent(circle || '')}`),
  recharge: (data) => {
    const idempotencyKey = data.idempotencyKey || `BBPS-${Date.now()}-${Math.random().toString(36).substring(2, 9).toUpperCase()}`;
    return apiFetch("/bbps/recharge", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
  getStatus: (txnId) => apiFetch(`/bbps/status/${encodeURIComponent(txnId)}`),
  status: (txnId) => apiFetch(`/bbps/status/${encodeURIComponent(txnId)}`),
  reconcileStatus: (txnId) =>
    apiFetch(`/bbps/reconcile/${encodeURIComponent(txnId)}`, {
      method: "POST",
    }),
  getHistory: (params = {}) => {
    const query = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        query.append(k, v);
      }
    });
    return apiFetch(`/bbps/history?${query.toString()}`);
  },
  fetchBill: (payload) =>
    apiFetch("/bbps/fetch", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  payBill: (payload) =>
    apiFetch("/bbps/pay", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  getElectricityBillers: (state) =>
    apiFetch(`/bbps/electricity/billers${state ? `?state=${encodeURIComponent(state)}` : ''}`),
  fetchElectricityBill: (payload) =>
    apiFetch("/bbps/electricity/fetch", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  payElectricityBill: (data) => {
    const idempotencyKey = data.idempotencyKey || `BBPS-EL-${Date.now()}-${Math.random().toString(36).substring(2, 9).toUpperCase()}`;
    return apiFetch("/bbps/electricity/pay", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
  getLoanBillers: (search) =>
    apiFetch(`/bbps/loan/billers${search ? `?search=${encodeURIComponent(search)}` : ''}`),
  fetchLoanBill: (payload) =>
    apiFetch("/bbps/loan/fetch", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  payLoanBill: (data) => {
    const idempotencyKey = data.idempotencyKey || `BBPS-LN-${Date.now()}-${Math.random().toString(36).substring(2, 9).toUpperCase()}`;
    return apiFetch("/bbps/loan/pay", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
  getCreditCardBillers: (search) =>
    apiFetch(`/bbps/credit-card/billers${search ? `?search=${encodeURIComponent(search)}` : ''}`),
  fetchCreditCardBill: (payload) =>
    apiFetch("/bbps/credit-card/fetch", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  payCreditCardBill: (data) => {
    const idempotencyKey = data.idempotencyKey || `BBPS-CC-${Date.now()}-${Math.random().toString(36).substring(2, 9).toUpperCase()}`;
    return apiFetch("/bbps/credit-card/pay", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
  getFastagBillers: (search) =>
    apiFetch(`/bbps/fastag/billers${search ? `?search=${encodeURIComponent(search)}` : ''}`),
  fetchFastagBill: (payload) =>
    apiFetch("/bbps/fastag/fetch", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  payFastagBill: (data) => {
    const idempotencyKey = data.idempotencyKey || `BBPS-FT-${Date.now()}-${Math.random().toString(36).substring(2, 9).toUpperCase()}`;
    return apiFetch("/bbps/fastag/pay", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
  getAgentCollectionBillers: (search) =>
    apiFetch(`/bbps/agent-collection/billers${search ? `?search=${encodeURIComponent(search)}` : ''}`),
  fetchAgentCollectionBill: (payload) =>
    apiFetch("/bbps/agent-collection/fetch", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  payAgentCollectionBill: (data) => {
    const idempotencyKey = data.idempotencyKey || `BBPS-AC-${Date.now()}-${Math.random().toString(36).substring(2, 9).toUpperCase()}`;
    return apiFetch("/bbps/agent-collection/pay", {
      method: "POST",
      headers: {
        "X-Idempotency-Key": idempotencyKey,
      },
      body: JSON.stringify({ ...data, idempotencyKey }),
    });
  },
};

// ─── TRANSACTIONS ─────────────────────────────────────────────────────────────
export const transactionService = {
  getAll: (filters = {}) => {
    const params = new URLSearchParams(filters).toString();
    return apiFetch(`/transactions${params ? `?${params}` : ''}`).catch(() => []);
  },
  getBalance: () => apiFetch("/transactions/balance").catch(() => ({ balance: 0 })),
  logTransaction: (data) =>
    apiFetch("/transactions/log", {
      method: "POST",
      body: JSON.stringify(data),
    }).catch(() => null),
  getAeps: (territory) => apiFetch(`/transactions/aeps?territory=${territory}`).catch(() => []),
  getDmt: (territory) => apiFetch(`/transactions/aeps?territory=${territory}`).catch(() => []),
  getMine: async () => {
    try {
      const res = await apiFetch('/transactions/mine');
      if (res && (res.success || res.transactions || res.data || Array.isArray(res))) return res;
      return res || { success: false, transactions: [] };
    } catch (_) {
      return { success: false, transactions: [] };
    }
  },
  getStatus: (txnId) => apiFetch(`/transactions/${encodeURIComponent(txnId)}`).catch(() => null),
  getHistory: (() => {
    const inFlightRequests = new Map();
    return (filters = {}, force = false) => {
      const cleanFilters = {
        reportType: filters.reportType || 'ALL',
        page: filters.page ?? 0,
        size: filters.size ?? 20,
        ...filters
      };
      const params = new URLSearchParams();
      Object.entries(cleanFilters).forEach(([k, v]) => {
        if (v !== undefined && v !== null && v !== '') {
          params.append(k, v);
        }
      });
      const url = `/transactions/history?${params.toString()}`;
      if (!force && inFlightRequests.has(url)) {
        return inFlightRequests.get(url);
      }
      const reqPromise = apiFetch(url)
        .catch(() => ({ success: false, data: [] }))
        .finally(() => {
          setTimeout(() => {
            inFlightRequests.delete(url);
          }, 400);
        });
      inFlightRequests.set(url, reqPromise);
      return reqPromise;
    };
  })(),
  getHistoryDetail: (txnId) => apiFetch(`/transactions/history/${encodeURIComponent(txnId)}`).catch(() => null),
  getHistoryExport: (filters = {}) => {
    const cleanFilters = {
      reportType: filters.reportType || 'ALL',
      ...filters
    };
    const params = new URLSearchParams();
    Object.entries(cleanFilters).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.append(k, v);
      }
    });
    return apiFetch(`/transactions/history/export?${params.toString()}`).catch(() => []);
  },
};

// ─── USER PROFILE ─────────────────────────────────────────────────────────────
export const userService = {
  getProfile: (includeDocs = false) => apiFetch(`/user/profile${includeDocs ? '?includeDocs=true' : ''}`),
  getDocuments: (userId) => apiFetch(`/user/documents${userId ? `?userId=${encodeURIComponent(userId)}` : ''}`),
  getUserServices: async () => {
    try {
      const res = await apiFetch("/user/services");
      if (res && typeof res === 'object') {
        return res;
      }
      return { AEPS: false, BBPS: false, PAYOUT: false, DMT: false, RECHARGE: true, WALLET_TRANSFER: true, TICKET_SUPPORT: true };
    } catch (_) {
      return { AEPS: false, BBPS: false, PAYOUT: false, DMT: false, RECHARGE: true, WALLET_TRANSFER: true, TICKET_SUPPORT: true };
    }
  },
  updateProfile: (data) =>
    apiFetch("/user/update-profile", {
      method: "POST",
      body: JSON.stringify(data),
    }),
  submitAepsKyc: (data) =>
    apiFetch("/user/submit-aeps-kyc", {
      method: "POST",
      body: JSON.stringify(data),
    }),
  submitKyc: (data) =>
    apiFetch("/user/submit-kyc", {
      method: "POST",
      body: JSON.stringify(data),
    }),
  getKycStatus: (userId) => apiFetch(`/user/kyc-status${userId ? `?userId=${userId}` : ""}`),
  refreshUser: (userId) =>
    apiFetch("/user/refresh", {
      method: "POST",
      body: JSON.stringify({ userId }),
    }),
};

// ─── OTP SERVICE ──────────────────────────────────────────────────────────────
export const otpService = {
  sendOtp: (mobile) =>
    apiFetch("/otp/send", {
      method: "POST",
      body: JSON.stringify({ mobile }),
    }),
  sendMobileOtp: (mobile) =>
    apiFetch("/otp/send", {
      method: "POST",
      body: JSON.stringify({ mobile }),
    }),
  verifyOtp: (mobile, otp) =>
    apiFetch("/otp/verify", {
      method: "POST",
      body: JSON.stringify({ mobile, otp }),
    }),
  resendOtp: (mobile) =>
    apiFetch("/otp/resend", {
      method: "POST",
      body: JSON.stringify({ mobile }),
    }),
};

// ─── KYC ONBOARDING SERVICE ───────────────────────────────────────────────────
export const kycService = {
  submitKyc: (payload) =>
    apiFetch("/user/submit-kyc", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  getKycStatus: () => apiFetch("/user/kyc-status"),
};

// ─── ADMIN MANAGEMENT SERVICE ─────────────────────────────────────────────────
export const adminService = {
  getUsers: () => apiFetch("/admin/users"),
  getUserDetails: (id) => apiFetch(`/admin/users/${encodeURIComponent(id)}`),
  getUserDocuments: (id) => apiFetch(`/admin/users/${encodeURIComponent(id)}/documents`),
  getApprovals: () => apiFetch("/admin/approvals"),
  getPendingKyc: () => apiFetch("/admin/kyc/pending"),
  getAllKyc: () => apiFetch("/admin/kyc/all"),
  getKycDetail: (id) => apiFetch(`/admin/kyc/${id}`),
  decideKyc: (id, action, remarks) =>
    apiFetch(`/admin/kyc/${id}`, {
      method: "POST",
      body: JSON.stringify({ action, remarks }),
    }),
  updateUserStatus: (id, status) =>
    apiFetch(`/admin/users/${id}/status`, {
      method: "POST",
      body: JSON.stringify({ status }),
    }),
  resetUserPassword: (id, newPassword) =>
    apiFetch(`/admin/users/${id}/reset-password`, {
      method: "POST",
      body: JSON.stringify({ newPassword }),
    }),
  resetUserPin: (id, newPin) =>
    apiFetch(`/admin/users/${id}/reset-pin`, {
      method: "POST",
      body: JSON.stringify({ newPin }),
    }),
  changeParent: (id, parentIdentifier) =>
    apiFetch(`/admin/users/${id}/change-parent`, {
      method: "POST",
      body: JSON.stringify({ parentIdentifier }),
    }),
  getCandidateParents: (role) => apiFetch(`/admin/parents${role ? `?role=${role}` : ''}`),
};

// ─── USER MAPPING SERVICE ──────────────────────────────────────────────────
export const userMappingService = {
  searchRetailers: (query = '', page = 0, size = 10, signal) =>
    apiFetch(`/admin/user-mapping/search-retailers?query=${encodeURIComponent(query)}&page=${page}&size=${size}`, { signal }),
  searchUsers: ({ role = 'RETAILER', query = '', page = 0, size = 10 } = {}, signal) =>
    apiFetch(`/admin/user-mapping/search-users?role=${encodeURIComponent(role)}&query=${encodeURIComponent(query)}&page=${page}&size=${size}`, { signal }),
  searchDistributors: (query = '', page = 0, size = 10, signal) =>
    apiFetch(`/admin/user-mapping/search-distributors?query=${encodeURIComponent(query)}&page=${page}&size=${size}`, { signal }),
  searchSuperDistributors: (query = '', page = 0, size = 10, signal) =>
    apiFetch(`/admin/user-mapping/search-super-distributors?query=${encodeURIComponent(query)}&page=${page}&size=${size}`, { signal }),
  searchEmployees: ({ query = '', employeeRole = '', userId = '', page = 0, size = 25 } = {}, signal) => {
    const params = new URLSearchParams();
    params.set('query', query);
    if (employeeRole && employeeRole !== 'ALL') params.set('employeeRole', employeeRole);
    if (userId) params.set('userId', userId);
    params.set('page', String(page));
    params.set('size', String(size));
    return apiFetch(`/admin/user-mapping/search-employees?${params.toString()}`, { signal });
  },
  mapUser: ({ userId, retailerId, sourceRole, targetRole, targetParentId, reason }) =>
    apiFetch('/admin/user-mapping/map', {
      method: 'POST',
      body: JSON.stringify({
        userId: userId || retailerId,
        retailerId: retailerId || userId,
        sourceRole,
        targetRole,
        targetParentId,
        reason,
      }),
    }),
  getMappingDetails: (userId) =>
    apiFetch(`/admin/user-mapping/details/${encodeURIComponent(userId)}`),
  getMappingHistory: ({ search = '', retailerId = '', userId = '', page = 0, size = 10 } = {}) => {
    const filterId = userId || retailerId;
    return apiFetch(
      `/admin/user-mapping/history?search=${encodeURIComponent(search)}${filterId ? `&userId=${encodeURIComponent(filterId)}` : ''}&page=${page}&size=${size}`
    );
  },
};

// ─── PAYMENT GATEWAY (Java backend compatibility) ─────────────────────────────
export const paymentGatewayService = {
  createOrder: ({ amount, customer_id, purpose = "WALLET_TOPUP" }) =>
    apiFetch("/create-order", {
      method: "POST",
      body: JSON.stringify({ amount, customer_id, purpose }),
    }),

  verifyPayment: (payload) =>
    apiFetch("/verify-payment", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
};

// ─── LIVE RECHARGE / TRANSFER ADAPTER ─────────────────────────────────────────
export const providerTxnService = {
  recharge: ({ userId, mobile, operator, amount }) =>
    apiFetch("/recharge", {
      method: "POST",
      body: JSON.stringify({ userId, mobile, operator, amount, idempotencyKey: makeIdempotencyKey() }),
    }),

  transfer: ({ userId, beneficiaryName, accountNumber, ifsc, amount }) =>
    apiFetch("/transfer", {
      method: "POST",
      body: JSON.stringify({ userId, beneficiaryName, accountNumber, ifsc, amount, idempotencyKey: makeIdempotencyKey() }),
    }),

  getProviderBalance: () =>
    apiFetch("/recharge/provider-balance"),

  reconcileStatus: (merchantRefNo) =>
    apiFetch(`/recharge/status/${encodeURIComponent(merchantRefNo)}`, {
      method: "POST",
    }),

  getOperators: () =>
    apiFetch("/recharge/operators"),
};

// ─── PAYOUT SERVICE ────────────────────────────────────────────────────────────
export const payoutService = {
  // Stage A: Request mandatory Payout OTP challenge bound to exact details
  sendOtp: (sendData) =>
    apiFetch("/payout/otp/send", {
      method: "POST",
      body: JSON.stringify(sendData),
    }),

  // Stage B: Verify Payout OTP and obtain single-use authorization reference
  verifyOtp: (verifyData) =>
    apiFetch("/payout/otp/verify", {
      method: "POST",
      body: JSON.stringify(verifyData),
    }),

  // Initiate a payout transaction with server-side Idempotency-Key support
  initiatePayout: (payoutData, idempotencyKey) => {
    const headers = {};
    if (idempotencyKey) {
      headers["Idempotency-Key"] = idempotencyKey;
    }
    return apiFetch("/payout/initiate", {
      method: "POST",
      headers,
      body: JSON.stringify(payoutData),
    });
  },

  // Verify bank account (Penny-less / Penny-drop)
  verifyAccount: (verifyData) =>
    apiFetch("/payout/verify-account", {
      method: "POST",
      body: JSON.stringify(verifyData),
    }),

  // Check real-time status of a payout transaction
  checkStatus: (orderId) =>
    apiFetch(`/payout/status/${encodeURIComponent(orderId)}`),

  // Get transaction by orderId
  getTransaction: (orderId) =>
    apiFetch(`/payout/transaction/${encodeURIComponent(orderId)}`),

  // Get lifecycle status audit history for a payout
  getStatusHistory: (orderId) =>
    apiFetch(`/payout/status-history/${encodeURIComponent(orderId)}`),

  // Admin: Reconcile specific transaction
  adminReconcile: (orderId) =>
    apiFetch(`/payout/admin/reconcile/${encodeURIComponent(orderId)}`, {
      method: "POST",
    }),

  // Admin: Reconcile batch of pending transactions
  adminReconcileBatch: (maxRecords = 20) =>
    apiFetch(`/payout/admin/reconcile-batch?maxRecords=${encodeURIComponent(maxRecords)}`, {
      method: "POST",
    }),

  // Get all transactions for logged-in user
  getTransactions: () =>
    apiFetch("/payout/transactions"),

  // Get transactions by status
  getTransactionsByStatus: (status) =>
    apiFetch(`/payout/transactions/status/${encodeURIComponent(status)}`),

  // Get transactions within date range
  getTransactionsByDateRange: (startDate, endDate) =>
    apiFetch(`/payout/transactions/date-range?startDate=${encodeURIComponent(startDate)}&endDate=${encodeURIComponent(endDate)}`),

  // Generate unique order ID
  generateOrderId: () =>
    apiFetch("/payout/generate-order-id"),

  // Beneficiary Management
  getBeneficiaries: () =>
    apiFetch("/payout/beneficiaries"),

  addBeneficiary: (beneficiaryData) =>
    apiFetch("/payout/beneficiaries", {
      method: "POST",
      body: JSON.stringify(beneficiaryData),
    }),

  deleteBeneficiary: (id) =>
    apiFetch(`/payout/beneficiaries/${encodeURIComponent(id)}`, {
      method: "DELETE",
    }),

  // Admin Beneficiary Approval Endpoints
  getAdminBeneficiaries: () =>
    apiFetch("/payout/admin/beneficiaries"),

  getAdminBeneficiaryStats: () =>
    apiFetch("/payout/admin/beneficiaries/stats"),

  adminApproveBeneficiary: (id) =>
    apiFetch(`/payout/admin/beneficiaries/${encodeURIComponent(id)}/approve`, {
      method: "POST",
    }),

  adminRejectBeneficiary: (id, reason) =>
    apiFetch(`/payout/admin/beneficiaries/${encodeURIComponent(id)}/reject`, {
      method: "POST",
      body: JSON.stringify({ reason }),
    }),

  // Health check
  health: () =>
    apiFetch("/payout/health"),
};

// ─── Tickets / Support ─────────────────────────────────────────────────────────
export const supportService = {
  raiseTicket: (payload) =>
    apiFetch("/tickets", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  myTickets: (userId) => apiFetch(`/tickets/mine?userId=${encodeURIComponent(userId)}`),
};

// ─── AEPS / Aadhaar Enabled Payment System ───────────────────────────────────
export const aepsService = {
  getStatus: (mobile, provider) => apiFetch(`/aeps/status?mobile=${encodeURIComponent(mobile)}${provider ? `&provider=${encodeURIComponent(provider)}` : ''}`),
  onboard: (payload) =>
    apiFetch("/aeps/onboard", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  validateRdTest: (pidXml) =>
    apiFetch("/aeps/rd/test", {
      method: "POST",
      body: JSON.stringify({ pidXml }),
    }),
  submitKyc: (payload) =>
    apiFetch("/aeps/aeps-kyc", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  verifyOtp: (otp, provider) =>
    apiFetch("/aeps/otp-verify", {
      method: "POST",
      body: JSON.stringify({ otp, provider }),
    }),
  dailyAuthenticate: (payload) =>
    apiFetch("/aeps/daily-authenticate", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  getBanks: () => apiFetch("/aeps/banks"),
  getTransactionStatus: (transactionId) =>
    apiFetch("/aeps/transaction-status", {
      method: "POST",
      body: JSON.stringify({ transactionId }),
    }),
  transact: (payload) =>
    apiFetch("/aeps/transaction", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  sendTxnOtp: (payload) =>
    apiFetch("/aeps/send-txn-otp", {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  /**
   * Submits biometric fingerprint for the mandatory Bank eKYC step.
   * Must be called when workflowState === 'BANK_EKYC_REQUIRED'.
   * @param {string} pidXml  - Raw PID XML from fingerprint scanner
   * @param {string} provider - Provider name (default "fingpay")
   */
  completeBankEkyc: (pidXml, provider = "fingpay") =>
    apiFetch("/aeps/bank-ekyc", {
      method: "POST",
      body: JSON.stringify({ pidXml, provider }),
    }),

  /**
   * Checks eKYC status from Fingpay.
   * @param {string} kycType - "EKYC" for standard eKYC, "BeKYC" for bank eKYC
   */
  checkEkycStatus: (kycType = "BeKYC") =>
    apiFetch("/aeps/ekyc-status", {
      method: "POST",
      body: JSON.stringify({ kycType }),
    }),

  /**
   * Fingpay Cash Deposit with OTP (CDO) flow
   */
  generateCdoOtp: (payload) =>
    apiFetch("/aeps/cdo/generate-otp", {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  validateCdoOtp: (payload) =>
    apiFetch("/aeps/cdo/validate-otp", {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  transactCdo: (payload) =>
    apiFetch("/aeps/cdo/transaction", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
};

// ─── CERTIFICATES ────────────────────────────────────────────────────────────
export const certificateService = {
  getMyCertificate: () => apiFetch("/certificates/me"),
  verifyCertificate: (certNum) => apiFetch(`/certificates/verify/${encodeURIComponent(certNum)}`),
  getByPartyCode: (partyCode) => apiFetch(`/certificates/${encodeURIComponent(partyCode)}`),
};

// ─── ID CHARGES & COUPONS ──────────────────────────────────────────────────
export const idPaymentService = {
  getDetails: (identifier) =>
    apiFetch(`/id-payment/details?identifier=${encodeURIComponent(identifier)}`),

  applyCoupon: (identifier, couponCode) =>
    apiFetch("/id-payment/apply-coupon", {
      method: "POST",
      body: JSON.stringify({ identifier, couponCode }),
    }),

  createOrder: (identifier, couponCode = null) =>
    apiFetch("/id-payment/create-order", {
      method: "POST",
      body: JSON.stringify({ identifier, couponCode }),
    }),

  verifyPayment: (payload) =>
    apiFetch("/id-payment/verify", {
      method: "POST",
      body: JSON.stringify(payload),
    }),

  getStatus: (identifier) =>
    apiFetch(`/id-payment/status?identifier=${encodeURIComponent(identifier)}`),
};

export const adminIdPaymentService = {
  getPendingUsers: () => apiFetch("/admin/id-payment/pending"),
  getSuccessUsers: () => apiFetch("/admin/id-payment/success"),
  generateCoupon: (userId, discountPercent) =>
    apiFetch("/admin/id-payment/coupon", {
      method: "POST",
      body: JSON.stringify({ userId, discountPercent }),
    }),
  getUserDetails: (identifier) =>
    apiFetch(`/admin/id-payment/user/${encodeURIComponent(identifier)}`),
  getRoleCharges: () => apiFetch("/admin/id-payment/charges"),
  updateRoleCharges: (charges) =>
    apiFetch("/admin/id-payment/charges", {
      method: "PUT",
      body: JSON.stringify(charges),
    }),
};

// ─── ADMIN TRANSACTIONS ──────────────────────────────────────────────────
export const adminTransactionService = {
  getHistory: (filters = {}) => {
    const cleanFilters = {
      reportType: filters.reportType || 'AEPS_FINGPAY',
      page: filters.page ?? 0,
      size: filters.size ?? 10,
      ...filters
    };
    const params = new URLSearchParams();
    Object.entries(cleanFilters).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.append(k, v);
      }
    });
    return apiFetch(`/admin/transactions/history?${params.toString()}`).catch(() => ({ success: false, data: [] }));
  },
  getHistoryDetail: (reportType, txnId) =>
    apiFetch(`/admin/transactions/history/${encodeURIComponent(txnId)}?reportType=${encodeURIComponent(reportType)}`).catch(() => null),
  getHistoryExport: (filters = {}) => {
    const cleanFilters = {
      reportType: filters.reportType || 'AEPS_FINGPAY',
      ...filters
    };
    const params = new URLSearchParams();
    Object.entries(cleanFilters).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.append(k, v);
      }
    });
    return apiFetch(`/admin/transactions/history/export?${params.toString()}`).catch(() => []);
  },
};

// ─── FINGPAY CMS SERVICE ──────────────────────────────────────────────────
export const fingpayCmsService = {
  launch: (data = {}) =>
    apiFetch('/fingpay-cms/launch', {
      method: 'POST',
      body: JSON.stringify(data),
    }),
};

// ─── FINGPAY UPI CASH POINT (UPI CASH WITHDRAWAL) SERVICE ────────────────
export const upiCashPointService = {
  initiate: (data) =>
    apiFetch('/upicw/initiate', {
      method: 'POST',
      body: JSON.stringify(data),
    }),
  checkStatus: (data) =>
    apiFetch('/upicw/status', {
      method: 'POST',
      body: JSON.stringify(data),
    }),
  reconcile: (id) =>
    apiFetch(`/upicw/reconcile/${id}`, {
      method: 'POST',
    }),
  getHistory: (filters = {}) => {
    const params = new URLSearchParams();
    Object.entries(filters).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.append(k, v);
      }
    });
    return apiFetch(`/upicw/history?${params.toString()}`);
  },
  getSummary: () =>
    apiFetch('/upicw/history/summary'),
  getExport: (filters = {}) => {
    const params = new URLSearchParams();
    Object.entries(filters).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.append(k, v);
      }
    });
    return apiFetch(`/upicw/history/export?${params.toString()}`);
  },
  getDetails: (id) =>
    apiFetch(`/upicw/details/${id}`),
  getMerchantInfo: () =>
    apiFetch('/upicw/merchant-info'),
};

// ─── ADMIN BANK ACCOUNTS & ACTIVE RECEIVING ACCOUNTS ────────────────────────
export const bankAccountService = {
  createAccount: (payload) =>
    apiFetch('/admin/bank-accounts', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  getAllAccounts: () =>
    apiFetch('/admin/bank-accounts'),
  getAccountById: (id) =>
    apiFetch(`/admin/bank-accounts/${encodeURIComponent(id)}`),
  updateAccount: (id, payload) =>
    apiFetch(`/admin/bank-accounts/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    }),
  toggleStatus: (id, isActive) =>
    apiFetch(`/admin/bank-accounts/${encodeURIComponent(id)}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ isActive }),
    }),
  getActiveAccounts: () =>
    apiFetch('/bank-accounts/active'),
};

// ─── MANUAL WALLET FUND REQUEST SERVICE ─────────────────────────────────────
export const walletFundRequestService = {
  submitFundRequest: async (formData) => {
    const token = getToken();
    const res = await fetch(`${BASE_URL}/wallet/fund-request`, {
      method: 'POST',
      headers: {
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: formData,
    });
    const text = await res.text();
    let data = {};
    if (text && text.trim()) {
      try {
        data = JSON.parse(text);
      } catch {
        data = { message: text };
      }
    }
    if (!res.ok) {
      throw new Error(data.error || data.message || `Request failed with status ${res.status}`);
    }
    return data;
  },
  getMyFundRequests: () =>
    apiFetch('/wallet/my-fund-requests'),
  getProofUrl: (requestId) =>
    `${BASE_URL}/wallet/fund-request/${encodeURIComponent(requestId)}/proof`,
};







