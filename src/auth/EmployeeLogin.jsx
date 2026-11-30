import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { Lock, User, Eye, EyeOff, ArrowRight, AlertCircle } from 'lucide-react';
import { employeeAuthService } from '../services/employeeApiService';
import rupikshaLogo from '../assets/logo rupiksha transprent.png';
import './EmployeeLogin.css';

function EmployeePortalIllustration() {
  return (
    <svg
      viewBox="0 0 360 280"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      className="emp-illustration-svg"
      aria-hidden="true"
    >
      <defs>
        <linearGradient id="empAura" x1="180" y1="20" x2="180" y2="260" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#DDE8FF" stopOpacity="0.95" />
          <stop offset="100%" stopColor="#EEF3FF" stopOpacity="0.3" />
        </linearGradient>
        <linearGradient id="empLaptopFrame" x1="86" y1="74" x2="264" y2="196" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#2860F5" />
          <stop offset="100%" stopColor="#1D4ED8" />
        </linearGradient>
        <linearGradient id="empLaptopBase" x1="60" y1="196" x2="290" y2="210" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#C7D7F5" />
          <stop offset="50%" stopColor="#E4EEFF" />
          <stop offset="100%" stopColor="#B8CCE9" />
        </linearGradient>
        <linearGradient id="empShield" x1="258" y1="146" x2="310" y2="216" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#2860F5" />
          <stop offset="100%" stopColor="#194FCB" />
        </linearGradient>
        <filter id="empSoftShadow" x="-15%" y="-15%" width="130%" height="140%">
          <feDropShadow dx="0" dy="10" stdDeviation="10" floodColor="#2860F5" floodOpacity="0.14" />
        </filter>
      </defs>

      {/* Soft Circular Fintech Backdrop */}
      <circle cx="180" cy="140" r="112" fill="url(#empAura)" />
      <circle cx="180" cy="140" r="82" fill="#FFFFFF" fillOpacity="0.45" />

      {/* Decorative Ambient Dots */}
      <circle cx="56" cy="96" r="4.5" fill="#9BB6EB" opacity="0.7" />
      <circle cx="314" cy="116" r="4" fill="#9BB6EB" opacity="0.65" />
      <circle cx="294" cy="64" r="3" fill="#2860F5" opacity="0.35" />
      <circle cx="72" cy="176" r="2.5" fill="#2860F5" opacity="0.3" />

      {/* Ground Elliptical Shadow */}
      <ellipse cx="180" cy="214" rx="118" ry="11" fill="#C9D9F3" opacity="0.65" />

      {/* Decorative Plant on Left */}
      <g>
        <path d="M72 198C62 178 52 168 48 156C60 156 71 168 75 190" fill="#2860F5" opacity="0.78" />
        <path d="M76 198C73 173 79 156 87 146C92 158 90 175 82 198" fill="#4B83FA" />
        <path d="M78 198C87 180 98 172 106 168C103 180 94 192 84 200" fill="#2563EB" opacity="0.88" />
        <path d="M64 196H92L88 213C87.6 214.8 86 216 84 216H72C70 216 68.4 214.8 68 213L64 196Z" fill="#5D8BF4" />
        <rect x="62" y="192" width="32" height="5" rx="2.5" fill="#2860F5" />
      </g>

      {/* Main Laptop Body */}
      <g filter="url(#empSoftShadow)">
        <rect x="88" y="76" width="174" height="118" rx="12" fill="url(#empLaptopFrame)" />
        <rect x="96" y="84" width="158" height="102" rx="7" fill="#FFFFFF" />
      </g>

      {/* Laptop Screen Content — Employee Team Portal Circle */}
      <circle cx="175" cy="135" r="31" fill="#E8F0FE" />
      <circle cx="175" cy="126" r="8" fill="#2860F5" />
      <path d="M161 149C161 141.8 167.2 137 175 137C182.8 137 189 141.8 189 149" fill="#2860F5" />
      <circle cx="157" cy="130" r="5.5" fill="#6D98F8" />
      <path d="M148 148C148.5 142.8 152.3 139.5 157.5 139.5C160 139.5 162.1 140.2 163.8 141.4" stroke="#6D98F8" strokeWidth="4.2" strokeLinecap="round" />
      <circle cx="193" cy="130" r="5.5" fill="#6D98F8" />
      <path d="M202 148C201.5 142.8 197.7 139.5 192.5 139.5C190 139.5 187.9 140.2 186.2 141.4" stroke="#6D98F8" strokeWidth="4.2" strokeLinecap="round" />

      {/* Laptop Keyboard Base */}
      <path d="M62 194H288C291 194 293 196.2 292.4 199.1L290.8 205C290.1 207.8 287.6 209.5 284.7 209.5H65.3C62.4 209.5 59.9 207.8 59.2 205L57.6 199.1C57 196.2 59 194 62 194Z" fill="url(#empLaptopBase)" />
      <rect x="148" y="196" width="54" height="4" rx="2" fill="#9CB6E2" />

      {/* Floating Employee Identity Badge (Top-Right of Laptop) */}
      <g filter="url(#empSoftShadow)">
        <rect x="216" y="42" width="70" height="84" rx="12" fill="#FFFFFF" stroke="#DCE5F2" strokeWidth="1.5" />
        <rect x="242" y="49" width="18" height="4" rx="2" fill="#CAD8F0" />
        <circle cx="251" cy="74" r="14" fill="#E8F0FE" />
        <circle cx="251" cy="70" r="5" fill="#2860F5" />
        <path d="M241.5 83C242.5 78.5 246.4 76 251 76C255.6 76 259.5 78.5 260.5 83" fill="#2860F5" />
        <rect x="229" y="96" width="44" height="5.5" rx="2.75" fill="#2860F5" opacity="0.85" />
        <rect x="235" y="107" width="32" height="4.5" rx="2.25" fill="#CAD8F0" />
      </g>

      {/* Security Shield with Checkmark (Bottom-Right of Laptop) */}
      <g filter="url(#empSoftShadow)">
        <path
          d="M284 146L310 156.5V177C310 194.2 298.8 208.8 284 214C269.2 208.8 258 194.2 258 177V156.5L284 146Z"
          fill="url(#empShield)"
          stroke="#FFFFFF"
          strokeWidth="3"
        />
        <path
          d="M274 179.5L281 186.5L295 171.5"
          stroke="#FFFFFF"
          strokeWidth="4.2"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </g>
    </svg>
  );
}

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

  useEffect(() => {
    const prevBodyMinHeight = document.body.style.minHeight;
    const prevBodyPaddingBottom = document.body.style.paddingBottom;
    document.body.style.minHeight = '100svh';
    document.body.style.paddingBottom = '0px';
    return () => {
      document.body.style.minHeight = prevBodyMinHeight;
      document.body.style.paddingBottom = prevBodyPaddingBottom;
    };
  }, []);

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
    <div className="emp-login-page">
      {/* Left Section: Branding & Employee Welcome */}
      <section className="emp-left-panel" aria-label="Rupiksha Employee Portal Branding">
        <div className="emp-logo-wrap">
          <img
            src={rupikshaLogo}
            alt="Rupiksha"
            className="emp-logo-img"
          />
        </div>

        <div className="emp-brand-center">
          <h1 className="emp-welcome-heading">
            Welcome to <span className="emp-welcome-accent">Rupiksha</span>
          </h1>

          <div className="emp-illustration-box">
            <EmployeePortalIllustration />
          </div>

          <div className="emp-brand-copy">
            <h2 className="emp-tagline">Empowering Every Employee Everyday.</h2>
            <p className="emp-subcopy">
              Access your Employee Portal to manage your tasks and workplace activities securely.
            </p>
          </div>
        </div>
      </section>

      {/* Right Section: Employee Login Card */}
      <main className="emp-right-panel">
        <div className="emp-login-card">
          <div className="emp-card-header">
            <h2 className="emp-card-title">Employee Sign In</h2>
            <p className="emp-card-desc">
              Enter your Admin-issued Employee ID or username and password.
            </p>
          </div>

          {error && (
            <div role="alert" className="emp-error-alert">
              <AlertCircle className="emp-error-icon" />
              <span className="emp-error-text">{error}</span>
            </div>
          )}

          <form onSubmit={handleSubmit} className="emp-form">
            <div className="emp-field-group">
              <label htmlFor="emp-identifier" className="emp-field-label">
                Employee ID or Username
              </label>
              <div className="emp-input-wrap">
                <User className="emp-input-icon" aria-hidden="true" />
                <input
                  id="emp-identifier"
                  type="text"
                  autoComplete="username"
                  value={identifier}
                  onChange={(e) => setIdentifier(e.target.value)}
                  placeholder="e.g. EMP-NH-001 or rahul.sharma"
                  className="emp-input"
                  required
                />
              </div>
            </div>

            <div className="emp-field-group">
              <label htmlFor="emp-password" className="emp-field-label">
                Password
              </label>
              <div className="emp-input-wrap">
                <Lock className="emp-input-icon" aria-hidden="true" />
                <input
                  id="emp-password"
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="current-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder="Enter your password"
                  className="emp-input emp-input-password"
                  required
                />
                <button
                  type="button"
                  onClick={() => setShowPassword((v) => !v)}
                  className="emp-pw-toggle"
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                >
                  {showPassword ? <EyeOff size={17} /> : <Eye size={17} />}
                </button>
              </div>
            </div>

            <button
              type="submit"
              disabled={submitting}
              className="emp-submit-btn"
            >
              <span>{submitting ? 'Verifying Credentials...' : 'Sign In to Employee Portal'}</span>
              {!submitting && <ArrowRight className="emp-btn-arrow" aria-hidden="true" />}
            </button>
          </form>

          <div className="emp-card-footer">
            <p className="emp-footer-title">Need an account or password reset?</p>
            <p className="emp-footer-text">
              Employee credentials, role scopes, and permissions are managed strictly by Rupiksha Admin in Employee Manager. There is no public employee registration.
            </p>
          </div>
        </div>
      </main>
    </div>
  );
}
