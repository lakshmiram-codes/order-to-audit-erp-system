import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { z } from 'zod';
import { zodResolver } from '@hookform/resolvers/zod';
import { Factory, Lock, User as UserIcon } from 'lucide-react';
import { useAuth } from '../contexts/AuthContext';
import { extractErrorMessage } from '../api/client';
import { AlertBanner } from '../components/ui';

const loginSchema = z.object({
  username: z.string().min(1, 'Username is required'),
  password: z.string().min(1, 'Password is required'),
});

type LoginForm = z.infer<typeof loginSchema>;

const DEMO_ACCOUNTS = [
  { label: 'Salesman A (Mobile)', username: 'salesman_a', role: 'SALESMAN' },
  { label: 'Salesman B (Mobile)', username: 'salesman_b', role: 'SALESMAN' },
  { label: 'Factory Admin', username: 'admin', role: 'ADMIN' },
  { label: 'Production Supervisor', username: 'supervisor', role: 'PRODUCTION_SUPERVISOR' },
  { label: 'Accountant / Auditor', username: 'auditor', role: 'ACCOUNTANT_AUDITOR' },
  { label: 'Owner', username: 'owner', role: 'OWNER' },
];

export default function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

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
      if (u.roles.includes('SALESMAN')) {
        navigate('/orders/new');
      } else if (u.roles.includes('PRODUCTION_SUPERVISOR')) {
        navigate('/production');
      } else if (u.roles.includes('ACCOUNTANT_AUDITOR')) {
        navigate('/reports');
      } else {
        navigate('/dashboard');
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  const quickFill = (username: string) => {
    setValue('username', username);
    setValue('password', 'Password@123');
  };

  return (
    <div className="min-h-screen bg-slate-100 flex items-center justify-center p-4">
      <div className="max-w-4xl w-full grid md:grid-cols-2 bg-white rounded-2xl border border-slate-200 shadow-lg overflow-hidden">
        {/* Left branding & credentials */}
        <div className="bg-slate-900 text-slate-100 p-8 flex flex-col justify-between">
          <div>
            <div className="flex items-center gap-2.5 text-blue-400 mb-3">
              <Factory className="w-6 h-6" />
              <span className="text-xs font-semibold uppercase tracking-widest">NIT Trichy Winter Internship 2026</span>
            </div>
            <h1 className="text-2xl font-bold text-white">Cauvery Snacks ERP</h1>
            <p className="mt-2 text-sm text-slate-300">
              Integrated Order-to-Audit Manufacturing System connecting field sales, GST billing, dispatch, BOM production, costing, and audit reports.
            </p>
          </div>

          <div className="mt-8">
            <div className="text-xs font-semibold uppercase tracking-wider text-slate-400 mb-3">
              Demo Role Accounts (Password: <code className="text-blue-300">Password@123</code>)
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
              {DEMO_ACCOUNTS.map((acc) => (
                <button
                  key={acc.username}
                  type="button"
                  onClick={() => quickFill(acc.username)}
                  className="text-left p-2.5 rounded-lg bg-slate-800 hover:bg-slate-700 border border-slate-700 transition-colors"
                >
                  <div className="text-xs font-semibold text-white">{acc.label}</div>
                  <div className="text-[11px] text-slate-400 font-mono">{acc.username}</div>
                </button>
              ))}
            </div>
          </div>
        </div>

        {/* Right login form */}
        <div className="p-8 flex flex-col justify-center">
          <h2 className="text-xl font-bold text-slate-900">Sign in to your workspace</h2>
          <p className="text-sm text-slate-500 mt-1 mb-6">Enter your credentials or click a demo role on the left.</p>

          {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

          <form onSubmit={handleSubmit(onSubmit)} className="space-y-4">
            <div>
              <label className="block text-xs font-semibold text-slate-700 uppercase mb-1">Username</label>
              <div className="relative">
                <UserIcon className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input
                  {...register('username')}
                  placeholder="e.g. admin, salesman_a, supervisor"
                  className="w-full pl-9 pr-3 py-2 border border-slate-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
                />
              </div>
              {errors.username && <p className="text-xs text-rose-600 mt-1">{errors.username.message}</p>}
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700 uppercase mb-1">Password</label>
              <div className="relative">
                <Lock className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                <input
                  type="password"
                  {...register('password')}
                  placeholder="••••••••"
                  className="w-full pl-9 pr-3 py-2 border border-slate-300 rounded-lg text-sm focus:outline-none focus:ring-2 focus:ring-blue-500"
                />
              </div>
              {errors.password && <p className="text-xs text-rose-600 mt-1">{errors.password.message}</p>}
            </div>

            <button
              type="submit"
              disabled={loading}
              className="w-full py-2.5 px-4 bg-blue-600 hover:bg-blue-700 disabled:bg-blue-400 text-white font-semibold rounded-lg text-sm transition-colors"
            >
              {loading ? 'Signing in...' : 'Sign In'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
