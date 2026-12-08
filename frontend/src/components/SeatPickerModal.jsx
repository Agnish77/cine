import React, { useState, useEffect } from 'react';
import { X, Clock, AlertTriangle, CheckCircle2, Loader2, CreditCard, ShieldCheck, LogIn, Sparkles, Lock } from 'lucide-react';
import { api, getToken, setAuth, clearAuth } from '../api';

const DEMO_EMAIL = import.meta.env.VITE_DEMO_EMAIL;
const DEMO_PASSWORD = import.meta.env.VITE_DEMO_PASSWORD;

export default function SeatPickerModal({
  isOpen,
  onClose,
  show,
  movie,
  user,
  onRequireAuth,
  onBookingSuccess,
  theme = 'light'
}) {
  const isLight = theme === 'light';
  const posterUrl = movie?.posterUrl || (movie?.title === 'Inception'
    ? 'https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=500&auto=format&fit=crop&q=80'
    : movie?.title === 'Interstellar'
      ? 'https://images.unsplash.com/photo-1451187580459-43490279c0fa?w=500&auto=format&fit=crop&q=80'
      : movie?.title === 'The Dark Knight'
        ? 'https://images.unsplash.com/photo-1509198397868-475647b2a1e5?w=500&auto=format&fit=crop&q=80'
        : movie?.title === 'Avatar: The Way of Water'
          ? 'https://images.unsplash.com/photo-1518709268805-4e9042af9f23?w=500&auto=format&fit=crop&q=80'
          : 'https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?w=500&auto=format&fit=crop&q=80');
  const [seats, setSeats] = useState([]);
  const [selectedLabels, setSelectedLabels] = useState([]);
  const [loadingSeats, setLoadingSeats] = useState(true);
  const [processingOrder, setProcessingOrder] = useState(false);
  const [verifyingPayment, setVerifyingPayment] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');

  // Server-driven hold countdown
  const [orderData, setOrderData] = useState(null);
  const [secondsRemaining, setSecondsRemaining] = useState(null);
  const [paymentSuccess, setPaymentSuccess] = useState(null);
  const [simulatedModalOpen, setSimulatedModalOpen] = useState(false);
  const [simulatedBank, setSimulatedBank] = useState('CNRB');
  const [autoPickCount, setAutoPickCount] = useState(2);

  // Fetch seat status
  useEffect(() => {
    if (!isOpen || !show) return;
    let mounted = true;
    async function fetchSeats() {
      try {
        setLoadingSeats(true);
        setErrorMessage('');
        setOrderData(null);
        setSelectedLabels([]);
        setPaymentSuccess(null);
        setSecondsRemaining(null);

        const data = await api.getShowSeats(show.id);
        if (mounted) {
          if (Array.isArray(data) && data.length > 0) {
            setSeats(data);
          } else {
            setSeats([]);
          }
        }
      } catch (err) {
        if (mounted) setErrorMessage('Failed to load seat layout.');
      } finally {
        if (mounted) setLoadingSeats(false);
      }
    }
    fetchSeats();
    return () => { mounted = false; };
  }, [isOpen, show]);

  // Server-driven countdown timer based on orderData.expiresAt
  useEffect(() => {
    if (!orderData?.expiresAt) {
      setSecondsRemaining(null);
      return;
    }

    const expiryTime = new Date(orderData.expiresAt).getTime();

    const interval = setInterval(() => {
      const diff = Math.max(0, Math.floor((expiryTime - Date.now()) / 1000));
      setSecondsRemaining(diff);

      if (diff <= 0) {
        clearInterval(interval);
        setErrorMessage('Hold expired! The server released your reserved seats. Please reselect.');
      }
    }, 1000);

    // Initial run
    setSecondsRemaining(Math.max(0, Math.floor((expiryTime - Date.now()) / 1000)));

    return () => clearInterval(interval);
  }, [orderData]);

  if (!isOpen || !show || !movie) return null;

  const toggleSeat = (label, reserved) => {
    if (reserved || orderData) return; // locked once order is created
    setSelectedLabels((prev) =>
      prev.includes(label) ? prev.filter((l) => l !== label) : [...prev, label]
    );
    setErrorMessage('');
  };

  const ticketPrice = show.ticketPrice || 250;
  const totalAmount = selectedLabels.length * ticketPrice;

  // Optional 1-click Demo Login when VITE_DEMO_EMAIL & VITE_DEMO_PASSWORD are set
  const handleDemoLogin = async () => {
    if (!DEMO_EMAIL || !DEMO_PASSWORD) return;
    try {
      setProcessingOrder(true);
      setErrorMessage('');
      const res = await api.login(DEMO_EMAIL, DEMO_PASSWORD);
      const token = res.token || res.accessToken || res;
      const userObj = { email: DEMO_EMAIL, name: res.name || 'Demo User' };
      setAuth(token, userObj);
      window.dispatchEvent(new CustomEvent('cinepass:auth-updated', { detail: userObj }));
    } catch (e) {
      setErrorMessage('Quick login failed: ' + e.message);
    } finally {
      setProcessingOrder(false);
    }
  };

  // Handle Order Creation and Razorpay Checkout
  const handleProceedToPayment = async () => {
    if (!user || !getToken()) {
      setErrorMessage('Please sign in or create an account to hold seats & complete booking.');
      onRequireAuth();
      return;
    }

    if (selectedLabels.length === 0) {
      setErrorMessage('Please select at least one seat.');
      return;
    }

    try {
      setProcessingOrder(true);
      setErrorMessage('');

      // Create order in backend (backend sets 10-minute hold and returns expiresAt)
      const res = await api.createOrder(show.id, selectedLabels);
      setOrderData(res);

      // Open Razorpay Checkout modal (or show simulated payment if in mock dev mode)
      launchRazorpay(res);
    } catch (err) {
      if (err.status === 401 || err.status === 403) {
        clearAuth();
        setErrorMessage('Your session has expired. Please sign in or register to continue.');
        onRequireAuth();
        return;
      }
      if (err.status === 409) {
        if (err.message && err.message.toLowerCase().includes('already started')) {
          setErrorMessage(err.message);
          return;
        }
        // Refresh seats so conflicting seats appear reserved immediately
        api.getShowSeats(show.id).then(setSeats).catch(() => { });
        setSelectedLabels([]);
        setErrorMessage('One or more of the selected seats were just taken. The seat grid has been refreshed.');
        return;
      }
      setErrorMessage(err.message || 'Failed to hold seats. Someone may have taken them.');
    } finally {
      setProcessingOrder(false);
    }
  };

  const launchRazorpay = (order) => {
    const keyId = order.razorpayKeyId || order.keyId || import.meta.env.VITE_RAZORPAY_KEY_ID || 'rzp_test_dummy';
    const isMock = !keyId || keyId.includes('dummy') || keyId.includes('Mock') || (order.razorpayOrderId && order.razorpayOrderId.startsWith('order_mock_'));

    if (isMock) {
      setErrorMessage('');
      setSimulatedModalOpen(true);
      return;
    }

    if (typeof window.Razorpay === 'undefined') {
      setErrorMessage('Razorpay SDK failed to load. Use the test simulation button below.');
      return;
    }

    const options = {
      key: keyId,
      amount: order.amountPaise || (order.amount ? Math.round(Number(order.amount) * 100) : 25000), // integer paise
      currency: order.currency || 'INR',
      name: 'CinePass Cinema',
      description: `${movie.title} (${selectedLabels.join(', ')})`,
      order_id: order.razorpayOrderId,
      prefill: {
        name: user?.name || 'Customer',
        email: user?.email || 'customer@example.com'
      },
      theme: {
        color: '#e11d48'
      },
      handler: async function (response) {
        // Razorpay success callback
        await verifyTransaction(
          response.razorpay_order_id,
          response.razorpay_payment_id,
          response.razorpay_signature
        );
      },
      modal: {
        ondismiss: function () {
          // Modal closed without paying; hold timer continues
        }
      }
    };

    try {
      const rzpInstance = new window.Razorpay(options);
      rzpInstance.open();
    } catch (e) {
      setErrorMessage('Could not open Razorpay checkout: ' + e.message + '. Use Instant Test Payment below.');
    }
  };

  const verifyTransaction = async (razorpayOrderId, razorpayPaymentId, razorpaySignature) => {
    try {
      setVerifyingPayment(true);
      setErrorMessage('');

      const result = await api.verifyPayment(
        razorpayOrderId,
        razorpayPaymentId,
        razorpaySignature
      );

      setPaymentSuccess(result);
      if (onBookingSuccess) {
        onBookingSuccess(result);
      }
    } catch (err) {
      setErrorMessage(err.message || 'Payment verification failed on the server.');
    } finally {
      setVerifyingPayment(false);
    }
  };

  // Format seconds into MM:SS
  const formatTimer = (sec) => {
    if (sec === null || sec === undefined) return '--:--';
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return `${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}`;
  };

  // Group real seat labels from API by row prefix (e.g. "A" from "A1", "B" from "B2")
  const rows = {};
  seats.forEach((seat) => {
    const label = seat.seatLabel || '';
    const match = label.match(/^([A-Za-z]+)/);
    const rowKey = match ? match[1].toUpperCase() : 'Seats';
    if (!rows[rowKey]) rows[rowKey] = [];
    rows[rowKey].push(seat);
  });

  // Sort seats inside each row in natural order (e.g. A1, A2, ... A10)
  const sortedRowKeys = Object.keys(rows).sort();
  sortedRowKeys.forEach((k) => {
    rows[k].sort((a, b) => a.seatLabel.localeCompare(b.seatLabel, undefined, { numeric: true, sensitivity: 'base' }));
  });

  const scoreSeat = (rowIdx, totalRows, colIdx, totalCols) => {
    const rowRatio = totalRows <= 1 ? 0.65 : rowIdx / (totalRows - 1);
    let rowScore = 100 - Math.abs(rowRatio - 0.65) * 60;
    if (totalRows >= 3 && rowIdx === 0) {
      rowScore -= 25;
    }
    const centerCol = (totalCols - 1) / 2;
    const colSpan = Math.max(1, (totalCols - 1) / 2);
    const colDist = Math.abs(colIdx - centerCol) / colSpan;
    const colScore = 100 - colDist * 45;
    return Math.max(10, Math.min(100, 0.55 * rowScore + 0.45 * colScore));
  };

  const sweetSpotSet = new Set();
  const seatScoreMap = {};
  sortedRowKeys.forEach((rowKey, rowIdx) => {
    const rowSeats = rows[rowKey];
    rowSeats.forEach((s, colIdx) => {
      const sc = scoreSeat(rowIdx, sortedRowKeys.length, colIdx, rowSeats.length);
      seatScoreMap[s.seatLabel] = sc;
      if (!s.reserved && sc >= 82) {
        sweetSpotSet.add(s.seatLabel);
      }
    });
  });

  const frontRowKey = sortedRowKeys.length >= 3 ? sortedRowKeys[0] : null;
  const hasFrontRowSelected = frontRowKey
    ? selectedLabels.some((lbl) => lbl.toUpperCase().startsWith(frontRowKey))
    : false;

  const handleAutoPickBestSeats = () => {
    if (orderData) return;
    const count = autoPickCount;
    let bestAdjacent = null;
    let bestScore = -1;

    sortedRowKeys.forEach((rowKey) => {
      const rowSeats = rows[rowKey];
      for (let i = 0; i <= rowSeats.length - count; i++) {
        const window = rowSeats.slice(i, i + count);
        if (window.every((s) => !s.reserved)) {
          const avg = window.reduce((sum, s) => sum + (seatScoreMap[s.seatLabel] || 50), 0) / count;
          if (avg > bestScore) {
            bestScore = avg;
            bestAdjacent = window.map((s) => s.seatLabel);
          }
        }
      }
    });

    if (bestAdjacent) {
      setSelectedLabels(bestAdjacent);
      setErrorMessage('');
      return;
    }

    const fallback = seats
      .filter((s) => !s.reserved)
      .sort((a, b) => (seatScoreMap[b.seatLabel] || 50) - (seatScoreMap[a.seatLabel] || 50))
      .slice(0, count)
      .map((s) => s.seatLabel);

    if (fallback.length > 0) {
      setSelectedLabels(fallback);
      setErrorMessage(fallback.length < count ? `Only ${fallback.length} seat(s) available.` : '');
    } else {
      setErrorMessage('No available seats left to auto-pick.');
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-2.5 sm:p-4 bg-black/80 backdrop-blur-md animate-in fade-in duration-200">
      <div className={`relative w-full max-w-2xl max-h-[92vh] overflow-y-auto border rounded-2xl sm:rounded-3xl shadow-2xl p-4 sm:p-8 transition-colors ${isLight ? 'bg-white border-slate-200 text-slate-800' : 'bg-slate-900 border-slate-800 text-slate-100'
        }`}>
        {/* Close Button */}
        <button
          onClick={onClose}
          className={`absolute top-5 right-5 p-1 rounded-lg transition ${isLight ? 'text-slate-400 hover:text-slate-900 hover:bg-slate-100' : 'text-slate-400 hover:text-white hover:bg-slate-800'
            }`}
        >
          <X className="w-5 h-5" />
        </button>

        {/* Modal Header with Thumbnail */}
        <div className="flex items-start space-x-4 mb-6">
          {posterUrl && (
            <div className="w-14 h-20 rounded-xl overflow-hidden shrink-0 border border-slate-200 dark:border-slate-800 shadow-sm bg-slate-100 dark:bg-slate-800">
              <img
                src={posterUrl}
                alt={movie?.title}
                className="w-full h-full object-cover"
                onError={(e) => { e.currentTarget.style.display = 'none'; }}
              />
            </div>
          )}
          <div className="flex-1 min-w-0">
            <div className="flex items-center space-x-2 text-rose-500 text-xs font-semibold uppercase tracking-wider">
              <span>Seat Reservation</span>
              <span>•</span>
              <span>{show.theatre?.name || 'Screen 1'}</span>
            </div>
            <h2 className={`text-xl sm:text-2xl font-bold mt-1 ${isLight ? 'text-slate-900' : 'text-white'}`}>{movie.title}</h2>
            <p className={`text-xs mt-0.5 ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
              Starts at {(show.startAt || show.startsAt)
                ? new Date(show.startAt || show.startsAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
                : 'TBD'} • Ticket: ₹{ticketPrice} each
            </p>
          </div>
        </div>

        {/* Hold Countdown Banner (Server-Driven) */}
        {orderData && (
          <div className={`mb-6 p-4 rounded-2xl border flex items-center justify-between transition ${secondsRemaining > 60
              ? 'bg-amber-500/10 border-amber-500/30 text-amber-300'
              : secondsRemaining > 0
                ? 'bg-rose-500/15 border-rose-500/40 text-rose-300 animate-pulse'
                : 'bg-red-950/60 border-red-700 text-red-400'
            }`}>
            <div className="flex items-center space-x-3">
              <Clock className="w-5 h-5 shrink-0" />
              <div>
                <p className="text-xs font-semibold">
                  {secondsRemaining > 0
                    ? `Seats held for ${selectedLabels.join(', ')}`
                    : 'Reservation Expired!'}
                </p>
                <p className="text-[11px] opacity-80">
                  {secondsRemaining > 0
                    ? 'Driven by server lock timestamp (10m max)'
                    : 'Server released seats back to public inventory.'}
                </p>
              </div>
            </div>
            <div className="text-right">
              <span className="text-xl font-mono font-bold">{formatTimer(secondsRemaining)}</span>
              <p className="text-[10px] uppercase tracking-wider opacity-70">Remaining</p>
            </div>
          </div>
        )}

        {/* Error Alert */}
        {errorMessage && (
          <div className="mb-5 p-3.5 bg-rose-500/10 border border-rose-500/20 rounded-xl flex items-center justify-between space-x-2 text-rose-300 text-xs">
            <div className="flex items-start space-x-2">
              <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
              <span>{errorMessage}</span>
            </div>
            {errorMessage.toLowerCase().includes('sign in') && (
              <button
                onClick={onRequireAuth}
                className="px-3 py-1 bg-rose-600 hover:bg-rose-500 text-white font-semibold rounded-lg text-[11px] shrink-0 transition"
              >
                Sign In
              </button>
            )}
          </div>
        )}

        {/* Success Screen */}
        {paymentSuccess ? (
          <div className="py-8 text-center space-y-4">
            <div className="w-16 h-16 bg-emerald-500/20 text-emerald-400 rounded-full flex items-center justify-center mx-auto border border-emerald-500/30">
              <CheckCircle2 className="w-8 h-8" />
            </div>
            <div>
              <h3 className="text-xl font-bold text-white">Booking Confirmed!</h3>
              <p className="text-xs text-slate-400 mt-1">
                Ticket Ref: CP-{String(paymentSuccess.id).padStart(4, '0')} • Seats: {paymentSuccess.seatLabels?.join(', ')}
              </p>
              <p className="text-xs text-slate-400">Total Paid: ₹{paymentSuccess.totalAmount}</p>
            </div>
            <div className="pt-4 flex justify-center space-x-3">
              <button
                onClick={onClose}
                className="px-6 py-2.5 bg-rose-600 hover:bg-rose-500 text-white text-xs font-semibold rounded-xl shadow-lg shadow-rose-600/30 transition"
              >
                Done
              </button>
            </div>
          </div>
        ) : (
          <>
            {/* Curved Screen Graphic */}
            <div className="mb-5">
              <div className="w-3/4 mx-auto h-2 bg-gradient-to-r from-transparent via-rose-500/60 to-transparent rounded-full shadow-[0_0_15px_rgba(244,63,94,0.5)]"></div>
              <p className="text-[10px] tracking-widest text-center text-slate-500 uppercase mt-2 font-medium">
                SCREEN THIS WAY
              </p>
            </div>

            {/* Sweet-Spot Auto-Picker Bar */}
            {!loadingSeats && seats.length > 0 && !orderData && (
              <div className={`mb-5 p-2.5 sm:p-3 rounded-xl border flex flex-wrap items-center justify-between gap-2 ${
                isLight ? 'bg-emerald-50/70 border-emerald-200' : 'bg-emerald-950/20 border-emerald-800/40'
              }`}>
                <div className="flex items-center space-x-2 text-xs">
                  <Sparkles className="w-4 h-4 text-emerald-500 shrink-0" />
                  <span className={`font-medium ${isLight ? 'text-emerald-900' : 'text-emerald-200'}`}>
                    Sweet-Spot Auto-Pick
                  </span>
                </div>
                <div className="flex items-center space-x-2">
                  <div className="flex items-center space-x-1">
                    {[1, 2, 3, 4].map((n) => (
                      <button
                        key={n}
                        type="button"
                        onClick={() => setAutoPickCount(n)}
                        className={`w-6 h-6 rounded-md text-[11px] font-semibold transition ${
                          autoPickCount === n
                            ? 'bg-emerald-600 text-white shadow-sm'
                            : isLight
                              ? 'bg-white text-slate-700 border border-slate-200 hover:bg-slate-100'
                              : 'bg-slate-800 text-slate-300 border border-slate-700 hover:bg-slate-700'
                        }`}
                      >
                        {n}
                      </button>
                    ))}
                  </div>
                  <button
                    type="button"
                    onClick={handleAutoPickBestSeats}
                    className="px-3 py-1.5 bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-semibold rounded-lg shadow-sm transition"
                  >
                    Pick Best Seats
                  </button>
                </div>
              </div>
            )}

            {/* Seat Grid */}
            {loadingSeats ? (
              <div className="py-16 flex flex-col items-center justify-center space-y-2 text-slate-400">
                <Loader2 className="w-6 h-6 animate-spin text-rose-500" />
                <span className="text-xs">Loading theatre seats from API...</span>
              </div>
            ) : seats.length === 0 ? (
              <div className="py-16 text-center text-slate-400">
                <p className="text-sm font-medium">Seats are not available for this show</p>
              </div>
            ) : (
              <div className="space-y-2 sm:space-y-3 mb-6 sm:mb-8">
                {Object.keys(rows).sort().map((rowKey) => (
                  <div key={rowKey} className="flex items-center gap-1.5 sm:gap-2">
                    <span className="w-4 sm:w-7 text-center text-[10px] sm:text-xs font-bold text-slate-500 shrink-0">{rowKey}</span>
                    <div className="grid grid-cols-10 gap-1 sm:gap-1.5 flex-1">
                      {rows[rowKey].map((s) => {
                        const isSelected = selectedLabels.includes(s.seatLabel);
                        const isReserved = s.reserved;
                        const isSweetSpot = !isReserved && sweetSpotSet.has(s.seatLabel);

                        return (
                          <button
                            key={s.seatLabel}
                            disabled={isReserved || (orderData && !isSelected)}
                            onClick={() => toggleSeat(s.seatLabel, isReserved)}
                            title={isReserved ? `${s.seatLabel} (Reserved)` : isSweetSpot ? `Seat ${s.seatLabel} • Sweet Spot View` : `Seat ${s.seatLabel}`}
                            className={`h-7 sm:h-8 px-0.5 rounded-md sm:rounded-lg text-[9px] sm:text-xs font-semibold transition flex items-center justify-center ${isReserved
                                ? isLight
                                  ? 'bg-slate-400/75 text-slate-700 cursor-not-allowed border border-slate-400'
                                  : 'bg-slate-950 text-slate-600 cursor-not-allowed border border-slate-800'
                                : isSelected
                                  ? 'bg-rose-600 text-white font-bold shadow-md shadow-rose-600/40 scale-105 border border-rose-400'
                                  : isSweetSpot
                                    ? isLight
                                      ? 'bg-emerald-50 text-emerald-800 hover:bg-emerald-100 border border-emerald-400'
                                      : 'bg-emerald-950/40 text-emerald-300 hover:bg-emerald-900/50 border border-emerald-500/60'
                                    : isLight
                                      ? 'bg-slate-100 text-slate-700 hover:bg-rose-50 hover:border-rose-400 border border-slate-300'
                                      : 'bg-slate-800/90 text-slate-300 hover:bg-slate-700 hover:border-slate-500 border border-slate-700'
                              }`}
                          >
                            {isReserved ? <Lock className="w-2.5 h-2.5 sm:w-3 sm:h-3" /> : s.seatLabel}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                ))}
              </div>
            )}

            {/* Seat Legend */}
            <div className={`flex flex-wrap items-center justify-center gap-4 sm:gap-6 text-xs py-3 border-t mb-4 ${isLight ? 'border-slate-200 text-slate-600' : 'border-slate-800 text-slate-400'
              }`}>
              <div className="flex items-center space-x-2">
                <div className={`w-3.5 h-3.5 rounded border ${isLight ? 'bg-slate-100 border-slate-300' : 'bg-slate-800 border-slate-700'}`}></div>
                <span>Available</span>
              </div>
              <div className="flex items-center space-x-2">
                <div className={`w-3.5 h-3.5 rounded border ${isLight ? 'bg-emerald-50 border-emerald-400' : 'bg-emerald-950/40 border-emerald-500/60'}`}></div>
                <span>Sweet Spot</span>
              </div>
              <div className="flex items-center space-x-2">
                <div className="w-3.5 h-3.5 rounded bg-rose-600 border border-rose-400"></div>
                <span>Selected</span>
              </div>
              <div className="flex items-center space-x-2">
                <div className={`w-3.5 h-3.5 rounded border flex items-center justify-center ${isLight ? 'bg-slate-400/75 border-slate-400 text-slate-700' : 'bg-slate-950 border-slate-800 text-slate-500'}`}>
                  <Lock className="w-2 h-2" />
                </div>
                <span>Reserved</span>
              </div>
            </div>

            {hasFrontRowSelected && (
              <div className={`mb-3 px-3 py-2 rounded-xl border text-[11px] flex items-center space-x-2 ${
                isLight ? 'bg-amber-50 border-amber-200 text-amber-800' : 'bg-amber-950/30 border-amber-800/40 text-amber-300'
              }`}>
                <AlertTriangle className="w-3.5 h-3.5 shrink-0 text-amber-500" />
                <span>Front row selected — closer to the screen (consider Sweet Spot rows for a more comfortable angle).</span>
              </div>
            )}

            {/* Testing Guide Tip */}
            <div className={`p-2.5 rounded-xl border text-[11px] mb-3 flex items-start space-x-2 ${isLight ? 'bg-amber-50 border-amber-200 text-amber-900' : 'bg-amber-950/20 border-amber-800/40 text-amber-300'
              }`}>
              <span className="shrink-0 text-amber-500 font-bold">💡 Test Tip:</span>
              <span>In Razorpay popup, select <strong>Netbanking</strong> &rarr; choose any bank (e.g. SBI, Canara Bank) &rarr; click <strong>Success</strong> for an instant simulated payment! (Generic cards like 4111 are flagged as international cards by Razorpay).</span>
            </div>

            {/* Bottom Error Display */}
            {errorMessage && (
              <div className="mb-3 p-3 bg-rose-500/10 border border-rose-500/20 rounded-xl flex items-center justify-between text-rose-500 text-xs">
                <div className="flex items-center space-x-2">
                  <AlertTriangle className="w-4 h-4 shrink-0" />
                  <span>{errorMessage}</span>
                </div>
                {(!user || !getToken()) && (
                  <button
                    type="button"
                    onClick={onRequireAuth}
                    className="px-2.5 py-1 bg-rose-600 hover:bg-rose-500 text-white rounded-lg text-[11px] font-semibold shrink-0"
                  >
                    Sign In
                  </button>
                )}
              </div>
            )}

            {/* Bottom Checkout Actions */}
            <div className={`flex flex-col sm:flex-row items-center justify-between gap-4 pt-4 border-t ${isLight ? 'border-slate-200' : 'border-slate-800'
              }`}>
              <div>
                <p className={`text-xs ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
                  {selectedLabels.length > 0 ? (
                    <>
                      Seats: <span className={`font-semibold ${isLight ? 'text-slate-900' : 'text-white'}`}>{selectedLabels.join(', ')}</span>
                    </>
                  ) : (
                    'No seats selected'
                  )}
                </p>
                <p className={`text-lg font-bold ${isLight ? 'text-slate-900' : 'text-white'}`}>
                  ₹{totalAmount} <span className={`text-xs font-normal ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>total</span>
                </p>
              </div>

              <div className="flex flex-wrap items-center gap-2 w-full sm:w-auto justify-end">
                {!user || !getToken() ? (
                  <>
                    {DEMO_EMAIL && DEMO_PASSWORD && (
                      <button
                        type="button"
                        disabled={processingOrder}
                        onClick={handleDemoLogin}
                        className={`px-3.5 py-2.5 text-xs font-semibold rounded-xl border transition flex items-center space-x-1.5 shadow-sm ${isLight
                            ? 'bg-slate-100 hover:bg-slate-200 text-slate-800 border-slate-300'
                            : 'bg-slate-800 hover:bg-slate-700 text-slate-200 border-slate-700'
                          }`}
                        title="Instantly sign in as demo user"
                      >
                        <Sparkles className="w-3.5 h-3.5 text-rose-500" />
                        <span>1-Click Demo Login</span>
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={onRequireAuth}
                      className="px-5 py-2.5 bg-rose-600 hover:bg-rose-500 text-white text-xs font-bold rounded-xl shadow-lg shadow-rose-600/30 transition flex items-center space-x-2"
                    >
                      <LogIn className="w-4 h-4" />
                      <span>Sign In to Hold & Pay</span>
                    </button>
                  </>
                ) : !orderData ? (
                  <button
                    type="button"
                    disabled={selectedLabels.length === 0 || processingOrder}
                    onClick={handleProceedToPayment}
                    className="w-full sm:w-auto px-6 py-2.5 bg-rose-600 hover:bg-rose-500 disabled:opacity-40 text-white text-xs font-bold rounded-xl shadow-lg shadow-rose-600/30 transition flex items-center justify-center space-x-2"
                  >
                    {processingOrder ? (
                      <>
                        <Loader2 className="w-4 h-4 animate-spin" />
                        <span>Holding seats...</span>
                      </>
                    ) : (
                      <>
                        <CreditCard className="w-4 h-4" />
                        <span>Hold Seats & Pay</span>
                      </>
                    )}
                  </button>
                ) : (
                  <div className="flex flex-wrap items-center gap-2 w-full sm:w-auto">
                    <button
                      type="button"
                      disabled={secondsRemaining <= 0 || verifyingPayment}
                      onClick={() => verifyTransaction(orderData.razorpayOrderId, 'pay_mock_' + Date.now(), 'sig_mock_dev')}
                      className="w-full sm:w-auto px-5 py-2.5 bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 text-white text-xs font-bold rounded-xl shadow-lg shadow-emerald-600/30 transition flex items-center justify-center space-x-2 animate-pulse"
                      title="Instant test payment simulation"
                    >
                      {verifyingPayment ? (
                        <>
                          <Loader2 className="w-4 h-4 animate-spin" />
                          <span>Verifying Payment...</span>
                        </>
                      ) : (
                        <>
                          <CheckCircle2 className="w-4 h-4" />
                          <span>⚡ Instant Confirm & Pay (₹{orderData.amount || totalAmount})</span>
                        </>
                      )}
                    </button>
                    <button
                      type="button"
                      disabled={secondsRemaining <= 0 || verifyingPayment}
                      onClick={() => launchRazorpay(orderData)}
                      className={`w-full sm:w-auto px-4 py-2.5 disabled:opacity-40 text-xs font-semibold rounded-xl border transition flex items-center justify-center space-x-1.5 ${isLight
                          ? 'bg-slate-100 hover:bg-slate-200 text-slate-700 border-slate-300'
                          : 'bg-slate-800 hover:bg-slate-700 text-slate-300 border-slate-700'
                        }`}
                    >
                      <ShieldCheck className="w-4 h-4" />
                      <span>Razorpay Modal</span>
                    </button>
                  </div>
                )}
              </div>
            </div>
          </>
        )}
      </div>

      {/* Simulated Razorpay Modal in Dev Mode */}
      {simulatedModalOpen && orderData && (
        <div className="fixed inset-0 z-[120] flex items-center justify-center p-4 bg-black/80 backdrop-blur-sm animate-in fade-in duration-150">
          <div className="relative w-full max-w-sm rounded-3xl shadow-2xl overflow-hidden border border-slate-700 bg-slate-900 text-white">
            {/* Header */}
            <div className="bg-gradient-to-r from-blue-700 via-indigo-700 to-indigo-900 p-5 text-white">
              <div className="flex items-center justify-between">
                <div className="flex items-center space-x-2">
                  <span className="font-extrabold text-base tracking-wide">Razorpay</span>
                  <span className="bg-amber-400 text-slate-950 font-black text-[10px] px-2 py-0.5 rounded-full uppercase tracking-wider">Test Mode</span>
                </div>
                <button
                  type="button"
                  onClick={() => setSimulatedModalOpen(false)}
                  className="text-white/70 hover:text-white p-1 rounded-lg hover:bg-white/10 transition"
                >
                  <X className="w-5 h-5" />
                </button>
              </div>
              <div className="mt-4 flex items-baseline justify-between">
                <div>
                  <p className="text-xs text-blue-200 font-medium">CinePass Cinema</p>
                  <p className="text-[11px] text-blue-300 opacity-80">{movie?.title} ({selectedLabels.join(', ')})</p>
                </div>
                <p className="text-2xl font-bold font-mono">₹{orderData.amount || totalAmount}</p>
              </div>
            </div>

            {/* Body */}
            <div className="p-5 space-y-4 text-xs">
              <div>
                <label className="font-semibold text-slate-300 block mb-2">Select Netbanking Bank:</label>
                <div className="grid grid-cols-2 gap-2">
                  {[
                    { id: 'CNRB', name: 'Canara Bank' },
                    { id: 'SBIN', name: 'State Bank of India' },
                    { id: 'HDFC', name: 'HDFC Bank' },
                    { id: 'ICIC', name: 'ICICI Bank' },
                  ].map((b) => (
                    <button
                      key={b.id}
                      type="button"
                      onClick={() => setSimulatedBank(b.id)}
                      className={`p-2.5 rounded-xl border text-left flex items-center justify-between transition ${simulatedBank === b.id
                          ? 'border-blue-500 bg-blue-500/20 text-white font-semibold'
                          : 'border-slate-800 bg-slate-800/60 text-slate-400 hover:text-slate-200'
                        }`}
                    >
                      <span className="truncate">{b.name}</span>
                      {simulatedBank === b.id && <CheckCircle2 className="w-3.5 h-3.5 text-blue-400 shrink-0 ml-1" />}
                    </button>
                  ))}
                </div>
              </div>

              <div className="p-3 bg-amber-500/10 border border-amber-500/20 rounded-xl text-amber-300 text-[11px] space-y-1">
                <p className="font-bold">💡 How to use real Razorpay cloud modal:</p>
                <p className="opacity-90">Add your live <code>RAZORPAY_KEY_ID</code> and <code>RAZORPAY_KEY_SECRET</code> from your dashboard into <code>BookMyShowBE/.env</code> and <code>frontend/.env</code>.</p>
              </div>

              <div className="pt-2 flex flex-col space-y-2">
                <button
                  type="button"
                  disabled={verifyingPayment}
                  onClick={async () => {
                    setSimulatedModalOpen(false);
                    await verifyTransaction(orderData.razorpayOrderId, 'pay_mock_' + Date.now(), 'sig_mock_dev');
                  }}
                  className="w-full py-3 bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white font-bold rounded-xl shadow-lg shadow-emerald-600/30 transition flex items-center justify-center space-x-2"
                >
                  {verifyingPayment ? (
                    <Loader2 className="w-4 h-4 animate-spin" />
                  ) : (
                    <>
                      <CheckCircle2 className="w-4 h-4" />
                      <span>Simulate Netbanking Success (₹{orderData.amount || totalAmount})</span>
                    </>
                  )}
                </button>
                <button
                  type="button"
                  onClick={() => setSimulatedModalOpen(false)}
                  className="w-full py-2 bg-slate-800 hover:bg-slate-700 text-slate-300 font-semibold rounded-xl text-center transition"
                >
                  Cancel
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

