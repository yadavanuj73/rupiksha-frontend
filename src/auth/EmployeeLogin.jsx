import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Lock, User, Eye, EyeOff, ArrowRight, AlertCircle
} from 'lucide-react';
import { employeeAuthService } from '../services/employeeApiService';

export default function EmployeeLogin() {
  const navigate = useNavigate();
  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    const token = employeeAuthService.getToken();
    const cached = employeeAuthService.getSessionUser();
    if (token && cached?.id) {
      navigate('/employee/dashboard', { replace: true });
    }
  }, [navigate]);

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    if (!identifier.trim() || !password) {
      setError('Please enter your Employee ID / Username and password.');
      return;
    }
    setSubmitting(true);
    try {
      await employeeAuthService.login(identifier.trim(), password);
      navigate('/employee/dashboard', { replace: true });
    } catch (err) {
      setError(err?.message || 'Unable to sign in. Please verify your credentials.');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="h-dvh w-full overflow-hidden bg-slate-50 text-slate-900 flex items-center justify-center p-3 sm:p-6 font-['Inter',sans-serif]">
      {/* Centered Login Card */}
      <div className="w-full max-w-md max-h-[calc(100dvh-1.5rem)] sm:max-h-[calc(100dvh-3rem)] overflow-y-auto bg-white rounded-2xl border border-slate-200 shadow-sm p-5 sm:p-8">
        <div className="mb-5 sm:mb-6 text-center sm:text-left">
          <h2 className="text-xl sm:text-2xl font-extrabold text-slate-900">Employee Sign In</h2>
          <p className="text-xs sm:text-sm text-slate-600 mt-1">
            Enter your Admin-issued Employee ID or username and password.
          </p>
        </div>

        {error && (
          <div
            role="alert"
            className="mb-4 flex items-start gap-2.5 p-3 rounded-xl bg-rose-50 border border-rose-200 text-rose-800 text-xs sm:text-sm"
          >
            <AlertCircle className="w-4 h-4 shrink-0 mt-0.5 text-rose-600" />
            <span className="min-w-0 break-words">{error}</span>
          </div>
        )}

        <form onSubmit={handleSubmit} className="space-y-4">
          <div>
            <label htmlFor="emp-identifier" className="block text-xs font-bold uppercase tracking-wider text-slate-700 mb-1.5">
              Employee ID or Username
            </label>
            <div className="relative">
              <User className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
              <input
                id="emp-identifier"
                type="text"
                autoComplete="username"
                value={identifier}
                onChange={(e) => setIdentifier(e.target.value)}
                placeholder="e.g. EMP-NH-001 or rahul.sharma"
                className="w-full pl-10 pr-4 py-2.5 rounded-xl border border-slate-300 bg-white text-slate-900 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:border-indigo-500"
                required
              />
            </div>
          </div>

          <div>
            <label htmlFor="emp-password" className="block text-xs font-bold uppercase tracking-wider text-slate-700 mb-1.5">
              Password
            </label>
            <div className="relative">
              <Lock className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2" />
              <input
                id="emp-password"
                type={showPassword ? 'text' : 'password'}
                autoComplete="current-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="Enter your password"
                className="w-full pl-10 pr-11 py-2.5 rounded-xl border border-slate-300 bg-white text-slate-900 text-sm focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:border-indigo-500"
                required
              />
              <button
                type="button"
                onClick={() => setShowPassword((v) => !v)}
                className="absolute right-3 top-1/2 -translate-y-1/2 text-slate-500 hover:text-slate-800 p-1 cursor-pointer"
                aria-label={showPassword ? 'Hide password' : 'Show password'}
              >
                {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
              </button>
            </div>
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="w-full mt-2 inline-flex items-center justify-center gap-2 px-5 py-2.5 sm:py-3 rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:bg-indigo-400 text-white text-sm font-bold shadow-sm transition cursor-pointer"
          >
            {submitting ? 'Verifying Credentials...' : 'Sign In to Employee Portal'}
            {!submitting && <ArrowRight className="w-4 h-4" />}
          </button>
        </form>

        <div className="mt-5 pt-4 border-t border-slate-200 space-y-1.5 text-xs text-slate-600">
          <p className="font-semibold text-slate-800">Need an account or password reset?</p>
          <p>
            Employee credentials, role scopes, and permissions are managed strictly by Rupiksha Admin in Employee Manager. There is no public employee registration.
          </p>
        </div>
      </div>
    </div>
  );
}
