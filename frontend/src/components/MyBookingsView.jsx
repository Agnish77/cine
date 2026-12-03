import React, { useState, useEffect } from 'react';
import { Ticket, Calendar, Clock, MapPin, AlertCircle, Loader2, Ban, ShieldCheck, RefreshCw, Filter, CreditCard } from 'lucide-react';
import { api } from '../api';

export default function MyBookingsView({ onRequireAuth, selectedCity, theme = 'dark' }) {
  const isLight = theme === 'light';
  const [bookings, setBookings] = useState([]);
  const [loading, setLoading] = useState(true);
  const [cancellingId, setCancellingId] = useState(null);
  const [payingId, setPayingId] = useState(null);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [cityFilter, setCityFilter] = useState('ALL'); // 'ALL' | 'CITY'
  const [nowMs, setNowMs] = useState(() => Date.now());

  const loadBookings = async () => {
    try {
      setLoading(true);
      setError('');
      const data = await api.getMyBookings();
      setBookings(data || []);
    } catch (err) {
      if (err.status === 401 || err.status === 403) {
        onRequireAuth();
      } else {
        setError(err.message || 'Failed to load bookings.');
      }
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadBookings();
  }, []);

  useEffect(() => {
    const hasPending = bookings.some((b) => b.status === 'PENDING_PAYMENT' && b.expiresAt);
    if (!hasPending) return undefined;
    const timer = setInterval(() => setNowMs(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [bookings]);

  const getAmountLabel = (status) => {
    if (status === 'PENDING_PAYMENT') return 'Amount due';
    if (status === 'CONFIRMED') return 'Total paid';
    return 'Amount';
  };

  const formatCountdown = (expiresAt) => {
    const diffSec = Math.floor((new Date(expiresAt).getTime() - nowMs) / 1000);
    if (diffSec <= 0) return 'Expired';
    const mins = Math.floor(diffSec / 60);
    const secs = diffSec % 60;
    return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  };

  const handleCancel = async (bookingId) => {
    const ticketRef = `CP-${String(bookingId).padStart(4, '0')}`;
    if (!window.confirm(`Are you sure you want to cancel Ticket ${ticketRef}? Any eligible refund will be processed to your source account.`)) {
      return;
    }

    try {
      setCancellingId(bookingId);
      setError('');
      setMessage('');
      await api.cancelBooking(bookingId);
      setMessage(`Ticket ${ticketRef} successfully cancelled.`);
      await loadBookings();
    } catch (err) {
      setError(err.message || `Failed to cancel ticket ${ticketRef}`);
    } finally {
      setCancellingId(null);
    }
  };

  const handleResumePayment = async (booking) => {
    const ticketRef = `CP-${String(booking.id).padStart(4, '0')}`;
    try {
      setPayingId(booking.id);
      setError('');
      setMessage('');
      const order = await api.resumePayment(booking.id);
      const keyId = order.razorpayKeyId || order.keyId || import.meta.env.VITE_RAZORPAY_KEY_ID || '';
      const isMock = !keyId || keyId.includes('dummy') || keyId.includes('Mock') || (order.razorpayOrderId && order.razorpayOrderId.startsWith('order_mock_'));

      if (isMock) {
        await api.verifyPayment(order.razorpayOrderId, 'pay_mock_' + Date.now(), 'sig_mock_dev');
        setMessage(`Payment completed! Ticket ${ticketRef} is now confirmed.`);
        await loadBookings();
        setPayingId(null);
        return;
      }

      if (typeof window.Razorpay === 'undefined') {
        setError('Razorpay SDK failed to load. Please refresh the page and try again.');
        setPayingId(null);
        return;
      }

      const options = {
        key: keyId,
        amount: order.amountPaise || Math.round(order.amount * 100),
        currency: order.currency || 'INR',
        name: 'CinePass',
        description: `Complete payment for ${booking.movieTitle || 'Movie Ticket'} (${ticketRef})`,
        order_id: order.razorpayOrderId,
        prefill: {
          name: booking.customerName || '',
          email: booking.customerEmail || '',
          contact: booking.customerPhone || ''
        },
        theme: { color: '#e11d48' },
        handler: async (response) => {
          try {
            await api.verifyPayment(
              response.razorpay_order_id,
              response.razorpay_payment_id,
              response.razorpay_signature
            );
            setMessage(`Payment completed! Ticket ${ticketRef} is now confirmed.`);
            await loadBookings();
          } catch (err) {
            setError(err.message || `Payment verification failed for ${ticketRef}.`);
          } finally {
            setPayingId(null);
          }
        },
        modal: {
          ondismiss: () => setPayingId(null)
        }
      };

      const rzp = new window.Razorpay(options);
      rzp.on('payment.failed', (resp) => {
        setError(resp?.error?.description || `Payment failed for ${ticketRef}. Please try again.`);
        setPayingId(null);
      });
      rzp.open();
    } catch (err) {
      setError(err.message || `Could not resume payment for ${ticketRef}`);
      setPayingId(null);
    }
  };

  const getStatusBadge = (status) => {
    switch (status) {
      case 'CONFIRMED':
        return (
          <span className="px-3 py-1 bg-emerald-500/10 text-emerald-500 border border-emerald-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5">
            <ShieldCheck className="w-3.5 h-3.5" />
            <span>CONFIRMED</span>
          </span>
        );
      case 'PENDING_PAYMENT':
        return (
          <span className="px-3 py-1 bg-amber-500/10 text-amber-500 border border-amber-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5 animate-pulse">
            <Clock className="w-3.5 h-3.5" />
            <span>PENDING PAYMENT</span>
          </span>
        );
      case 'CANCELLED':
        return (
          <span className={`px-3 py-1 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5 border ${isLight ? 'bg-slate-100 text-slate-500 border-slate-300' : 'bg-slate-800 text-slate-400 border-slate-700'
            }`}>
            <Ban className="w-3.5 h-3.5" />
            <span>CANCELLED</span>
          </span>
        );
      case 'EXPIRED':
        return (
          <span className="px-3 py-1 bg-rose-500/10 text-rose-500 border border-rose-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5">
            <AlertCircle className="w-3.5 h-3.5" />
            <span>EXPIRED</span>
          </span>
        );
      case 'REFUND_FAILED':
        return (
          <span className="px-3 py-1 bg-red-500/10 text-red-600 border border-red-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5">
            <AlertCircle className="w-3.5 h-3.5" />
            <span>REFUND FAILED</span>
          </span>
        );
      case 'NEEDS_REVIEW':
        return (
          <span className="px-3 py-1 bg-purple-500/10 text-purple-500 border border-purple-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5">
            <AlertCircle className="w-3.5 h-3.5" />
            <span>NEEDS REVIEW</span>
          </span>
        );
      case 'REFUND_PENDING':
        return (
          <span className="px-3 py-1 bg-sky-500/10 text-sky-500 border border-sky-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5">
            <RefreshCw className="w-3.5 h-3.5 animate-spin" />
            <span>REFUND PENDING</span>
          </span>
        );
      case 'REFUNDED':
        return (
          <span className="px-3 py-1 bg-teal-500/10 text-teal-500 border border-teal-500/30 text-xs font-bold uppercase tracking-wider rounded-full flex items-center space-x-1.5">
            <ShieldCheck className="w-3.5 h-3.5" />
            <span>REFUNDED</span>
          </span>
        );
      default:
        return (
          <span className={`px-3 py-1 text-xs font-bold uppercase tracking-wider rounded-full border ${isLight ? 'bg-slate-100 text-slate-600 border-slate-300' : 'bg-slate-800 text-slate-300 border-slate-700'
            }`}>
            {status}
          </span>
        );
    }
  };

  const displayedBookings = cityFilter === 'CITY' && selectedCity
    ? bookings.filter((b) => !b.theatreCity || b.theatreCity.toLowerCase() === selectedCity.toLowerCase())
    : bookings;

  return (
    <div className="max-w-5xl mx-auto px-4 sm:px-6 lg:px-8 py-8">
      {/* Header */}
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 mb-6">
        <div>
          <h1 className={`text-2xl sm:text-3xl font-bold tracking-tight flex items-center space-x-2 ${isLight ? 'text-slate-900' : 'text-white'
            }`}>
            <Ticket className="w-7 h-7 text-rose-500" />
            <span>My Bookings</span>
          </h1>
          <p className={`text-xs sm:text-sm mt-1 ${isLight ? 'text-slate-600' : 'text-slate-400'}`}>
            Account ticket history across all cities. Manage tickets, verify seats, and track automated refunds.
          </p>
        </div>

        <div className="flex items-center space-x-2 self-start sm:self-auto">
          {/* City filter chips */}
          <div className={`p-1 rounded-xl flex items-center space-x-1 border ${isLight ? 'bg-slate-200/80 border-slate-300' : 'bg-slate-900 border-slate-800'
            }`}>
            <button
              onClick={() => setCityFilter('ALL')}
              className={`px-3 py-1 text-xs font-medium rounded-lg transition ${cityFilter === 'ALL'
                  ? 'bg-rose-500 text-white shadow-sm'
                  : isLight ? 'text-slate-700 hover:text-slate-900' : 'text-slate-400 hover:text-white'
                }`}
            >
              All Cities ({bookings.length})
            </button>
            {selectedCity && (
              <button
                onClick={() => setCityFilter('CITY')}
                className={`px-3 py-1 text-xs font-medium rounded-lg transition ${cityFilter === 'CITY'
                    ? 'bg-rose-500 text-white shadow-sm'
                    : isLight ? 'text-slate-700 hover:text-slate-900' : 'text-slate-400 hover:text-white'
                  }`}
              >
                {selectedCity}
              </button>
            )}
          </div>

          <button
            onClick={loadBookings}
            title="Refresh Bookings"
            className={`p-2.5 rounded-xl border transition ${isLight
                ? 'bg-white border-slate-300 text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                : 'bg-slate-900 border-slate-800 text-slate-400 hover:text-white hover:border-slate-700'
              }`}
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
          </button>
        </div>
      </div>

      {error && (
        <div className="mb-6 p-4 bg-rose-500/10 border border-rose-500/20 rounded-xl text-rose-500 text-sm flex items-center space-x-2">
          <AlertCircle className="w-5 h-5 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {message && (
        <div className="mb-6 p-4 bg-emerald-500/10 border border-emerald-500/20 rounded-xl text-emerald-500 text-sm flex items-center space-x-2">
          <ShieldCheck className="w-5 h-5 shrink-0" />
          <span>{message}</span>
        </div>
      )}

      {loading ? (
        <div className="py-24 flex flex-col items-center justify-center space-y-3 text-slate-400">
          <Loader2 className="w-8 h-8 animate-spin text-rose-500" />
          <p className="text-sm">Loading your bookings...</p>
        </div>
      ) : displayedBookings.length === 0 ? (
        <div className={`py-20 text-center rounded-2xl border ${isLight ? 'bg-white border-slate-200' : 'bg-slate-900/40 border-slate-800'
          }`}>
          <Ticket className="w-12 h-12 text-slate-400 mx-auto mb-3" />
          <h3 className={`text-base font-semibold ${isLight ? 'text-slate-800' : 'text-slate-300'}`}>
            {cityFilter === 'CITY' ? `No bookings found for ${selectedCity}` : 'No bookings yet'}
          </h3>
          <p className={`text-xs mt-1 ${isLight ? 'text-slate-500' : 'text-slate-500'}`}>
            {cityFilter === 'CITY'
              ? 'Switch to "All Cities" above to see tickets booked across other locations.'
              : 'Book a movie from the catalog to see your reservations here.'}
          </p>
        </div>
      ) : (
        <div className="space-y-4">
          {displayedBookings.map((b) => {
            const bookedDate = b.bookedAt ? new Date(b.bookedAt).toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' }) : 'Recent';
            const showDateStr = b.showStartsAt
              ? new Date(b.showStartsAt).toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' })
              : bookedDate;
            const showTimeStr = b.showStartsAt
              ? new Date(b.showStartsAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
              : null;
            const canCancel = b.status === 'CONFIRMED' || b.status === 'PENDING_PAYMENT';
            const ticketRef = `CP-${String(b.id).padStart(4, '0')}`;

            return (
              <div
                key={b.id}
                className={`rounded-2xl p-5 sm:p-6 border transition-all ${isLight
                    ? 'bg-white border-slate-200 shadow-sm hover:border-slate-300 hover:shadow-md'
                    : 'bg-slate-900/90 border-slate-800 hover:border-slate-700'
                  }`}
              >
                <div className={`flex flex-col sm:flex-row sm:items-center justify-between pb-4 border-b gap-3 ${isLight ? 'border-slate-200' : 'border-slate-800'
                  }`}>
                  <div>
                    <div className="flex items-center space-x-2">
                      <span className="text-[10px] font-mono font-bold text-rose-500 uppercase tracking-widest">
                        Ticket Ref: {ticketRef}
                      </span>
                      {b.theatreCity && (
                        <span className="inline-flex items-center space-x-1 px-2 py-0.5 rounded text-[10px] font-semibold bg-rose-500/10 text-rose-500 border border-rose-500/20">
                          <MapPin className="w-2.5 h-2.5" />
                          <span>{b.theatreCity}</span>
                        </span>
                      )}
                    </div>
                    <h3 className={`text-lg font-bold mt-1 ${isLight ? 'text-slate-900' : 'text-white'}`}>
                      {b.movieTitle || 'Movie Show'}
                    </h3>
                    <p className={`text-xs mt-0.5 flex items-center space-x-1 ${isLight ? 'text-slate-600' : 'text-slate-400'}`}>
                      <MapPin className="w-3.5 h-3.5 text-slate-400" />
                      <span>{b.theatreName || 'CinePass Cinema'}</span>
                      {b.theatreCity && <span>({b.theatreCity})</span>}
                    </p>
                  </div>
                  <div>
                    {getStatusBadge(b.status)}
                  </div>
                </div>

                <div className="pt-4 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                  <div className={`flex flex-wrap items-center gap-5 text-xs ${isLight ? 'text-slate-700' : 'text-slate-300'}`}>
                    <div>
                      <span className="text-slate-400 block text-[10px] uppercase font-medium">Seats</span>
                      <span className={`font-semibold ${isLight ? 'text-slate-900' : 'text-white'}`}>
                        {Array.isArray(b.seatLabels) ? b.seatLabels.join(', ') : b.seatLabels || 'General'}
                      </span>
                    </div>

                    <div>
                      <span className="text-slate-400 block text-[10px] uppercase font-medium">{getAmountLabel(b.status)}</span>
                      <span className="font-semibold text-rose-500">₹{b.totalAmount || 0}</span>
                    </div>

                    <div>
                      <span className="text-slate-400 block text-[10px] uppercase font-medium">
                        {b.showStartsAt ? 'Show Date' : 'Booked Date'}
                      </span>
                      <span>{showDateStr}</span>
                    </div>

                    {showTimeStr && (
                      <div>
                        <span className="text-slate-400 block text-[10px] uppercase font-medium">Show Time</span>
                        <span>{showTimeStr}</span>
                      </div>
                    )}

                    {b.expiresAt && b.status === 'PENDING_PAYMENT' && (
                      <div>
                        <span className="text-amber-500 block text-[10px] uppercase font-medium">Hold Expiry</span>
                        <span className="text-amber-500 font-mono font-semibold">
                          {formatCountdown(b.expiresAt)}
                        </span>
                      </div>
                    )}
                  </div>

                  {(b.status === 'PENDING_PAYMENT' || canCancel) && (
                    <div className="flex flex-wrap items-center gap-2">
                      {b.status === 'PENDING_PAYMENT' && (
                        <button
                          disabled={payingId === b.id || cancellingId === b.id}
                          onClick={() => handleResumePayment(b)}
                          className="px-4 py-2 text-xs font-semibold rounded-xl bg-rose-600 hover:bg-rose-500 text-white transition flex items-center justify-center space-x-1.5 disabled:opacity-60"
                        >
                          {payingId === b.id ? (
                            <>
                              <Loader2 className="w-3.5 h-3.5 animate-spin" />
                              <span>Opening Pay...</span>
                            </>
                          ) : (
                            <>
                              <CreditCard className="w-3.5 h-3.5" />
                              <span>Complete Payment</span>
                            </>
                          )}
                        </button>
                      )}

                      {canCancel && (
                        <button
                          disabled={cancellingId === b.id || payingId === b.id}
                          onClick={() => handleCancel(b.id)}
                          className={`px-4 py-2 text-xs font-semibold rounded-xl border transition flex items-center justify-center space-x-1.5 ${isLight
                              ? 'bg-slate-100 hover:bg-rose-50 hover:text-rose-600 text-slate-700 border-slate-300 hover:border-rose-300'
                              : 'bg-slate-800 hover:bg-rose-950/60 hover:text-rose-400 text-slate-300 border-slate-700 hover:border-rose-900'
                            }`}
                        >
                          {cancellingId === b.id ? (
                            <>
                              <Loader2 className="w-3.5 h-3.5 animate-spin" />
                              <span>Cancelling...</span>
                            </>
                          ) : (
                            <>
                              <Ban className="w-3.5 h-3.5" />
                              <span>Cancel Booking</span>
                            </>
                          )}
                        </button>
                      )}
                    </div>
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
