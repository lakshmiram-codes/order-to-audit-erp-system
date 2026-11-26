import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowLeft,
  CheckCircle2,
  ClipboardCheck,
  Edit3,
  PackageCheck,
  Play,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import {
  ApiResponse,
  ProductionAvailability,
  ProductionRun,
  ProductionRunStatus,
  ProductionVariance,
  StockLedgerEntry,
  VarianceStatus,
} from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner } from '../../components/ui';

function RunStatusPill({ status }: { status: ProductionRunStatus }) {
  const cls: Record<ProductionRunStatus, string> = {
    DRAFT: 'bg-blue-50 text-blue-700 border-blue-200',
    PLANNED: 'bg-indigo-50 text-indigo-700 border-indigo-200',
    CREATED: 'bg-blue-50 text-blue-700 border-blue-200',
    IN_PROGRESS: 'bg-amber-50 text-amber-800 border-amber-200',
    MATERIALS_ISSUED: 'bg-amber-50 text-amber-800 border-amber-200',
    COMPLETED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    POSTED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    CANCELLED: 'bg-rose-50 text-rose-700 border-rose-200',
  };
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border ${cls[status] || cls.DRAFT}`}>
      {status}
    </span>
  );
}

function VariancePill({ status }: { status: VarianceStatus }) {
  if (status === 'ABOVE_TOLERANCE') {
    return (
      <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-xs font-medium border bg-rose-50 text-rose-700 border-rose-200">
        <AlertTriangle className="w-3 h-3" /> ABOVE_TOLERANCE
      </span>
    );
  }
  if (status === 'WITHIN_TOLERANCE') {
    return (
      <span className="inline-flex px-2 py-0.5 rounded-full text-xs font-medium border bg-emerald-50 text-emerald-700 border-emerald-200">
        WITHIN_TOLERANCE
      </span>
    );
  }
  return (
    <span className="inline-flex px-2 py-0.5 rounded-full text-xs font-medium border bg-slate-100 text-slate-600 border-slate-200">
      NOT_APPLICABLE
    </span>
  );
}

interface ActualRowInput {
  inventoryItemId: number;
  actualConsumedQty: string;
  wastageQty: string;
  returnedQty: string;
  unitCode: string;
  remarks: string;
}

export default function ProductionDetailsPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const canManage = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');

  const [run, setRun] = useState<ProductionRun | null>(null);
  const [availability, setAvailability] = useState<ProductionAvailability | null>(null);
  const [variance, setVariance] = useState<ProductionVariance | null>(null);
  const [ledger, setLedger] = useState<StockLedgerEntry[]>([]);

  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  // Material Actuals state
  const [actualRows, setActualRows] = useState<ActualRowInput[]>([]);

  // Output state
  const [goodOutputQty, setGoodOutputQty] = useState('');
  const [rejectedOutputQty, setRejectedOutputQty] = useState('0');
  const [outputRemarks, setOutputRemarks] = useState('');

  // Completion / Cancel state
  const [completionNotes, setCompletionNotes] = useState('');
  const [showCancelBox, setShowCancelBox] = useState(false);
  const [cancelReason, setCancelReason] = useState('');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const [runRes, availRes, varRes, ledRes] = await Promise.all([
        api.get<ApiResponse<ProductionRun>>(`/production/${id}`),
        api.get<ApiResponse<ProductionAvailability>>(`/production/${id}/availability`),
        api.get<ApiResponse<ProductionVariance>>(`/production/${id}/variance`),
        api.get<ApiResponse<StockLedgerEntry[]>>(`/production/${id}/ledger`),
      ]);
      const r = runRes.data.data;
      setRun(r);
      setAvailability(availRes.data.data);
      setVariance(varRes.data.data);
      setLedger(ledRes.data.data);

      setActualRows(
        r.materialIssues.map((mi) => ({
          inventoryItemId: mi.inventoryItemId,
          actualConsumedQty: String(
            r.actualsRecorded || mi.actualConsumedQty > 0 ? mi.actualConsumedQty : mi.issuedQty || mi.plannedQty
          ),
          wastageQty: String(mi.wastageQty ?? 0),
          returnedQty: String(mi.returnedQty ?? 0),
          unitCode: mi.unitCode,
          remarks: mi.remarks || '',
        }))
      );
      setGoodOutputQty(String(r.actualGoodOutput ?? r.expectedOutputQty));
      setRejectedOutputQty(String(r.damagedOutputQty ?? 0));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [id]);

  const handleStart = async () => {
    if (!run) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/production/${run.id}/start`);
      setSuccess(`Production ${run.runNumber} started and planned materials issued from inventory.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleSaveActuals = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!run) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await api.put(`/production/${run.id}/materials/actual`, {
        items: actualRows.map((row) => ({
          inventoryItemId: row.inventoryItemId,
          actualConsumedQty: Number(row.actualConsumedQty),
          wastageQty: Number(row.wastageQty || 0),
          returnedQty: Number(row.returnedQty || 0),
          unitCode: row.unitCode,
          remarks: row.remarks.trim() || null,
        })),
      });
      setSuccess('Actual material consumption, wastage, and returns validated and saved.');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleSaveOutput = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!run) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await api.put(`/production/${run.id}/output`, {
        goodOutputQty: Number(goodOutputQty),
        rejectedOutputQty: Number(rejectedOutputQty || 0),
        unitCode: run.expectedOutputUnitCode,
        remarks: outputRemarks.trim() || null,
        allowYieldOverrun: false,
      });
      setSuccess('Production output recorded cleanly.');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleComplete = async () => {
    if (!run) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/production/${run.id}/complete`, {
        completionNotes: completionNotes.trim() || null,
      });
      setSuccess(`Production ${run.runNumber} completed! Finished goods inventory and variance finalized.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleCancel = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!run) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/production/${run.id}/cancel`, {
        reason: cancelReason.trim() || 'Cancelled by supervisor',
      });
      setShowCancelBox(false);
      setCancelReason('');
      setSuccess(`Production run ${run.runNumber} cancelled.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner label="Loading production run details..." />;
  if (!run) {
    return (
      <div className="space-y-4">
        <Link to="/production" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to Production Runs
        </Link>
        <AlertBanner type="error" message={error || 'Production run not found'} />
      </div>
    );
  }

  const isDraftStage = ['DRAFT', 'PLANNED', 'CREATED'].includes(run.status);
  const isInProgressStage = ['IN_PROGRESS', 'MATERIALS_ISSUED'].includes(run.status);
  const isFinalized = ['COMPLETED', 'POSTED'].includes(run.status);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <Link to="/production" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-600 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Back to Production Runs
          </Link>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-xl font-bold text-slate-900 font-mono">{run.runNumber}</h1>
            <RunStatusPill status={run.status} />
            {run.packLabel && (
              <span className="px-2.5 py-0.5 rounded-full text-xs font-medium bg-indigo-50 text-indigo-700 border border-indigo-200">
                {run.packLabel}
              </span>
            )}
          </div>
          <p className="text-sm text-slate-500 mt-0.5">
            Product: <strong className="text-slate-800">{run.productName}</strong> • BOM Snapshot:{' '}
            <Link to={`/bom/${run.bomId}`} className="text-blue-600 hover:underline font-mono">
              {run.bomCode} v{run.bomVersion}
            </Link>
          </p>
        </div>

        {canManage ? (
          <div className="flex flex-wrap items-center gap-2">
            {isDraftStage && (
              <>
                <Link
                  to={`/production/${run.id}/edit`}
                  className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 text-xs font-medium rounded-lg"
                >
                  <Edit3 className="w-4 h-4" /> Edit Plan
                </Link>
                <button
                  onClick={handleStart}
                  disabled={busy || Boolean(availability && !availability.allSufficient)}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white text-xs font-medium rounded-lg disabled:opacity-50"
                >
                  <Play className="w-4 h-4" /> Start & Issue Materials
                </button>
              </>
            )}
            {(isDraftStage || isInProgressStage) && (
              <button
                onClick={() => setShowCancelBox((v) => !v)}
                disabled={busy}
                className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-rose-300 hover:bg-rose-50 text-rose-700 text-xs font-medium rounded-lg"
              >
                <XCircle className="w-4 h-4" /> Cancel Run
              </button>
            )}
          </div>
        ) : (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only mode
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {showCancelBox && canManage && !isFinalized && run.status !== 'CANCELLED' && (
        <form onSubmit={handleCancel} className="bg-white rounded-lg border border-rose-200 p-4 shadow-sm space-y-3">
          <h3 className="text-sm font-semibold text-rose-800">Cancel Production Run</h3>
          <p className="text-xs text-slate-600">
            {isInProgressStage
              ? 'Any materials already issued to this run will be reversed back into inventory via STOCK_REVERSAL.'
              : 'Draft/planned run will be marked CANCELLED cleanly.'}
          </p>
          <div className="flex flex-wrap gap-2">
            <input
              type="text"
              value={cancelReason}
              onChange={(e) => setCancelReason(e.target.value)}
              placeholder="Cancellation reason"
              className="flex-1 min-w-[240px] border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
            />
            <button type="submit" disabled={busy} className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white text-sm font-medium rounded-lg">
              Confirm Cancel
            </button>
          </div>
        </form>
      )}

      {/* Timeline & Header Summary */}
      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4 bg-white rounded-lg border border-slate-200 p-4 shadow-sm text-sm">
        <div>
          <span className="text-xs uppercase text-slate-400">Planned Output</span>
          <div className="font-semibold text-slate-900 mt-0.5">
            {formatQty(run.expectedOutputQty)} {run.expectedOutputUnitCode}
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Good / Rejected</span>
          <div className="font-semibold text-slate-900 mt-0.5">
            {run.actualGoodOutput != null ? `${formatQty(run.actualGoodOutput)} good` : '—'}
            {run.damagedOutputQty > 0 ? ` / ${formatQty(run.damagedOutputQty)} rej` : ''}
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Supervisor</span>
          <div className="font-medium text-slate-900 mt-0.5">{run.supervisorName}</div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Started At</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {run.startedAt ? run.startedAt.replace('T', ' ').slice(0, 16) : 'Not started'}
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Completed At</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {run.completedAt ? run.completedAt.replace('T', ' ').slice(0, 16) : 'Pending'}
          </div>
        </div>
        {run.notes && (
          <div className="sm:col-span-2 lg:col-span-5 pt-2 border-t border-slate-100 text-slate-700">
            <span className="text-xs uppercase text-slate-400">Notes: </span>
            {run.notes}
          </div>
        )}
      </div>

      {/* Material Availability Screen (Pre-Start) */}
      {isDraftStage && availability && (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-4 py-3 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold text-slate-900">Inventory Availability Check</h2>
              <p className="text-xs text-slate-500">
                Production cannot start unless all required BOM materials have sufficient un-negative stock
              </p>
            </div>
            <span
              className={`px-2.5 py-0.5 rounded-full text-xs font-medium border ${
                availability.allSufficient
                  ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                  : 'bg-rose-50 text-rose-700 border-rose-200'
              }`}
            >
              {availability.allSufficient ? 'ALL MATERIALS AVAILABLE' : 'SHORTAGE DETECTED — START BLOCKED'}
            </span>
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2 text-left">Material</th>
                  <th className="px-3 py-2 text-right">Required</th>
                  <th className="px-3 py-2 text-right">Available</th>
                  <th className="px-3 py-2 text-right">Shortage</th>
                  <th className="px-4 py-2 text-center">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {availability.materials.map((m) => (
                  <tr key={m.inventoryItemId}>
                    <td className="px-4 py-2 font-medium text-slate-900">
                      {m.itemName} <span className="text-xs font-mono text-slate-500">({m.itemCode})</span>
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums">
                      {formatQty(m.requiredQty)} {m.unitCode}
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums">
                      {formatQty(m.availableQty)} {m.unitCode}
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums font-semibold text-rose-700">
                      {m.shortageQty > 0 ? `${formatQty(m.shortageQty)} ${m.unitCode}` : '—'}
                    </td>
                    <td className="px-4 py-2 text-center">
                      <span
                        className={`inline-flex px-2 py-0.5 rounded-full text-xs font-medium border ${
                          m.sufficient
                            ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                            : 'bg-rose-50 text-rose-700 border-rose-200'
                        }`}
                      >
                        {m.sufficient ? 'SUFFICIENT' : 'INSUFFICIENT'}
                      </span>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Material Actuals Form (In Progress) */}
      {isInProgressStage && canManage && (
        <form onSubmit={handleSaveActuals} className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
                <ClipboardCheck className="w-4 h-4 text-blue-600" /> Step 1: Record Actual Material Consumption
              </h2>
              <p className="text-xs text-slate-500">
                Enter actual consumed qty (includes any damaged packaging if counted inside consumed), damaged/wasted breakdown, and returned unused qty.
              </p>
            </div>
            <button
              type="submit"
              disabled={busy}
              className="px-3.5 py-1.5 bg-blue-600 hover:bg-blue-700 text-white text-xs font-medium rounded-lg"
            >
              Save Actuals
            </button>
          </div>
          <div className="overflow-x-auto border border-slate-200 rounded-lg">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-3 py-2 text-left">Material</th>
                  <th className="px-3 py-2 text-right">Planned</th>
                  <th className="px-3 py-2 text-right">Issued</th>
                  <th className="px-3 py-2 text-left">Actual Consumed *</th>
                  <th className="px-3 py-2 text-left">Damaged / Wasted</th>
                  <th className="px-3 py-2 text-left">Returned Unused</th>
                  <th className="px-3 py-2 text-left">Remarks</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {run.materialIssues.map((mi, idx) => {
                  const row = actualRows[idx];
                  if (!row) return null;
                  return (
                    <tr key={mi.id}>
                      <td className="px-3 py-2 font-medium text-slate-900">
                        {mi.itemName}
                        <div className="text-xs text-slate-500">{mi.itemRole} ({mi.unitCode})</div>
                      </td>
                      <td className="px-3 py-2 text-right tabular-nums">{formatQty(mi.plannedQty)}</td>
                      <td className="px-3 py-2 text-right tabular-nums font-medium">{formatQty(mi.issuedQty)}</td>
                      <td className="px-3 py-2 w-32">
                        <input
                          type="number"
                          step="0.0001"
                          min="0"
                          required
                          value={row.actualConsumedQty}
                          onChange={(e) =>
                            setActualRows((prev) =>
                              prev.map((r, i) => (i === idx ? { ...r, actualConsumedQty: e.target.value } : r))
                            )
                          }
                          className="w-full border border-slate-300 rounded px-2 py-1 text-xs"
                        />
                      </td>
                      <td className="px-3 py-2 w-32">
                        <input
                          type="number"
                          step="0.0001"
                          min="0"
                          value={row.wastageQty}
                          onChange={(e) =>
                            setActualRows((prev) =>
                              prev.map((r, i) => (i === idx ? { ...r, wastageQty: e.target.value } : r))
                            )
                          }
                          className="w-full border border-slate-300 rounded px-2 py-1 text-xs"
                        />
                      </td>
                      <td className="px-3 py-2 w-32">
                        <input
                          type="number"
                          step="0.0001"
                          min="0"
                          value={row.returnedQty}
                          onChange={(e) =>
                            setActualRows((prev) =>
                              prev.map((r, i) => (i === idx ? { ...r, returnedQty: e.target.value } : r))
                            )
                          }
                          className="w-full border border-slate-300 rounded px-2 py-1 text-xs"
                        />
                      </td>
                      <td className="px-3 py-2">
                        <input
                          type="text"
                          value={row.remarks}
                          onChange={(e) =>
                            setActualRows((prev) =>
                              prev.map((r, i) => (i === idx ? { ...r, remarks: e.target.value } : r))
                            )
                          }
                          placeholder="Optional note"
                          className="w-full border border-slate-300 rounded px-2 py-1 text-xs"
                        />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </form>
      )}

      {/* Production Output & Completion Forms (In Progress) */}
      {isInProgressStage && canManage && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          <form onSubmit={handleSaveOutput} className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-3">
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <PackageCheck className="w-4 h-4 text-blue-600" /> Step 2: Record Production Output
            </h2>
            <div className="grid grid-cols-2 gap-3">
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">
                  Good Output Qty ({run.expectedOutputUnitCode}) *
                </label>
                <input
                  type="number"
                  step="0.0001"
                  min="0"
                  required
                  value={goodOutputQty}
                  onChange={(e) => setGoodOutputQty(e.target.value)}
                  className="w-full border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">
                  Rejected Output Qty (Excluded from sellable stock)
                </label>
                <input
                  type="number"
                  step="0.0001"
                  min="0"
                  value={rejectedOutputQty}
                  onChange={(e) => setRejectedOutputQty(e.target.value)}
                  className="w-full border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
                />
              </div>
              <div className="col-span-2">
                <label className="block text-xs font-medium text-slate-700 mb-1">Output Remarks</label>
                <input
                  type="text"
                  value={outputRemarks}
                  onChange={(e) => setOutputRemarks(e.target.value)}
                  placeholder="Yield explanation or quality notes"
                  className="w-full border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
                />
              </div>
            </div>
            <button type="submit" disabled={busy} className="px-4 py-1.5 bg-blue-600 hover:bg-blue-700 text-white text-xs font-medium rounded-lg">
              Save Output
            </button>
          </form>

          <div className="bg-white rounded-lg border border-emerald-200 p-4 shadow-sm space-y-3">
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <CheckCircle2 className="w-4 h-4 text-emerald-600" /> Step 3: Finalize & Complete Production
            </h2>
            <p className="text-xs text-slate-600">
              Atomically settles material returns/extra draws, adds good output to finished-goods stock, and locks variance figures.
            </p>
            <div className="text-xs text-slate-700 space-y-1">
              <div>
                Actuals recorded:{' '}
                <strong className={run.actualsRecorded ? 'text-emerald-700' : 'text-rose-700'}>
                  {run.actualsRecorded ? 'YES' : 'PENDING (Save Step 1 first)'}
                </strong>
              </div>
              <div>
                Output recorded:{' '}
                <strong className={run.actualGoodOutput != null ? 'text-emerald-700' : 'text-rose-700'}>
                  {run.actualGoodOutput != null ? `${formatQty(run.actualGoodOutput)} ${run.expectedOutputUnitCode}` : 'PENDING (Save Step 2 first)'}
                </strong>
              </div>
            </div>
            <input
              type="text"
              value={completionNotes}
              onChange={(e) => setCompletionNotes(e.target.value)}
              placeholder="Optional completion sign-off notes"
              className="w-full border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
            />
            <button
              type="button"
              onClick={handleComplete}
              disabled={busy || !run.actualsRecorded || run.actualGoodOutput == null}
              className="inline-flex items-center gap-1.5 px-4 py-2 bg-emerald-600 hover:bg-emerald-700 text-white text-sm font-medium rounded-lg disabled:opacity-50"
            >
              <ShieldCheck className="w-4 h-4" /> Complete Production Run
            </button>
          </div>
        </div>
      )}

      {/* Variance Analysis */}
      {variance && (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-4 py-3 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h2 className="text-sm font-semibold text-slate-900">Production Variance Analysis</h2>
              <p className="text-xs text-slate-500">
                Configurable tolerance threshold: ±{variance.tolerancePct}%
              </p>
            </div>
            <div className="flex items-center gap-2">
              <span className="text-xs text-slate-500">Yield Status:</span>
              <VariancePill status={variance.yieldStatus} />
            </div>
          </div>

          <div className="grid grid-cols-2 sm:grid-cols-5 gap-3 p-4 bg-slate-50/70 border-b border-slate-200 text-sm">
            <div>
              <span className="text-xs text-slate-500">Expected Output</span>
              <div className="font-semibold text-slate-900">{formatQty(variance.expectedOutputQty)} {variance.outputUnitCode}</div>
            </div>
            <div>
              <span className="text-xs text-slate-500">Actual Good Output</span>
              <div className="font-semibold text-slate-900">
                {variance.actualGoodOutput != null ? `${formatQty(variance.actualGoodOutput)} ${variance.outputUnitCode}` : '—'}
              </div>
            </div>
            <div>
              <span className="text-xs text-slate-500">Rejected Output</span>
              <div className="font-semibold text-slate-900">{formatQty(variance.rejectedOutputQty)} {variance.outputUnitCode}</div>
            </div>
            <div>
              <span className="text-xs text-slate-500">Output Shortfall</span>
              <div className="font-semibold text-slate-900">{formatQty(variance.outputShortfallQty)} {variance.outputUnitCode}</div>
            </div>
            <div>
              <span className="text-xs text-slate-500">Yield Variance %</span>
              <div className={`font-bold ${variance.yieldAlert ? 'text-rose-700' : 'text-slate-900'}`}>
                {variance.yieldVariancePct != null ? `${variance.yieldVariancePct}%` : '—'}
              </div>
            </div>
          </div>

          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2 text-left">Material</th>
                  <th className="px-3 py-2 text-right">Planned</th>
                  <th className="px-3 py-2 text-right">Issued</th>
                  <th className="px-3 py-2 text-right">Actual Consumed</th>
                  <th className="px-3 py-2 text-right">Damaged</th>
                  <th className="px-3 py-2 text-right">Returned</th>
                  <th className="px-3 py-2 text-right">Variance</th>
                  <th className="px-3 py-2 text-right">Var %</th>
                  <th className="px-4 py-2 text-center">Tolerance Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {variance.materials.map((m) => (
                  <tr key={m.inventoryItemId}>
                    <td className="px-4 py-2 font-medium text-slate-900">
                      <Link to={`/inventory/${m.inventoryItemId}`} className="text-blue-600 hover:underline">
                        {m.itemName}
                      </Link>
                      <div className="text-xs text-slate-500">{m.itemRole}</div>
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatQty(m.plannedQty)} {m.unitCode}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatQty(m.issuedQty)} {m.unitCode}</td>
                    <td className="px-3 py-2 text-right font-semibold tabular-nums">{formatQty(m.actualConsumedQty)} {m.unitCode}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatQty(m.damagedQty)}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatQty(m.returnedQty)}</td>
                    <td className="px-3 py-2 text-right tabular-nums">
                      {m.varianceQty > 0 ? `+${formatQty(m.varianceQty)}` : formatQty(m.varianceQty)}
                    </td>
                    <td className={`px-3 py-2 text-right font-semibold tabular-nums ${m.varianceStatus === 'ABOVE_TOLERANCE' ? 'text-rose-700' : ''}`}>
                      {m.variancePct > 0 ? `+${m.variancePct}%` : `${m.variancePct}%`}
                    </td>
                    <td className="px-4 py-2 text-center">
                      <VariancePill status={m.varianceStatus} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Stock Ledger Traceability */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200">
          <h2 className="text-sm font-semibold text-slate-900">Inventory Ledger Traceability</h2>
          <p className="text-xs text-slate-500">All immutable stock_ledger entries generated by {run.runNumber}</p>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-3 py-2 text-left">Txn Type</th>
                <th className="px-3 py-2 text-left">Material</th>
                <th className="px-3 py-2 text-right">Qty In</th>
                <th className="px-3 py-2 text-right">Qty Out</th>
                <th className="px-3 py-2 text-right">Balance After</th>
                <th className="px-3 py-2 text-right">Unit Cost</th>
                <th className="px-3 py-2 text-right">Value</th>
                <th className="px-3 py-2 text-left">User</th>
                <th className="px-3 py-2 text-left">Remarks</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {ledger.length === 0 ? (
                <tr>
                  <td colSpan={9} className="px-4 py-6 text-center text-slate-400">
                    No inventory ledger entries posted yet for this run.
                  </td>
                </tr>
              ) : (
                ledger.map((l) => (
                  <tr key={l.id}>
                    <td className="px-3 py-2">
                      <span className="font-mono text-xs px-1.5 py-0.5 bg-slate-100 text-slate-700 rounded">
                        {l.transactionType}
                      </span>
                    </td>
                    <td className="px-3 py-2 font-medium text-slate-900">{l.itemName}</td>
                    <td className="px-3 py-2 text-right font-semibold tabular-nums text-emerald-700">
                      {l.quantityIn > 0 ? `+${formatQty(l.quantityIn)} ${l.unitCode}` : '—'}
                    </td>
                    <td className="px-3 py-2 text-right font-semibold tabular-nums text-rose-700">
                      {l.quantityOut > 0 ? `-${formatQty(l.quantityOut)} ${l.unitCode}` : '—'}
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatQty(l.balanceAfter)}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{formatInr(l.unitCost)}</td>
                    <td className="px-3 py-2 text-right font-medium tabular-nums">{formatInr(l.totalCost)}</td>
                    <td className="px-3 py-2 text-xs text-slate-600">{l.createdByUsername}</td>
                    <td className="px-3 py-2 text-xs text-slate-500">{l.remarks || '—'}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
