import React from 'react';
import { AlertCircle, CheckCircle2, Loader2 } from 'lucide-react';

export function formatInr(val?: number | null): string {
  if (val === undefined || val === null) return '₹0.00';
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(val);
}

export function formatQty(val?: number | null): string {
  if (val === undefined || val === null) return '0';
  return Number(val).toLocaleString('en-IN', { maximumFractionDigits: 4 });
}

export function StatusBadge({ status }: { status: string }) {
  const s = (status || '').toUpperCase();
  let cls = 'bg-slate-100 text-slate-700 border-slate-200';
  if (['POSTED', 'DISPATCHED', 'PAID', 'RECEIVED', 'APPROVED', 'CONFIRMED', 'OK'].includes(s)) {
    cls = 'bg-emerald-50 text-emerald-700 border-emerald-200';
  } else if (['SUBMITTED', 'MATERIALS_ISSUED', 'PARTIALLY_PAID', 'PARTIALLY_DISPATCHED', 'INVOICED', 'CREATED', 'DRAFT'].includes(s)) {
    cls = 'bg-blue-50 text-blue-700 border-blue-200';
  } else if (['REJECTED', 'CANCELLED', 'FLAGGED', 'LOW'].includes(s)) {
    cls = 'bg-rose-50 text-rose-700 border-rose-200';
  }
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border ${cls}`}>
      {status}
    </span>
  );
}

export function KpiCard({
  label,
  value,
  subtext,
  accent = 'slate',
  icon,
}: {
  label: string;
  value: string;
  subtext?: string;
  accent?: 'slate' | 'blue' | 'emerald' | 'amber' | 'rose';
  icon?: React.ReactNode;
}) {
  const accentBorder = {
    slate: 'border-slate-200',
    blue: 'border-l-4 border-l-blue-600 border-slate-200',
    emerald: 'border-l-4 border-l-emerald-600 border-slate-200',
    amber: 'border-l-4 border-l-amber-500 border-slate-200',
    rose: 'border-l-4 border-l-rose-600 border-slate-200',
  }[accent];

  return (
    <div className={`bg-white rounded-lg border ${accentBorder} p-4 shadow-sm`}>
      <div className="flex items-center justify-between">
        <span className="text-xs font-medium uppercase tracking-wider text-slate-500">{label}</span>
        {icon && <span className="text-slate-400">{icon}</span>}
      </div>
      <div className="mt-1.5 text-xl font-bold text-slate-900 tabular-nums">{value}</div>
      {subtext && <div className="mt-1 text-xs text-slate-500">{subtext}</div>}
    </div>
  );
}

export function LoadingSpinner({ label = 'Loading data...' }: { label?: string }) {
  return (
    <div className="flex items-center justify-center py-12 text-slate-500 gap-2 text-sm">
      <Loader2 className="w-5 h-5 animate-spin text-blue-600" />
      <span>{label}</span>
    </div>
  );
}

export function AlertBanner({
  type,
  message,
  onDismiss,
}: {
  type: 'error' | 'success';
  message: string;
  onDismiss?: () => void;
}) {
  const isError = type === 'error';
  return (
    <div
      className={`flex items-start gap-2.5 p-3.5 rounded-lg border text-sm mb-4 ${
        isError
          ? 'bg-rose-50 border-rose-200 text-rose-800'
          : 'bg-emerald-50 border-emerald-200 text-emerald-800'
      }`}
    >
      {isError ? <AlertCircle className="w-4 h-4 mt-0.5 shrink-0" /> : <CheckCircle2 className="w-4 h-4 mt-0.5 shrink-0" />}
      <div className="flex-1">{message}</div>
      {onDismiss && (
        <button onClick={onDismiss} className="text-xs underline ml-2">
          Dismiss
        </button>
      )}
    </div>
  );
}
