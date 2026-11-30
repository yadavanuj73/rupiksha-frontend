import { BACKEND_URL } from './config';
import { apiFetch } from './apiService';

const EMP_TOKEN_KEY = 'rupiksha_employee_token';
const EMP_REFRESH_KEY = 'rupiksha_employee_refresh_token';
const EMP_USER_KEY = 'rupiksha_employee_user';

const EMP_IMP_TOKEN_KEY = 'rupiksha_employee_imp_token';
const EMP_IMP_USER_KEY = 'rupiksha_employee_imp_user';
const EMP_IMP_META_KEY = 'rupiksha_employee_imp_meta';
const EMP_IMP_HANDOFF_PREFIX = '_emp_imp_';
const EMP_IMP_HANDOFF_TTL_MS = 2 * 60 * 1000;

const hasAdminAuthInStorage = () => {
  if (typeof window === 'undefined') return false;
  if (localStorage.getItem('rupiksha_admin_token') || localStorage.getItem('rupiksha_admin_user')) {
    return true;
  }
  const fallbackToken = localStorage.getItem('rupiksha_token');
  const fallbackUserRaw = localStorage.getItem('rupiksha_user');
  if (fallbackToken && fallbackUserRaw) {
    try {
      const u = JSON.parse(fallbackUserRaw);
      const roles = Array.isArray(u?.roles) ? u.roles : [u?.role];
      return roles.some((r) => String(typeof r === 'string' ? r : r?.name || '').toUpperCase().includes('ADMIN'));
    } catch {
      return false;
    }
  }
  return false;
};

const clearImpersonationSession = () => {
  if (typeof window === 'undefined') return;
  try {
    sessionStorage.removeItem(EMP_IMP_TOKEN_KEY);
    sessionStorage.removeItem(EMP_IMP_USER_KEY);
    sessionStorage.removeItem(EMP_IMP_META_KEY);
  } catch {
    // Ignore storage errors
  }
};

const stripHandoffParamFromUrl = (paramName = '_emp_imp') => {
  if (typeof window === 'undefined') return;
  const params = new URLSearchParams(window.location.search);
  if (!params.has(paramName)) return;
  params.delete(paramName);
  const qs = params.toString();
  const cleanUrl = window.location.pathname + (qs ? `?${qs}` : '') + (window.location.hash || '');
  window.history.replaceState({}, '', cleanUrl);
};

const buildQuery = (params = {}) => {
  const sp = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && String(v).trim() !== '') {
      sp.append(k, String(v).trim());
    }
  });
  const qs = sp.toString();
  return qs ? `?${qs}` : '';
};

const parseResponse = async (res) => {
  const text = await res.text();
  let body = null;
  try {
    body = text ? JSON.parse(text) : null;
  } catch {
    body = null;
  }
  return body || {};
};

const extractError = (res, body) => {
  let msg = body?.message || body?.error || `Request failed (${res.status})`;
  if (body?.errors && typeof body.errors === 'object') {
    const details = Object.entries(body.errors)
      .map(([k, v]) => `${k}: ${v}`)
      .join(', ');
    if (details) msg = `${msg} — ${details}`;
  }
  const err = new Error(msg);
  err.status = res.status;
  return err;
};

let refreshPromise = null;

// Client-side concurrency shaper, GET in-flight deduplication, and short TTL response cache
const MAX_CONCURRENT_REQUESTS = 4;
let activeRequestCount = 0;
const requestQueue = [];
const inFlightGets = new Map();
const responseCache = new Map();

const STATIC_CATALOG_TTL_MS = 10 * 60 * 1000; // 10 minutes for zones & permission catalog
const TAB_DATA_TTL_MS = 15 * 1000; // 15 seconds for tab switches

function runWithConcurrencyLimit(fn) {
  if (activeRequestCount < MAX_CONCURRENT_REQUESTS) {
    activeRequestCount++;
    return Promise.resolve()
      .then(fn)
      .finally(() => {
        activeRequestCount--;
        const next = requestQueue.shift();
        if (next) next();
      });
  }
  return new Promise((resolve, reject) => {
    requestQueue.push(() => {
      activeRequestCount++;
      Promise.resolve()
        .then(fn)
        .then(resolve, reject)
        .finally(() => {
          activeRequestCount--;
          const next = requestQueue.shift();
          if (next) next();
        });
    });
  });
}

export function clearEmployeeApiCache(prefix = null) {
  if (!prefix) {
    responseCache.clear();
    inFlightGets.clear();
    return;
  }
  for (const key of responseCache.keys()) {
    if (key.startsWith(prefix)) responseCache.delete(key);
  }
}

async function tryRefreshEmployeeSession() {
  const refreshToken = localStorage.getItem(EMP_REFRESH_KEY);
  if (!refreshToken) return null;
  if (!refreshPromise) {
    refreshPromise = fetch(`${BACKEND_URL}/employee/auth/refresh`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
    })
      .then(async (res) => {
        const body = await parseResponse(res);
        if (!res.ok || !body?.accessToken) {
          throw new Error('Session refresh failed');
        }
        localStorage.setItem(EMP_TOKEN_KEY, body.accessToken);
        if (body.refreshToken) localStorage.setItem(EMP_REFRESH_KEY, body.refreshToken);
        if (body.employee) localStorage.setItem(EMP_USER_KEY, JSON.stringify(body.employee));
        return body.accessToken;
      })
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

export async function employeeFetch(endpoint, options = {}, allowRetry = true) {
  const method = String(options.method || 'GET').toUpperCase();
  const cacheTtlMs = Number(options.cacheTtlMs || 0);
  const forceRefresh = Boolean(options.force);
  const signal = options.signal;
  const isCacheableGet = method === 'GET';

  if (isCacheableGet && !forceRefresh && cacheTtlMs > 0) {
    const cached = responseCache.get(endpoint);
    if (cached && cached.expiresAt > Date.now()) {
      return cached.data;
    }
  }

  if (method === 'GET' && !forceRefresh && !signal && inFlightGets.has(endpoint)) {
    return inFlightGets.get(endpoint);
  }

  const execute = () =>
    runWithConcurrencyLimit(async () => {
      const token = employeeAuthService.getToken();
      const { cacheTtlMs: _ttl, force: _force, ...fetchOptions } = options;
      const res = await fetch(`${BACKEND_URL}${endpoint}`, {
        ...fetchOptions,
        headers: {
          'Content-Type': 'application/json',
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(fetchOptions.headers || {}),
        },
      });

      if (res.status === 401 && !endpoint.startsWith('/employee/auth/login') && !endpoint.startsWith('/employee/auth/refresh')) {
        if (allowRetry && !employeeAuthService.isImpersonatedSession() && localStorage.getItem(EMP_REFRESH_KEY)) {
          try {
            await tryRefreshEmployeeSession();
            return employeeFetch(endpoint, options, false);
          } catch {
            employeeAuthService.clearSession();
            if (typeof window !== 'undefined') window.location.href = '/employee-login';
            throw new Error('Your session expired. Please sign in again.');
          }
        }
        employeeAuthService.clearSession();
        if (typeof window !== 'undefined') window.location.href = '/employee-login';
        throw new Error('Authentication required');
      }

      const body = await parseResponse(res);
      if (!res.ok) {
        throw extractError(res, body);
      }

      if (method === 'GET' && cacheTtlMs > 0) {
        responseCache.set(endpoint, { data: body, expiresAt: Date.now() + cacheTtlMs });
      }
      return body;
    });

  if (method === 'GET' && !signal) {
    const promise = execute().finally(() => {
      inFlightGets.delete(endpoint);
    });
    inFlightGets.set(endpoint, promise);
    return promise;
  }

  return execute();
}

export const employeeAuthService = {
  isImpersonatedSession: () => {
    if (typeof window === 'undefined') return false;
    try {
      return Boolean(sessionStorage.getItem(EMP_IMP_TOKEN_KEY));
    } catch {
      return false;
    }
  },
  getImpersonationMeta: () => {
    if (typeof window === 'undefined') return null;
    try {
      if (!sessionStorage.getItem(EMP_IMP_TOKEN_KEY)) return null;
      const raw = sessionStorage.getItem(EMP_IMP_META_KEY);
      return raw ? JSON.parse(raw) : { impersonated: true, impersonatedBy: 'Admin' };
    } catch {
      return null;
    }
  },
  getToken: () => {
    if (typeof window !== 'undefined') {
      try {
        const impToken = sessionStorage.getItem(EMP_IMP_TOKEN_KEY);
        if (impToken) return impToken;
      } catch {
        // Ignore storage errors
      }
    }
    return localStorage.getItem(EMP_TOKEN_KEY);
  },
  getSessionUser: () => {
    try {
      if (typeof window !== 'undefined' && sessionStorage.getItem(EMP_IMP_TOKEN_KEY)) {
        const impRaw = sessionStorage.getItem(EMP_IMP_USER_KEY);
        return impRaw ? JSON.parse(impRaw) : null;
      }
      const raw = localStorage.getItem(EMP_USER_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  },
  createImpersonationHandoff: (authResponse) => {
    if (!authResponse?.accessToken || !authResponse?.employee?.id) {
      throw new Error('Invalid employee login session payload.');
    }
    const key = `${EMP_IMP_HANDOFF_PREFIX}${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
    localStorage.setItem(
      key,
      JSON.stringify({
        accessToken: authResponse.accessToken,
        employee: authResponse.employee,
        impersonatedBy: authResponse.impersonatedBy || 'Admin',
        createdAt: Date.now(),
      })
    );
    return key;
  },
  removeImpersonationHandoff: (handoffKey) => {
    if (!handoffKey || !String(handoffKey).startsWith(EMP_IMP_HANDOFF_PREFIX)) return;
    try {
      localStorage.removeItem(handoffKey);
    } catch {
      // Ignore storage error
    }
  },
  consumeImpersonationHandoff: () => {
    if (typeof window === 'undefined') return false;
    const params = new URLSearchParams(window.location.search);
    const handoffKey = params.get('_emp_imp');
    if (!handoffKey) return false;

    if (!handoffKey.startsWith(EMP_IMP_HANDOFF_PREFIX) || !hasAdminAuthInStorage()) {
      employeeAuthService.removeImpersonationHandoff(handoffKey);
      stripHandoffParamFromUrl('_emp_imp');
      return false;
    }

    try {
      const raw = localStorage.getItem(handoffKey);
      localStorage.removeItem(handoffKey);
      stripHandoffParamFromUrl('_emp_imp');
      if (!raw) return false;

      const parsed = JSON.parse(raw);
      const ageMs = Date.now() - Number(parsed?.createdAt || 0);
      if (!parsed?.accessToken || !parsed?.employee?.id || ageMs < 0 || ageMs > EMP_IMP_HANDOFF_TTL_MS) {
        return false;
      }

      clearEmployeeApiCache();
      sessionStorage.setItem(EMP_IMP_TOKEN_KEY, parsed.accessToken);
      sessionStorage.setItem(EMP_IMP_USER_KEY, JSON.stringify(parsed.employee));
      sessionStorage.setItem(
        EMP_IMP_META_KEY,
        JSON.stringify({
          impersonated: true,
          impersonatedBy: parsed.impersonatedBy || 'Admin',
        })
      );
      return true;
    } catch {
      stripHandoffParamFromUrl('_emp_imp');
      return false;
    }
  },
  clearSession: () => {
    if (employeeAuthService.isImpersonatedSession()) {
      clearImpersonationSession();
      clearEmployeeApiCache();
      return;
    }
    localStorage.removeItem(EMP_TOKEN_KEY);
    localStorage.removeItem(EMP_REFRESH_KEY);
    localStorage.removeItem(EMP_USER_KEY);
    clearImpersonationSession();
    clearEmployeeApiCache();
  },
  login: async (identifier, password) => {
    clearImpersonationSession();
    clearEmployeeApiCache();
    const res = await fetch(`${BACKEND_URL}/employee/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ identifier, password }),
    });
    const body = await parseResponse(res);
    if (!res.ok) {
      throw extractError(res, body);
    }
    localStorage.setItem(EMP_TOKEN_KEY, body.accessToken);
    if (body.refreshToken) localStorage.setItem(EMP_REFRESH_KEY, body.refreshToken);
    if (body.employee) localStorage.setItem(EMP_USER_KEY, JSON.stringify(body.employee));
    return body;
  },
  me: async (opts = {}) => {
    const profile = await employeeFetch('/employee/auth/me', {
      cacheTtlMs: 5000,
      force: Boolean(opts?.force),
    });
    if (profile && profile.id) {
      if (employeeAuthService.isImpersonatedSession()) {
        sessionStorage.setItem(EMP_IMP_USER_KEY, JSON.stringify(profile));
      } else {
        localStorage.setItem(EMP_USER_KEY, JSON.stringify(profile));
      }
    }
    return profile;
  },
  logout: async () => {
    if (employeeAuthService.isImpersonatedSession()) {
      employeeAuthService.clearSession();
      return;
    }
    const refreshToken = localStorage.getItem(EMP_REFRESH_KEY);
    const accessToken = localStorage.getItem(EMP_TOKEN_KEY);
    try {
      await fetch(`${BACKEND_URL}/employee/auth/logout`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
        },
        body: JSON.stringify({ refreshToken: refreshToken || '' }),
      });
    } catch {
      // Ignore network errors during logout
    } finally {
      employeeAuthService.clearSession();
    }
  },
};

export const employeePortalService = {
  getZones: (opts = {}) =>
    employeeFetch('/employee/zones', { cacheTtlMs: STATIC_CATALOG_TTL_MS, force: Boolean(opts?.force) }),
  getPermissionCatalog: (opts = {}) =>
    employeeFetch('/employee/permissions/catalog', { cacheTtlMs: STATIC_CATALOG_TTL_MS, force: Boolean(opts?.force) }),
  getDashboard: (params = {}, opts = {}) =>
    employeeFetch(`/employee/dashboard${buildQuery(params)}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
      signal: opts?.signal,
    }),
  getDashboardBeneficiaries: (params = {}, opts = {}) =>
    employeeFetch(`/employee/dashboard/beneficiaries${buildQuery(params)}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
      signal: opts?.signal,
    }),
  listMembers: (params = {}, opts = {}) =>
    employeeFetch(`/employee/members${buildQuery(params)}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
      signal: opts?.signal,
    }),
  getMemberDetail: (memberId) =>
    employeeFetch(`/employee/members/${encodeURIComponent(memberId)}`, { cacheTtlMs: TAB_DATA_TTL_MS }),
  getCandidateParents: (role, opts = {}) =>
    employeeFetch(`/employee/members/candidate-parents${buildQuery({ role })}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
    }),
  onboardMember: async (payload) => {
    const res = await employeeFetch('/employee/members/onboard', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
    clearEmployeeApiCache('/employee/dashboard');
    clearEmployeeApiCache('/employee/members');
    clearEmployeeApiCache('/employee/hierarchy');
    return res;
  },
  listTransactions: (params = {}, opts = {}) =>
    employeeFetch(`/employee/transactions${buildQuery(params)}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
      signal: opts?.signal,
    }),
  getTransactionDetail: (txnId) =>
    employeeFetch(`/employee/transactions/${encodeURIComponent(txnId)}`, { cacheTtlMs: TAB_DATA_TTL_MS }),
  exportTransactions: (params = {}) => employeeFetch(`/employee/transactions/export${buildQuery(params)}`),
  getReports: (params = {}, opts = {}) =>
    employeeFetch(`/employee/reports${buildQuery(params)}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
      signal: opts?.signal,
    }),
  listHierarchyEmployees: (params = {}, opts = {}) =>
    employeeFetch(`/employee/hierarchy/employees${buildQuery(params)}`, {
      cacheTtlMs: TAB_DATA_TTL_MS,
      force: Boolean(opts?.force),
      signal: opts?.signal,
    }),
};

export const adminEmployeeService = {
  getPermissionCatalog: () => apiFetch('/admin/employees/permissions/catalog'),
  getZoneCatalog: () => apiFetch('/admin/employees/zones/catalog'),
  listEligibleManagers: (role) => apiFetch(`/admin/employees/managers${buildQuery({ role })}`),
  listEmployees: (params = {}) => apiFetch(`/admin/employees${buildQuery(params)}`),
  createEmployee: (payload) =>
    apiFetch('/admin/employees', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),
  getEmployee: (employeeId) => apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}`),
  updateEmployee: (employeeId, payload) =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    }),
  updateStatus: (employeeId, status, reason = '') =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status, reason }),
    }),
  resetPassword: (employeeId, newPassword) =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}/reset-password`, {
      method: 'POST',
      body: JSON.stringify({ newPassword }),
    }),
  impersonateEmployee: (employeeId) =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}/impersonate`, {
      method: 'POST',
    }),
  updatePermissions: (employeeId, permissions) =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}/permissions`, {
      method: 'PUT',
      body: JSON.stringify({ permissions }),
    }),
  listPerformance: (params = {}) => apiFetch(`/admin/employees/performance${buildQuery(params)}`),
  getEmployeePerformance: (employeeId, params = {}) =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}/performance${buildQuery(params)}`),
  getPermissionPreview: (employeeId) =>
    apiFetch(`/admin/employees/${encodeURIComponent(employeeId)}/permission-preview`),
  getAuditLogs: (employeeId = null) =>
    apiFetch(`/admin/employees/audit-logs${buildQuery(employeeId ? { employeeId } : {})}`),
};
