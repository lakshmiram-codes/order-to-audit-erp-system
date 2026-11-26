import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, Eye, Plus, Trash2 } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Purchase, StockSummary, Supplier } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, KpiCard, LoadingSpinner, StatusBadge } from '../../components/ui';

interface LineDraft {
  inventoryItemId: number;
  quantity: string;
  unitCode: string;
  unitRate: string;
  batchNumber: string;
  expiryDate: string;
}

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

export default function PurchasesPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [purchases, setPurchases] = useState<Purchase[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [materials, setMaterials] = useState<StockSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  // Filters
  const [searchFilter, setSearchFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [supplierFilter, setSupplierFilter] = useState('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');

  // Create Purchase form
  const [supplierId, setSupplierId] = useState<number>(0);
  const [purchaseDate, setPurchaseDate] = useState(new Date().toISOString().slice(0, 10));
  const [supplierInvoiceNo, setSupplierInvoiceNo] = useState('');
  const [supplierInvoiceDate, setSupplierInvoiceDate] = useState('');
  const [taxAmount, setTaxAmount] = useState('0');
  const [notes, setNotes] = useState('');
  const [receiveImmediately, setReceiveImmediately] = useState(true);
  const [lines, setLines] = useState<LineDraft[]>([]);

  const load = async () => {
    setLoading(true);
    try {
      const params: Record<string, string> = {};
      if (searchFilter.trim()) params.search = searchFilter.trim();
      if (statusFilter) params.status = statusFilter;
      if (supplierFilter) params.supplierId = supplierFilter;
      if (fromDate) params.fromDate = fromDate;
      if (toDate) params.toDate = toDate;

      const [poRes, supRes, stockRes] = await Promise.all([
        api.get<ApiResponse<Purchase[]>>('/purchases', { params }),
        api.get<ApiResponse<Supplier[]>>('/suppliers'),
        api.get<ApiResponse<StockSummary[]>>('/inventory/summary'),
      ]);
      setPurchases(poRes.data.data);

      const activeSuppliers = supRes.data.data.filter((s) => s.active);
      setSuppliers(supRes.data.data);
      const rawAndPkg = stockRes.data.data.filter(
        (s) => s.active && (s.itemType === 'RAW_MATERIAL' || s.itemType === 'PACKAGING_MATERIAL')
      );
      setMaterials(rawAndPkg);

      if (activeSuppliers.length > 0 && supplierId === 0) {
        setSupplierId(activeSuppliers[0].id);
      }
      if (rawAndPkg.length > 0 && lines.length === 0) {
        setLines([
          {
            inventoryItemId: rawAndPkg[0].inventoryItemId,
            quantity: '60',
            unitCode: rawAndPkg[0].unitCode,
            unitRate: '45',
            batchNumber: '',
            expiryDate: '',
          },
        ]);
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [statusFilter, supplierFilter, fromDate, toDate]);

  const handleSearchSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    load();
  };

  const handleAddLine = () => {
    if (materials.length === 0) return;
    const first = materials[0];
    setLines((prev) => [
      ...prev,
      {
        inventoryItemId: first.inventoryItemId,
        quantity: '10',
        unitCode: first.unitCode,
        unitRate: '0',
        batchNumber: '',
        expiryDate: '',
      },
    ]);
  };

  const estimatedSubtotal = lines.reduce(
    (sum, l) => sum + (Number(l.quantity) || 0) * (Number(l.unitRate) || 0),
    0
  );
  const estimatedTotal = estimatedSubtotal + (Number(taxAmount) || 0);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    if (!supplierId || lines.length === 0) {
      setError('Select an active supplier and add at least one line item.');
      return;
    }
    setSubmitting(true);
    try {
      const res = await api.post<ApiResponse<Purchase>>('/purchases', {
        supplierId,
        purchaseDate: purchaseDate || null,
        supplierInvoiceNo: supplierInvoiceNo.trim() || null,
        supplierInvoiceDate: supplierInvoiceDate || null,
        taxAmount: Number(taxAmount || 0),
        notes: notes.trim() || null,
        receiveImmediately,
        items: lines.map((l) => ({
          inventoryItemId: Number(l.inventoryItemId),
          quantity: Number(l.quantity),
          unitCode: l.unitCode,
          unitRate: Number(l.unitRate),
          batchNumber: l.batchNumber.trim() || null,
          expiryDate: l.expiryDate || null,
        })),
      });
      setSuccess(`Purchase ${res.data.data.purchaseNumber} recorded (${res.data.data.status}).`);
      setSupplierInvoiceNo('');
      setSupplierInvoiceDate('');
      setNotes('');
      setTaxAmount('0');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleReceive = async (poId: number) => {
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Purchase>>(`/purchases/${poId}/receive`);
      setSuccess(`Purchase ${res.data.data.purchaseNumber} received into stock ledger.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const receivedCount = purchases.filter((p) => p.status === 'RECEIVED').length;
  const draftCount = purchases.filter((p) => p.status === 'DRAFT').length;
  const receivedTotal = purchases
    .filter((p) => p.status === 'RECEIVED')
    .reduce((sum, p) => sum + (p.totalAmount || 0), 0);

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Raw Material & Packaging Purchases</h1>
          <p className="text-sm text-slate-500">
            Record supplier purchases, receive goods into stock, and review weighted average cost updates
          </p>
        </div>
        {!isAdmin && (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only mode (ADMIN required to create, receive, or reverse purchases)
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard label="Listed Purchases" value={String(purchases.length)} accent="slate" />
        <KpiCard label="Received POs" value={String(receivedCount)} accent="emerald" />
        <KpiCard label="Pending Drafts" value={String(draftCount)} accent="blue" />
        <KpiCard label="Received Spend" value={formatInr(receivedTotal)} accent="amber" />
      </div>

      {isAdmin && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-4">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-slate-900 flex items-center gap-2">
              <Plus className="w-4 h-4 text-blue-600" /> Record Supplier Purchase
            </h2>
            <span className="text-xs text-slate-500">Only active suppliers and raw/packaging materials are eligible</span>
          </div>

          <div className="grid grid-cols-1 md:grid-cols-6 gap-3">
            <div className="md:col-span-2">
              <label className="block text-xs font-medium text-slate-700 mb-1">Active Supplier *</label>
              <select
                value={supplierId}
                onChange={(e) => setSupplierId(Number(e.target.value))}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
              >
                {suppliers
                  .filter((s) => s.active)
                  .map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.code} — {s.name}
                    </option>
                  ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Purchase Date</label>
              <input
                type="date"
                value={purchaseDate}
                onChange={(e) => setPurchaseDate(e.target.value)}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Supplier Invoice No</label>
              <input
                type="text"
                value={supplierInvoiceNo}
                onChange={(e) => setSupplierInvoiceNo(e.target.value)}
                placeholder="INV-2026-001"
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Invoice Date</label>
              <input
                type="date"
                value={supplierInvoiceDate}
                onChange={(e) => setSupplierInvoiceDate(e.target.value)}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Tax Amount (₹)</label>
              <input
                type="number"
                step="0.01"
                min="0"
                value={taxAmount}
                onChange={(e) => setTaxAmount(e.target.value)}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
              />
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold uppercase tracking-wide text-slate-500">Purchase Line Items</span>
              <button
                type="button"
                onClick={handleAddLine}
                className="inline-flex items-center gap-1 text-xs font-medium text-blue-600 hover:underline"
              >
                <Plus className="w-3.5 h-3.5" /> Add Material Line
              </button>
            </div>
            {lines.map((line, idx) => {
              const mat = materials.find((m) => m.inventoryItemId === line.inventoryItemId);
              const units = compatibleUnits(mat?.unitCode || line.unitCode);
              const lineAmount = (Number(line.quantity) || 0) * (Number(line.unitRate) || 0);
              return (
                <div
                  key={idx}
                  className="grid grid-cols-1 md:grid-cols-12 gap-2 items-center bg-slate-50 p-2.5 rounded-lg border border-slate-200"
                >
                  <div className="md:col-span-4">
                    <select
                      value={line.inventoryItemId}
                      onChange={(e) => {
                        const nextId = Number(e.target.value);
                        const nextMat = materials.find((m) => m.inventoryItemId === nextId);
                        setLines((prev) =>
                          prev.map((l, i) =>
                            i === idx
                              ? { ...l, inventoryItemId: nextId, unitCode: nextMat?.unitCode || l.unitCode }
                              : l
                          )
                        );
                      }}
                      className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs bg-white"
                    >
                      {materials.map((m) => (
                        <option key={m.inventoryItemId} value={m.inventoryItemId}>
                          {m.code} — {m.name} [{m.itemType}]
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="md:col-span-2">
                    <input
                      type="number"
                      step="0.0001"
                      min="0.0001"
                      value={line.quantity}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, quantity: e.target.value } : l)))
                      }
                      placeholder="Qty"
                      className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs bg-white"
                    />
                  </div>
                  <div className="md:col-span-1">
                    <select
                      value={line.unitCode}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, unitCode: e.target.value } : l)))
                      }
                      className="w-full border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                    >
                      {units.map((u) => (
                        <option key={u} value={u}>{u}</option>
                      ))}
                    </select>
                  </div>
                  <div className="md:col-span-2">
                    <input
                      type="number"
                      step="0.01"
                      min="0"
                      value={line.unitRate}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, unitRate: e.target.value } : l)))
                      }
                      placeholder="Rate ₹"
                      className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs bg-white"
                    />
                  </div>
                  <div className="md:col-span-2">
                    <input
                      type="text"
                      value={line.batchNumber}
                      onChange={(e) =>
                        setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, batchNumber: e.target.value } : l)))
                      }
                      placeholder="Batch #"
                      className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs bg-white"
                    />
                  </div>
                  <div className="md:col-span-1 flex items-center justify-between gap-1">
                    <span className="text-xs font-medium text-slate-700 tabular-nums">{formatInr(lineAmount)}</span>
                    {lines.length > 1 && (
                      <button
                        type="button"
                        onClick={() => setLines((prev) => prev.filter((_, i) => i !== idx))}
                        className="p-1 text-rose-600 hover:bg-rose-50 rounded"
                        title="Remove line"
                      >
                        <Trash2 className="w-3.5 h-3.5" />
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>

          <div className="flex flex-wrap items-center justify-between gap-3 pt-1">
            <div className="flex flex-wrap items-center gap-4">
              <label className="inline-flex items-center gap-2 text-sm text-slate-700 cursor-pointer">
                <input
                  type="checkbox"
                  checked={receiveImmediately}
                  onChange={(e) => setReceiveImmediately(e.target.checked)}
                />
                Receive Immediately & Update Stock Valuation
              </label>
              <input
                type="text"
                value={notes}
                onChange={(e) => setNotes(e.target.value)}
                placeholder="Notes (optional)"
                className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm min-w-[220px]"
              />
            </div>

            <div className="flex items-center gap-4">
              <div className="text-right text-xs text-slate-600">
                Est. Total: <span className="text-sm font-bold text-slate-900">{formatInr(estimatedTotal)}</span>
              </div>
              <button
                type="submit"
                disabled={submitting}
                className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium rounded-lg disabled:opacity-50"
              >
                {receiveImmediately ? 'Save & Receive Stock' : 'Save as Draft'}
              </button>
            </div>
          </div>
        </form>
      )}

      <form onSubmit={handleSearchSubmit} className="bg-white rounded-lg border border-slate-200 p-3 shadow-sm flex flex-wrap gap-2.5 items-center">
        <input
          type="text"
          value={searchFilter}
          onChange={(e) => setSearchFilter(e.target.value)}
          placeholder="Search PO #, invoice #, supplier..."
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm flex-1 min-w-[180px]"
        />
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
        >
          <option value="">All Statuses</option>
          <option value="DRAFT">DRAFT</option>
          <option value="RECEIVED">RECEIVED</option>
          <option value="CANCELLED">CANCELLED</option>
          <option value="REVERSED">REVERSED</option>
        </select>
        <select
          value={supplierFilter}
          onChange={(e) => setSupplierFilter(e.target.value)}
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
        >
          <option value="">All Suppliers</option>
          {suppliers.map((s) => (
            <option key={s.id} value={s.id}>{s.name}</option>
          ))}
        </select>
        <input
          type="date"
          value={fromDate}
          onChange={(e) => setFromDate(e.target.value)}
          className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm"
        />
        <input
          type="date"
          value={toDate}
          onChange={(e) => setToDate(e.target.value)}
          className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm"
        />
        <button type="submit" className="px-3.5 py-1.5 bg-slate-900 hover:bg-slate-800 text-white text-sm rounded-lg">
          Filter
        </button>
      </form>

      {loading ? (
        <LoadingSpinner />
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 text-left">PO #</th>
                  <th className="px-3 py-2.5 text-left">Date</th>
                  <th className="px-3 py-2.5 text-left">Supplier</th>
                  <th className="px-3 py-2.5 text-left">Invoice #</th>
                  <th className="px-3 py-2.5 text-left">Materials</th>
                  <th className="px-3 py-2.5 text-right">Total</th>
                  <th className="px-3 py-2.5 text-center">Status</th>
                  <th className="px-4 py-2.5 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {purchases.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="px-4 py-8 text-center text-slate-400">
                      No purchases found matching the active filters.
                    </td>
                  </tr>
                ) : (
                  purchases.map((p) => (
                    <tr key={p.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-2.5 font-mono text-xs font-semibold text-slate-900">
                        <Link to={`/purchases/${p.id}`} className="text-blue-600 hover:underline">
                          {p.purchaseNumber}
                        </Link>
                      </td>
                      <td className="px-3 py-2.5 text-slate-600">{p.purchaseDate}</td>
                      <td className="px-3 py-2.5 font-medium text-slate-900">{p.supplierName}</td>
                      <td className="px-3 py-2.5 text-slate-600">{p.supplierInvoiceNo || '—'}</td>
                      <td className="px-3 py-2.5 text-xs text-slate-600">
                        {p.items.map((i) => `${i.itemName} (${formatQty(i.quantity)} ${i.unitCode})`).join(', ')}
                      </td>
                      <td className="px-3 py-2.5 text-right font-semibold tabular-nums">{formatInr(p.totalAmount)}</td>
                      <td className="px-3 py-2.5 text-center">
                        <StatusBadge status={p.status} />
                      </td>
                      <td className="px-4 py-2.5 text-right space-x-2 whitespace-nowrap">
                        <Link
                          to={`/purchases/${p.id}`}
                          className="inline-flex items-center gap-1 text-xs font-medium text-blue-600 hover:underline"
                        >
                          <Eye className="w-3.5 h-3.5" /> Details
                        </Link>
                        {isAdmin && p.status === 'DRAFT' && (
                          <button
                            onClick={() => handleReceive(p.id)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium rounded"
                          >
                            <CheckCircle2 className="w-3.5 h-3.5" /> Receive
                          </button>
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
