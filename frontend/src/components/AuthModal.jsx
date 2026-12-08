import React, { useState } from 'react';
import { X, Lock, Mail, User, Phone, AlertCircle, Loader2, Sparkles, CheckCircle2 } from 'lucide-react';
import { api, setAuth } from '../api';

const DEMO_EMAIL = import.meta.env.VITE_DEMO_EMAIL;
const DEMO_PASSWORD = import.meta.env.VITE_DEMO_PASSWORD;

export default function AuthModal({ isOpen, onClose, onSuccess, theme = 'light' }) {
  const isLight = theme === 'light';
  const [isRegister, setIsRegister] = useState(false);
  const [formData, setFormData] = useState({
    name: '',
    email: '',
    password: '',
    phone: ''
  });
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  if (!isOpen) return null;

  const handleChange = (e) => {
    setFormData((prev) => ({ ...prev, [e.target.name]: e.target.value }));
    setError('');
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setLoading(true);

    try {
      if (isRegister) {
        if (!formData.name.trim() || !formData.email.trim() || !formData.password || !formData.phone.trim()) {
          throw new Error('Please fill in all required fields.');
        }
        if (formData.password.length < 8) {
          throw new Error('Password must be at least 8 characters long.');
        }
        if (!/^\d{10}$/.test(formData.phone.trim())) {
          throw new Error('Phone number must be exactly 10 digits.');
        }
        const res = await api.register(formData.name.trim(), formData.email.trim(), formData.password, formData.phone.trim());
        const token = res.token || res.accessToken || res;
        const userObj = { email: formData.email.trim(), name: res.name || formData.name.trim() };
        setAuth(token, userObj);
        onSuccess(userObj);
      } else {
        if (!formData.email.trim() || !formData.password) {
          throw new Error('Please enter your email and password.');
        }
        const res = await api.login(formData.email.trim(), formData.password);
        const token = res.token || res.accessToken || res;
        const userObj = { email: formData.email.trim(), name: res.name || formData.email.split('@')[0] };
        setAuth(token, userObj);
        onSuccess(userObj);
      }
      onClose();
    } catch (err) {
      setError(err.message || 'Authentication failed. Please check your credentials.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="fixed inset-0 z-[100] flex items-center justify-center p-3 sm:p-4 bg-black/70 backdrop-blur-sm animate-in fade-in duration-200">
      <div className={`relative w-full max-w-md max-h-[90vh] overflow-y-auto border rounded-3xl shadow-2xl p-5 sm:p-8 transition-colors ${
        isLight ? 'bg-white border-slate-200 text-slate-900 shadow-slate-300/40' : 'bg-slate-900 border-slate-800 text-white shadow-black/80'
      }`}>
        {/* Close Button */}
        <button
          onClick={onClose}
          className={`absolute top-5 right-5 p-1 rounded-lg transition ${
            isLight ? 'text-slate-400 hover:text-slate-900 hover:bg-slate-100' : 'text-slate-400 hover:text-white hover:bg-slate-800'
          }`}
        >
          <X className="w-5 h-5" />
        </button>

        {/* Header Tabs */}
        <div className={`flex border-b mb-6 ${isLight ? 'border-slate-200' : 'border-slate-800'}`}>
          <button
            onClick={() => { setIsRegister(false); setError(''); }}
            className={`pb-3 text-sm font-semibold flex-1 text-center transition border-b-2 ${
              !isRegister
                ? 'border-rose-500 text-rose-500'
                : isLight ? 'border-transparent text-slate-500 hover:text-slate-900' : 'border-transparent text-slate-400 hover:text-slate-200'
            }`}
          >
            Sign In
          </button>
          <button
            onClick={() => { setIsRegister(true); setError(''); }}
            className={`pb-3 text-sm font-semibold flex-1 text-center transition border-b-2 ${
              isRegister
                ? 'border-rose-500 text-rose-500'
                : isLight ? 'border-transparent text-slate-500 hover:text-slate-900' : 'border-transparent text-slate-400 hover:text-slate-200'
            }`}
          >
            Create Account
          </button>
        </div>

        {/* Error Alert */}
        {error && (
          <div className="mb-4 p-3 bg-rose-500/10 border border-rose-500/20 rounded-xl flex items-start space-x-2 text-rose-500 text-xs">
            <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
            <span>{error}</span>
          </div>
        )}

        <form onSubmit={handleSubmit} className="space-y-4">
          {isRegister && (
            <div>
              <label className={`block text-xs font-semibold mb-1 ${isLight ? 'text-slate-700' : 'text-slate-300'}`}>
                Full Name
              </label>
              <div className="relative">
                <User className="absolute left-3 top-2.5 w-4 h-4 text-slate-400" />
                <input
                  type="text"
                  name="name"
                  placeholder="Alex Morgan"
                  required
                  value={formData.name}
                  onChange={handleChange}
                  className={`w-full rounded-xl pl-9 pr-3 py-2 text-sm transition outline-none border ${
                    isLight
                      ? 'bg-slate-50 border-slate-300 text-slate-900 placeholder-slate-400 focus:border-rose-500'
                      : 'bg-slate-800/80 border-slate-700 text-white placeholder-slate-500 focus:border-rose-500'
                  }`}
                />
              </div>
            </div>
          )}

          <div>
            <label className={`block text-xs font-semibold mb-1 ${isLight ? 'text-slate-700' : 'text-slate-300'}`}>
              Email Address
            </label>
            <div className="relative">
              <Mail className="absolute left-3 top-2.5 w-4 h-4 text-slate-400" />
              <input
                type="email"
                name="email"
                placeholder="you@example.com"
                required
                value={formData.email}
                onChange={handleChange}
                className={`w-full rounded-xl pl-9 pr-3 py-2 text-sm transition outline-none border ${
                  isLight
                    ? 'bg-slate-50 border-slate-300 text-slate-900 placeholder-slate-400 focus:border-rose-500'
                    : 'bg-slate-800/80 border-slate-700 text-white placeholder-slate-500 focus:border-rose-500'
                }`}
              />
            </div>
          </div>

          <div>
            <label className={`block text-xs font-semibold mb-1 ${isLight ? 'text-slate-700' : 'text-slate-300'}`}>
              Password {isRegister && <span className="text-slate-400 font-normal">(min 8 characters)</span>}
            </label>
            <div className="relative">
              <Lock className="absolute left-3 top-2.5 w-4 h-4 text-slate-400" />
              <input
                type="password"
                name="password"
                placeholder="••••••••"
                required
                minLength={8}
                value={formData.password}
                onChange={handleChange}
                className={`w-full rounded-xl pl-9 pr-3 py-2 text-sm transition outline-none border ${
                  isLight
                    ? 'bg-slate-50 border-slate-300 text-slate-900 placeholder-slate-400 focus:border-rose-500'
                    : 'bg-slate-800/80 border-slate-700 text-white placeholder-slate-500 focus:border-rose-500'
                }`}
              />
            </div>
          </div>

          {isRegister && (
            <div>
              <label className={`block text-xs font-semibold mb-1 ${isLight ? 'text-slate-700' : 'text-slate-300'}`}>
                Phone Number <span className="text-slate-400 font-normal">(10 digits)</span>
              </label>
              <div className="relative">
                <Phone className="absolute left-3 top-2.5 w-4 h-4 text-slate-400" />
                <input
                  type="tel"
                  name="phone"
                  placeholder="9876543210"
                  required
                  maxLength={10}
                  value={formData.phone}
                  onChange={handleChange}
                  className={`w-full rounded-xl pl-9 pr-3 py-2 text-sm transition outline-none border ${
                    isLight
                      ? 'bg-slate-50 border-slate-300 text-slate-900 placeholder-slate-400 focus:border-rose-500'
                      : 'bg-slate-800/80 border-slate-700 text-white placeholder-slate-500 focus:border-rose-500'
                  }`}
                />
              </div>
            </div>
          )}

          {!isRegister && DEMO_EMAIL && DEMO_PASSWORD && (
            <button
              type="button"
              onClick={() => {
                setFormData((prev) => ({ ...prev, email: DEMO_EMAIL, password: DEMO_PASSWORD }));
                setError('');
              }}
              className={`w-full py-2 px-3 rounded-xl border text-xs font-medium flex items-center justify-center space-x-1.5 transition ${
                isLight
                  ? 'bg-slate-50 border-slate-300 text-slate-700 hover:border-rose-400 hover:text-rose-600'
                  : 'bg-slate-800/70 border-slate-700 text-slate-300 hover:border-rose-500 hover:text-white'
              }`}
            >
              <Sparkles className="w-3.5 h-3.5 text-rose-500" />
              <span>Use demo account</span>
            </button>
          )}

          <button
            type="submit"
            disabled={loading}
            className="w-full mt-2 bg-rose-600 hover:bg-rose-500 disabled:opacity-50 text-white font-semibold py-2.5 rounded-xl shadow-lg shadow-rose-600/30 flex items-center justify-center space-x-2 transition"
          >
            {loading ? (
              <>
                <Loader2 className="w-4 h-4 animate-spin" />
                <span>Processing...</span>
              </>
            ) : (
              <span>{isRegister ? 'Sign Up' : 'Sign In'}</span>
            )}
          </button>
        </form>

        <p className={`mt-4 text-center text-xs ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
          {isRegister ? 'Already have an account? ' : "Don't have an account? "}
          <button
            onClick={() => { setIsRegister(!isRegister); setError(''); }}
            className="text-rose-500 hover:underline font-semibold"
          >
            {isRegister ? 'Sign in' : 'Register now'}
          </button>
        </p>
      </div>
    </div>
  );
}
