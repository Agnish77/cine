import React, { useState, useEffect } from 'react';
import Navbar from './components/Navbar';
import CatalogView from './components/CatalogView';
import SeatPickerModal from './components/SeatPickerModal';
import MyBookingsView from './components/MyBookingsView';
import AIChatDrawer from './components/AIChatDrawer';
import AuthModal from './components/AuthModal';
import { getCurrentUser, clearAuth } from './api';

export default function App() {
  const [user, setUser] = useState(null);
  const [currentView, setCurrentView] = useState(() => {
    return localStorage.getItem('cinepass_view') || 'catalog';
  });
  const [selectedCity, setSelectedCity] = useState(() => {
    return localStorage.getItem('cinepass_city') || 'Bangalore';
  });
  const [theme, setTheme] = useState(() => {
    return localStorage.getItem('cinepass_theme') || 'light';
  });
  const [authModalOpen, setAuthModalOpen] = useState(false);

  // Seat Picker Modal State
  const [seatPickerOpen, setSeatPickerOpen] = useState(false);
  const [activeShow, setActiveShow] = useState(null);
  const [activeMovie, setActiveMovie] = useState(null);

  useEffect(() => {
    const savedUser = getCurrentUser();
    if (savedUser) {
      setUser(savedUser);
    }

    const handleAuthCleared = () => {
      setUser(null);
    };
    const handleAuthUpdated = (e) => {
      setUser(e.detail || getCurrentUser());
    };
    window.addEventListener('cinepass:auth-cleared', handleAuthCleared);
    window.addEventListener('cinepass:auth-updated', handleAuthUpdated);
    return () => {
      window.removeEventListener('cinepass:auth-cleared', handleAuthCleared);
      window.removeEventListener('cinepass:auth-updated', handleAuthUpdated);
    };
  }, []);

  useEffect(() => {
    if (theme === 'light') {
      document.documentElement.classList.remove('dark');
      document.documentElement.classList.add('light');
    } else {
      document.documentElement.classList.remove('light');
      document.documentElement.classList.add('dark');
    }
  }, [theme]);

  const handleSetCurrentView = (view) => {
    setCurrentView(view);
    localStorage.setItem('cinepass_view', view);
  };

  const handleSetSelectedCity = (city) => {
    setSelectedCity(city);
    localStorage.setItem('cinepass_city', city);
  };

  const toggleTheme = () => {
    const nextTheme = theme === 'dark' ? 'light' : 'dark';
    setTheme(nextTheme);
    localStorage.setItem('cinepass_theme', nextTheme);
  };

  const handleLogout = () => {
    clearAuth();
    setUser(null);
    handleSetCurrentView('catalog');
  };

  const handleSelectShow = (show, movie) => {
    setActiveShow(show);
    setActiveMovie(movie);
    setSeatPickerOpen(true);
  };

  const handleBookingSuccess = (bookingResponse) => {
    // Navigate to bookings view so the user can inspect their new ticket
    handleSetCurrentView('bookings');
  };

  return (
    <div className={`min-h-screen flex flex-col overflow-x-hidden font-sans selection:bg-rose-500 selection:text-white transition-colors duration-200 ${
      theme === 'light' ? 'bg-slate-100 text-slate-900' : 'bg-slate-950 text-slate-100'
    }`}>
      {/* Top Navigation */}
      <Navbar
        user={user}
        onOpenAuth={() => setAuthModalOpen(true)}
        onLogout={handleLogout}
        currentView={currentView}
        setCurrentView={handleSetCurrentView}
        selectedCity={selectedCity}
        setSelectedCity={handleSetSelectedCity}
        theme={theme}
        onToggleTheme={toggleTheme}
      />

      {/* Main Content Area */}
      <main className="flex-1 pb-16">
        {currentView === 'catalog' && (
          <CatalogView
            selectedCity={selectedCity}
            onSelectShow={handleSelectShow}
            theme={theme}
          />
        )}

        {currentView === 'bookings' && (
          <MyBookingsView
            selectedCity={selectedCity}
            onRequireAuth={() => setAuthModalOpen(true)}
            theme={theme}
          />
        )}
      </main>

      {/* Footer */}
      <footer className={`border-t py-8 text-center text-xs transition-colors duration-200 ${
        theme === 'light' ? 'border-slate-200 bg-white text-slate-600' : 'border-slate-900 bg-slate-950 text-slate-500'
      }`}>
        <p>© 2026 CinePass Cinema Booking Engine. All rights reserved.</p>
        <p className={`mt-1 text-[11px] ${theme === 'light' ? 'text-slate-500' : 'text-slate-600'}`}>
          Integrated with Spring Boot 3.3.4 • Razorpay Test Gateway • Spring AI Gemini Concierge
        </p>
      </footer>

      {/* Modals & Drawers */}
      <SeatPickerModal
        isOpen={seatPickerOpen}
        onClose={() => setSeatPickerOpen(false)}
        show={activeShow}
        movie={activeMovie}
        user={user}
        onRequireAuth={() => setAuthModalOpen(true)}
        onBookingSuccess={handleBookingSuccess}
        theme={theme}
      />

      <AuthModal
        isOpen={authModalOpen}
        onClose={() => setAuthModalOpen(false)}
        onSuccess={(u) => setUser(u)}
        theme={theme}
      />

      {/* Global AI Assistant Floating Widget */}
      <AIChatDrawer
        user={user}
        onRequireAuth={() => setAuthModalOpen(true)}
        theme={theme}
      />
    </div>
  );
}
