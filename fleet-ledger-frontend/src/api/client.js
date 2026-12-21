const BASE_URL_KEY = 'fleet_ledger_base_url';
const TOKEN_KEY = 'fleet_ledger_token';
const USER_KEY = 'fleet_ledger_user';

export const DEFAULT_BASE_URL =
  import.meta.env.VITE_API_BASE_URL ||
  'https://shiny-engine-r7vj9qqx9rggc5466-8080.app.github.dev';

export function getBaseUrl() {
  return (localStorage.getItem(BASE_URL_KEY) || DEFAULT_BASE_URL).replace(/\/+$/, '');
}

export function setBaseUrl(url) {
  const clean = (url || DEFAULT_BASE_URL).trim().replace(/\/+$/, '');
  localStorage.setItem(BASE_URL_KEY, clean);
  return clean;
}

export function getToken() {
  return localStorage.getItem(TOKEN_KEY) || '';
}

export function setSession(token, user) {
  if (token) localStorage.setItem(TOKEN_KEY, token);
  if (user) localStorage.setItem(USER_KEY, JSON.stringify(user));
}

export function getStoredUser() {
  try {
    const raw = localStorage.getItem(USER_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
}

export async function apiRequest(path, { method = 'GET', body, headers = {}, isFormData = false, rawResponse = false } = {}) {
  const url = `${getBaseUrl()}${path.startsWith('/') ? path : `/${path}`}`;
  const token = getToken();

  const finalHeaders = { ...headers };
  if (token) {
    finalHeaders.Authorization = `Bearer ${token}`;
  }
  if (!isFormData && body !== undefined && !finalHeaders['Content-Type']) {
    finalHeaders['Content-Type'] = 'application/json';
  }

  const res = await fetch(url, {
    method,
    headers: finalHeaders,
    body: body === undefined ? undefined : isFormData ? body : JSON.stringify(body),
  });

  if (rawResponse) {
    if (!res.ok) {
      let msg = `Request failed (${res.status})`;
      try {
        const err = await res.json();
        msg = err.error || err.message || msg;
      } catch {}
      throw new Error(msg);
    }
    return res;
  }

  const contentType = res.headers.get('content-type') || '';
  const data = contentType.includes('application/json') ? await res.json() : await res.text();

  if (!res.ok) {
    const msg =
      (typeof data === 'object' && (data.error || data.message)) ||
      (typeof data === 'string' && data) ||
      `HTTP ${res.status}`;
    throw new Error(msg);
  }
  return data;
}

// ============================================================
// 1. AUTH APIs
// ============================================================
export const authApi = {
  login: (email, password) =>
    apiRequest('/api/auth/login', { method: 'POST', body: { email, password } }),
  register: (payload) =>
    apiRequest('/api/auth/register', { method: 'POST', body: payload }),
  registerVerify: (email, code) =>
    apiRequest('/api/auth/register/verify', { method: 'POST', body: { email, code } }),
  sendOtp: (email, purpose = 'REGISTRATION') =>
    apiRequest('/api/auth/otp/send', { method: 'POST', body: { email, purpose } }),
  verifyOtp: (email, code) =>
    apiRequest('/api/auth/otp/verify', { method: 'POST', body: { email, code } }),
};

// ============================================================
// 2. SUPER ADMIN APIs
// ============================================================
export const superAdminApi = {
  getDashboard: () => apiRequest('/api/super-admin/dashboard/realtime'),
  streamUrl: () => `${getBaseUrl()}/api/super-admin/stream/realtime`,
  getOtpChannel: () => apiRequest('/api/super-admin/settings/otp-channel'),
  updateOtpChannel: (payload) =>
    apiRequest('/api/super-admin/settings/otp-channel', { method: 'PUT', body: payload }),
  listOwners: () => apiRequest('/api/super-admin/owners'),
  listDrivers: () => apiRequest('/api/super-admin/drivers'),
  listPlans: () => apiRequest('/api/super-admin/plans'),
  createPlan: (payload) => apiRequest('/api/super-admin/plans', { method: 'POST', body: payload }),
  updatePlan: (planId, payload) =>
    apiRequest(`/api/super-admin/plans/${planId}`, { method: 'PUT', body: payload }),
  listCoupons: () => apiRequest('/api/super-admin/coupons'),
  createCoupon: (payload) =>
    apiRequest('/api/super-admin/coupons', { method: 'POST', body: payload }),
  toggleCoupon: (couponId) =>
    apiRequest(`/api/super-admin/coupons/${couponId}/toggle`, { method: 'PUT' }),
  grantSubscription: (payload) =>
    apiRequest('/api/super-admin/subscriptions/grant', { method: 'POST', body: payload }),
  extendSubscription: (ownerId, payload) =>
    apiRequest(`/api/super-admin/subscriptions/${ownerId}/extend`, { method: 'PUT', body: payload }),
  cancelSubscription: (ownerId, payload) =>
    apiRequest(`/api/super-admin/subscriptions/${ownerId}/cancel`, { method: 'PUT', body: payload }),
};

// ============================================================
// 3. OWNER APIs
// ============================================================
export const ownerApi = {
  getDashboard: (ownerId) =>
    apiRequest(`/api/owner/dashboard/realtime${ownerId ? `?ownerId=${ownerId}` : ''}`),
  streamUrl: (ownerId) =>
    `${getBaseUrl()}/api/owner/stream/realtime${ownerId ? `?ownerId=${ownerId}` : ''}`,
  listPendingReview: (ownerId) =>
    apiRequest(`/api/owner/expenses/pending-review${ownerId ? `?ownerId=${ownerId}` : ''}`),
  reviewExpense: (expenseId, payload, ownerId) =>
    apiRequest(`/api/owner/expenses/${expenseId}/review${ownerId ? `?ownerId=${ownerId}` : ''}`, {
      method: 'POST',
      body: payload,
    }),
  listVehicles: (ownerId) =>
    apiRequest(`/api/owner/vehicles${ownerId ? `?ownerId=${ownerId}` : ''}`),
  addVehicle: (payload, ownerId) =>
    apiRequest(`/api/owner/vehicles${ownerId ? `?ownerId=${ownerId}` : ''}`, {
      method: 'POST',
      body: payload,
    }),
  uploadVehiclePhoto: (vehicleId, file) => {
    const fd = new FormData();
    fd.append('file', file);
    return apiRequest(`/api/owner/vehicles/${vehicleId}/photo`, {
      method: 'POST',
      body: fd,
      isFormData: true,
    });
  },
  rechargeFastag: (vehicleId, amount) =>
    apiRequest(`/api/owner/vehicles/${vehicleId}/fastag-recharge`, {
      method: 'POST',
      body: { amount: Number(amount) },
    }),
  listDrivers: (ownerId) =>
    apiRequest(`/api/owner/drivers${ownerId ? `?ownerId=${ownerId}` : ''}`),
  createTrip: (payload, ownerId) =>
    apiRequest(`/api/owner/trips${ownerId ? `?ownerId=${ownerId}` : ''}`, {
      method: 'POST',
      body: payload,
    }),
  getTripDetails: (tripId, ownerId) =>
    apiRequest(`/api/owner/trips/${tripId}${ownerId ? `?ownerId=${ownerId}` : ''}`),
  getTripExpenses: (tripId, ownerId) =>
    apiRequest(`/api/owner/trips/${tripId}/expenses${ownerId ? `?ownerId=${ownerId}` : ''}`),
  getTripLocation: (tripId) => apiRequest(`/api/owner/trips/${tripId}/location`),
  downloadTripPdf: async (tripId, revenue) => {
    const qs = revenue ? `?revenue=${encodeURIComponent(revenue)}` : '';
    const res = await apiRequest(`/api/owner/trips/${tripId}/summary.pdf${qs}`, {
      rawResponse: true,
    });
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `trip-${tripId}-summary.pdf`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  },
  getAntiTheft: () => apiRequest('/api/owner/settings/anti-theft'),
  updateAntiTheft: (payload) =>
    apiRequest('/api/owner/settings/anti-theft', { method: 'PUT', body: payload }),
  getBillingPlans: () => apiRequest('/api/owner/billing/plans'),
  getSubscription: () => apiRequest('/api/owner/billing/subscription'),
  applyCoupon: (payload) =>
    apiRequest('/api/owner/billing/apply-coupon', { method: 'POST', body: payload }),
  createCheckout: (payload) =>
    apiRequest('/api/owner/billing/checkout', { method: 'POST', body: payload }),
  verifyPayment: (payload) =>
    apiRequest('/api/owner/billing/verify', { method: 'POST', body: payload }),
  getMediaUrl: (folder, filename) => `${getBaseUrl()}/api/media/${folder}/${filename}`,
};

// ============================================================
// 4. DRIVER APIs
// ============================================================
export const driverApi = {
  getProfile: () => apiRequest('/api/driver/profile'),
  uploadPhoto: (file) => {
    const fd = new FormData();
    fd.append('file', file);
    return apiRequest('/api/driver/profile/photo', {
      method: 'POST',
      body: fd,
      isFormData: true,
    });
  },
  getActiveTrip: () => apiRequest('/api/driver/trips/active'),
  getTripExpenses: (tripId) => apiRequest(`/api/driver/trips/${tripId}/expenses`),
  pushLocation: (payload) =>
    apiRequest('/api/driver/location', { method: 'POST', body: payload }),
  pushLocationBatch: (payload) =>
    apiRequest('/api/driver/location/batch', { method: 'POST', body: payload }),
  parseVoiceExpense: (transcript, lat, lng) => {
    const params = new URLSearchParams({ transcript });
    if (lat !== undefined && lat !== null) params.set('latitude', String(lat));
    if (lng !== undefined && lng !== null) params.set('longitude', String(lng));
    return apiRequest(`/api/driver/expenses/voice?${params.toString()}`, { method: 'POST' });
  },
  scanReceipt: (file, tripId, language = 'ENGLISH') => {
    const fd = new FormData();
    fd.append('file', file);
    if (tripId) fd.append('tripId', String(tripId));
    fd.append('language', language);
    return apiRequest('/api/driver/receipts/scan', {
      method: 'POST',
      body: fd,
      isFormData: true,
    });
  },
  confirmExpense: (payload) =>
    apiRequest('/api/driver/expenses/confirm', { method: 'POST', body: payload }),
  addManualExpense: (payload) =>
    apiRequest('/api/driver/expenses', { method: 'POST', body: payload }),
  completeTrip: (tripId, payload) =>
    apiRequest(`/api/driver/trips/${tripId}/complete`, { method: 'PUT', body: payload }),
};
