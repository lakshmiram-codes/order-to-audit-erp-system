import React, { useEffect, useState } from 'react';
import { Lock, RefreshCw } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, CostingRecord } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function CostingPage() {
  const { hasRole } = useAuth();
  const canMutate = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');

  const [records, setRecords] = useState<CostingRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [busyRunId, setBusyRunId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const load = () => {
    setLoading(true);
    api
      .get<ApiResponse<CostingRecord[]>>('/costing')
      .then((res) => setRecords(res.data.data))
      .catch((err) => setError(extractErrorMessage(err)))
      .finally(() => setLoading(false));
  };

  useEffect(() => {
    load();
  }, []);

  const handleRecalculate = async (runId: number) => {
    setBusyRunId(runId);
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/costing/run/${runId}/recalculate`);
      setSuccess('Provisional costing recalculated.');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusyRunId(null);
    }
  };

  const handleFinalize = async (runId: number, runNumber: string) => {
    setBusyRunId(runId);
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/costing/run/${runId}/finalize`);
      setSuccess(`Costing for ${runNumber} finalized and locked.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusyRunId(null);
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-bold text-slate-900">Production Costing, Variance &amp; Finalization</h1>
        <p className="text-sm text-slate-500">
          Carrying-value raw material &amp; packaging valuation + direct run overheads vs planned BOM cost, with controlled snapshot finalization
        </p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Run No</th>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Product</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3 text-right">Raw Mat</th>
                <th className="px-4 py-3 text-right">Packaging</th>
                <th className="px-4 py-3 text-right">Overheads</th>
                <th className="px-4 py-3 text-right">Planned Cost</th>
                <th className="px-4 py-3 text-right">Actual Cost</th>
                <th className="px-4 py-3 text-right">Variance</th>
                <th className="px-4 py-3 text-right">Good Output</th>
                <th className="px-4 py-3 text-right">Cost / Pkt</th>
                <th className="px-4 py-3 text-right">Est. Margin</th>
                {canMutate && <th className="px-4 py-3 text-right">Controls</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {records.length === 0 ? (
                <tr><td colSpan={canMutate ? 14 : 13} className="px-4 py-8 text-center text-slate-400">No posted production runs yet.</td></tr>
              ) : (
                records.map((c) => {
                  const overheads = Number(c.labourCost || 0) + Number(c.gasPowerCost || 0) + Number(c.otherOverheadCost || 0);
                  return (
                    <tr key={c.id}>
                      <td className="px-4 py-3 font-mono font-semibold">{c.runNumber}</td>
                      <td className="px-4 py-3">{c.productionDate}</td>
                      <td className="px-4 py-3 font-medium">{c.productName}</td>
                      <td className="px-4 py-3">
                        <StatusBadge status={c.status || 'PROVISIONAL'} />
                        {c.finalizedByUsername && (
                          <div className="text-[11px] text-slate-500 mt-0.5">by {c.finalizedByUsername}</div>
                        )}
                      </td>
                      <td className="px-4 py-3 text-right">{formatInr(c.rawMaterialCost)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(c.packagingCost)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(overheads)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(c.plannedProductionCost ?? 0)}</td>
                      <td className="px-4 py-3 text-right font-bold">{formatInr(c.totalProductionCost)}</td>
                      <td className={`px-4 py-3 text-right font-semibold ${Number(c.costVarianceAmount) > 0 ? 'text-rose-700' : 'text-emerald-700'}`}>
                        {formatInr(c.costVarianceAmount ?? 0)} ({c.costVariancePct ?? 0}%)
                      </td>
                      <td className="px-4 py-3 text-right">{formatQty(c.goodOutputQty)}</td>
                      <td className="px-4 py-3 text-right font-bold text-blue-700">
                        {'\u20B9'}{Number(c.costPerPacket || 0).toFixed(4)}
                      </td>
                      <td className="px-4 py-3 text-right font-semibold text-emerald-700">
                        {formatInr(c.estimatedMarginPerPacket)} ({c.estimatedMarginPct}%)
                      </td>
                      {canMutate && (
                        <td className="px-4 py-3 text-right whitespace-nowrap">
                          {c.status !== 'FINALIZED' ? (
                            <div className="inline-flex gap-1.5">
                              <button
                                disabled={busyRunId === c.productionRunId}
                                onClick={() => handleRecalculate(c.productionRunId)}
                                className="inline-flex items-center gap-1 px-2 py-1 border border-slate-300 rounded text-xs hover:bg-slate-50"
                                title="Recalculate provisional costing"
                              >
                                <RefreshCw className="w-3 h-3" /> Recalc
                              </button>
                              <button
                                disabled={busyRunId === c.productionRunId}
                                onClick={() => handleFinalize(c.productionRunId, c.runNumber)}
                                className="inline-flex items-center gap-1 px-2 py-1 bg-blue-600 hover:bg-blue-700 text-white rounded text-xs font-semibold"
                              >
                                <Lock className="w-3 h-3" /> Finalize
                              </button>
                            </div>
                          ) : (
                            <span className="text-slate-400">Locked</span>
                          )}
                        </td>
                      )}
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
