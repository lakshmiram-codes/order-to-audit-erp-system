import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AlertTriangle, Eye, PackagePlus, Sliders } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, InventoryItemType, PageResponse, StockLedgerEntry, StockSummary } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, KpiCard, LoadingSpinner, StatusBadge } from '../../components/ui';

function compatibleUnits(baseUnit: string): string[] {
  switch ((baseUnit || '').toLowerCase()) {
    case 'kg':
      return ['kg', 'g'];
    case 'g':
      return ['g', 'kg'];
    case 'litre':
      return ['litre', 'ml'];
    case 'ml':
      return ['ml', 'litre'];
    case 'packet':
      return ['packet', 'carton'];
    case 'carton':
      return ['carton', 'packet'];
    default:
      return [baseUnit || 'piece'];
  }
}

const REASON_CODES = [
  'PHYSICAL_COUNT_CORRECTION',
  'DAMAGE',
  'EXPIRY',
  'LOSS',
  'FOUND_STOCK',
  'OTHER',
];

export default function InventoryPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [typeFilter, setTypeFilter] = useState<string>('');
  const [search, setSearch] = useState('');
  const [stockFilter, setStockFilter] = useState<'ALL' | 'LOW' | 'OUT'>('ALL');
  const [summary, setSummary] = useState<StockSummary[]>([]);
  const [alerts, setAlerts] = useState<StockSummary[]>([]);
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

  // Adjustment form (ADMIN only)
  const [adjItemId, setAdjItemId] = useState<number>(0);
  const [adjType, setAdjType] = useState<'INCREASE' | 'DECREASE'>('INCREASE');
  const [adjQty, setAdjQty] = useState('');
  const [adjUnitCode, setAdjUnitCode] = useState('');
  const [adjReasonCode, setAdjReasonCode] = useState('PHYSICAL_COUNT_CORRECTION');
  const [adjReason, setAdjReason] = useState('');

  // Opening Stock form (ADMIN only)
  const [openItemId, setOpenItemId] = useState<number>(0);
  const [openQty, setOpenQty] = useState('');
  const [openUnitCode, setOpenUnitCode] = useState('');
  const [openUnitCost, setOpenUnitCost] = useState('');
  const [openAsOfDate, setOpenAsOfDate] = useState(new Date().toISOString().slice(0, 10));
  const [openRemarks, setOpenRemarks] = useState('');

  const load = async () => {
    setLoading(true);
    try {
      const sumParams: Record<string, string> = {};
      if (typeFilter) sumParams.itemType = typeFilter;
      if (search) sumParams.search = search;

      const alertParams: Record<string, string | boolean> = {};
      if (typeFilter) alertParams.itemType = typeFilter;

      const ledParams: Record<string, string | number> = { page: 0, size: 50 };
      if (ledgerItemId) ledParams.itemId = ledgerItemId;
      if (typeFilter) ledParams.itemType = typeFilter;
      if (fromDate) ledParams.fromDate = fromDate;
      if (toDate) ledParams.toDate = toDate;

      const [sumRes, alertRes, ledRes, recRes] = await Promise.all([
        api.get<ApiResponse<StockSummary[]>>('/inventory/summary', { params: sumParams }),
        api.get<ApiResponse<StockSummary[]>>('/inventory/alerts', { params: alertParams }),
        api.get<ApiResponse<PageResponse<StockLedgerEntry>>>('/inventory/ledger', { params: ledParams }),
        api.get<ApiResponse<typeof reconciliation>>('/inventory/reconciliation'),
      ]);

      const sumList = sumRes.data.data;
      setSummary(sumList);
      setAlerts(alertRes.data.data);
      setLedger(ledRes.data.data.content);
      setReconciliation(recRes.data.data);

      const activeItems = sumList.filter((s) => s.active);
      if (activeItems.length > 0 && adjItemId === 0) {
        setAdjItemId(activeItems[0].inventoryItemId);
        setAdjUnitCode(activeItems[0].unitCode);
      }
      if (activeItems.length > 0 && openItemId === 0) {
        setOpenItemId(activeItems[0].inventoryItemId);
        setOpenUnitCode(activeItems[0].unitCode);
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
    if (!selected || !adjQty || !adjReason.trim()) {
      setError('Select an active item, positive quantity, and enter an audit reason.');
      return;
    }
    try {
      await api.post('/inventory/adjustments', {
        inventoryItemId: adjItemId,
        adjustmentType: adjType,
        quantity: Number(adjQty),
        unitCode: adjUnitCode || selected.unitCode,
        reasonCode: adjReasonCode,
        reason: adjReason.trim(),
        remarks: adjReason.trim(),
      });
      setSuccess(`Audited stock adjustment (${adjReasonCode}) recorded for ${selected.name}.`);
      setAdjQty('');
      setAdjReason('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleOpeningStock = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    const selected = summary.find((s) => s.inventoryItemId === openItemId);
    if (!selected || openQty === '' || openUnitCost === '') {
      setError('Select an item, opening quantity, and unit cost.');
      return;
    }
    try {
      await api.post('/inventory/opening-stock', {
        inventoryItemId: openItemId,
        quantity: Number(openQty),
        unitCode: openUnitCode || selected.unitCode,
        unitCost: Number(openUnitCost),
        asOfDate: openAsOfDate || null,
        remarks: openRemarks.trim() || 'Initial opening stock balance',
      });
      setSuccess(`Opening stock recorded for ${selected.name}.`);
      setOpenQty('');
      setOpenUnitCost('');
      setOpenRemarks('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleReconcile = async (itemId: number) => {
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/inventory/reconcile/${itemId}`);
      setSuccess(`Item #${itemId} reconciled and logged to audit trail.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const displayedSummary = summary.filter((s) => {
    if (stockFilter === 'OUT') return s.outOfStock;
    if (stockFilter === 'LOW') return s.lowStock;
    return true;
  });

  const totalValuation = summary.reduce((acc, s) => acc + (s.totalValue || 0), 0);
  const lowCount = alerts.length;
  const outCount = summary.filter((s) => s.active && s.outOfStock).length;
  const discrepancyCount = reconciliation.filter((r) => !r.reconciled).length;

  const selectedAdjItem = summary.find((s) => s.inventoryItemId === adjItemId);
  const selectedOpenItem = summary.find((s) => s.inventoryItemId === openItemId);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Inventory Valuation & Stock Ledger</h1>
          <p className="text-sm text-slate-500">
            Pack-size isolated stock balances, weighted average costing, alerts, and immutable ledger audit
          </p>
        </div>
        {!isAdmin && (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only mode (ADMIN required for adjustments, opening stock, or reconciliation)
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard label="Total Valuation" value={formatInr(totalValuation)} accent="blue" />
        <KpiCard label="Tracked Items / SKUs" value={String(summary.length)} accent="slate" />
        <KpiCard label="Low-Stock Alerts" value={String(lowCount)} accent={lowCount > 0 ? 'amber' : 'emerald'} />
        <KpiCard label="Out of Stock" value={String(outCount)} accent={outCount > 0 ? 'rose' : 'emerald'} />
      </div>

      {alerts.length > 0 && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-3.5 flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-start gap-2.5 text-sm text-amber-900">
            <AlertTriangle className="w-4 h-4 text-amber-600 shrink-0 mt-0.5" />
            <div>
              <span className="font-semibold">{alerts.length} active item(s) at or below reorder threshold: </span>
              <span className="text-amber-800">
                {alerts.slice(0, 4).map((a) => `${a.name} (${formatQty(a.quantityOnHand)} ${a.unitCode})`).join(', ')}
                {alerts.length > 4 ? ` +${alerts.length - 4} more` : ''}
              </span>
            </div>
          </div>
          <div className="flex gap-1.5">
            <button
              onClick={() => setStockFilter(stockFilter === 'LOW' ? 'ALL' : 'LOW')}
              className="px-2.5 py-1 rounded bg-white border border-amber-300 text-xs font-medium text-amber-900 hover:bg-amber-100"
            >
              {stockFilter === 'LOW' ? 'Show All' : 'Filter Low Stock'}
            </button>
          </div>
        </div>
      )}

      {/* Filters + Summary */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-semibold text-slate-900">Current Stock Valuation</h2>
          <div className="flex flex-wrap gap-2 items-center">
            <input
              type="text"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Search code / name..."
              className="border border-slate-300 rounded-lg px-3 py-1.5 text-xs"
            />
            <select
              value={typeFilter}
              onChange={(e) => setTypeFilter(e.target.value as InventoryItemType | '')}
              className="border border-slate-300 rounded-lg px-3 py-1.5 text-xs"
            >
              <option value="">All Types</option>
              <option value="RAW_MATERIAL">RAW_MATERIAL</option>
              <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
              <option value="WIP">WIP</option>
              <option value="FINISHED_GOOD">FINISHED_GOOD</option>
            </select>
            <select
              value={stockFilter}
              onChange={(e) => setStockFilter(e.target.value as 'ALL' | 'LOW' | 'OUT')}
              className="border border-slate-300 rounded-lg px-3 py-1.5 text-xs"
            >
              <option value="ALL">All Stock States</option>
              <option value="LOW">Low Stock Only</option>
              <option value="OUT">Out of Stock Only</option>
            </select>
          </div>
        </div>

        {loading ? (
          <LoadingSpinner />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 text-left">Code</th>
                  <th className="px-3 py-2.5 text-left">Item</th>
                  <th className="px-3 py-2.5 text-left">Type</th>
                  <th className="px-3 py-2.5 text-left">Pack Size</th>
                  <th className="px-3 py-2.5 text-right">On Hand</th>
                  <th className="px-3 py-2.5 text-right">Avg Cost</th>
                  <th className="px-3 py-2.5 text-right">Total Value</th>
                  <th className="px-3 py-2.5 text-right">Reorder</th>
                  <th className="px-4 py-2.5 text-center">Status</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {displayedSummary.map((item) => (
                  <tr key={item.inventoryItemId} className="hover:bg-slate-50/70">
                    <td className="px-4 py-2.5 font-mono text-xs text-slate-600">{item.code}</td>
                    <td className="px-3 py-2.5 font-medium text-slate-900">
                      <Link
                        to={`/inventory/${item.inventoryItemId}`}
                        className="inline-flex items-center gap-1.5 text-blue-600 hover:underline"
                      >
                        {item.name}
                        <Eye className="w-3.5 h-3.5 opacity-70" />
                      </Link>
                    </td>
                    <td className="px-3 py-2.5 text-xs text-slate-600">{item.itemType}</td>
                    <td className="px-3 py-2.5 text-xs text-slate-600">{item.packLabel || '—'}</td>
                    <td className="px-3 py-2.5 text-right font-semibold tabular-nums">
                      {formatQty(item.quantityOnHand)} {item.unitCode}
                    </td>
                    <td className="px-3 py-2.5 text-right tabular-nums text-slate-700">{formatInr(item.avgUnitCost)}</td>
                    <td className="px-3 py-2.5 text-right font-semibold tabular-nums text-slate-900">
                      {formatInr(item.totalValue)}
                    </td>
                    <td className="px-3 py-2.5 text-right text-slate-500 tabular-nums">{formatQty(item.reorderLevel)}</td>
                    <td className="px-4 py-2.5 text-center">
                      {!item.active ? (
                        <StatusBadge status="INACTIVE" />
                      ) : item.outOfStock ? (
                        <span className="inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border bg-rose-50 text-rose-700 border-rose-200">
                          OUT OF STOCK
                        </span>
                      ) : item.lowStock ? (
                        <StatusBadge status="LOW" />
                      ) : (
                        <StatusBadge status="OK" />
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* ADMIN-only Adjustment & Opening Stock Forms */}
      {isAdmin && (
        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
          <form onSubmit={handleAdjust} className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-3">
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <Sliders className="w-4 h-4 text-blue-600" /> Audited Stock Adjustment
            </h2>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <div className="sm:col-span-2">
                <label className="block text-xs font-medium text-slate-700 mb-1">Active Item *</label>
                <select
                  value={adjItemId}
                  onChange={(e) => {
                    const nextId = Number(e.target.value);
                    const found = summary.find((s) => s.inventoryItemId === nextId);
                    setAdjItemId(nextId);
                    if (found) setAdjUnitCode(found.unitCode);
                  }}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                >
                  {summary
                    .filter((s) => s.active)
                    .map((s) => (
                      <option key={s.inventoryItemId} value={s.inventoryItemId}>
                        {s.code} — {s.name} ({formatQty(s.quantityOnHand)} {s.unitCode})
                      </option>
                    ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Direction *</label>
                <select
                  value={adjType}
                  onChange={(e) => setAdjType(e.target.value as 'INCREASE' | 'DECREASE')}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                >
                  <option value="INCREASE">INCREASE (+)</option>
                  <option value="DECREASE">DECREASE (-)</option>
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Reason Code *</label>
                <select
                  value={adjReasonCode}
                  onChange={(e) => setAdjReasonCode(e.target.value)}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                >
                  {REASON_CODES.map((rc) => (
                    <option key={rc} value={rc}>{rc}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Quantity *</label>
                <input
                  type="number"
                  step="0.0001"
                  min="0.0001"
                  value={adjQty}
                  onChange={(e) => setAdjQty(e.target.value)}
                  placeholder="0.50"
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Unit *</label>
                <select
                  value={adjUnitCode}
                  onChange={(e) => setAdjUnitCode(e.target.value)}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                >
                  {compatibleUnits(selectedAdjItem?.unitCode || 'kg').map((u) => (
                    <option key={u} value={u}>{u}</option>
                  ))}
                </select>
              </div>
              <div className="sm:col-span-2">
                <label className="block text-xs font-medium text-slate-700 mb-1">Audit Remarks / Reason *</label>
                <input
                  type="text"
                  value={adjReason}
                  onChange={(e) => setAdjReason(e.target.value)}
                  placeholder="Describe count variance, spillage, or sample issue"
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                />
              </div>
            </div>
            <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium rounded-lg">
              Post Adjustment
            </button>
          </form>

          <form onSubmit={handleOpeningStock} className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-3">
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <PackagePlus className="w-4 h-4 text-emerald-600" /> Controlled Opening Stock Setup
            </h2>
            <p className="text-xs text-slate-500">Permitted once per item when initializing balances before purchases/movements.</p>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <div className="sm:col-span-2">
                <label className="block text-xs font-medium text-slate-700 mb-1">Inventory Item *</label>
                <select
                  value={openItemId}
                  onChange={(e) => {
                    const nextId = Number(e.target.value);
                    const found = summary.find((s) => s.inventoryItemId === nextId);
                    setOpenItemId(nextId);
                    if (found) setOpenUnitCode(found.unitCode);
                  }}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                >
                  {summary
                    .filter((s) => s.active)
                    .map((s) => (
                      <option key={s.inventoryItemId} value={s.inventoryItemId}>
                        {s.code} — {s.name} ({s.unitCode})
                      </option>
                    ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Opening Qty *</label>
                <input
                  type="number"
                  step="0.0001"
                  min="0"
                  value={openQty}
                  onChange={(e) => setOpenQty(e.target.value)}
                  placeholder="100"
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Unit *</label>
                <select
                  value={openUnitCode}
                  onChange={(e) => setOpenUnitCode(e.target.value)}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                >
                  {compatibleUnits(selectedOpenItem?.unitCode || 'kg').map((u) => (
                    <option key={u} value={u}>{u}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">Unit Cost (₹) *</label>
                <input
                  type="number"
                  step="0.01"
                  min="0"
                  value={openUnitCost}
                  onChange={(e) => setOpenUnitCost(e.target.value)}
                  placeholder="42.00"
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-700 mb-1">As-Of Date</label>
                <input
                  type="date"
                  value={openAsOfDate}
                  onChange={(e) => setOpenAsOfDate(e.target.value)}
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                />
              </div>
              <div className="sm:col-span-2">
                <label className="block text-xs font-medium text-slate-700 mb-1">Remarks</label>
                <input
                  type="text"
                  value={openRemarks}
                  onChange={(e) => setOpenRemarks(e.target.value)}
                  placeholder="Initial go-live opening balance"
                  className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
                />
              </div>
            </div>
            <button type="submit" className="px-4 py-2 bg-emerald-600 hover:bg-emerald-700 text-white text-sm font-medium rounded-lg">
              Record Opening Stock
            </button>
          </form>
        </div>
      )}

      {/* Stock Ledger Audit Table */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-sm font-semibold text-slate-900">Stock Ledger Audit Trail (Append-Only)</h2>
          <div className="flex flex-wrap gap-2">
            <select
              value={ledgerItemId}
              onChange={(e) => setLedgerItemId(e.target.value)}
              className="border border-slate-300 rounded-lg px-2.5 py-1 text-xs"
            >
              <option value="">All Items</option>
              {summary.map((s) => (
                <option key={s.inventoryItemId} value={s.inventoryItemId}>
                  {s.code} — {s.name}
                </option>
              ))}
            </select>
            <input
              type="date"
              value={fromDate}
              onChange={(e) => setFromDate(e.target.value)}
              className="border border-slate-300 rounded-lg px-2.5 py-1 text-xs"
            />
            <input
              type="date"
              value={toDate}
              onChange={(e) => setToDate(e.target.value)}
              className="border border-slate-300 rounded-lg px-2.5 py-1 text-xs"
            />
          </div>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-3 py-2.5 text-left">Date</th>
                <th className="px-3 py-2.5 text-left">Item</th>
                <th className="px-3 py-2.5 text-left">Type</th>
                <th className="px-3 py-2.5 text-right">Qty In</th>
                <th className="px-3 py-2.5 text-right">Qty Out</th>
                <th className="px-3 py-2.5 text-right">Balance</th>
                <th className="px-3 py-2.5 text-right">Unit Cost</th>
                <th className="px-3 py-2.5 text-right">Value</th>
                <th className="px-3 py-2.5 text-left">Source</th>
                <th className="px-3 py-2.5 text-left">User</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {ledger.map((l) => (
                <tr key={l.id} className="hover:bg-slate-50/70">
                  <td className="px-3 py-2 text-slate-600">{l.transactionDate}</td>
                  <td className="px-3 py-2 font-medium text-slate-900">
                    <Link to={`/inventory/${l.inventoryItemId}`} className="text-blue-600 hover:underline">
                      {l.itemName}
                    </Link>
                  </td>
                  <td className="px-3 py-2">
                    <span className="font-mono text-xs px-1.5 py-0.5 bg-slate-100 text-slate-700 rounded">
                      {l.transactionType}
                    </span>
                  </td>
                  <td className="px-3 py-2 text-right font-semibold tabular-nums text-emerald-700">
                    {l.quantityIn > 0 ? `+${formatQty(l.quantityIn)} ${l.unitCode}` : '—'}
                  </td>
                  <td className="px-3 py-2 text-right font-semibold tabular-nums text-rose-700">
                    {l.quantityOut > 0 ? `-${formatQty(l.quantityOut)} ${l.unitCode}` : '—'}
                  </td>
                  <td className="px-3 py-2 text-right tabular-nums text-slate-800">{formatQty(l.balanceAfter)}</td>
                  <td className="px-3 py-2 text-right tabular-nums text-slate-600">{formatInr(l.unitCost)}</td>
                  <td className="px-3 py-2 text-right font-medium tabular-nums">{formatInr(l.totalCost)}</td>
                  <td className="px-3 py-2 text-xs text-slate-600">
                    {l.sourceDocType === 'PURCHASE' ? (
                      <Link to={`/purchases/${l.sourceDocId}`} className="text-blue-600 hover:underline">
                        {l.sourceDocNumber}
                      </Link>
                    ) : (
                      `${l.sourceDocType}: ${l.sourceDocNumber}`
                    )}
                  </td>
                  <td className="px-3 py-2 text-xs text-slate-500">{l.createdByUsername}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* Stock Reconciliation Panel */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 flex items-center justify-between">
          <div>
            <h2 className="text-sm font-semibold text-slate-900">Balance vs Ledger Reconciliation</h2>
            <p className="text-xs text-slate-500">
              {discrepancyCount === 0
                ? 'All stock balances match the append-only stock ledger.'
                : `${discrepancyCount} item(s) show balance vs ledger discrepancy.`}
            </p>
          </div>
          <StatusBadge status={discrepancyCount === 0 ? 'OK' : 'FLAGGED'} />
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2 text-left">Item</th>
                <th className="px-3 py-2 text-right">Balance Qty</th>
                <th className="px-3 py-2 text-right">Ledger Qty</th>
                <th className="px-3 py-2 text-right">Qty Diff</th>
                <th className="px-3 py-2 text-right">Value Diff</th>
                <th className="px-4 py-2 text-right">State</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {reconciliation.map((r) => (
                <tr key={r.inventoryItemId} className="hover:bg-slate-50/70">
                  <td className="px-4 py-2 font-medium text-slate-900">{r.itemName}</td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatQty(r.balanceQty)}</td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatQty(r.ledgerQty)}</td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatQty(r.qtyDiscrepancy)}</td>
                  <td className="px-3 py-2 text-right tabular-nums">{formatInr(r.valueDiscrepancy)}</td>
                  <td className="px-4 py-2 text-right">
                    {r.reconciled ? (
                      <StatusBadge status="OK" />
                    ) : isAdmin ? (
                      <button
                        onClick={() => handleReconcile(r.inventoryItemId)}
                        className="px-2.5 py-1 bg-blue-600 hover:bg-blue-700 text-white text-xs font-medium rounded"
                      >
                        Reconcile
                      </button>
                    ) : (
                      <StatusBadge status="FLAGGED" />
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
