import React, { useState } from 'react';
import { Film, User, LogOut, Ticket, Sparkles, MapPin, Sun, Moon, ChevronDown, CheckCircle2 } from 'lucide-react';

export default function Navbar({
  user,
  onOpenAuth,
  onLogout,
  currentView,
  setCurrentView,
  selectedCity,
  setSelectedCity,
  theme = 'light',
  onToggleTheme,
  cities = ['Bangalore', 'Mumbai', 'Delhi', 'Hyderabad', 'Pune', 'Kolkata', 'Chennai']
}) {
  const isLight = theme === 'light';
  const [profileMenuOpen, setProfileMenuOpen] = useState(false);

  const initial = (user?.name || user?.email || 'U').charAt(0).toUpperCase();

  return (
    <header className={`sticky top-0 z-40 backdrop-blur-md border-b transition-colors duration-200 ${
      isLight ? 'bg-white/90 border-slate-200 text-slate-900 shadow-sm' : 'bg-slate-900/90 border-slate-800 text-slate-100'
    }`}>
      <div className="max-w-7xl mx-auto px-2.5 sm:px-6 lg:px-8 h-16 flex items-center justify-between gap-1.5">
        {/* Brand & City */}
        <div className="flex items-center gap-1.5 sm:gap-5 min-w-0">
          <button
            onClick={() => setCurrentView('catalog')}
            className="flex items-center space-x-1.5 sm:space-x-2 text-rose-500 font-bold text-base sm:text-xl tracking-tight hover:opacity-90 transition shrink-0"
          >
            <div className="p-1 sm:p-1.5 bg-rose-500/10 rounded-lg text-rose-500 border border-rose-500/20">
              <Film className="w-4 h-4 sm:w-5 sm:h-5" />
            </div>
            <span>Cine<span className={isLight ? 'text-slate-900' : 'text-white'}>Pass</span></span>
          </button>

          {/* City Selector */}
          <div className={`flex items-center space-x-1 text-[11px] sm:text-xs px-2 sm:px-3 py-1 sm:py-1.5 rounded-full border transition min-w-0 max-w-[105px] sm:max-w-none ${
            isLight
              ? 'bg-slate-100 text-slate-700 border-slate-300'
              : 'bg-slate-800/80 text-slate-200 border-slate-700'
          }`}>
            <MapPin className="w-3 h-3 sm:w-3.5 sm:h-3.5 text-rose-500 shrink-0" />
            <select
              value={selectedCity}
              onChange={(e) => setSelectedCity(e.target.value)}
              className="bg-transparent outline-none cursor-pointer text-[11px] sm:text-xs font-medium truncate min-w-0"
            >
              {cities.map((city) => (
                <option key={city} value={city} className={isLight ? 'bg-white text-slate-800' : 'bg-slate-900 text-white'}>
                  {city}
                </option>
              ))}
            </select>
          </div>
        </div>

        {/* Navigation tabs & Actions */}
        <nav className="flex items-center gap-1 sm:gap-2.5 shrink-0">
          <button
            onClick={() => setCurrentView('catalog')}
            title="Movies & Shows"
            className={`flex items-center space-x-1.5 px-2 sm:px-3 py-1.5 rounded-lg text-xs sm:text-sm font-medium whitespace-nowrap transition ${
              currentView === 'catalog'
                ? 'bg-rose-500 text-white shadow-sm shadow-rose-500/20'
                : isLight
                  ? 'text-slate-600 hover:text-slate-900 hover:bg-slate-100'
                  : 'text-slate-300 hover:text-white hover:bg-slate-800'
            }`}
          >
            <Film className="w-4 h-4 sm:hidden" />
            <span className="hidden sm:inline">Movies & Shows</span>
          </button>

          {user && (
            <button
              onClick={() => setCurrentView('bookings')}
              title="My Bookings"
              className={`flex items-center space-x-1.5 px-2 sm:px-3 py-1.5 rounded-lg text-xs sm:text-sm font-medium whitespace-nowrap transition ${
                currentView === 'bookings'
                  ? 'bg-rose-500 text-white shadow-sm shadow-rose-500/20'
                  : isLight
                    ? 'text-slate-600 hover:text-slate-900 hover:bg-slate-100'
                    : 'text-slate-300 hover:text-white hover:bg-slate-800'
              }`}
            >
              <Ticket className="w-4 h-4" />
              <span className="hidden sm:inline">My Bookings</span>
            </button>
          )}

          {/* Theme Toggle Button */}
          <button
            onClick={onToggleTheme}
            title={isLight ? 'Switch to Dark Mode' : 'Switch to Light Mode'}
            className={`p-1.5 sm:p-2 rounded-lg border transition shrink-0 ${
              isLight
                ? 'bg-slate-100 text-slate-700 border-slate-300 hover:bg-slate-200'
                : 'bg-slate-800/80 text-slate-300 border-slate-700 hover:bg-slate-700 hover:text-white'
            }`}
          >
            {isLight ? <Moon className="w-4 h-4 text-slate-700" /> : <Sun className="w-4 h-4 text-amber-400" />}
          </button>

          {/* Auth State with Avatar Bubble */}
          {user ? (
            <div className={`relative flex items-center pl-1.5 sm:pl-3 border-l shrink-0 ${isLight ? 'border-slate-200' : 'border-slate-800'}`}>
              <button
                onClick={() => setProfileMenuOpen(!profileMenuOpen)}
                className={`flex items-center space-x-1.5 sm:space-x-2 py-0.5 sm:py-1 px-1 sm:px-1.5 rounded-full border transition ${
                  isLight
                    ? 'bg-slate-50 border-slate-200 hover:bg-slate-100 hover:border-slate-300 shadow-sm'
                    : 'bg-slate-850/80 border-slate-700 hover:bg-slate-800'
                }`}
                title="Account Menu"
              >
                {/* Avatar Bubble */}
                <div className="w-7 h-7 sm:w-8 sm:h-8 rounded-full bg-gradient-to-tr from-rose-500 via-rose-600 to-amber-500 text-white font-bold text-xs shadow-md flex items-center justify-center ring-2 ring-rose-500/20 uppercase shrink-0">
                  {initial}
                </div>
                <div className="hidden md:flex flex-col text-left pr-1">
                  <span className={`text-xs font-semibold leading-none ${isLight ? 'text-slate-900' : 'text-slate-200'}`}>
                    {user.name || user.email.split('@')[0]}
                  </span>
                  <span className={`text-[10px] leading-tight mt-0.5 ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
                    {user.email}
                  </span>
                </div>
                <ChevronDown className="w-3.5 h-3.5 text-slate-400 pr-0.5" />
              </button>

              {/* Account Dropdown Menu */}
              {profileMenuOpen && (
                <>
                  <div
                    className="fixed inset-0 z-30"
                    onClick={() => setProfileMenuOpen(false)}
                  />
                  <div className={`absolute right-0 top-12 z-40 w-60 rounded-2xl border p-2.5 shadow-2xl transition-all animate-in fade-in zoom-in-95 duration-150 ${
                    isLight ? 'bg-white border-slate-200 text-slate-900 shadow-slate-200/50' : 'bg-slate-900 border-slate-800 text-slate-100 shadow-black/80'
                  }`}>
                    {/* User Info Header */}
                    <div className="p-3 border-b border-slate-100 dark:border-slate-800 flex items-center space-x-3">
                      <div className="w-10 h-10 rounded-full bg-gradient-to-tr from-rose-500 to-amber-500 text-white font-bold text-sm shadow-md flex items-center justify-center ring-2 ring-rose-500/20 uppercase shrink-0">
                        {initial}
                      </div>
                      <div className="min-w-0 flex-1">
                        <p className="text-xs font-bold truncate">{user.name || 'CinePass User'}</p>
                        <p className="text-[11px] text-slate-400 truncate">{user.email}</p>
                        <div className="mt-1 flex items-center space-x-1 text-[10px] text-emerald-500 font-medium">
                          <CheckCircle2 className="w-3 h-3" />
                          <span>Signed In</span>
                        </div>
                      </div>
                    </div>

                    {/* Navigation Items */}
                    <div className="py-1.5 space-y-0.5">
                      <button
                        onClick={() => {
                          setCurrentView('bookings');
                          setProfileMenuOpen(false);
                        }}
                        className={`w-full text-left px-3 py-2 text-xs rounded-xl flex items-center space-x-2 transition ${
                          isLight ? 'hover:bg-slate-100 text-slate-700' : 'hover:bg-slate-800 text-slate-200'
                        }`}
                      >
                        <Ticket className="w-3.5 h-3.5 text-rose-500" />
                        <span>My Bookings</span>
                      </button>
                    </div>

                    {/* Sign Out Action */}
                    <div className="pt-1.5 border-t border-slate-100 dark:border-slate-800">
                      <button
                        onClick={() => {
                          setProfileMenuOpen(false);
                          onLogout();
                        }}
                        className="w-full text-left px-3 py-2 text-xs rounded-xl flex items-center space-x-2 text-rose-600 hover:bg-rose-50 dark:hover:bg-rose-950/40 transition font-semibold"
                      >
                        <LogOut className="w-3.5 h-3.5" />
                        <span>Sign Out</span>
                      </button>
                    </div>
                  </div>
                </>
              )}
            </div>
          ) : (
            <button
              onClick={onOpenAuth}
              className="flex items-center space-x-1 sm:space-x-1.5 bg-rose-600 hover:bg-rose-500 text-white text-xs sm:text-sm font-medium px-2.5 sm:px-4 py-1.5 rounded-lg shadow-sm shadow-rose-600/30 whitespace-nowrap shrink-0 transition"
            >
              <User className="w-3.5 h-3.5 sm:w-4 sm:h-4" />
              <span>Sign In</span>
            </button>
          )}
        </nav>
      </div>
    </header>
  );
}
