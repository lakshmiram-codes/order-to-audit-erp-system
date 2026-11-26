import React, { useEffect, useState } from 'react';
import { Location, useLocation, useNavigate } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { zodResolver } from '@hookform/resolvers/zod';
import { Eye, EyeOff, Factory, Lock, User as UserIcon } from 'lucide-react';
import { useAuth } from '../contexts/AuthContext';
import { api, extractErrorMessage } from '../api/client';
import { ApiResponse } from '../types';
import { AlertBanner } from '../components/ui';

const loginSchema = z.object({
  username: z.string().trim().min(1, 'Username or email is required'),
  password: z.string().min(1, 'Password is required'),
});

type LoginForm = z.infer<typeof loginSchema>;

const DEV_DEMO_ACCOUNTS = import.meta.env.DEV
  ? [
      { label: 'Salesman A (Mobile)', username: 'salesman_a' },
      { label: 'Salesman B (Mobile)', username: 'salesman_b' },
      { label: 'Factory Admin', username: 'admin' },
      { label: 'Production Supervisor', username: 'supervisor' },
      { label: 'Accountant / Auditor', username: 'auditor' },
      { label: 'Owner', username: 'owner' },
    ]
  : [];

export default function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [demoLoginEnabled, setDemoLoginEnabled] = useState(false);

  const requestedFrom = (location.state as { from?: Location } | null)?.from;
  const requestedPath =
    requestedFrom && requestedFrom.pathname !== '/login' && requestedFrom.pathname !== '/access-denied'
      ? `${requestedFrom.pathname}${requestedFrom.search || ''}`
      : null;

  useEffect(() => {
    if (!import.meta.env.DEV) {
      return;
    }
    let mounted = true;
    api
      .get<ApiResponse<{ demoLoginEnabled: boolean }>>('/auth/client-config')
      .then((res) => {
        if (mounted) {
          setDemoLoginEnabled(Boolean(res.data?.data?.demoLoginEnabled));
        }
      })
      .catch(() => {
        if (mounted) setDemoLoginEnabled(false);
      });
    return () => {
      mounted = false;
    };
  }, []);

  const {
    register,
    handleSubmit,
    setValue,
    formState: { errors },
  } = useForm<LoginForm>({
    resolver: zodResolver(loginSchema),
  });

  const onSubmit = async (data: LoginForm) => {
    setError(null);
    setLoading(true);
    try {
      const u = await login(data.username, data.password);
      if (requestedPath) {
        navigate(requestedPath, { replace: true });
      } else if (u.roles.includes('SALESMAN')) {
        navigate('/orders/new', { replace: true });
      } else if (u.roles.includes('PRODUCTION_SUPERVISOR')) {
        navigate('/production', { replace: true });
      } else if (u.roles.includes('ACCOUNTANT_AUDITOR')) {
        navigate('/reports', { replace: true });
      } else {
        navigate('/dashboard', { replace: true });
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  const quickFill = (username: string) => {
    if (!import.meta.env.DEV) return;
    setValue('username', username);
    if (import.meta.env.VITE_DEMO_PASSWORD) {
      setValue('password', import.meta.env.VITE_DEMO_PASSWORD);
    }
  };

  const showDemoPanel = import.meta.env.DEV && demoLoginEnabled;

  return (
    <div className="min-h-screen bg-slate-50 flex items-center justify-center p-4">
      <div
        className={`w-full bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden ${
          showDemoPanel ? 'max-w-4xl grid md:grid-cols-2' : 'max-w-md'
        }`}
      >
        {showDemoPanel && (
          <div className="bg-slate-50 border-b md:border-b-0 md:border-r border-slate-200 p-7 flex flex-col justify-between">
            <div>
              <div className="flex items-center gap-2 text-blue-700 mb-2">
                <div className="w-7 h-7 rounded-md bg-blue-600 text-white flex items-center justify-center">
                  <Factory className="w-4 h-4" />
                </div>
                <span className="text-xs font-semibold uppercase tracking-wider">Manufacturing ERP</span>
              </div>
              <h1 className="text-xl font-bold text-slate-900">Cauvery Snacks Order-to-Audit</h1>
              <p className="mt-2 text-xs leading-relaxed text-slate-600">
                Integrated factory management connecting field sales orders, GST billing, dispatch, ledger-based inventory, BOM production, costing, and audit reports.
              </p>
            </div>

            <div className="mt-6">
              <div className="text-[11px] font-semibold uppercase tracking-wider text-slate-500 mb-2.5">
                Demo Role Accounts (Development Mode)
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {DEV_DEMO_ACCOUNTS.map((acc) => (
                  <button
                    key={acc.username}
                    type="button"
                    onClick={() => quickFill(acc.username)}
                    className="text-left p-2.5 rounded-md bg-white hover:bg-blue-50 border border-slate-200 hover:border-blue-300 transition-colors"
                  >
                    <div className="text-xs font-semibold text-slate-800">{acc.label}</div>
                    <div className="text-[11px] text-slate-500 font-mono">{acc.username}</div>
                  </button>
                ))}
              </div>
            </div>
          </div>
        )}

        {/* Right / Main light ERP login form */}
        <div className="p-7 flex flex-col justify-center bg-white">
          {!showDemoPanel && (
            <div className="flex items-center gap-2 text-blue-700 mb-4">
              <div className="w-7 h-7 rounded-md bg-blue-600 text-white flex items-center justify-center">
                <Factory className="w-4 h-4" />
              </div>
              <span className="text-xs font-semibold uppercase tracking-wider">Cauvery Snacks ERP</span>
            </div>
          )}

          <h2 className="text-lg font-bold text-slate-900">Sign in to ERP</h2>
          <p className="text-xs text-slate-500 mt-1 mb-5">Enter your username or email and password to continue.</p>

          {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

          <form onSubmit={handleSubmit(onSubmit)} className="space-y-4">
            <div>
              <label className="block text-xs font-semibold text-slate-700 uppercase mb-1">
                Username or Email
              </label>
              <div className="relative">
                <UserIcon className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input
                  {...register('username')}
                  autoComplete="username"
                  placeholder="e.g. admin or admin@cauverysnacks.in"
                  className="w-full pl-9 pr-3 py-2 border border-slate-300 rounded-md text-sm text-slate-900 bg-white focus:outline-none focus:ring-2 focus:ring-blue-500"
                />
              </div>
              {errors.username && <p className="text-xs text-rose-600 mt-1">{errors.username.message}</p>}
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700 uppercase mb-1">Password</label>
              <div className="relative">
                <Lock className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input
                  type={showPassword ? 'text' : 'password'}
                  {...register('password')}
                  autoComplete="current-password"
                  placeholder="••••••••"
                  className="w-full pl-9 pr-10 py-2 border border-slate-300 rounded-md text-sm text-slate-900 bg-white focus:outline-none focus:ring-2 focus:ring-blue-500"
                />
                <button
                  type="button"
                  onClick={() => setShowPassword((prev) => !prev)}
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                  className="absolute right-2.5 top-2 p-0.5 text-slate-400 hover:text-slate-600"
                >
                  {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                </button>
              </div>
              {errors.password && <p className="text-xs text-rose-600 mt-1">{errors.password.message}</p>}
            </div>

            <button
              type="submit"
              disabled={loading}
              className="w-full py-2.5 px-4 bg-blue-600 hover:bg-blue-700 disabled:bg-blue-400 text-white font-semibold rounded-md text-sm transition-colors"
            >
              {loading ? 'Signing in...' : 'Sign In'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
