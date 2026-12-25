import React, { useState } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import {
  Bike,
  Flame,
  LogOut,
  Menu,
  MessageSquare,
  ShoppingBag,
  Store,
  Users,
  X,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import { defaultHomeForRole } from './ProtectedRoute';

const NAV_ITEMS = [
  { to: '/customer', label: 'Customer', icon: ShoppingBag, roles: ['CUSTOMER', 'ADMIN'] },
  { to: '/restaurant', label: 'Restaurant', icon: Store, roles: ['RESTAURANT', 'ADMIN'] },
  { to: '/rider', label: 'Rider', icon: Bike, roles: ['RIDER', 'ADMIN'] },
  { to: '/support', label: 'AI Support', icon: MessageSquare, roles: ['CUSTOMER', 'ADMIN'] },
];

export default function Layout() {
  const { user, profile, evalActors, switchToToken, logout } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();
  const [sidebarOpen, setSidebarOpen] = useState(false);

  const visibleNav = NAV_ITEMS.filter((item) => item.roles.includes(user?.role));

  const handleSignOut = () => {
    logout();
    navigate('/login');
  };

  const handleQuickSwitch = async (token, targetRole) => {
    try {
      await switchToToken(token);
      toast.success(`Switched to ${targetRole}`);
      navigate(defaultHomeForRole(targetRole));
      setSidebarOpen(false);
    } catch {
      toast.error('Could not switch actor token. It may have expired.');
    }
  };

  const sidebarContent = (
    <div className="flex h-full flex-col">
      <div className="flex h-16 items-center gap-2.5 border-b border-slate-200 px-5">
        <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-tomato-600 text-white shadow-sm">
          <Flame className="h-5 w-5" />
        </div>
        <div>
          <p className="text-sm font-bold tracking-tight text-slate-900">Tomato Live</p>
          <p className="text-[11px] font-medium text-slate-500">Real-Time Dispatch</p>
        </div>
        <button
          type="button"
          onClick={() => setSidebarOpen(false)}
          className="ml-auto rounded-lg p-1 text-slate-500 hover:bg-slate-100 lg:hidden"
          aria-label="Close sidebar"
        >
          <X className="h-5 w-5" />
        </button>
      </div>

      <nav className="flex-1 space-y-1 p-3">
        <p className="px-3 pb-1 pt-2 text-[11px] font-semibold uppercase tracking-wider text-slate-400">
          Workspace
        </p>
        {visibleNav.map((item) => {
          const Icon = item.icon;
          return (
            <NavLink
              key={item.to}
              to={item.to}
              onClick={() => setSidebarOpen(false)}
              className={({ isActive }) =>
                `flex items-center gap-3 rounded-lg px-3 py-2.5 text-sm font-medium transition ${
                  isActive
                    ? 'bg-tomato-50 text-tomato-700'
                    : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                }`
              }
            >
              <Icon className="h-4 w-4" />
              <span>{item.label}</span>
            </NavLink>
          );
        })}

        {evalActors && (
          <div className="mt-6 border-t border-slate-200 pt-4">
            <div className="flex items-center gap-1.5 px-3 pb-2 text-[11px] font-semibold uppercase tracking-wider text-slate-400">
              <Users className="h-3.5 w-3.5" />
              <span>Eval Actor Switcher</span>
            </div>
            <div className="space-y-1 px-1">
              {evalActors.customers?.map((c, idx) => (
                <button
                  key={c.id}
                  type="button"
                  onClick={() => handleQuickSwitch(c.token, 'CUSTOMER')}
                  className="flex w-full items-center justify-between rounded-md px-2.5 py-1.5 text-left text-xs font-medium text-slate-600 hover:bg-slate-100"
                >
                  <span>Customer #{idx + 1}</span>
                  <span className="font-mono text-[10px] text-slate-400">{c.id.slice(0, 6)}</span>
                </button>
              ))}
              {evalActors.restaurants?.map((r, idx) => (
                <button
                  key={r.id}
                  type="button"
                  onClick={() => handleQuickSwitch(r.token, 'RESTAURANT')}
                  className="flex w-full items-center justify-between rounded-md px-2.5 py-1.5 text-left text-xs font-medium text-slate-600 hover:bg-slate-100"
                >
                  <span>Restaurant #{idx + 1}</span>
                  <span className="font-mono text-[10px] text-slate-400">{r.id.slice(0, 6)}</span>
                </button>
              ))}
              {evalActors.riders?.map((rd, idx) => (
                <button
                  key={rd.id}
                  type="button"
                  onClick={() => handleQuickSwitch(rd.token, 'RIDER')}
                  className="flex w-full items-center justify-between rounded-md px-2.5 py-1.5 text-left text-xs font-medium text-slate-600 hover:bg-slate-100"
                >
                  <span>Rider #{idx + 1}</span>
                  <span className="font-mono text-[10px] text-slate-400">{rd.id.slice(0, 6)}</span>
                </button>
              ))}
            </div>
          </div>
        )}
      </nav>

      <div className="border-t border-slate-200 p-4">
        <div className="mb-3 rounded-lg bg-slate-50 px-3 py-2">
          <p className="truncate text-xs font-semibold text-slate-800">
            {profile?.fullName || profile?.name || user?.email}
          </p>
          <p className="truncate text-[11px] text-slate-500">{user?.email}</p>
        </div>
        <button type="button" onClick={handleSignOut} className="btn-secondary w-full">
          <LogOut className="h-4 w-4" />
          <span>Sign out</span>
        </button>
      </div>
    </div>
  );

  return (
    <div className="flex min-h-screen bg-slate-50">
      {/* Desktop sidebar */}
      <aside className="hidden w-64 shrink-0 border-r border-slate-200 bg-white lg:block">
        {sidebarContent}
      </aside>

      {/* Mobile sidebar drawer */}
      {sidebarOpen && (
        <div className="fixed inset-0 z-40 flex lg:hidden">
          <div
            className="fixed inset-0 bg-slate-900/40"
            onClick={() => setSidebarOpen(false)}
          />
          <aside className="relative z-50 w-64 max-w-full bg-white shadow-xl">
            {sidebarContent}
          </aside>
        </div>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-16 items-center justify-between border-b border-slate-200 bg-white/95 px-4 backdrop-blur sm:px-6">
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => setSidebarOpen(true)}
              className="rounded-lg p-1.5 text-slate-600 hover:bg-slate-100 lg:hidden"
              aria-label="Open menu"
            >
              <Menu className="h-5 w-5" />
            </button>
            <span className="inline-flex items-center rounded-full border border-tomato-200 bg-tomato-50 px-2.5 py-0.5 text-xs font-semibold text-tomato-700">
              {user?.role}
            </span>
          </div>
          <div className="flex items-center gap-3 text-xs text-slate-500">
            <span className="hidden sm:inline">Backend:</span>
            <code className="rounded bg-slate-100 px-2 py-0.5 font-mono text-[11px] text-slate-700">
              {import.meta.env.VITE_API_BASE_URL || 'proxy /api'}
            </code>
          </div>
        </header>

        <main className="mx-auto w-full max-w-7xl flex-1 p-4 sm:p-6">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
