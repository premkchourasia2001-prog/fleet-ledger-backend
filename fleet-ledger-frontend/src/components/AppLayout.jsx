import React, { useState } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import {
  LayoutDashboard,
  Truck,
  Route,
  Users,
  FileBarChart2,
  Settings,
  ShieldCheck,
  CreditCard,
  Menu,
  X,
  LogOut,
  Globe,
  Smartphone,
  Bell,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';

export default function AppLayout() {
  const { user, role, baseUrl, updateBaseUrl, logout } = useAuth();
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [urlModal, setUrlModal] = useState(false);
  const [draftUrl, setDraftUrl] = useState(baseUrl);
  const navigate = useNavigate();

  const ownerLinks = [
    { to: '/dashboard', label: 'Dashboard', icon: LayoutDashboard },
    { to: '/dispatch', label: 'Trips & Dispatch', icon: Route },
    { to: '/drivers', label: 'Drivers', icon: Users },
    { to: '/anti-theft', label: 'Anti-Theft Rules', icon: ShieldCheck },
    { to: '/billing', label: 'Billing & Plans', icon: CreditCard },
    { to: '/driver', label: 'Driver App View', icon: Smartphone },
    { to: '/settings', label: 'Settings', icon: Settings },
  ];

  const superLinks = [
    { to: '/super-admin', label: 'Super Admin', icon: ShieldCheck },
    ...ownerLinks,
  ];

  const links = role === 'SUPER_OWNER' ? superLinks : ownerLinks;

  const handleSaveUrl = (e) => {
    e.preventDefault();
    updateBaseUrl(draftUrl);
    setUrlModal(false);
  };

  return (
    <div className="min-h-screen flex bg-[#f4f7fb]">
      {/* Mobile Overlay */}
      {sidebarOpen && (
        <div
          className="fixed inset-0 z-30 bg-slate-900/50 lg:hidden"
          onClick={() => setSidebarOpen(false)}
        />
      )}

      {/* Dark Navy Sidebar */}
      <aside
        className={`fixed inset-y-0 left-0 z-40 w-64 bg-[#0b1628] text-slate-300 flex flex-col transition-transform duration-200 lg:static lg:translate-x-0 ${
          sidebarOpen ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        <div className="h-16 px-5 flex items-center justify-between border-b border-white/10">
          <div className="flex items-center gap-2.5">
            <div className="h-9 w-9 rounded-xl bg-gradient-to-br from-blue-500 to-indigo-600 flex items-center justify-center text-white font-extrabold text-lg shadow-lg shadow-blue-600/30">
              F
            </div>
            <div>
              <p className="text-white font-bold text-base leading-tight">Fleet Ledger</p>
              <p className="text-[11px] text-slate-400">Smart Transport OS</p>
            </div>
          </div>
          <button
            className="lg:hidden text-slate-400 hover:text-white"
            onClick={() => setSidebarOpen(false)}
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <nav className="flex-1 p-3 space-y-1 overflow-y-auto">
          {links.map((item) => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                onClick={() => setSidebarOpen(false)}
                className={({ isActive }) =>
                  `flex items-center gap-3 px-3.5 py-2.5 rounded-xl text-sm font-medium transition ${
                    isActive
                      ? 'bg-blue-600 text-white shadow-md shadow-blue-600/30'
                      : 'text-slate-300 hover:bg-white/10 hover:text-white'
                  }`
                }
              >
                <Icon className="h-4.5 w-4.5 shrink-0" />
                <span>{item.label}</span>
              </NavLink>
            );
          })}
        </nav>

        <div className="p-3 border-t border-white/10 space-y-2">
          <button
            onClick={() => {
              setDraftUrl(baseUrl);
              setUrlModal(true);
            }}
            className="w-full flex items-center gap-2 px-3 py-2 rounded-xl bg-white/5 hover:bg-white/10 text-xs text-slate-300 transition"
          >
            <Globe className="h-4 w-4 text-emerald-400 shrink-0" />
            <span className="truncate">{baseUrl.replace(/^https?:\/\//, '')}</span>
          </button>
          <div className="flex items-center justify-between px-3 py-2 rounded-xl bg-white/5">
            <div className="min-w-0">
              <p className="text-xs font-semibold text-white truncate">
                {user?.name || user?.email || 'Fleet User'}
              </p>
              <p className="text-[11px] text-blue-300">{role || 'USER'}</p>
            </div>
            <button
              onClick={() => {
                logout();
                navigate('/login');
              }}
              className="p-1.5 rounded-lg hover:bg-red-500/20 text-slate-400 hover:text-red-300 transition"
              title="Logout"
            >
              <LogOut className="h-4 w-4" />
            </button>
          </div>
        </div>
      </aside>

      {/* Main Content */}
      <div className="flex-1 flex flex-col min-w-0">
        <header className="h-16 bg-white border-b border-slate-200/80 px-4 lg:px-6 flex items-center justify-between sticky top-0 z-20">
          <div className="flex items-center gap-3">
            <button
              className="lg:hidden p-2 rounded-xl hover:bg-slate-100 text-slate-600"
              onClick={() => setSidebarOpen(true)}
            >
              <Menu className="h-5 w-5" />
            </button>
            <div className="hidden sm:flex items-center gap-2 text-xs text-emerald-700 bg-emerald-50 border border-emerald-200 px-3 py-1 rounded-full font-medium">
              <span className="h-2 w-2 rounded-full bg-emerald-500 animate-pulse" />
              Backend Connected
            </div>
          </div>

          <div className="flex items-center gap-3">
            <button
              onClick={() => {
                setDraftUrl(baseUrl);
                setUrlModal(true);
              }}
              className="hidden md:flex items-center gap-2 text-xs font-medium text-slate-600 hover:text-blue-600 bg-slate-100 hover:bg-blue-50 px-3 py-1.5 rounded-full transition"
            >
              <Globe className="h-3.5 w-3.5" />
              Change API URL
            </button>
            <button className="p-2 rounded-xl hover:bg-slate-100 text-slate-600 relative">
              <Bell className="h-5 w-5" />
              <span className="h-2 w-2 rounded-full bg-red-500 absolute top-2 right-2" />
            </button>
          </div>
        </header>

        <main className="flex-1 p-4 lg:p-6 max-w-[1600px] w-full mx-auto">
          <Outlet />
        </main>
      </div>

      {/* Dynamic Backend URL Modal */}
      {urlModal && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 backdrop-blur-sm flex items-center justify-center p-4">
          <div className="card-surface w-full max-w-md p-6">
            <div className="flex items-center justify-between mb-4">
              <h3 className="text-lg font-bold text-slate-900">Dynamic Backend Base URL</h3>
              <button
                onClick={() => setUrlModal(false)}
                className="p-1.5 rounded-lg hover:bg-slate-100 text-slate-500"
              >
                <X className="h-5 w-5" />
              </button>
            </div>
            <form onSubmit={handleSaveUrl} className="space-y-4">
              <div>
                <label className="block text-xs font-semibold text-slate-600 mb-1.5">
                  Spring Boot API Base URL (no trailing slash)
                </label>
                <input
                  type="url"
                  className="input-field"
                  value={draftUrl}
                  onChange={(e) => setDraftUrl(e.target.value)}
                  placeholder="https://your-codespace-8080.app.github.dev"
                  required
                />
              </div>
              <div className="flex gap-2 justify-end">
                <button type="button" className="btn-secondary" onClick={() => setUrlModal(false)}>
                  Cancel
                </button>
                <button type="submit" className="btn-primary">
                  Save & Use URL
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
