import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Truck, Globe, ShieldCheck, KeyRound, Mail, ArrowRight } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { authApi } from '../api/client';

export default function LoginPage() {
  const { baseUrl, updateBaseUrl, login, applyAuthData, showToast } = useAuth();
  const navigate = useNavigate();

  const [mode, setMode] = useState('login'); // login | register | otp
  const [urlInput, setUrlInput] = useState(baseUrl);
  const [email, setEmail] = useState('premkchourasia2001@gmail.com');
  const [password, setPassword] = useState('Password@123');
  const [name, setName] = useState('Prem Transport');
  const [phone, setPhone] = useState('6201845421');
  const [role, setRole] = useState('OWNER');
  const [ownerId, setOwnerId] = useState('');
  const [otpCode, setOtpCode] = useState('');
  const [loading, setLoading] = useState(false);

  const handleLogin = async (e) => {
    e.preventDefault();
    setLoading(true);
    try {
      updateBaseUrl(urlInput);
      const data = await login(email, password);
      showToast('Signed in successfully');
      const r = data?.user?.role;
      if (r === 'DRIVER') navigate('/driver');
      else if (r === 'SUPER_OWNER') navigate('/super-admin');
      else navigate('/dashboard');
    } catch (err) {
      showToast(err.message, 'error');
    } finally {
      setLoading(false);
    }
  };

  const handleRegister = async (e) => {
    e.preventDefault();
    setLoading(true);
    try {
      updateBaseUrl(urlInput);
      await authApi.register({
        name,
        email,
        phone,
        password,
        role,
        ...(role === 'DRIVER' && ownerId ? { ownerId: Number(ownerId) } : {}),
      });
      showToast('OTP sent to your email. Please verify.');
      setMode('otp');
    } catch (err) {
      showToast(err.message, 'error');
    } finally {
      setLoading(false);
    }
  };

  const handleVerifyOtp = async (e) => {
    e.preventDefault();
    setLoading(true);
    try {
      const data = await authApi.registerVerify(email, otpCode);
      applyAuthData(data);
      showToast('Account verified & signed in!');
      const r = data?.user?.role;
      if (r === 'DRIVER') navigate('/driver');
      else navigate('/dashboard');
    } catch (err) {
      showToast(err.message, 'error');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="min-h-screen flex bg-[#0b1628]">
      {/* Left Hero Panel */}
      <div className="hidden lg:flex lg:w-1/2 p-12 flex-col justify-between bg-gradient-to-br from-[#0b1628] via-[#10203a] to-[#1e3a8a] text-white relative overflow-hidden">
        <div className="absolute -top-24 -right-24 h-80 w-80 rounded-full bg-blue-500/20 blur-3xl" />
        <div className="flex items-center gap-3 z-10">
          <div className="h-11 w-11 rounded-2xl bg-blue-600 flex items-center justify-center shadow-lg shadow-blue-600/40">
            <Truck className="h-6 w-6" />
          </div>
          <div>
            <h1 className="text-2xl font-extrabold tracking-tight">Fleet Ledger</h1>
            <p className="text-xs text-blue-200">Smart Transport & Expense OS</p>
          </div>
        </div>

        <div className="space-y-6 z-10 max-w-md">
          <h2 className="text-4xl font-extrabold leading-tight">
            Track every truck, receipt & rupee in real time.
          </h2>
          <p className="text-blue-100/80 text-base leading-relaxed">
            Built for Indian fleet owners and drivers with live GPS pings, OCR bill verification,
            anti-theft FASTag rules, Razorpay billing, and instant OpenPDF trip profit reports.
          </p>
          <div className="grid grid-cols-2 gap-4 pt-2">
            <div className="bg-white/10 backdrop-blur-md rounded-2xl p-4 border border-white/10">
              <p className="text-2xl font-bold">OCR + Voice</p>
              <p className="text-xs text-blue-200 mt-1">Hinglish & Regional Receipts</p>
            </div>
            <div className="bg-white/10 backdrop-blur-md rounded-2xl p-4 border border-white/10">
              <p className="text-2xl font-bold">Auto PDF</p>
              <p className="text-xs text-blue-200 mt-1">Instant Profit & Loss Export</p>
            </div>
          </div>
        </div>

        <p className="text-xs text-blue-200/70 z-10">
          © 2026 Fleet Ledger · Spring Boot 3.3.5 + React
        </p>
      </div>

      {/* Right Auth Card */}
      <div className="w-full lg:w-1/2 flex items-center justify-center p-6 bg-[#f4f7fb]">
        <div className="w-full max-w-md card-surface p-7 sm:p-8 shadow-xl shadow-slate-200/60">
          <div className="mb-6">
            <h2 className="text-2xl font-extrabold text-slate-900">
              {mode === 'login'
                ? 'Welcome back'
                : mode === 'register'
                ? 'Create account'
                : 'Verify Email OTP'}
            </h2>
            <p className="text-sm text-slate-500 mt-1">
              Connect to your Fleet Ledger backend dynamically
            </p>
          </div>

          {/* Dynamic Backend URL */}
          <div className="mb-5 p-3 rounded-xl bg-slate-50 border border-slate-200">
            <label className="flex items-center gap-1.5 text-[11px] font-semibold text-slate-600 mb-1.5 uppercase tracking-wide">
              <Globe className="h-3.5 w-3.5 text-emerald-600" />
              Backend Base URL
            </label>
            <input
              type="url"
              className="input-field !py-2 text-xs font-mono"
              value={urlInput}
              onChange={(e) => setUrlInput(e.target.value)}
              placeholder="https://your-backend-8080.app.github.dev"
            />
          </div>

          {/* Tabs */}
          <div className="grid grid-cols-2 gap-1 p-1 bg-slate-100 rounded-xl mb-5">
            <button
              type="button"
              onClick={() => setMode('login')}
              className={`py-2 text-sm font-semibold rounded-lg transition ${
                mode === 'login' ? 'bg-white text-blue-600 shadow-sm' : 'text-slate-500'
              }`}
            >
              Sign In
            </button>
            <button
              type="button"
              onClick={() => setMode('register')}
              className={`py-2 text-sm font-semibold rounded-lg transition ${
                mode !== 'login' ? 'bg-white text-blue-600 shadow-sm' : 'text-slate-500'
              }`}
            >
              Register + OTP
            </button>
          </div>

          {mode === 'login' && (
            <form onSubmit={handleLogin} className="space-y-4">
              <div>
                <label className="block text-xs font-semibold text-slate-600 mb-1">Email</label>
                <div className="relative">
                  <Mail className="h-4 w-4 text-slate-400 absolute left-3 top-3" />
                  <input
                    type="email"
                    className="input-field pl-9"
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    required
                  />
                </div>
              </div>
              <div>
                <label className="block text-xs font-semibold text-slate-600 mb-1">Password</label>
                <div className="relative">
                  <KeyRound className="h-4 w-4 text-slate-400 absolute left-3 top-3" />
                  <input
                    type="password"
                    className="input-field pl-9"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    required
                  />
                </div>
              </div>
              <button type="submit" disabled={loading} className="btn-primary w-full py-3">
                {loading ? 'Signing in...' : 'Sign In'}
                <ArrowRight className="h-4 w-4" />
              </button>

              <div className="pt-2 flex flex-wrap gap-2 justify-center">
                <button
                  type="button"
                  onClick={() => {
                    setEmail('premkumarchourasia2005@gmail.com');
                    setPassword('Admin@12345');
                  }}
                  className="text-[11px] px-2.5 py-1 rounded-full bg-slate-100 hover:bg-slate-200 text-slate-700 font-medium"
                >
                  Fill Super Admin
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setEmail('premkchourasia2001@gmail.com');
                    setPassword('Password@123');
                  }}
                  className="text-[11px] px-2.5 py-1 rounded-full bg-blue-50 hover:bg-blue-100 text-blue-700 font-medium"
                >
                  Fill Owner
                </button>
                <button
                  type="button"
                  onClick={() => {
                    setEmail('prem.kumar.eee23@itbhu.ac.in');
                    setPassword('Password@123');
                  }}
                  className="text-[11px] px-2.5 py-1 rounded-full bg-emerald-50 hover:bg-emerald-100 text-emerald-700 font-medium"
                >
                  Fill Driver
                </button>
              </div>
            </form>
          )}

          {mode === 'register' && (
            <form onSubmit={handleRegister} className="space-y-3">
              <input
                className="input-field"
                placeholder="Full Name / Transport Name"
                value={name}
                onChange={(e) => setName(e.target.value)}
                required
              />
              <input
                type="email"
                className="input-field"
                placeholder="Email address"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                required
              />
              <div className="grid grid-cols-2 gap-3">
                <input
                  className="input-field"
                  placeholder="Phone"
                  value={phone}
                  onChange={(e) => setPhone(e.target.value)}
                  required
                />
                <select
                  className="input-field"
                  value={role}
                  onChange={(e) => setRole(e.target.value)}
                >
                  <option value="OWNER">OWNER</option>
                  <option value="DRIVER">DRIVER</option>
                </select>
              </div>
              {role === 'DRIVER' && (
                <input
                  className="input-field"
                  placeholder="Owner ID (required for driver)"
                  value={ownerId}
                  onChange={(e) => setOwnerId(e.target.value)}
                  required
                />
              )}
              <input
                type="password"
                className="input-field"
                placeholder="Password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
              />
              <button type="submit" disabled={loading} className="btn-primary w-full py-3">
                {loading ? 'Sending OTP...' : 'Register & Send OTP'}
              </button>
            </form>
          )}

          {mode === 'otp' && (
            <form onSubmit={handleVerifyOtp} className="space-y-4">
              <div className="p-3 rounded-xl bg-blue-50 text-blue-800 text-xs flex items-center gap-2">
                <ShieldCheck className="h-4 w-4 shrink-0" />
                Enter the 6-digit OTP sent to <strong>{email}</strong>
              </div>
              <input
                className="input-field text-center text-lg font-mono tracking-[0.4em]"
                placeholder="000000"
                maxLength={6}
                value={otpCode}
                onChange={(e) => setOtpCode(e.target.value)}
                required
              />
              <button type="submit" disabled={loading} className="btn-primary w-full py-3">
                {loading ? 'Verifying...' : 'Verify OTP & Enter App'}
              </button>
            </form>
          )}
        </div>
      </div>
    </div>
  );
}
