import React, { useEffect, useState } from 'react';
import { Plus, CheckCircle2 } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Purchase, StockSummary, Supplier } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function PurchasesPage() {
  const { hasRole } = useAuth();
  const canEdit = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');

  const [purchases, setPurchases] = useState<Purchase[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [items, setItems] = useState<StockSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [supplierId, setSupplierId] = useState<number>(0);
  const [inventoryItemId, setInventoryItemId] = useState<number>(0);
  const [quantity, setQuantity] = useState('60');
  const [unitRate, setUnitRate] = useState('45');
  const [supplierInvoiceNo, setSupplierInvoiceNo] = useState('');
  const [receiveImmediately, setReceiveImmediately] = useState(true);

  const load = async () => {
    setLoading(true);
    try {
      const [poRes, supRes, stockRes] = await Promise.all([
        api.get<ApiResponse<Purchase[]>>('/purchases'),
        api.get<ApiResponse<Supplier[]>>('/suppliers'),
        api.get<ApiResponse<StockSummary[]>>('/inventory/summary'),
      ]);
      setPurchases(poRes.data.data);
      setSuppliers(supRes.data.data);
      const rawAndPkg = stockRes.data.data.filter(
        (s) => s.itemType === 'RAW_MATERIAL' || s.itemType === 'PACKAGING_MATERIAL'
      );
      setItems(rawAndPkg);
      if (supRes.data.data.length > 0 && supplierId === 0) setSupplierId(supRes.data.data[0].id);
      if (rawAndPkg.length > 0 && inventoryItemId === 0) setInventoryItemId(rawAndPkg[0].inventoryItemId);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    const sel = items.find((i) => i.inventoryItemId === inventoryItemId);
    if (!supplierId || !sel || !quantity || !unitRate) {
      setError('Fill supplier, material, quantity, and unit rate');
      return;
    }
    try {
      const res = await api.post<ApiResponse<Purchase>>('/purchases', {
        supplierId,
        supplierInvoiceNo,
        receiveImmediately,
        items: [
          {
            inventoryItemId,
            quantity: Number(quantity),
            unitCode: sel.unitCode,
            unitRate: Number(unitRate),
          },
        ],
      });
      setSuccess(`Purchase ${res.data.data.purchaseNumber} recorded (${res.data.data.status}).`);
      setSupplierInvoiceNo('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleReceive = async (id: number) => {
    setError(null);
    try {
      await api.post(`/purchases/${id}/receive`);
      setSuccess('Purchase received and stock updated with Weighted Average cost.');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-bold text-slate-900">Purchases &amp; Material Receipts</h1>
        <p className="text-sm text-slate-500">Receiving a purchase updates the stock ledger and recomputes Weighted Average valuation</p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {canEdit && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <div className="font-semibold text-sm text-slate-900 flex items-center gap-2">
            <Plus className="w-4 h-4 text-blue-600" /> Record Material Purchase
          </div>
          <div className="grid sm:grid-cols-2 lg:grid-cols-5 gap-3">
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Supplier</label>
              <select
                value={supplierId}
                onChange={(e) => setSupplierId(Number(e.target.value))}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
              >
                {suppliers.map((s) => (
                  <option key={s.id} value={s.id}>{s.name}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Material</label>
              <select
                value={inventoryItemId}
                onChange={(e) => setInventoryItemId(Number(e.target.value))}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
              >
                {items.map((i) => (
                  <option key={i.inventoryItemId} value={i.inventoryItemId}>
                    {i.name} ({i.unitCode})
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Quantity</label>
              <input
                type="number"
                step="0.001"
                value={quantity}
                onChange={(e) => setQuantity(e.target.value)}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Rate (â‚¹ / unit)</label>
              <input
                type="number"
                step="0.01"
                value={unitRate}
                onChange={(e) => setUnitRate(e.target.value)}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Supplier Inv No</label>
              <input
                value={supplierInvoiceNo}
                onChange={(e) => setSupplierInvoiceNo(e.target.value)}
                placeholder="Optional"
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
          </div>
          <div className="flex items-center justify-between">
            <label className="inline-flex items-center gap-2 text-xs text-slate-700">
              <input
                type="checkbox"
                checked={receiveImmediately}
                onChange={(e) => setReceiveImmediately(e.target.checked)}
              />
              Receive into inventory immediately
            </label>
            <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">
              Save Purchase
            </button>
          </div>
        </form>
      )}

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 font-semibold text-sm text-slate-900">Purchase Register</div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">PO Number</th>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Supplier</th>
                <th className="px-4 py-3">Items</th>
                <th className="px-4 py-3 text-right">Total</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {purchases.length === 0 ? (
                <tr><td colSpan={7} className="px-4 py-8 text-center text-slate-400">No purchases recorded yet.</td></tr>
              ) : (
                purchases.map((p) => (
                  <tr key={p.id}>
                    <td className="px-4 py-3 font-mono font-semibold">{p.purchaseNumber}</td>
                    <td className="px-4 py-3">{p.purchaseDate}</td>
                    <td className="px-4 py-3">{p.supplierName}</td>
                    <td className="px-4 py-3">
                      {p.items.map((it) => `${it.itemName}: ${formatQty(it.quantity)} ${it.unitCode} @ ${formatInr(it.unitRate)}`).join(', ')}
                    </td>
                    <td className="px-4 py-3 text-right font-bold">{formatInr(p.totalAmount)}</td>
                    <td className="px-4 py-3"><StatusBadge status={p.status} /></td>
                    <td className="px-4 py-3">
                      {canEdit && p.status === 'DRAFT' && (
                        <button
                          onClick={() => handleReceive(p.id)}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-emerald-600 text-white rounded text-xs font-medium"
                        >
                          <CheckCircle2 className="w-3 h-3" /> Receive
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
    </div>
  );
}
