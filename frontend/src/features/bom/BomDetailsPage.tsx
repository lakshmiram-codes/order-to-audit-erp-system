import React, { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, Calculator, CheckCircle2, CopyPlus, Edit3, GitCompare, Info, PowerOff } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import {
  ApiResponse,
  Bom,
  BomCalculationResponse,
  BomStatus,
  BomVersionComparison,
} from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, LoadingSpinner } from '../../components/ui';

function BomStatusPill({ status }: { status: BomStatus }) {
  const styles: Record<BomStatus, string> = {
    ACTIVE: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    DRAFT: 'bg-blue-50 text-blue-700 border-blue-200',
    INACTIVE: 'bg-slate-100 text-slate-600 border-slate-200',
    SUPERSEDED: 'bg-amber-50 text-amber-700 border-amber-200',
  };
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border ${styles[status] || styles.INACTIVE}`}>
      {status}
    </span>
  );
}

export default function BomDetailsPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const canManage = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');
  const navigate = useNavigate();

  const [bom, setBom] = useState<Bom | null>(null);
  const [versions, setVersions] = useState<Bom[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  // Calculator state (Read-only)
  const [requestedQty, setRequestedQty] = useState('400');
  const [calcResult, setCalcResult] = useState<BomCalculationResponse | null>(null);

  // Version Comparison state
  const [compareTargetId, setCompareTargetId] = useState<string>('');
  const [comparison, setComparison] = useState<BomVersionComparison | null>(null);

  const load = async () => {
    setLoading(true);
    setError(null);
    setCalcResult(null);
    setComparison(null);
    try {
      const [bomRes, verRes] = await Promise.all([
        api.get<ApiResponse<Bom>>(`/boms/${id}`),
        api.get<ApiResponse<Bom[]>>(`/boms/${id}/versions`),
      ]);
      const current = bomRes.data.data;
      setBom(current);
      setVersions(verRes.data.data);
      const others = verRes.data.data.filter((v) => v.id !== current.id);
      setCompareTargetId(others.length > 0 ? String(others[0].id) : '');
      setRequestedQty(String(Number(current.expectedOutputQty || 200) * 2));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [id]);

  const handleActivate = async () => {
    if (!bom) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Bom>>(`/boms/${bom.id}/activate`);
      setSuccess(`BOM ${res.data.data.bomCode} v${res.data.data.versionNumber} is now ACTIVE.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleDeactivate = async () => {
    if (!bom) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Bom>>(`/boms/${bom.id}/deactivate`);
      setSuccess(`BOM ${res.data.data.bomCode} v${res.data.data.versionNumber} deactivated.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleCreateVersion = async () => {
    if (!bom) return;
    setBusy(true);
    setError(null);
    try {
      const res = await api.post<ApiResponse<Bom>>(`/boms/${bom.id}/create-version`, {});
      navigate(`/bom/${res.data.data.id}/edit`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleCalculate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!bom) return;
    setError(null);
    if (!requestedQty || Number(requestedQty) <= 0) {
      setError('Requested output quantity must be greater than zero.');
      return;
    }
    try {
      const res = await api.post<ApiResponse<BomCalculationResponse>>(`/boms/${bom.id}/calculate`, {
        requestedOutputQty: Number(requestedQty),
      });
      setCalcResult(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleCompare = async () => {
    if (!bom || !compareTargetId) return;
    setError(null);
    try {
      const res = await api.get<ApiResponse<BomVersionComparison>>(
        `/boms/${compareTargetId}/compare/${bom.id}`
      );
      setComparison(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner label="Loading BOM details..." />;
  if (!bom) {
    return (
      <div className="space-y-4">
        <Link to="/bom" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to BOM List
        </Link>
        <AlertBanner type="error" message={error || 'BOM not found'} />
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <Link to="/bom" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-600 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Back to Bills of Materials
          </Link>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-xl font-bold text-slate-900 font-mono">{bom.bomCode}</h1>
            <span className="px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-mono text-xs font-semibold">
              v{bom.versionNumber}
            </span>
            <BomStatusPill status={bom.status} />
            {bom.packLabel && (
              <span className="px-2.5 py-0.5 rounded-full text-xs font-medium bg-indigo-50 text-indigo-700 border border-indigo-200">
                {bom.packLabel}
              </span>
            )}
          </div>
          <p className="text-sm text-slate-500 mt-0.5">
            Finished Product:{' '}
            <Link to={`/products/${bom.productId}`} className="text-blue-600 hover:underline font-medium">
              {bom.productSku} — {bom.productName}
            </Link>
          </p>
        </div>

        {canManage ? (
          <div className="flex flex-wrap items-center gap-2">
            {bom.status === 'DRAFT' && (
              <>
                <Link
                  to={`/bom/${bom.id}/edit`}
                  className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 text-xs font-medium rounded-lg"
                >
                  <Edit3 className="w-4 h-4" /> Edit Draft
                </Link>
                <button
                  onClick={handleActivate}
                  disabled={busy}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium rounded-lg"
                >
                  <CheckCircle2 className="w-4 h-4" /> Activate Version
                </button>
              </>
            )}
            {bom.status === 'INACTIVE' && (
              <button
                onClick={handleActivate}
                disabled={busy}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium rounded-lg"
              >
                <CheckCircle2 className="w-4 h-4" /> Re-activate Version
              </button>
            )}
            {bom.status === 'ACTIVE' && (
              <button
                onClick={handleDeactivate}
                disabled={busy}
                className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-rose-300 hover:bg-rose-50 text-rose-700 text-xs font-medium rounded-lg"
              >
                <PowerOff className="w-4 h-4" /> Deactivate
              </button>
            )}
            <button
              onClick={handleCreateVersion}
              disabled={busy}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white text-xs font-medium rounded-lg"
            >
              <CopyPlus className="w-4 h-4" /> Create New Draft Version
            </button>
          </div>
        ) : (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only mode
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {/* BOM Header Info */}
      <div className="grid grid-cols-1 md:grid-cols-4 gap-4 bg-white rounded-lg border border-slate-200 p-4 shadow-sm text-sm">
        <div>
          <span className="text-xs uppercase text-slate-400">Expected Output</span>
          <div className="font-semibold text-slate-900 mt-0.5">
            {formatQty(bom.expectedOutputQty)} {bom.outputUnitCode} (Batch: {formatQty(bom.batchSize)})
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Effective Period</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {bom.effectiveDate} {bom.effectiveUntil ? `to ${bom.effectiveUntil}` : '(Open-ended)'}
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Created By</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {bom.createdByUsername || 'SYSTEM'}
            {bom.createdAt ? ` (${bom.createdAt.slice(0, 10)})` : ''}
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Last Updated By</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {bom.updatedByUsername || bom.createdByUsername || 'SYSTEM'}
            {bom.updatedAt ? ` (${bom.updatedAt.slice(0, 10)})` : ''}
          </div>
        </div>
        {(bom.description || bom.notes) && (
          <div className="md:col-span-4 pt-2 border-t border-slate-100 text-slate-700">
            <span className="text-xs uppercase text-slate-400">Description / Notes: </span>
            {bom.description || bom.notes}
          </div>
        )}
      </div>

      {/* Component Breakdown */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200">
          <h2 className="text-sm font-semibold text-slate-900">
            Standard Recipe Components (per {formatQty(bom.expectedOutputQty)} {bom.outputUnitCode})
          </h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2.5 text-left">Code</th>
                <th className="px-3 py-2.5 text-left">Component Material</th>
                <th className="px-3 py-2.5 text-left">Classification</th>
                <th className="px-3 py-2.5 text-right">Required Qty</th>
                <th className="px-3 py-2.5 text-right">Base Stock Qty</th>
                <th className="px-3 py-2.5 text-left">Packaging Rule</th>
                <th className="px-4 py-2.5 text-left">Remarks</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {bom.items.map((item) => (
                <tr key={item.id} className="hover:bg-slate-50/70">
                  <td className="px-4 py-2.5 font-mono text-xs text-slate-600">{item.itemCode}</td>
                  <td className="px-3 py-2.5 font-medium">
                    <Link to={`/inventory/${item.inventoryItemId}`} className="text-blue-600 hover:underline">
                      {item.itemName}
                    </Link>
                  </td>
                  <td className="px-3 py-2.5 text-xs">
                    <span className="px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-medium">
                      {item.itemRole}
                    </span>
                  </td>
                  <td className="px-3 py-2.5 text-right font-semibold tabular-nums">
                    {formatQty(item.standardQty)} {item.unitCode}
                  </td>
                  <td className="px-3 py-2.5 text-right tabular-nums text-slate-600">
                    {formatQty(item.baseQty)} {item.baseUnitCode}
                  </td>
                  <td className="px-3 py-2.5 text-xs font-mono text-slate-600">{item.packagingRule}</td>
                  <td className="px-4 py-2.5 text-xs text-slate-500">{item.remarks || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Read-only BOM Calculator */}
      <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <Calculator className="w-4 h-4 text-blue-600" /> Estimated Material Requirement Calculator
            </h2>
            <p className="text-xs text-slate-500 flex items-center gap-1 mt-0.5">
              <Info className="w-3.5 h-3.5 text-blue-500" />
              Read-only BOM estimate — calculating requirements never reserves or modifies inventory balances or stock ledger entries.
            </p>
          </div>
          <form onSubmit={handleCalculate} className="flex items-center gap-2">
            <label className="text-xs font-medium text-slate-700">Requested Output ({bom.outputUnitCode}):</label>
            <input
              type="number"
              step="0.0001"
              min="0.0001"
              value={requestedQty}
              onChange={(e) => setRequestedQty(e.target.value)}
              className="w-28 border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm"
            />
            <button
              type="submit"
              className="px-3.5 py-1.5 bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium rounded-lg"
            >
              Calculate
            </button>
          </form>
        </div>

        {calcResult && (
          <div className="border border-blue-100 rounded-lg overflow-hidden">
            <div className="bg-blue-50/70 px-4 py-2 text-xs text-blue-900 flex flex-wrap items-center justify-between gap-2">
              <span>
                <strong>Estimated BOM Requirement</strong> for{' '}
                <strong>
                  {formatQty(calcResult.requestedOutputQty)} {calcResult.outputUnitCode}
                </strong>{' '}
                (Scale factor: <span className="font-mono">{calcResult.scaleFactor}x</span> of{' '}
                {formatQty(calcResult.bomExpectedOutputQty)} {calcResult.outputUnitCode})
              </span>
              <span className="px-2 py-0.5 rounded bg-white border border-blue-200 text-[11px] font-medium">
                NOT ACTUAL CONSUMPTION
              </span>
            </div>
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2 text-left">Material</th>
                  <th className="px-3 py-2 text-left">Classification</th>
                  <th className="px-3 py-2 text-right">Per BOM ({formatQty(calcResult.bomExpectedOutputQty)} {calcResult.outputUnitCode})</th>
                  <th className="px-3 py-2 text-right">Estimated Required</th>
                  <th className="px-4 py-2 text-right">Normalized Base Qty</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {calcResult.components.map((line) => (
                  <tr key={line.inventoryItemId}>
                    <td className="px-4 py-2 font-medium text-slate-900">
                      {line.itemName} <span className="text-xs font-mono text-slate-500">({line.itemCode})</span>
                    </td>
                    <td className="px-3 py-2 text-xs text-slate-600">{line.itemRole}</td>
                    <td className="px-3 py-2 text-right tabular-nums text-slate-600">
                      {formatQty(line.standardQtyPerBom)} {line.unitCode}
                    </td>
                    <td className="px-3 py-2 text-right font-bold tabular-nums text-blue-700">
                      {formatQty(line.scaledQty)} {line.unitCode}
                    </td>
                    <td className="px-4 py-2 text-right tabular-nums text-slate-600">
                      {formatQty(line.scaledBaseQty)} {line.baseUnitCode}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* Version History & Comparison */}
      <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-sm font-semibold text-slate-900">
            Version History ({versions.length} version{versions.length === 1 ? '' : 's'})
          </h2>
          {versions.length > 1 && (
            <div className="flex items-center gap-2">
              <span className="text-xs text-slate-600">Compare v{bom.versionNumber} with:</span>
              <select
                value={compareTargetId}
                onChange={(e) => setCompareTargetId(e.target.value)}
                className="border border-slate-300 rounded-lg px-2.5 py-1 text-xs bg-white"
              >
                {versions
                  .filter((v) => v.id !== bom.id)
                  .map((v) => (
                    <option key={v.id} value={v.id}>
                      v{v.versionNumber} ({v.status})
                    </option>
                  ))}
              </select>
              <button
                type="button"
                onClick={handleCompare}
                className="inline-flex items-center gap-1 px-3 py-1 bg-slate-900 hover:bg-slate-800 text-white text-xs font-medium rounded-lg"
              >
                <GitCompare className="w-3.5 h-3.5" /> Compare
              </button>
            </div>
          )}
        </div>

        <div className="overflow-x-auto border border-slate-200 rounded-lg">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-3 py-2 text-left">Version</th>
                <th className="px-3 py-2 text-left">Status</th>
                <th className="px-3 py-2 text-right">Output</th>
                <th className="px-3 py-2 text-center">Components</th>
                <th className="px-3 py-2 text-left">Effective</th>
                <th className="px-3 py-2 text-left">Notes</th>
                <th className="px-3 py-2 text-right">Open</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {versions.map((v) => (
                <tr key={v.id} className={v.id === bom.id ? 'bg-blue-50/40' : ''}>
                  <td className="px-3 py-2 font-mono text-xs font-semibold">
                    v{v.versionNumber} {v.id === bom.id ? '(Current)' : ''}
                  </td>
                  <td className="px-3 py-2"><BomStatusPill status={v.status} /></td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatQty(v.expectedOutputQty)} {v.outputUnitCode}</td>
                  <td className="px-3 py-2 text-center tabular-nums">{v.items.length}</td>
                  <td className="px-3 py-2 text-xs text-slate-600">{v.effectiveDate}</td>
                  <td className="px-3 py-2 text-xs text-slate-600">{v.description || v.notes || '—'}</td>
                  <td className="px-3 py-2 text-right">
                    <Link to={`/bom/${v.id}`} className="text-xs font-medium text-blue-600 hover:underline">
                      View v{v.versionNumber}
                    </Link>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {comparison && (
          <div className="border border-slate-200 rounded-lg overflow-hidden">
            <div className="bg-slate-50 px-4 py-2 text-xs font-semibold text-slate-700">
              Comparison: v{comparison.fromVersion} ({comparison.fromStatus}) → v{comparison.toVersion} ({comparison.toStatus})
            </div>
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-3 py-2 text-left">Material</th>
                  <th className="px-3 py-2 text-left">Change</th>
                  <th className="px-3 py-2 text-right">v{comparison.fromVersion} Qty</th>
                  <th className="px-3 py-2 text-right">v{comparison.toVersion} Qty</th>
                  <th className="px-3 py-2 text-right">Delta</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {comparison.diffs.map((d) => (
                  <tr key={d.inventoryItemId}>
                    <td className="px-3 py-2 font-medium text-slate-900">{d.itemName}</td>
                    <td className="px-3 py-2 text-xs font-semibold">{d.changeType}</td>
                    <td className="px-3 py-2 text-right tabular-nums">
                      {d.fromQty != null ? `${formatQty(d.fromQty)} ${d.fromUnitCode}` : '—'}
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums">
                      {d.toQty != null ? `${formatQty(d.toQty)} ${d.toUnitCode}` : '—'}
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums font-medium">
                      {d.qtyDiff > 0 ? `+${formatQty(d.qtyDiff)}` : formatQty(d.qtyDiff)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
