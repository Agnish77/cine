import React, { useState, useEffect } from 'react';
import { Search, Film, Calendar, Clock, MapPin, Tag, AlertCircle, Loader2 } from 'lucide-react';
import { api } from '../api';

const MOVIE_POSTERS = {
  'Inception': 'https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=500&auto=format&fit=crop&q=80',
  'Interstellar': 'https://images.unsplash.com/photo-1451187580459-43490279c0fa?w=500&auto=format&fit=crop&q=80',
  'The Dark Knight': 'https://images.unsplash.com/photo-1509198397868-475647b2a1e5?w=500&auto=format&fit=crop&q=80',
  'Avatar: The Way of Water': 'https://images.unsplash.com/photo-1518709268805-4e9042af9f23?w=500&auto=format&fit=crop&q=80',
  'Default': 'https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?w=500&auto=format&fit=crop&q=80'
};

const getMoviePoster = (movie) => {
  if (movie?.posterUrl && movie.posterUrl.trim().length > 0) {
    return movie.posterUrl;
  }
  if (movie?.title && MOVIE_POSTERS[movie.title]) {
    return MOVIE_POSTERS[movie.title];
  }
  return MOVIE_POSTERS['Default'];
};

export default function CatalogView({ selectedCity, onSelectShow, theme = 'light' }) {
  const isLight = theme === 'light';
  const [movies, setMovies] = useState([]);
  const [theatres, setTheatres] = useState([]);
  const [selectedMovie, setSelectedMovie] = useState(null);
  const [shows, setShows] = useState([]);
  const [searchQuery, setSearchQuery] = useState('');
  const [selectedGenre, setSelectedGenre] = useState('ALL');
  const [selectedDate, setSelectedDate] = useState(new Date().toISOString().split('T')[0]);
  const [loading, setLoading] = useState(true);
  const [slowLoad, setSlowLoad] = useState(false);
  const [showsLoading, setShowsLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (!loading) {
      setSlowLoad(false);
      return undefined;
    }
    const timer = setTimeout(() => setSlowLoad(true), 5000);
    return () => clearTimeout(timer);
  }, [loading]);

  // Fetch movies and theatres when city changes
  useEffect(() => {
    let mounted = true;
    async function loadCatalog() {
      try {
        setLoading(true);
        setError('');
        const [moviesData, theatresData] = await Promise.all([
          api.getMovies().catch(() => []),
          api.getTheatres(selectedCity).catch(() => [])
        ]);
        if (mounted) {
          setMovies(moviesData || []);
          setTheatres(theatresData || []);
          if (moviesData && moviesData.length > 0 && !selectedMovie) {
            setSelectedMovie(moviesData[0]);
          }
        }
      } catch (err) {
        if (mounted) setError('Failed to load movie catalog. Please check backend connection.');
      } finally {
        if (mounted) setLoading(false);
      }
    }
    loadCatalog();
    return () => { mounted = false; };
  }, [selectedCity]);

  // Fetch shows when selected movie or city changes
  useEffect(() => {
    if (!selectedMovie) return;
    let mounted = true;
    async function loadShows() {
      try {
        setShowsLoading(true);
        const data = await api.getShowsByMovie(selectedMovie.id, selectedCity, selectedDate);
        if (mounted) {
          // Filter shows by theatre city if theatre is provided
          const cityFiltered = (data || []).filter((s) => {
            if (!s.theatre) return true;
            return !selectedCity || s.theatre.city?.toLowerCase() === selectedCity.toLowerCase();
          });
          setShows(cityFiltered);
        }
      } catch {
        if (mounted) setShows([]);
      } finally {
        if (mounted) setShowsLoading(false);
      }
    }
    loadShows();
    return () => { mounted = false; };
  }, [selectedMovie, selectedCity, selectedDate]);

  const genres = ['ALL', ...new Set(movies.map((m) => m.genre).filter(Boolean))];

  const filteredMovies = movies.filter((m) => {
    const matchesSearch =
      m.title?.toLowerCase().includes(searchQuery.toLowerCase()) ||
      m.genre?.toLowerCase().includes(searchQuery.toLowerCase()) ||
      m.language?.toLowerCase().includes(searchQuery.toLowerCase());
    const matchesGenre = selectedGenre === 'ALL' || m.genre?.toLowerCase() === selectedGenre.toLowerCase();
    return matchesSearch && matchesGenre;
  });

  // Generate 4 consecutive local dates for the date picker
  const dates = Array.from({ length: 4 }).map((_, idx) => {
    const d = new Date();
    d.setDate(d.getDate() + idx);
    const yyyy = d.getFullYear();
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    const iso = `${yyyy}-${mm}-${dd}`;
    const label = idx === 0 ? 'Today' : idx === 1 ? 'Tomorrow' : d.toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' });
    return { iso, label };
  });

  // When movie or city changes, auto-select the first date that has shows if today/current has none
  useEffect(() => {
    if (!selectedMovie) return;
    let mounted = true;
    async function pickFirstAvailableDate() {
      const candidateDates = dates.map((d) => d.iso);
      for (const iso of candidateDates) {
        try {
          const data = await api.getShowsByMovie(selectedMovie.id, selectedCity, iso);
          const cityFiltered = (data || []).filter((s) => !s.theatre || !selectedCity || s.theatre.city?.toLowerCase() === selectedCity.toLowerCase());
          if (cityFiltered.length > 0) {
            if (mounted) setSelectedDate(iso);
            return;
          }
        } catch {
          // continue checking next date
        }
      }
    }
    pickFirstAvailableDate();
    return () => { mounted = false; };
  }, [selectedMovie?.id, selectedCity]);

  return (
    <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-8">
      {/* Banner & Search bar */}
      <div className="mb-8 flex flex-col md:flex-row md:items-center md:justify-between gap-4">
        <div>
          <h1 className={`text-2xl sm:text-3xl font-extrabold tracking-tight ${
            isLight ? 'text-slate-900' : 'text-white'
          }`}>
            Now Showing in <span className="text-rose-500">{selectedCity}</span>
          </h1>
          <p className={`text-xs sm:text-sm mt-1 ${isLight ? 'text-slate-600' : 'text-slate-400'}`}>
            Browse trending blockbusters, check live seat availability, and book instantly.
          </p>
        </div>

        {/* Search Input */}
        <div className="relative w-full md:w-80">
          <Search className="absolute left-3 top-3 w-4 h-4 text-slate-400" />
          <input
            type="text"
            placeholder="Search movie, genre, language..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            className={`w-full rounded-xl pl-9 pr-4 py-2.5 text-sm transition outline-none border ${
              isLight
                ? 'bg-white border-slate-300 text-slate-900 placeholder-slate-400 focus:border-rose-500 shadow-sm'
                : 'bg-slate-900 border-slate-800 text-white placeholder-slate-500 focus:border-rose-500'
            }`}
          />
        </div>
      </div>

      {/* Genre Filter Chips */}
      <div className="flex items-center space-x-2 overflow-x-auto pb-4 mb-6 no-scrollbar">
        {genres.map((genre) => (
          <button
            key={genre}
            onClick={() => setSelectedGenre(genre)}
            className={`px-3 py-1.5 rounded-full text-xs font-medium whitespace-nowrap transition ${
              selectedGenre === genre
                ? 'bg-rose-600 text-white shadow-sm shadow-rose-600/30'
                : isLight
                  ? 'bg-white text-slate-700 hover:bg-slate-100 border border-slate-300 shadow-sm'
                  : 'bg-slate-900 text-slate-300 hover:bg-slate-800 border border-slate-800'
            }`}
          >
            {genre}
          </button>
        ))}
      </div>

      {error && (
        <div className="p-4 mb-6 bg-rose-500/10 border border-rose-500/20 rounded-xl text-rose-500 text-sm flex items-center space-x-2">
          <AlertCircle className="w-5 h-5 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {loading ? (
        <div className="py-24 flex flex-col items-center justify-center space-y-3 text-slate-400 text-center px-4">
          <Loader2 className="w-8 h-8 animate-spin text-rose-500" />
          <p className="text-sm">Fetching movies and showtimes...</p>
          {slowLoad && (
            <p className="text-xs text-amber-500 font-medium">
              Waking up the server, this can take up to a minute on first load
            </p>
          )}
        </div>
      ) : filteredMovies.length === 0 ? (
        <div className={`py-20 text-center rounded-2xl border ${
          isLight ? 'bg-white border-slate-200 shadow-sm' : 'bg-slate-900/50 border-slate-800'
        }`}>
          <Film className="w-12 h-12 text-slate-400 mx-auto mb-3" />
          <h3 className={`text-base font-semibold ${isLight ? 'text-slate-800' : 'text-slate-300'}`}>No movies found</h3>
          <p className={`text-xs mt-1 ${isLight ? 'text-slate-500' : 'text-slate-500'}`}>Try adjusting your search or city filter.</p>
        </div>
      ) : (
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8">
          {/* Movie Cards Carousel/Grid (Left 5 Cols) */}
          <div className="lg:col-span-5 space-y-4">
            <h2 className={`text-xs font-bold uppercase tracking-wider mb-2 ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
              Select Movie
            </h2>
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-1 gap-3 max-h-[640px] overflow-y-auto pr-1">
              {filteredMovies.map((movie) => {
                const isSelected = selectedMovie?.id === movie.id;
                const poster = getMoviePoster(movie);

                return (
                  <div
                    key={movie.id}
                    onClick={() => setSelectedMovie(movie)}
                    className={`cursor-pointer p-3 sm:p-4 rounded-2xl border transition-all flex items-start space-x-4 ${
                      isSelected
                        ? isLight
                          ? 'bg-rose-50/80 border-rose-500 shadow-sm ring-1 ring-rose-500/20'
                          : 'bg-slate-800 border-rose-500/80 shadow-lg shadow-rose-500/10'
                        : isLight
                          ? 'bg-white hover:bg-slate-50 border-slate-200 shadow-sm hover:border-slate-300'
                          : 'bg-slate-900/80 hover:bg-slate-850 border-slate-800 hover:border-slate-700'
                    }`}
                  >
                    {/* Movie Thumbnail Poster */}
                    <div className="w-16 h-24 rounded-xl overflow-hidden shrink-0 border border-slate-200/80 dark:border-slate-800 bg-slate-100 dark:bg-slate-800 shadow-sm relative group">
                      <img
                        src={poster}
                        alt={movie.title}
                        className="w-full h-full object-cover group-hover:scale-105 transition-transform duration-300"
                        onError={(e) => {
                          e.currentTarget.onerror = null;
                          e.currentTarget.src = MOVIE_POSTERS['Default'];
                        }}
                      />
                    </div>

                    <div className="flex-1 min-w-0">
                      <div className="flex items-center justify-between">
                        <h3 className={`text-sm font-bold truncate ${isLight ? 'text-slate-900' : 'text-white'}`}>
                          {movie.title}
                        </h3>
                        {isSelected && (
                          <span className="text-[10px] bg-rose-500/20 text-rose-500 px-2 py-0.5 rounded font-medium border border-rose-500/30">
                            Active
                          </span>
                        )}
                      </div>
                      <div className={`mt-1 flex items-center space-x-2 text-xs ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
                        <span className={`px-2 py-0.5 rounded text-[11px] border font-medium ${
                          isLight ? 'bg-slate-100 text-slate-700 border-slate-200' : 'bg-slate-800 text-slate-300 border-slate-700'
                        }`}>
                          {movie.certificate || 'U/A'}
                        </span>
                        <span>•</span>
                        <span>{movie.language || 'English'}</span>
                        <span>•</span>
                        <span>{movie.durationMinutes || movie.durationMins || 150}m</span>
                      </div>
                      <div className="mt-2 flex items-center text-xs text-rose-500 font-medium">
                        <Tag className="w-3 h-3 mr-1" />
                        <span>{movie.genre || 'Action / Drama'}</span>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          </div>

          {/* Showtimes & Theatres (Right 7 Cols) */}
          <div className={`lg:col-span-7 rounded-2xl p-6 border ${
            isLight ? 'bg-white border-slate-200 shadow-sm' : 'bg-slate-900/80 border-slate-800'
          }`}>
            {selectedMovie && (
              <div>
                {/* Header with Movie Thumbnail and Meta */}
                <div className={`border-b pb-5 mb-6 ${isLight ? 'border-slate-200' : 'border-slate-800'}`}>
                  <div className="flex items-start space-x-4 mb-4">
                    <div className="w-16 h-24 sm:w-20 sm:h-28 rounded-xl overflow-hidden shrink-0 border border-slate-200 dark:border-slate-800 shadow-md bg-slate-100 dark:bg-slate-800">
                      <img
                        src={getMoviePoster(selectedMovie)}
                        alt={selectedMovie.title}
                        className="w-full h-full object-cover"
                        onError={(e) => {
                          e.currentTarget.onerror = null;
                          e.currentTarget.src = MOVIE_POSTERS['Default'];
                        }}
                      />
                    </div>
                    <div className="flex-1 min-w-0">
                      <div className="flex items-center justify-between">
                        <div>
                          <span className="text-xs font-semibold text-rose-500 uppercase tracking-wider">Showtimes for</span>
                          <h2 className={`text-xl sm:text-2xl font-bold mt-0.5 ${isLight ? 'text-slate-900' : 'text-white'}`}>
                            {selectedMovie.title}
                          </h2>
                        </div>
                        <div className={`flex items-center space-x-1.5 text-xs ${isLight ? 'text-slate-600' : 'text-slate-400'}`}>
                          <MapPin className="w-3.5 h-3.5 text-rose-500" />
                          <span className="font-medium">{selectedCity}</span>
                        </div>
                      </div>
                      {selectedMovie.description && (
                        <p className={`text-xs mt-2 line-clamp-2 ${isLight ? 'text-slate-600' : 'text-slate-400'}`}>
                          {selectedMovie.description}
                        </p>
                      )}
                      <div className="mt-2.5 flex items-center space-x-2 text-xs">
                        <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-rose-500/10 text-rose-500 border border-rose-500/20">
                          {selectedMovie.certificate || 'U/A'}
                        </span>
                        <span className={isLight ? 'text-slate-500' : 'text-slate-400'}>
                          {selectedMovie.genre} • {selectedMovie.durationMinutes || selectedMovie.durationMins || 150}m • {selectedMovie.language || 'English'}
                        </span>
                      </div>
                    </div>
                  </div>

                  {/* Date Selector */}
                  <div className="mt-4 flex items-center space-x-2 overflow-x-auto pb-1">
                    {dates.map((d) => (
                      <button
                        key={d.iso}
                        onClick={() => setSelectedDate(d.iso)}
                        className={`px-3 py-1.5 rounded-lg text-xs font-medium transition ${
                          selectedDate === d.iso
                            ? 'bg-rose-600 text-white shadow-sm'
                            : isLight
                              ? 'bg-slate-100 text-slate-600 hover:text-slate-900 hover:bg-slate-200'
                              : 'bg-slate-800 text-slate-400 hover:text-white'
                        }`}
                      >
                        {d.label}
                      </button>
                    ))}
                  </div>
                </div>

                {/* Showtimes List */}
                {(() => {
                  const visibleShows = shows.filter((show) => {
                    const rawStart = show.startAt || show.startsAt;
                    return !rawStart || new Date(rawStart).getTime() > Date.now();
                  });

                  if (showsLoading) {
                    return (
                      <div className="py-16 flex items-center justify-center space-x-2 text-slate-400">
                        <Loader2 className="w-5 h-5 animate-spin text-rose-500" />
                        <span className="text-sm">Finding shows in {selectedCity}...</span>
                      </div>
                    );
                  }
                  if (visibleShows.length === 0) {
                    return (
                      <div className={`py-16 text-center ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
                        <Clock className="w-8 h-8 text-slate-400 mx-auto mb-2" />
                        <p className={`text-sm font-medium ${isLight ? 'text-slate-700' : 'text-slate-300'}`}>
                          No upcoming shows scheduled for {selectedMovie.title} on this date in {selectedCity}.
                        </p>
                        <p className="text-xs text-slate-500 mt-1">Try selecting another date or city from the navigation bar.</p>
                      </div>
                    );
                  }
                  return (
                  <div className="space-y-4">
                    {visibleShows.map((show) => {
                      const startTime = (show.startsAt || show.startAt) ? new Date(show.startsAt || show.startAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : 'TBD';
                      const endTime = (show.endsAt || show.endAt) ? new Date(show.endsAt || show.endAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : 'TBD';
                      const isSoldOut = show.availableSeats <= 0;

                      return (
                        <div
                          key={show.id}
                          className={`p-4 rounded-xl border transition flex flex-col sm:flex-row sm:items-center justify-between gap-4 ${
                            isLight
                              ? 'bg-slate-50/80 border-slate-200 hover:border-slate-300'
                              : 'bg-slate-800/60 border-slate-750 hover:border-slate-700'
                          }`}
                        >
                          <div>
                            <div className="flex items-center space-x-2">
                              <h4 className={`text-sm font-semibold ${isLight ? 'text-slate-900' : 'text-white'}`}>
                                {show.theatre?.name || 'Grand Cinema Multiplex'}
                              </h4>
                              <span className={`text-[10px] px-2 py-0.5 rounded ${
                                isLight ? 'bg-slate-200 text-slate-700' : 'bg-slate-700/60 text-slate-400'
                              }`}>
                                {show.theatre?.city || selectedCity}
                              </span>
                            </div>
                            <div className={`mt-1 flex items-center space-x-3 text-xs ${isLight ? 'text-slate-500' : 'text-slate-400'}`}>
                              <span className="flex items-center text-rose-500 font-medium">
                                <Clock className="w-3.5 h-3.5 mr-1" />
                                {startTime} - {endTime}
                              </span>
                              <span>•</span>
                              <span className="font-medium text-slate-700 dark:text-slate-300">₹{show.ticketPrice || 250}</span>
                              <span>•</span>
                              <span className={isSoldOut ? 'text-rose-500 font-semibold' : 'text-emerald-500 font-medium'}>
                                {isSoldOut ? 'Sold Out' : `${show.availableSeats || show.totalSeats || 10} seats left`}
                              </span>
                            </div>
                          </div>

                          <button
                            disabled={isSoldOut}
                            onClick={() => onSelectShow(show, selectedMovie)}
                            className="w-full sm:w-auto px-4 py-2 bg-rose-600 hover:bg-rose-500 disabled:opacity-40 disabled:hover:bg-rose-600 text-white text-xs font-semibold rounded-lg shadow-sm shadow-rose-600/30 transition flex items-center justify-center space-x-1.5"
                          >
                            <span>Select Seats</span>
                          </button>
                        </div>
                      );
                    })}
                  </div>
                  );
                })()}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
