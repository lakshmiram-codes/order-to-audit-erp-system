import React, { useEffect, useState } from 'react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, InventoryItemType, PageResponse, StockLedgerEntry, StockSummary } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function InventoryPage() {
  const { hasRole } = useAuth();
  const canAdjust = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');

  const [typeFilter, setTypeFilter] = useState<string>('');
  const [search, setSearch] = useState('');
  const [summary, setSummary] = useState<StockSummary[]>([]);
  const [reconciliation, setReconciliation] = useState<{
    inventoryItemId: number;
    itemCode: string;
    itemName: string;
    balanceQty: number;
    ledgerQty: number;
    qtyDiscrepancy: number;
    balanceValue: number;
    ledgerValue: number;
    valueDiscrepancy: number;
    reconciled: boolean;
  }[]>([]);
  const [ledger, setLedger] = useState<StockLedgerEntry[]>([]);
  const [ledgerItemId, setLedgerItemId] = useState<string>('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  // Adjustment form
  const [adjItemId, setAdjItemId] = useState<number>(0);
  const [adjType, setAdjType] = useState<'INCREASE' | 'DECREASE'>('INCREASE');
  const [adjQty, setAdjQty] = useState('');
  const [adjReason, setAdjReason] = useState('');

  const load = async () => {
    setLoading(true);
    try {
      const sumParams: Record<string, string> = {};
      if (typeFilter) sumParams.itemType = typeFilter;
      if (search) sumParams.search = search;

      const ledParams: Record<string, string | number> = { page: 0, size: 50 };
      if (ledgerItemId) ledParams.itemId = ledgerItemId;
      if (typeFilter) ledParams.itemType = typeFilter;
      if (fromDate) ledParams.fromDate = fromDate;
      if (toDate) ledParams.toDate = toDate;

      const [sumRes, ledRes, recRes] = await Promise.all([
        api.get<ApiResponse<StockSummary[]>>('/inventory/summary', { params: sumParams }),
        api.get<ApiResponse<PageResponse<StockLedgerEntry>>>('/inventory/ledger', { params: ledParams }),
        api.get<ApiResponse<typeof reconciliation>>('/inventory/reconciliation'),
      ]);
      setSummary(sumRes.data.data);
      setLedger(ledRes.data.data.content);
      setReconciliation(recRes.data.data);
      if (sumRes.data.data.length > 0 && adjItemId === 0) {
        setAdjItemId(sumRes.data.data[0].inventoryItemId);
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [typeFilter, search, ledgerItemId, fromDate, toDate]);

  const handleAdjust = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    const selected = summary.find((s) => s.inventoryItemId === adjItemId);
    if (!selected || !adjQty || !adjReason) {
      setError('Select item, quantity, and reason for stock adjustment');
      return;
    }
    try {
      await api.post('/inventory/adjustments', {
        inventoryItemId: adjItemId,
        adjustmentType: adjType,
        quantity: Number(adjQty),
        unitCode: selected.unitCode,
        reason: adjReason,
      });
      setSuccess('Stock adjustment posted to ledger.');
      setAdjQty('');
      setAdjReason('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading && summary.length === 0) return <LoadingSpinner />;

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Inventory &amp; Stock Ledger</h1>
          <p className="text-sm text-slate-500">Ledger-reconciled balances with Weighted Average valuation and source traceability</p>
        </div>
        <div className="flex flex-wrap gap-2">
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Search item..."
            className="px-3 py-1.5 border border-slate-300 rounded-lg text-sm bg-white"
          />
          <select
            value={typeFilter}
            onChange={(e) => setTypeFilter(e.target.value)}
            className="px-3 py-1.5 border border-slate-300 rounded-lg text-sm bg-white"
          >
            <option value="">All Categories</option>
            <option value="RAW_MATERIAL">Raw Materials</option>
            <option value="PACKAGING_MATERIAL">Packaging</option>
            <option value="FINISHED_GOOD">Finished Goods</option>
          </select>
        </div>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {/* Stock Summary Table */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 font-semibold text-sm text-slate-900">
          Current Stock Balances
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Code</th>
                <th className="px-4 py-3">Item</th>
                <th className="px-4 py-3">Category</th>
                <th className="px-4 py-3 text-right">Closing Qty</th>
                <th className="px-4 py-3 text-right">Avg Cost / Unit</th>
                <th className="px-4 py-3 text-right">Total Value</th>
                <th className="px-4 py-3 text-right">Reorder Level</th>
                <th className="px-4 py-3">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {summary.map((s) => (
                <tr key={s.inventoryItemId}>
                  <td className="px-4 py-3 font-mono text-slate-600">{s.code}</td>
                  <td className="px-4 py-3 font-semibold text-slate-900">{s.name}</td>
                  <td className="px-4 py-3">{s.itemType}</td>
                  <td className="px-4 py-3 text-right font-bold tabular-nums">
                    {formatQty(s.quantityOnHand)} {s.unitCode}
                  </td>
                  <td className="px-4 py-3 text-right tabular-nums">{formatInr(s.avgUnitCost)}</td>
                  <td className="px-4 py-3 text-right font-semibold tabular-nums">{formatInr(s.totalValue)}</td>
                  <td className="px-4 py-3 text-right tabular-nums">{formatQty(s.reorderLevel)}</td>
                  <td className="px-4 py-3">
                    <StatusBadge status={s.lowStock ? 'LOW' : 'OK'} />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Stock Adjustment Form (Admin / Supervisor only) */}
      {canAdjust && (
        <form onSubmit={handleAdjust} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-3">
          <div className="font-semibold text-sm text-slate-900">Record Audited Stock Adjustment</div>
          <div className="grid sm:grid-cols-4 gap-3">
            <select
              value={adjItemId}
              onChange={(e) => setAdjItemId(Number(e.target.value))}
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
            >
              {summary.map((s) => (
                <option key={s.inventoryItemId} value={s.inventoryItemId}>
                  {s.name} ({s.unitCode})
                </option>
              ))}
            </select>
            <select
              value={adjType}
              onChange={(e) => setAdjType(e.target.value as 'INCREASE' | 'DECREASE')}
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
            >
              <option value="INCREASE">Increase (+)</option>
              <option value="DECREASE">Decrease (-)</option>
            </select>
            <input
              type="number"
              step="0.001"
              min="0.001"
              value={adjQty}
              onChange={(e) => setAdjQty(e.target.value)}
              placeholder="Quantity"
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm"
            />
            <input
              value={adjReason}
              onChange={(e) => setAdjReason(e.target.value)}
              placeholder="Audit reason (e.g. cycle count)"
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm"
            />
          </div>
          <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-md text-xs font-semibold">
            Post Adjustment
          </button>
        </form>
      )}

      {/* Traceable Stock Ledger */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 flex flex-wrap items-center justify-between gap-3">
          <span className="font-semibold text-sm text-slate-900">Source-Linked Stock Ledger</span>
          <div className="flex flex-wrap items-center gap-2 text-xs">
            <select
              value={ledgerItemId}
              onChange={(e) => setLedgerItemId(e.target.value)}
              className="px-2.5 py-1.5 border border-slate-300 rounded-lg bg-white"
            >
              <option value="">All Items</option>
              {summary.map((s) => (
                <option key={s.inventoryItemId} value={s.inventoryItemId}>{s.name}</option>
              ))}
            </select>
            <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} className="px-2.5 py-1.5 border border-slate-300 rounded-lg" />
            <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} className="px-2.5 py-1.5 border border-slate-300 rounded-lg" />
          </div>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Item</th>
                <th className="px-4 py-3">Type</th>
                <th className="px-4 py-3 text-right">Delta</th>
                <th className="px-4 py-3 text-right">Balance After</th>
                <th className="px-4 py-3 text-right">Unit Cost</th>
                <th className="px-4 py-3">Source Document</th>
                <th className="px-4 py-3">By</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {ledger.map((l) => (
                <tr key={l.id}>
                  <td className="px-4 py-2.5">{l.transactionDate}</td>
                  <td className="px-4 py-2.5 font-medium text-slate-900">{l.itemName}</td>
                  <td className="px-4 py-2.5">{l.transactionType}</td>
                  <td className={`px-4 py-2.5 text-right font-bold tabular-nums ${l.quantityDelta >= 0 ? 'text-emerald-700' : 'text-rose-700'}`}>
                    {l.quantityDelta >= 0 ? `+${formatQty(l.quantityDelta)}` : formatQty(l.quantityDelta)} {l.unitCode}
                  </td>
                  <td className="px-4 py-2.5 text-right font-semibold tabular-nums">
                    {formatQty(l.balanceAfter)} {l.unitCode}
                  </td>
                  <td className="px-4 py-2.5 text-right tabular-nums">{formatInr(l.unitCost)}</td>
                  <td className="px-4 py-2.5 font-mono">{l.sourceDocType} â€¢ {l.sourceDocNumber}</td>
                  <td className="px-4 py-2.5 text-slate-500">{l.createdByUsername}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Ledger vs Balance Reconciliation */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 flex items-center justify-between">
          <span className="font-semibold text-sm text-slate-900">Stock Balance vs Ledger Reconciliation</span>
          <span className="text-xs text-slate-500">
            {reconciliation.every((r) => r.reconciled) ? 'All items reconciled (0 discrepancies)' : 'Discrepancies detected'}
          </span>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-2.5">Item</th>
                <th className="px-4 py-2.5 text-right">Balance Qty</th>
                <th className="px-4 py-2.5 text-right">Ledger Sum Qty</th>
                <th className="px-4 py-2.5 text-right">Qty Diff</th>
                <th className="px-4 py-2.5 text-right">Balance Value</th>
                <th className="px-4 py-2.5 text-right">Ledger Value</th>
                <th className="px-4 py-2.5 text-right">Value Diff</th>
                <th className="px-4 py-2.5">Status</th>
                {canAdjust && <th className="px-4 py-2.5">Action</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {reconciliation.map((r) => (
                <tr key={r.inventoryItemId}>
                  <td className="px-4 py-2 font-medium text-slate-900">{r.itemName}</td>
                  <td className="px-4 py-2 text-right tabular-nums">{formatQty(r.balanceQty)}</td>
                  <td className="px-4 py-2 text-right tabular-nums">{formatQty(r.ledgerQty)}</td>
                  <td className={`px-4 py-2 text-right tabular-nums ${r.qtyDiscrepancy !== 0 ? 'text-rose-700 font-bold' : ''}`}>
                    {formatQty(r.qtyDiscrepancy)}
                  </td>
                  <td className="px-4 py-2 text-right tabular-nums">{formatInr(r.balanceValue)}</td>
                  <td className="px-4 py-2 text-right tabular-nums">{formatInr(r.ledgerValue)}</td>
                  <td className={`px-4 py-2 text-right tabular-nums ${r.valueDiscrepancy !== 0 ? 'text-rose-700 font-bold' : ''}`}>
                    {formatInr(r.valueDiscrepancy)}
                  </td>
                  <td className="px-4 py-2"><StatusBadge status={r.reconciled ? 'OK' : 'FLAGGED'} /></td>
                  {canAdjust && (
                    <td className="px-4 py-2">
                      {!r.reconciled && (
                        <button
                          onClick={async () => {
                            await api.post(`/inventory/reconcile/${r.inventoryItemId}`);
                            load();
                          }}
                          className="px-2 py-1 bg-amber-600 text-white rounded text-xs font-medium"
                        >
                          Reconcile
                        </button>
                      )}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
