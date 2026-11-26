import React, { useEffect, useState } from 'react';
import { Factory, AlertTriangle, Plus, CheckCircle2, IndianRupee } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Product, ProductionRun } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function ProductionRunsPage() {
  const { hasRole } = useAuth();
  const canEdit = hasRole('PRODUCTION_SUPERVISOR', 'ADMIN');

  const [runs, setRuns] = useState<ProductionRun[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [productId, setProductId] = useState<number>(0);
  const [packSizeId, setPackSizeId] = useState<number | ''>('');
  const [batchSize, setBatchSize] = useState('1');
  const [notes, setNotes] = useState('');

  // Issue raw materials inputs per run
  const [issueQtyMap, setIssueQtyMap] = useState<Record<string, string>>({});
  // Good output + dynamic BOM packaging inputs per run
  const [goodOutputMap, setGoodOutputMap] = useState<Record<number, string>>({});
  const [pkgUsageMap, setPkgUsageMap] = useState<Record<string, { used: string; damaged: string }>>({});
  // Expense inputs per run
  const [expenseMap, setExpenseMap] = useState<Record<number, { type: string; desc: string; amount: string }>>({});

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    try {
      const [runsRes, prodRes] = await Promise.all([
        api.get<ApiResponse<ProductionRun[]>>('/production-runs'),
        api.get<ApiResponse<Product[]>>('/products'),
      ]);
      setRuns(runsRes.data.data);
      setProducts(prodRes.data.data);
      if (prodRes.data.data.length > 0 && productId === 0) {
        const first = prodRes.data.data[0];
        setProductId(first.id);
        setPackSizeId(first.packSizes?.[0]?.id ?? '');
      }

      const initQty: Record<string, string> = {};
      const initGood: Record<number, string> = {};
      const initPkg: Record<string, { used: string; damaged: string }> = {};
      const initExp: Record<number, { type: string; desc: string; amount: string }> = {};

      for (const r of runsRes.data.data) {
        initGood[r.id] = String(r.expectedOutputQty);
        for (const mi of r.materialIssues) {
          const key = `${r.id}_${mi.inventoryItemId}`;
          initQty[key] = String(mi.issuedQty > 0 ? mi.issuedQty : mi.plannedQty);
          if (mi.itemRole === 'PACKAGING_MATERIAL') {
            initPkg[key] = {
              used: String(mi.issuedQty > 0 ? mi.issuedQty - mi.wastageQty : mi.plannedQty),
              damaged: String(mi.wastageQty || 0),
            };
          }
        }
        initExp[r.id] = { type: 'LABOUR', desc: 'Shift labour', amount: '' };
      }
      setIssueQtyMap((prev) => ({ ...initQty, ...prev }));
      setGoodOutputMap((prev) => ({ ...initGood, ...prev }));
      setPkgUsageMap((prev) => ({ ...initPkg, ...prev }));
      setExpenseMap((prev) => ({ ...initExp, ...prev }));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const selectedProduct = products.find((p) => p.id === productId);

  const handleCreateRun = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<ProductionRun>>('/production-runs', {
        productId,
        packSizeId: packSizeId ? Number(packSizeId) : null,
        batchSize: Number(batchSize),
        notes,
      });
      setSuccess(`Production run ${res.data.data.runNumber} started.`);
      setNotes('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleIssueRawMaterials = async (run: ProductionRun) => {
    setError(null);
    setSuccess(null);
    const rawItems = run.materialIssues.filter((m) => m.itemRole === 'RAW_MATERIAL' && !m.confirmed);
    if (rawItems.length === 0) return;
    try {
      await api.post(`/production-runs/${run.id}/issue-materials`, {
        items: rawItems.map((m) => ({
          inventoryItemId: m.inventoryItemId,
          issuedQty: Number(issueQtyMap[`${run.id}_${m.inventoryItemId}`] ?? m.plannedQty),
          unitCode: m.unitCode,
        })),
      });
      setSuccess(`Raw materials issued for ${run.runNumber}.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleRecordOutput = async (run: ProductionRun) => {
    setError(null);
    setSuccess(null);
    const goodQty = Number(goodOutputMap[run.id] ?? run.expectedOutputQty);
    const pkgItems = run.materialIssues.filter((m) => m.itemRole === 'PACKAGING_MATERIAL' && !m.confirmed);
    const packagingUsages = pkgItems.map((mi) => {
      const u = pkgUsageMap[`${run.id}_${mi.inventoryItemId}`] || { used: String(mi.plannedQty), damaged: '0' };
      return {
        inventoryItemId: mi.inventoryItemId,
        usedQty: Number(u.used || 0),
        damagedQty: Number(u.damaged || 0),
        unitCode: mi.unitCode,
      };
    });

    try {
      await api.post(`/production-runs/${run.id}/record-output`, {
        goodOutputQty: goodQty,
        packagingUsages,
        remarks: 'Floor output entry',
      });
      setSuccess(`Production output posted to Finished Goods inventory for ${run.runNumber}!`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleAddExpense = async (runId: number) => {
    const exp = expenseMap[runId];
    if (!exp || !exp.amount || Number(exp.amount) <= 0) {
      setError('Enter valid expense amount');
      return;
    }
    setError(null);
    try {
      await api.post(`/production-runs/${runId}/expenses`, {
        expenseType: exp.type,
        description: exp.desc || exp.type,
        amount: Number(exp.amount),
      });
      setSuccess('Production expense recorded & Cost per Packet updated.');
      setExpenseMap({ ...expenseMap, [runId]: { ...exp, amount: '' } });
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-bold text-slate-900">Production Runs &amp; Variance Analysis</h1>
        <p className="text-sm text-slate-500">Issue raw materials against BOM, record good output &amp; BOM-driven packaging usage/wastage, track 3% variance alerts, and compute Cost per Packet</p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {canEdit && (
        <form onSubmit={handleCreateRun} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-3">
          <div className="font-semibold text-sm text-slate-900 flex items-center gap-2">
            <Plus className="w-4 h-4 text-blue-600" /> Start New Production Run
          </div>
          <div className="grid sm:grid-cols-5 gap-3">
            <select
              value={productId}
              onChange={(e) => {
                const pid = Number(e.target.value);
                setProductId(pid);
                const p = products.find((pr) => pr.id === pid);
                setPackSizeId(p?.packSizes?.[0]?.id ?? '');
              }}
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
            >
              {products.map((p) => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
            <select
              value={packSizeId}
              onChange={(e) => setPackSizeId(e.target.value ? Number(e.target.value) : '')}
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
            >
              <option value="">Default Pack</option>
              {selectedProduct?.packSizes?.map((ps) => (
                <option key={ps.id} value={ps.id}>{ps.packLabel} ({ps.netWeightGrams}g)</option>
              ))}
            </select>
            <input
              type="number"
              step="0.5"
              min="0.1"
              value={batchSize}
              onChange={(e) => setBatchSize(e.target.value)}
              placeholder="Batches"
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm"
            />
            <input
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Batch notes (optional)"
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm"
            />
            <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">
              Create Production Run
            </button>
          </div>
        </form>
      )}

      <div className="space-y-5">
        {runs.length === 0 ? (
          <div className="bg-white rounded-lg border border-slate-200 p-8 text-center text-sm text-slate-400">
            No production runs started yet.
          </div>
        ) : (
          runs.map((run) => {
            const pkgItems = run.materialIssues.filter((m) => m.itemRole === 'PACKAGING_MATERIAL' && !m.confirmed);
            const expState = expenseMap[run.id] || { type: 'LABOUR', desc: 'Shift labour', amount: '' };
            return (
              <div key={run.id} className="bg-white rounded-lg border border-slate-200 shadow-sm p-5 space-y-4">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div className="flex items-center gap-2.5">
                      <Factory className="w-4 h-4 text-slate-600" />
                      <span className="font-bold text-slate-900 font-mono">{run.runNumber}</span>
                      <span className="font-semibold text-slate-800">
                        {run.productName} {run.packLabel ? `(${run.packLabel})` : ''}
                      </span>
                      <span className="text-xs px-2 py-0.5 rounded bg-slate-100">BOM v{run.bomVersion}</span>
                      <StatusBadge status={run.status} />
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      Date: {run.productionDate} â€¢ Batches: {formatQty(run.batchSize)} â€¢ Expected Output: <strong>{formatQty(run.expectedOutputQty)} pkts</strong> â€¢ Supervisor: {run.supervisorName}
                    </div>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    {run.consumptionAlert && (
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-rose-50 border border-rose-200 text-rose-700 text-xs font-semibold">
                        <AlertTriangle className="w-3.5 h-3.5" /> Consumption Variance &gt;3%
                      </span>
                    )}
                    {run.yieldAlert && (
                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-rose-50 border border-rose-200 text-rose-700 text-xs font-semibold">
                        <AlertTriangle className="w-3.5 h-3.5" /> Yield Variance: {run.yieldVariancePct}%
                      </span>
                    )}
                  </div>
                </div>

                {/* Planned vs Actual Materials Table */}
                <div className="overflow-x-auto border border-slate-100 rounded-lg">
                  <table className="w-full text-xs text-left">
                    <thead className="bg-slate-50 text-slate-500 uppercase">
                      <tr>
                        <th className="px-3 py-2">Material</th>
                        <th className="px-3 py-2">Role</th>
                        <th className="px-3 py-2 text-right">Avail Stock</th>
                        <th className="px-3 py-2 text-right">Planned</th>
                        <th className="px-3 py-2 text-right">Actual Issued</th>
                        <th className="px-3 py-2 text-right">Variance %</th>
                        <th className="px-3 py-2 text-right">Cost</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100">
                      {run.materialIssues.map((mi) => (
                        <tr key={mi.id}>
                          <td className="px-3 py-2 font-medium text-slate-900">{mi.itemName}</td>
                          <td className="px-3 py-2">{mi.itemRole}</td>
                          <td className="px-3 py-2 text-right">{formatQty(mi.availableStock)} {mi.unitCode}</td>
                          <td className="px-3 py-2 text-right">{formatQty(mi.plannedQty)} {mi.unitCode}</td>
                          <td className="px-3 py-2 text-right">
                            {canEdit && !mi.confirmed && mi.itemRole === 'RAW_MATERIAL' && run.status === 'CREATED' ? (
                              <input
                                type="number"
                                step="0.01"
                                value={issueQtyMap[`${run.id}_${mi.inventoryItemId}`] ?? mi.plannedQty}
                                onChange={(e) =>
                                  setIssueQtyMap({ ...issueQtyMap, [`${run.id}_${mi.inventoryItemId}`]: e.target.value })
                                }
                                className="w-24 px-2 py-1 border border-slate-300 rounded text-right font-semibold"
                              />
                            ) : (
                              <span className="font-semibold">
                                {formatQty(mi.issuedQty)} {mi.unitCode}
                                {mi.wastageQty > 0 && <span className="text-rose-600 ml-1">({formatQty(mi.wastageQty)} dmg)</span>}
                              </span>
                            )}
                          </td>
                          <td className="px-3 py-2 text-right">
                            {mi.confirmed ? (
                              <span className={mi.varianceFlagged ? 'text-rose-700 font-bold' : 'text-slate-600'}>
                                {mi.variancePct > 0 ? `+${mi.variancePct}%` : `${mi.variancePct}%`}
                                {mi.varianceFlagged ? ' âš ' : ''}
                              </span>
                            ) : (
                              '-'
                            )}
                          </td>
                          <td className="px-3 py-2 text-right font-semibold">{formatInr(mi.totalCost)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>

                {/* Step 2 Action: Issue Raw Materials */}
                {canEdit && run.status === 'CREATED' && (
                  <div className="flex justify-end">
                    <button
                      onClick={() => handleIssueRawMaterials(run)}
                      className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold"
                    >
                      Confirm &amp; Issue Raw Materials
                    </button>
                  </div>
                )}

                {/* Step 3 Action: Record Output & BOM-driven Packaging Usage */}
                {canEdit && run.status === 'MATERIALS_ISSUED' && (
                  <div className="p-4 bg-slate-50 rounded-lg border border-slate-200 space-y-3">
                    <div className="text-xs font-semibold uppercase text-slate-700">Record Actual Output &amp; Packaging Usage</div>
                    <div className="grid sm:grid-cols-3 gap-3 text-xs">
                      <div>
                        <label className="block text-slate-600 mb-1 font-semibold">Good Packets Produced</label>
                        <input
                          type="number"
                          value={goodOutputMap[run.id] ?? run.expectedOutputQty}
                          onChange={(e) => setGoodOutputMap({ ...goodOutputMap, [run.id]: e.target.value })}
                          className="w-full px-2.5 py-1.5 border border-slate-300 rounded bg-white text-sm font-semibold"
                        />
                      </div>
                    </div>
                    {pkgItems.length > 0 && (
                      <div className="space-y-2">
                        {pkgItems.map((mi) => {
                          const key = `${run.id}_${mi.inventoryItemId}`;
                          const val = pkgUsageMap[key] || { used: String(mi.plannedQty), damaged: '0' };
                          return (
                            <div key={mi.id} className="grid sm:grid-cols-3 gap-2 items-center text-xs bg-white p-2.5 rounded border border-slate-200">
                              <div className="font-medium text-slate-800">
                                {mi.itemName} <span className="text-slate-400">({mi.packagingRule})</span>
                              </div>
                              <div>
                                <label className="block text-slate-500 mb-0.5">Used ({mi.unitCode})</label>
                                <input
                                  type="number"
                                  step="0.01"
                                  value={val.used}
                                  onChange={(e) => setPkgUsageMap({ ...pkgUsageMap, [key]: { ...val, used: e.target.value } })}
                                  className="w-full px-2 py-1 border border-slate-300 rounded"
                                />
                              </div>
                              <div>
                                <label className="block text-slate-500 mb-0.5">Damaged / Wastage ({mi.unitCode})</label>
                                <input
                                  type="number"
                                  step="0.01"
                                  value={val.damaged}
                                  onChange={(e) => setPkgUsageMap({ ...pkgUsageMap, [key]: { ...val, damaged: e.target.value } })}
                                  className="w-full px-2 py-1 border border-slate-300 rounded"
                                />
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}
                    <button
                      onClick={() => handleRecordOutput(run)}
                      className="px-4 py-2 bg-emerald-600 hover:bg-emerald-700 text-white rounded-lg text-xs font-semibold inline-flex items-center gap-1.5"
                    >
                      <CheckCircle2 className="w-4 h-4" /> Post Production Run
                    </button>
                  </div>
                )}

                {run.status === 'POSTED' && (
                  <div className="grid md:grid-cols-2 gap-4">
                    <div className="p-3.5 rounded-lg bg-emerald-50/60 border border-emerald-200 text-xs space-y-1">
                      <div className="font-semibold text-emerald-900">Production Output &amp; Yield</div>
                      <div>Good Output: <strong>{formatQty(run.actualGoodOutput)} packets</strong> (Expected: {formatQty(run.expectedOutputQty)})</div>
                      <div>Damaged Packaging: <strong>{formatQty(run.damagedPackagingQty)} pcs</strong> â€¢ Cartons Used: <strong>{formatQty(run.cartonsUsed)} pcs</strong></div>
                      <div>Yield Variance: <strong className={run.yieldAlert ? 'text-rose-700' : ''}>{run.yieldVariancePct}%</strong></div>
                    </div>

                    {run.costing && (
                      <div className="p-3.5 rounded-lg bg-blue-50/60 border border-blue-200 text-xs space-y-1">
                        <div className="font-semibold text-blue-900 flex items-center gap-1">
                          <IndianRupee className="w-3.5 h-3.5" /> Cost per Packet (Weighted Avg + Direct Overheads)
                        </div>
                        <div>
                          Raw Mat: {formatInr(run.costing.rawMaterialCost)} â€¢ Pkg: {formatInr(run.costing.packagingCost)} â€¢ Labour: {formatInr(run.costing.labourCost)} â€¢ Gas/Power: {formatInr(run.costing.gasPowerCost)}
                        </div>
                        <div className="text-sm font-bold text-slate-900">
                          Total Cost: {formatInr(run.costing.totalProductionCost)} â†’ Cost/Packet: â‚¹{Number(run.costing.costPerPacket).toFixed(4)}
                        </div>
                        <div className="text-slate-600">
                          Ex-Tax Selling Price: {formatInr(run.costing.sellingPricePerPacket)} â€¢ Est. Margin: <strong>{formatInr(run.costing.estimatedMarginPerPacket)} ({run.costing.estimatedMarginPct}%)</strong>
                        </div>
                      </div>
                    )}
                  </div>
                )}

                {canEdit && (
                  <div className="flex flex-wrap items-center gap-2 pt-2 border-t border-slate-100 text-xs">
                    <span className="font-semibold text-slate-600">Add Run Expense:</span>
                    <select
                      value={expState.type}
                      onChange={(e) => setExpenseMap({ ...expenseMap, [run.id]: { ...expState, type: e.target.value } })}
                      className="px-2.5 py-1.5 border border-slate-300 rounded bg-white"
                    >
                      <option value="LABOUR">Labour</option>
                      <option value="GAS_POWER">Gas / Power</option>
                      <option value="OTHER">Other Overhead</option>
                    </select>
                    <input
                      value={expState.desc}
                      onChange={(e) => setExpenseMap({ ...expenseMap, [run.id]: { ...expState, desc: e.target.value } })}
                      placeholder="Description"
                      className="px-2.5 py-1.5 border border-slate-300 rounded w-40"
                    />
                    <input
                      type="number"
                      step="0.01"
                      value={expState.amount}
                      onChange={(e) => setExpenseMap({ ...expenseMap, [run.id]: { ...expState, amount: e.target.value } })}
                      placeholder="Amount (â‚¹)"
                      className="px-2.5 py-1.5 border border-slate-300 rounded w-28"
                    />
                    <button
                      type="button"
                      onClick={() => handleAddExpense(run.id)}
                      className="px-3 py-1.5 bg-blue-600 hover:bg-blue-700 text-white rounded font-semibold"
                    >
                      Add Expense
                    </button>
                  </div>
                )}
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}
