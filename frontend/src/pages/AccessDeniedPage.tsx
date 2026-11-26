import { Link } from 'react-router-dom';
import { ShieldAlert } from 'lucide-react';
import { useAuth } from '../contexts/AuthContext';

export default function AccessDeniedPage() {
  const { user } = useAuth();

  let homePath = '/dashboard';
  if (user?.roles.includes('SALESMAN') && user.roles.length === 1) {
    homePath = '/orders/new';
  } else if (user?.roles.includes('PRODUCTION_SUPERVISOR') && user.roles.length === 1) {
    homePath = '/production';
  } else if (user?.roles.includes('ACCOUNTANT_AUDITOR') && user.roles.length === 1) {
    homePath = '/reports';
  }

  return (
    <div className="min-h-[60vh] flex items-center justify-center">
      <div className="max-w-md w-full bg-white rounded-lg border border-slate-200 p-6 text-center shadow-sm">
        <ShieldAlert className="w-10 h-10 text-rose-600 mx-auto mb-3" />
        <h2 className="text-lg font-bold text-slate-900">Access Denied</h2>
        <p className="mt-1.5 text-sm text-slate-600">
          Your current role does not have permission to view this screen.
        </p>
        <Link
          to={homePath}
          className="mt-4 inline-block px-4 py-2 bg-blue-600 text-white text-xs font-semibold rounded-md hover:bg-blue-700"
        >
          Return to Home
        </Link>
      </div>
    </div>
  );
}
