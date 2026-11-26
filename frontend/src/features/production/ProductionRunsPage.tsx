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
  const [batchSize, setBatchSize] = useState('1');
  const [notes, setNotes] = useState('');

  // Issue materials inputs per run
  const [issueQtyMap, setIssueQtyMap] = useState<Record<string, string>>({});
  // Output inputs per run
  const [outputMap, setOutputMap] = useState<Record<number, { good: string; damagedPouch: string; cartons: string; rawWaste: string }>>({});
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
        setProductId(prodRes.data.data[0].id);
      }

      const initQty: Record<string, string> = {};
      const initOut: Record<number, { good: string; damagedPouch: string; cartons: string; rawWaste: string }> = {};
      const initExp: Record<number, { type: string; desc: string; amount: string }> = {};
      for (const r of runsRes.data.data) {
        for (const mi of r.materialIssues) {
          initQty[`${r.id}_${mi.inventoryItemId}`] = String(mi.issuedQty > 0 ? mi.issuedQty : mi.plannedQty);
        }
        initOut[r.id] = { good: String(r.expectedOutputQty), damagedPouch: '0', cartons: '10', rawWaste: '0' };
        initExp[r.id] = { type: 'LABOUR', desc: 'Shift labour', amount: '' };
      }
      setIssueQtyMap((prev) => ({ ...initQty, ...prev }));
      setOutputMap((prev) => ({ ...initOut, ...prev }));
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

  const handleCreateRun = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<ProductionRun>>('/production-runs', {
        productId,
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
    const o = outputMap[run.id] || { good: '0', damagedPouch: '0', cartons: '0', rawWaste: '0' };
    try {
      await api.post(`/production-runs/${run.id}/record-output`, {
        goodOutputQty: Number(o.good),
        damagedPouchesQty: Number(o.damagedPouch || 0),
        cartonsUsed: Number(o.cartons || 0),
        rawMaterialWastageQty: Number(o.rawWaste || 0),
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
        <p className="text-sm text-slate-500">Issue raw materials against BOM, record good output &amp; packaging wastage, track 3% variance alerts, and compute Cost per Packet</p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {canEdit && (
        <form onSubmit={handleCreateRun} className="bg-white rounded-xl border border-slate-200 p-5 shadow-sm space-y-3">
          <div className="font-semibold text-sm text-slate-900 flex items-center gap-2">
            <Plus className="w-4 h-4 text-blue-600" /> Start New Production Run
          </div>
          <div className="grid sm:grid-cols-4 gap-3">
            <select
              value={productId}
              onChange={(e) => setProductId(Number(e.target.value))}
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
            >
              {products.map((p) => (
                <option key={p.id} value={p.id}>{p.name}</option>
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
          <div className="bg-white rounded-xl border border-slate-200 p-8 text-center text-sm text-slate-400">
            No production runs started yet.
          </div>
        ) : (
          runs.map((run) => {
            const outState = outputMap[run.id] || { good: '', damagedPouch: '0', cartons: '0', rawWaste: '0' };
            const expState = expenseMap[run.id] || { type: 'LABOUR', desc: 'Shift labour', amount: '' };
            return (
              <div key={run.id} className="bg-white rounded-xl border border-slate-200 shadow-sm p-5 space-y-4">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div>
                    <div className="flex items-center gap-2.5">
                      <Factory className="w-4 h-4 text-slate-600" />
                      <span className="font-bold text-slate-900 font-mono">{run.runNumber}</span>
                      <span className="font-semibold text-slate-800">{run.productName}</span>
                      <span className="text-xs px-2 py-0.5 rounded bg-slate-100">BOM v{run.bomVersion}</span>
                      <StatusBadge status={run.status} />
                    </div>
                    <div className="text-xs text-slate-500 mt-1">
                      Date: {run.productionDate} • Batches: {formatQty(run.batchSize)} • Expected Output: <strong>{formatQty(run.expectedOutputQty)} pkts</strong> • Supervisor: {run.supervisorName}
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
                                {mi.varianceFlagged ? ' ⚠' : ''}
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

                {/* Step 3 Action: Record Output & Packaging Wastage */}
                {canEdit && run.status === 'MATERIALS_ISSUED' && (
                  <div className="p-4 bg-slate-50 rounded-lg border border-slate-200 space-y-3">
                    <div className="text-xs font-semibold uppercase text-slate-700">Record Actual Output &amp; Packaging Usage</div>
                    <div className="grid sm:grid-cols-4 gap-3 text-xs">
                      <div>
                        <label className="block text-slate-600 mb-1">Good Packets Produced</label>
                        <input
                          type="number"
                          value={outState.good}
                          onChange={(e) => setOutputMap({ ...outputMap, [run.id]: { ...outState, good: e.target.value } })}
                          className="w-full px-2.5 py-1.5 border border-slate-300 rounded bg-white text-sm font-semibold"
                        />
                      </div>
                      <div>
                        <label className="block text-slate-600 mb-1">Damaged Pouches (Wastage)</label>
                        <input
                          type="number"
                          value={outState.damagedPouch}
                          onChange={(e) => setOutputMap({ ...outputMap, [run.id]: { ...outState, damagedPouch: e.target.value } })}
                          className="w-full px-2.5 py-1.5 border border-slate-300 rounded bg-white text-sm"
                        />
                      </div>
                      <div>
                        <label className="block text-slate-600 mb-1">Cartons Used</label>
                        <input
                          type="number"
                          value={outState.cartons}
                          onChange={(e) => setOutputMap({ ...outputMap, [run.id]: { ...outState, cartons: e.target.value } })}
                          className="w-full px-2.5 py-1.5 border border-slate-300 rounded bg-white text-sm"
                        />
                      </div>
                      <div className="flex items-end">
                        <button
                          onClick={() => handleRecordOutput(run)}
                          className="w-full py-2 bg-emerald-600 hover:bg-emerald-700 text-white rounded-lg text-xs font-semibold flex items-center justify-center gap-1.5"
                        >
                          <CheckCircle2 className="w-4 h-4" /> Post Production Run
                        </button>
                      </div>
                    </div>
                  </div>
                )}

                {/* Posted Output & Costing Summary + Expenses */}
                {run.status === 'POSTED' && (
                  <div className="grid md:grid-cols-2 gap-4">
                    <div className="p-3.5 rounded-lg bg-emerald-50/60 border border-emerald-200 text-xs space-y-1">
                      <div className="font-semibold text-emerald-900">Production Output &amp; Yield</div>
                      <div>Good Output: <strong>{formatQty(run.actualGoodOutput)} packets</strong> (Expected: {formatQty(run.expectedOutputQty)})</div>
                      <div>Damaged Pouches: <strong>{formatQty(run.damagedPackagingQty)} pcs</strong> • Cartons Used: <strong>{formatQty(run.cartonsUsed)} pcs</strong></div>
                      <div>Yield Variance: <strong className={run.yieldAlert ? 'text-rose-700' : ''}>{run.yieldVariancePct}%</strong></div>
                    </div>

                    {run.costing && (
                      <div className="p-3.5 rounded-lg bg-blue-50/60 border border-blue-200 text-xs space-y-1">
                        <div className="font-semibold text-blue-900 flex items-center gap-1">
                          <IndianRupee className="w-3.5 h-3.5" /> Cost per Packet (Weighted Avg + Direct Overheads)
                        </div>
                        <div>
                          Raw Mat: {formatInr(run.costing.rawMaterialCost)} • Pkg: {formatInr(run.costing.packagingCost)} • Labour: {formatInr(run.costing.labourCost)} • Gas/Power: {formatInr(run.costing.gasPowerCost)}
                        </div>
                        <div className="text-sm font-bold text-slate-900">
                          Total Cost: {formatInr(run.costing.totalProductionCost)} → Cost/Packet: ₹{Number(run.costing.costPerPacket).toFixed(4)}
                        </div>
                        <div className="text-slate-600">
                          Ex-Tax Selling Price: {formatInr(run.costing.sellingPricePerPacket)} • Est. Margin: <strong>{formatInr(run.costing.estimatedMarginPerPacket)} ({run.costing.estimatedMarginPct}%)</strong>
                        </div>
                      </div>
                    )}
                  </div>
                )}

                {/* Add Production Expenses (Labour, Gas/Power) */}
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
                      placeholder="Amount (₹)"
                      className="px-2.5 py-1.5 border border-slate-300 rounded w-28"
                    />
                    <button
                      type="button"
                      onClick={() => handleAddExpense(run.id)}
                      className="px-3 py-1.5 bg-slate-900 text-white rounded font-semibold"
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
