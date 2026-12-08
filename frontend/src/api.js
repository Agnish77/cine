const BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

// Token storage key
const TOKEN_KEY = 'cinepass_jwt_token';
const USER_KEY = 'cinepass_user';

export function getToken() {
  return localStorage.getItem(TOKEN_KEY);
}

export function setAuth(token, user) {
  if (token) {
    localStorage.setItem(TOKEN_KEY, token);
  } else {
    localStorage.removeItem(TOKEN_KEY);
  }
  if (user) {
    localStorage.setItem(USER_KEY, JSON.stringify(user));
  } else {
    localStorage.removeItem(USER_KEY);
  }
}

export function clearAuth() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new CustomEvent('cinepass:auth-cleared'));
  }
}

export function getCurrentUser() {
  const token = getToken();
  if (!token) return null;
  const data = localStorage.getItem(USER_KEY);
  if (!data) return null;
  try {
    return JSON.parse(data);
  } catch {
    return null;
  }
}

async function request(endpoint, options = {}) {
  const url = `${BASE_URL}${endpoint}`;
  const headers = {
    'Content-Type': 'application/json',
    ...(options.headers || {})
  };

  const token = getToken();
  if (token && url.startsWith(BASE_URL)) {
    headers['Authorization'] = `Bearer ${token}`;
  }

  const response = await fetch(url, {
    ...options,
    headers
  });

  if (response.status === 401) {
    clearAuth();
  }

  const contentType = response.headers.get('content-type') || '';
  let data = null;
  if (contentType.includes('application/json')) {
    data = await response.json().catch(() => null);
  } else {
    data = await response.text().catch(() => null);
  }

  if (!response.ok) {
    const errorMsg = (data && (data.message || data.error)) || (typeof data === 'string' && data) || `Request failed with status ${response.status}`;
    const error = new Error(errorMsg);
    error.status = response.status;
    error.data = data;
    throw error;
  }

  return data;
}

export const api = {
  // Auth
  login: (email, password) =>
    request('/api/v1/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password })
    }),

  register: (name, email, password, phone) =>
    request('/api/v1/auth/register', {
      method: 'POST',
      body: JSON.stringify({ name, email, password, phone })
    }),

  // Movies & Shows Catalog
  getMovies: () => request('/api/movies'),
  getTheatres: (city) => request(`/api/v1/theatres${city ? `?city=${encodeURIComponent(city)}` : ''}`),
  getShows: (city, date) => request(`/api/v1/shows?city=${encodeURIComponent(city || 'Bengaluru')}${date ? `&date=${date}` : ''}`),
  getShowsByMovie: (movieId, city = 'Bengaluru', date) =>
    request(`/api/v1/shows?city=${encodeURIComponent(city || 'Bengaluru')}${date ? `&date=${date}` : ''}`).then((shows) =>
      (shows || []).filter((s) => !movieId || (s.movie && s.movie.id === movieId))
    ),
  getShowsByTheatreAndDate: (theatreId, date) => request(`/api/v1/shows/theatre/${theatreId}?date=${date}`),
  getShowSeats: (showId) => request(`/api/v1/shows/${showId}/seats`),

  // Payments & Booking
  createOrder: (showId, seatLabels) =>
    request(`/api/v1/payments/create-order?showId=${showId}`, {
      method: 'POST',
      body: JSON.stringify({ seatLabels })
    }),

  resumePayment: (bookingId) =>
    request(`/api/v1/payments/resume/${bookingId}`, {
      method: 'POST'
    }),

  verifyPayment: (razorpayOrderId, razorpayPaymentId, razorpaySignature) =>
    request('/api/v1/payments/verify', {
      method: 'POST',
      body: JSON.stringify({
        razorpayOrderId,
        razorpayPaymentId,
        razorpaySignature
      })
    }),

  // My Bookings
  getMyBookings: () => request('/api/v1/bookings/me'),
  cancelBooking: (bookingId) =>
    request(`/api/v1/bookings/${bookingId}/cancel`, {
      method: 'POST'
    }),

  // AI Assistant Concierge
  chatWithAI: (message, sessionId) =>
    request('/api/v1/ai/chat', {
      method: 'POST',
      body: JSON.stringify({ message, sessionId })
    }),

  // Seat Sniper / Expiry Waitlist
  joinWaitlist: (showId, desiredSeats = 1) =>
    request(`/api/v1/waitlist/shows/${showId}?desiredSeats=${desiredSeats}`, {
      method: 'POST'
    }),
  getMyWaitlist: () => request('/api/v1/waitlist/me'),
  acknowledgeWaitlist: (waitlistId) =>
    request(`/api/v1/waitlist/${waitlistId}/acknowledge`, {
      method: 'POST'
    }),
  leaveWaitlist: (waitlistId) =>
    request(`/api/v1/waitlist/${waitlistId}`, {
      method: 'DELETE'
    })
};

