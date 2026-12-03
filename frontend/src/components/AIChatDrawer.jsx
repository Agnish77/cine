import React, { useState, useEffect, useRef } from 'react';
import { Sparkles, X, Send, Bot, User, Loader2, AlertCircle, RefreshCw } from 'lucide-react';
import { api } from '../api';

function renderInlineMarkdown(text) {
  const tokens = text.split(/(\*\*[^*]+\*\*|\*[^*]+\*|`[^`]+`)/g);
  return tokens.map((part, idx) => {
    if (part.startsWith('**') && part.endsWith('**') && part.length > 4) {
      return (
        <strong key={idx} className="font-semibold text-white">
          {part.slice(2, -2)}
        </strong>
      );
    }
    if (part.startsWith('*') && part.endsWith('*') && part.length > 2) {
      return (
        <em key={idx} className="italic text-slate-300">
          {part.slice(1, -1)}
        </em>
      );
    }
    if (part.startsWith('`') && part.endsWith('`') && part.length > 2) {
      return (
        <code key={idx} className="px-1 py-0.5 rounded bg-slate-900/90 text-rose-300 font-mono text-[11px]">
          {part.slice(1, -1)}
        </code>
      );
    }
    return part;
  });
}

function FormattedAssistantMessage({ text }) {
  const lines = String(text || '').split('\n');
  return (
    <div className="space-y-1.5">
      {lines.map((rawLine, idx) => {
        const trimmed = rawLine.trim();
        if (!trimmed) {
          return <div key={idx} className="h-1" />;
        }
        if (/^---+$/.test(trimmed)) {
          return <hr key={idx} className="border-slate-700/70 my-1.5" />;
        }
        const headingMatch = trimmed.match(/^(#{1,3})\s+(.+)$/);
        if (headingMatch) {
          return (
            <div key={idx} className="font-bold text-white text-[13px] pt-1">
              {renderInlineMarkdown(headingMatch[2])}
            </div>
          );
        }
        const bulletMatch = rawLine.match(/^(\s*)[*-]\s+(.+)$/);
        if (bulletMatch) {
          const isNested = bulletMatch[1].length >= 2;
          return (
            <div key={idx} className={`flex items-start space-x-2 ${isNested ? 'pl-3' : ''}`}>
              <span className="text-rose-400 font-bold leading-relaxed select-none">•</span>
              <span className="flex-1">{renderInlineMarkdown(bulletMatch[2])}</span>
            </div>
          );
        }
        return <p key={idx}>{renderInlineMarkdown(trimmed)}</p>;
      })}
    </div>
  );
}

export default function AIChatDrawer({ user, onRequireAuth }) {
  const [isOpen, setIsOpen] = useState(false);
  const [messages, setMessages] = useState([
    {
      id: 1,
      sender: 'assistant',
      text: "Hello! I'm your CinePass AI Assistant. Ask me about movies playing in any city, show timings, or seat availability!"
    }
  ]);
  const [inputValue, setInputValue] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [sessionId, setSessionId] = useState('');

  const messagesEndRef = useRef(null);

  // Initialize unique session id
  useEffect(() => {
    let sid = sessionStorage.getItem('cinepass_ai_session');
    if (!sid) {
      sid = 'session_' + Math.random().toString(36).substring(2, 11);
      sessionStorage.setItem('cinepass_ai_session', sid);
    }
    setSessionId(sid);
  }, []);

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    if (isOpen) {
      scrollToBottom();
    }
  }, [messages, isOpen]);

  const handleSend = async (textToSend) => {
    const text = (textToSend || inputValue).trim();
    if (!text) return;

    if (!user) {
      onRequireAuth();
      return;
    }

    const userMessage = {
      id: Date.now(),
      sender: 'user',
      text
    };

    setMessages((prev) => [...prev, userMessage]);
    setInputValue('');
    setError('');
    setLoading(true);

    try {
      const response = await api.chatWithAI(text, sessionId);
      const botReply = response.reply || response.response || response.message || response;

      setMessages((prev) => [
        ...prev,
        {
          id: Date.now() + 1,
          sender: 'assistant',
          text: botReply
        }
      ]);
    } catch (err) {
      if (err.status === 401 || err.status === 403) {
        onRequireAuth();
        setError('Please sign in to chat with CinePass AI.');
      } else if (err.status === 429) {
        setError('Rate limit exceeded. Please wait a minute before sending another question.');
      } else {
        setError(err.message || 'AI service is temporarily unavailable.');
      }
    } finally {
      setLoading(false);
    }
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      handleSend();
    }
  };

  const samplePrompts = [
    "What action movies are playing in Delhi?",
    "Find shows in Mumbai for today",
    "What Sci-Fi movies are playing in Mumbai?",
    "Check available seats for Show 1"
  ];

  return (
    <>
      {/* Floating Action Button */}
      <div className="fixed bottom-4 right-4 sm:bottom-6 sm:right-6 z-40">
        <button
          onClick={() => setIsOpen(!isOpen)}
          className="flex items-center space-x-2 bg-gradient-to-r from-rose-600 to-pink-600 hover:from-rose-500 hover:to-pink-500 text-white font-semibold px-4 py-3 rounded-full shadow-xl shadow-rose-600/30 transition transform hover:scale-105"
        >
          <Sparkles className="w-5 h-5 animate-pulse" />
          <span className="text-xs sm:text-sm">Ask CineAI</span>
        </button>
      </div>

      {/* Slide-over Chat Box */}
      {isOpen && (
        <div className="fixed bottom-16 right-2 left-2 sm:left-auto sm:bottom-20 sm:right-6 z-50 w-auto sm:w-96 h-[calc(100dvh-5.5rem)] sm:h-[500px] sm:max-h-[80vh] bg-slate-900 border border-slate-800 rounded-2xl sm:rounded-3xl shadow-2xl flex flex-col overflow-hidden animate-in fade-in slide-in-from-bottom-6 duration-200">
          {/* Header */}
          <div className="px-4 sm:px-5 py-3.5 sm:py-4 bg-slate-850 border-b border-slate-800 flex items-center justify-between shrink-0">
            <div className="flex items-center space-x-2.5">
              <div className="p-1.5 bg-rose-500/20 text-rose-400 rounded-xl border border-rose-500/30">
                <Sparkles className="w-4 h-4" />
              </div>
              <div>
                <h3 className="text-sm font-bold text-white">CinePass AI Concierge</h3>
                <span className="text-[10px] text-emerald-400 font-medium flex items-center space-x-1">
                  <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-ping"></span>
                  <span>Online • Read-Only Tools</span>
                </span>
              </div>
            </div>

            <button
              onClick={() => setIsOpen(false)}
              className="text-slate-400 hover:text-white p-1 rounded-lg hover:bg-slate-800 transition"
            >
              <X className="w-4 h-4" />
            </button>
          </div>

          {/* Messages Body */}
          <div className="flex-1 overflow-y-auto p-4 space-y-3">
            {messages.map((m) => (
              <div
                key={m.id}
                className={`flex items-start space-x-2.5 ${m.sender === 'user' ? 'justify-end' : 'justify-start'
                  }`}
              >
                {m.sender === 'assistant' && (
                  <div className="w-6 h-6 rounded-full bg-rose-600/20 border border-rose-500/30 text-rose-400 flex items-center justify-center shrink-0 mt-0.5">
                    <Bot className="w-3.5 h-3.5" />
                  </div>
                )}

                <div
                  className={`max-w-[80%] rounded-2xl px-3.5 py-2.5 text-xs leading-relaxed ${m.sender === 'user'
                      ? 'bg-rose-600 text-white rounded-br-none shadow-md shadow-rose-600/20 whitespace-pre-wrap'
                      : 'bg-slate-800/90 text-slate-200 border border-slate-750 rounded-bl-none'
                    }`}
                >
                  {m.sender === 'assistant' ? (
                    <FormattedAssistantMessage text={m.text} />
                  ) : (
                    m.text
                  )}
                </div>

                {m.sender === 'user' && (
                  <div className="w-6 h-6 rounded-full bg-slate-800 border border-slate-700 text-slate-400 flex items-center justify-center shrink-0 mt-0.5">
                    <User className="w-3.5 h-3.5" />
                  </div>
                )}
              </div>
            ))}

            {loading && (
              <div className="flex items-start space-x-2.5">
                <div className="w-6 h-6 rounded-full bg-rose-600/20 border border-rose-500/30 text-rose-400 flex items-center justify-center shrink-0 mt-0.5">
                  <Bot className="w-3.5 h-3.5" />
                </div>
                <div className="bg-slate-800/90 border border-slate-750 rounded-2xl rounded-bl-none px-3.5 py-2 text-xs text-slate-400 flex items-center space-x-2">
                  <Loader2 className="w-3.5 h-3.5 animate-spin text-rose-400" />
                  <span>Thinking...</span>
                </div>
              </div>
            )}

            {error && (
              <div className="p-3 bg-rose-500/10 border border-rose-500/20 rounded-xl text-rose-300 text-xs flex items-center justify-between gap-2">
                <div className="flex items-center space-x-2">
                  <AlertCircle className="w-4 h-4 shrink-0 text-rose-400" />
                  <span>{error}</span>
                </div>
                {error.toLowerCase().includes('sign in') && (
                  <button
                    onClick={onRequireAuth}
                    className="px-3 py-1 bg-rose-600 hover:bg-rose-500 text-white font-semibold rounded-lg text-[11px] transition shrink-0 shadow-sm"
                  >
                    Sign In
                  </button>
                )}
              </div>
            )}

            <div ref={messagesEndRef} />
          </div>

          {/* Quick Suggestion Chips */}
          <div className="px-3 py-2 bg-slate-900/90 border-t border-slate-800 flex items-center space-x-1.5 overflow-x-auto no-scrollbar shrink-0">
            {samplePrompts.map((prompt, i) => (
              <button
                key={i}
                disabled={loading}
                onClick={() => handleSend(prompt)}
                className="whitespace-nowrap text-[11px] bg-slate-800 hover:bg-slate-750 text-slate-300 hover:text-white px-2.5 py-1 rounded-full border border-slate-700 transition shrink-0"
              >
                {prompt}
              </button>
            ))}
          </div>

          {/* Chat Input */}
          <div className="p-3 bg-slate-850 border-t border-slate-800 shrink-0">
            <div className="relative flex items-center">
              <input
                type="text"
                placeholder={user ? "Ask about movies, showtimes, or seat availability..." : "Sign in to ask CineAI..."}
                value={inputValue}
                onChange={(e) => setInputValue(e.target.value)}
                onKeyDown={handleKeyDown}
                disabled={loading}
                className="w-full bg-slate-900 border border-slate-750 rounded-xl pl-3 pr-10 py-2.5 text-xs text-white placeholder-slate-500 focus:outline-none focus:border-rose-500 transition"
              />
              <button
                disabled={!inputValue.trim() || loading}
                onClick={() => handleSend()}
                className="absolute right-2 p-1.5 bg-rose-600 hover:bg-rose-500 disabled:opacity-40 text-white rounded-lg transition"
              >
                <Send className="w-3.5 h-3.5" />
              </button>
            </div>
          </div>
        </div>
      )}
    </>
  );
}

