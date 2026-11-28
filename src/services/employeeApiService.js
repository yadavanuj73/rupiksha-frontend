import { BACKEND_URL } from './config';
import { apiFetch } from './apiService';

const EMP_TOKEN_KEY = 'rupiksha_employee_token';
const EMP_REFRESH_KEY = 'rupiksha_employee_refresh_token';
const EMP_USER_KEY = 'rupiksha_employee_user';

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
      const token = localStorage.getItem(EMP_TOKEN_KEY);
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
        if (allowRetry && localStorage.getItem(EMP_REFRESH_KEY)) {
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
  getToken: () => localStorage.getItem(EMP_TOKEN_KEY),
  getSessionUser: () => {
    try {
      const raw = localStorage.getItem(EMP_USER_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  },
  clearSession: () => {
    localStorage.removeItem(EMP_TOKEN_KEY);
    localStorage.removeItem(EMP_REFRESH_KEY);
    localStorage.removeItem(EMP_USER_KEY);
    clearEmployeeApiCache();
  },
  login: async (identifier, password) => {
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
      localStorage.setItem(EMP_USER_KEY, JSON.stringify(profile));
    }
    return profile;
  },
  logout: async () => {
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
