import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Edit3, RotateCcw, XCircle, Plus, Trash2 } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Purchase, StockSummary, Supplier } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

interface DraftLineInput {
  inventoryItemId: number;
  quantity: string;
  unitCode: string;
  unitRate: string;
  batchNumber: string;
  expiryDate: string;
  remarks: string;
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

export default function PurchaseDetailsPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [purchase, setPurchase] = useState<Purchase | null>(null);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [materials, setMaterials] = useState<StockSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [showCancelBox, setShowCancelBox] = useState(false);
  const [cancelReason, setCancelReason] = useState('');

  const [showReverseBox, setShowReverseBox] = useState(false);
  const [reverseReason, setReverseReason] = useState('');

  const [editingDraft, setEditingDraft] = useState(false);
  const [supplierId, setSupplierId] = useState<number>(0);
  const [purchaseDate, setPurchaseDate] = useState('');
  const [supplierInvoiceNo, setSupplierInvoiceNo] = useState('');
  const [supplierInvoiceDate, setSupplierInvoiceDate] = useState('');
  const [taxAmount, setTaxAmount] = useState('0');
  const [notes, setNotes] = useState('');
  const [editLines, setEditLines] = useState<DraftLineInput[]>([]);

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const poRes = await api.get<ApiResponse<Purchase>>(`/purchases/${id}`);
      const p = poRes.data.data;
      setPurchase(p);
      setSupplierId(p.supplierId);
      setPurchaseDate(p.purchaseDate || '');
      setSupplierInvoiceNo(p.supplierInvoiceNo || '');
      setSupplierInvoiceDate(p.supplierInvoiceDate || '');
      setTaxAmount(String(p.taxAmount ?? 0));
      setNotes(p.notes || '');
      setEditLines(
        p.items.map((item) => ({
          inventoryItemId: item.inventoryItemId,
          quantity: String(item.quantity),
          unitCode: item.unitCode,
          unitRate: String(item.unitRate),
          batchNumber: item.batchNumber || '',
          expiryDate: item.expiryDate || '',
          remarks: item.remarks || '',
        }))
      );

      if (isAdmin) {
        const [supRes, stockRes] = await Promise.all([
          api.get<ApiResponse<Supplier[]>>('/suppliers', { params: { active: true } }),
          api.get<ApiResponse<StockSummary[]>>('/inventory/summary'),
        ]);
        setSuppliers(supRes.data.data);
        setMaterials(
          stockRes.data.data.filter(
            (s) => s.active && (s.itemType === 'RAW_MATERIAL' || s.itemType === 'PACKAGING_MATERIAL')
          )
        );
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [id]);

  const handleReceive = async () => {
    if (!purchase) return;
    setSubmitting(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Purchase>>(`/purchases/${purchase.id}/receive`);
      setPurchase(res.data.data);
      setSuccess(`Purchase ${res.data.data.purchaseNumber} received and stock ledger updated.`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleCancel = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!purchase) return;
    setSubmitting(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Purchase>>(`/purchases/${purchase.id}/cancel`, {
        reason: cancelReason || 'Cancelled draft purchase',
      });
      setPurchase(res.data.data);
      setShowCancelBox(false);
      setCancelReason('');
      setSuccess(`Draft purchase ${res.data.data.purchaseNumber} cancelled.`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleReverse = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!purchase) return;
    if (!reverseReason.trim()) {
      setError('Reversal reason is mandatory for audit compliance.');
      return;
    }
    setSubmitting(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Purchase>>(`/purchases/${purchase.id}/reverse`, {
        reason: reverseReason.trim(),
      });
      setPurchase(res.data.data);
      setShowReverseBox(false);
      setReverseReason('');
      setSuccess(`Purchase ${res.data.data.purchaseNumber} reversed. Reversal entries posted to stock ledger.`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleUpdateDraft = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!purchase) return;
    setSubmitting(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.put<ApiResponse<Purchase>>(`/purchases/${purchase.id}`, {
        supplierId,
        purchaseDate: purchaseDate || null,
        supplierInvoiceNo: supplierInvoiceNo.trim() || null,
        supplierInvoiceDate: supplierInvoiceDate || null,
        taxAmount: Number(taxAmount || 0),
        notes: notes.trim() || null,
        receiveImmediately: false,
        items: editLines.map((l) => ({
          inventoryItemId: Number(l.inventoryItemId),
          quantity: Number(l.quantity),
          unitCode: l.unitCode,
          unitRate: Number(l.unitRate),
          batchNumber: l.batchNumber.trim() || null,
          expiryDate: l.expiryDate || null,
          remarks: l.remarks.trim() || null,
        })),
      });
      setPurchase(res.data.data);
      setEditingDraft(false);
      setSuccess(`Draft purchase ${res.data.data.purchaseNumber} updated.`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) return <LoadingSpinner label="Loading purchase details..." />;
  if (!purchase) {
    return (
      <div className="space-y-4">
        <Link to="/purchases" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to Purchases
        </Link>
        <AlertBanner type="error" message={error || 'Purchase record not found'} />
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <Link to="/purchases" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-600 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Back to Purchases
          </Link>
          <div className="flex flex-wrap items-center gap-3">
            <h1 className="text-xl font-bold text-slate-900 font-mono">{purchase.purchaseNumber}</h1>
            <StatusBadge status={purchase.status} />
          </div>
          <p className="text-sm text-slate-500 mt-0.5">
            Supplier: <Link to={`/suppliers/${purchase.supplierId}`} className="text-blue-600 hover:underline font-medium">{purchase.supplierCode} — {purchase.supplierName}</Link>
          </p>
        </div>

        {isAdmin ? (
          <div className="flex flex-wrap items-center gap-2">
            {purchase.status === 'DRAFT' && (
              <>
                <button
                  onClick={handleReceive}
                  disabled={submitting}
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium rounded-lg disabled:opacity-50"
                >
                  <CheckCircle2 className="w-4 h-4" /> Receive Goods (Update Stock)
                </button>
                <button
                  onClick={() => {
                    setEditingDraft(!editingDraft);
                    setShowCancelBox(false);
                  }}
                  disabled={submitting}
                  className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 text-xs font-medium rounded-lg"
                >
                  <Edit3 className="w-4 h-4" /> {editingDraft ? 'Close Edit' : 'Edit Draft'}
                </button>
                <button
                  onClick={() => {
                    setShowCancelBox(!showCancelBox);
                    setEditingDraft(false);
                  }}
                  disabled={submitting}
                  className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-rose-300 hover:bg-rose-50 text-rose-700 text-xs font-medium rounded-lg"
                >
                  <XCircle className="w-4 h-4" /> Cancel Draft
                </button>
              </>
            )}
            {purchase.status === 'RECEIVED' && (
              <button
                onClick={() => setShowReverseBox(!showReverseBox)}
                disabled={submitting}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-white border border-rose-300 hover:bg-rose-50 text-rose-700 text-xs font-medium rounded-lg"
              >
                <RotateCcw className="w-4 h-4" /> Reverse Receipt
              </button>
            )}
          </div>
        ) : (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only view (ADMIN required for purchase actions)
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {showCancelBox && isAdmin && purchase.status === 'DRAFT' && (
        <form onSubmit={handleCancel} className="bg-white rounded-lg border border-rose-200 p-4 shadow-sm space-y-3">
          <h3 className="text-sm font-semibold text-rose-800">Cancel Draft Purchase</h3>
          <p className="text-xs text-slate-600">Cancelled drafts cannot be received later and leave an audit trail.</p>
          <div className="flex flex-wrap gap-2">
            <input
              type="text"
              value={cancelReason}
              onChange={(e) => setCancelReason(e.target.value)}
              placeholder="Cancellation reason (optional)"
              className="flex-1 min-w-[240px] border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
            />
            <button type="submit" disabled={submitting} className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white text-sm font-medium rounded-lg">
              Confirm Cancel
            </button>
            <button type="button" onClick={() => setShowCancelBox(false)} className="px-3 py-1.5 bg-slate-100 text-slate-700 text-sm rounded-lg">
              Dismiss
            </button>
          </div>
        </form>
      )}

      {showReverseBox && isAdmin && purchase.status === 'RECEIVED' && (
        <form onSubmit={handleReverse} className="bg-white rounded-lg border border-rose-200 p-4 shadow-sm space-y-3">
          <h3 className="text-sm font-semibold text-rose-800">Reverse Received Purchase</h3>
          <p className="text-xs text-slate-600">
            Reversing posts negative <span className="font-mono">STOCK_REVERSAL</span> ledger entries and reverts inventory quantities and valuation.
          </p>
          <div className="flex flex-wrap gap-2">
            <input
              type="text"
              required
              value={reverseReason}
              onChange={(e) => setReverseReason(e.target.value)}
              placeholder="Mandatory audit reason for reversal (e.g., Wrong invoice / goods returned)"
              className="flex-1 min-w-[280px] border border-slate-300 rounded-lg px-3 py-1.5 text-sm"
            />
            <button type="submit" disabled={submitting} className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white text-sm font-medium rounded-lg">
              Confirm Reversal
            </button>
            <button type="button" onClick={() => setShowReverseBox(false)} className="px-3 py-1.5 bg-slate-100 text-slate-700 text-sm rounded-lg">
              Dismiss
            </button>
          </div>
        </form>
      )}

      {editingDraft && isAdmin && purchase.status === 'DRAFT' && (
        <form onSubmit={handleUpdateDraft} className="bg-white rounded-lg border border-blue-200 p-4 shadow-sm space-y-4">
          <h3 className="text-sm font-semibold text-slate-900">Edit Draft Purchase</h3>
          <div className="grid grid-cols-1 md:grid-cols-5 gap-3">
            <div className="md:col-span-2">
              <label className="block text-xs font-medium text-slate-700 mb-1">Supplier *</label>
              <select
                value={supplierId}
                onChange={(e) => setSupplierId(Number(e.target.value))}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
              >
                {suppliers.map((s) => (
                  <option key={s.id} value={s.id}>{s.code} — {s.name}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Purchase Date</label>
              <input type="date" value={purchaseDate} onChange={(e) => setPurchaseDate(e.target.value)} className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm" />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Supplier Invoice No</label>
              <input type="text" value={supplierInvoiceNo} onChange={(e) => setSupplierInvoiceNo(e.target.value)} className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm" />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-700 mb-1">Tax Amount (₹)</label>
              <input type="number" step="0.01" min="0" value={taxAmount} onChange={(e) => setTaxAmount(e.target.value)} className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm" />
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold uppercase text-slate-500">Line Items</span>
              <button
                type="button"
                onClick={() => {
                  const first = materials[0];
                  if (!first) return;
                  setEditLines([
                    ...editLines,
                    {
                      inventoryItemId: first.inventoryItemId,
                      quantity: '1',
                      unitCode: first.unitCode,
                      unitRate: '0',
                      batchNumber: '',
                      expiryDate: '',
                      remarks: '',
                    },
                  ]);
                }}
                className="inline-flex items-center gap-1 text-xs font-medium text-blue-600 hover:underline"
              >
                <Plus className="w-3.5 h-3.5" /> Add Line
              </button>
            </div>
            {editLines.map((line, idx) => {
              const mat = materials.find((m) => m.inventoryItemId === line.inventoryItemId);
              const units = compatibleUnits(mat?.unitCode || line.unitCode);
              return (
                <div key={idx} className="grid grid-cols-1 md:grid-cols-7 gap-2 items-center bg-slate-50 p-2 rounded border border-slate-200">
                  <select
                    value={line.inventoryItemId}
                    onChange={(e) => {
                      const nextId = Number(e.target.value);
                      const nextMat = materials.find((m) => m.inventoryItemId === nextId);
                      setEditLines((prev) =>
                        prev.map((l, i) =>
                          i === idx ? { ...l, inventoryItemId: nextId, unitCode: nextMat?.unitCode || l.unitCode } : l
                        )
                      );
                    }}
                    className="md:col-span-2 border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                  >
                    {materials.map((m) => (
                      <option key={m.inventoryItemId} value={m.inventoryItemId}>
                        {m.code} — {m.name} ({m.unitCode})
                      </option>
                    ))}
                  </select>
                  <input
                    type="number"
                    step="0.0001"
                    min="0.0001"
                    value={line.quantity}
                    onChange={(e) =>
                      setEditLines((prev) => prev.map((l, i) => (i === idx ? { ...l, quantity: e.target.value } : l)))
                    }
                    placeholder="Qty"
                    className="border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                  />
                  <select
                    value={line.unitCode}
                    onChange={(e) =>
                      setEditLines((prev) => prev.map((l, i) => (i === idx ? { ...l, unitCode: e.target.value } : l)))
                    }
                    className="border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                  >
                    {units.map((u) => (
                      <option key={u} value={u}>{u}</option>
                    ))}
                  </select>
                  <input
                    type="number"
                    step="0.01"
                    min="0"
                    value={line.unitRate}
                    onChange={(e) =>
                      setEditLines((prev) => prev.map((l, i) => (i === idx ? { ...l, unitRate: e.target.value } : l)))
                    }
                    placeholder="Rate ₹"
                    className="border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                  />
                  <input
                    type="text"
                    value={line.batchNumber}
                    onChange={(e) =>
                      setEditLines((prev) => prev.map((l, i) => (i === idx ? { ...l, batchNumber: e.target.value } : l)))
                    }
                    placeholder="Batch #"
                    className="border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                  />
                  <div className="flex justify-end">
                    {editLines.length > 1 && (
                      <button
                        type="button"
                        onClick={() => setEditLines((prev) => prev.filter((_, i) => i !== idx))}
                        className="p-1 text-rose-600 hover:bg-rose-50 rounded"
                        title="Remove line"
                      >
                        <Trash2 className="w-4 h-4" />
                      </button>
                    )}
                  </div>
                </div>
              );
            })}
          </div>

          <div className="flex items-center gap-2">
            <button type="submit" disabled={submitting} className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium rounded-lg">
              Save Draft Changes
            </button>
            <button type="button" onClick={() => setEditingDraft(false)} className="px-3 py-2 bg-slate-100 text-slate-700 text-sm rounded-lg">
              Cancel
            </button>
          </div>
        </form>
      )}

      <div className="grid grid-cols-1 md:grid-cols-4 gap-4 bg-white rounded-lg border border-slate-200 p-4 shadow-sm text-sm">
        <div>
          <span className="text-xs uppercase text-slate-400">Purchase Date</span>
          <div className="font-medium text-slate-900 mt-0.5">{purchase.purchaseDate}</div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Supplier Invoice</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {purchase.supplierInvoiceNo || '—'}
            {purchase.supplierInvoiceDate ? ` (${purchase.supplierInvoiceDate})` : ''}
          </div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Created By</span>
          <div className="font-medium text-slate-900 mt-0.5">{purchase.createdByUsername || 'SYSTEM'}</div>
        </div>
        <div>
          <span className="text-xs uppercase text-slate-400">Received Info</span>
          <div className="font-medium text-slate-900 mt-0.5">
            {purchase.receivedDate ? `${purchase.receivedDate} (${purchase.receivedByUsername || '—'})` : 'Not received'}
          </div>
        </div>
        {purchase.notes && (
          <div className="md:col-span-4 pt-2 border-t border-slate-100">
            <span className="text-xs uppercase text-slate-400">Notes / Audit Remarks: </span>
            <span className="text-slate-700">{purchase.notes}</span>
          </div>
        )}
      </div>

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200">
          <h2 className="text-sm font-semibold text-slate-900">Purchased Line Items</h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-2.5 text-left">Material</th>
                <th className="px-3 py-2.5 text-left">Type</th>
                <th className="px-3 py-2.5 text-right">Order Qty</th>
                <th className="px-3 py-2.5 text-right">Base Stock Qty</th>
                <th className="px-3 py-2.5 text-right">Unit Rate</th>
                <th className="px-4 py-2.5 text-right">Line Total</th>
                <th className="px-3 py-2.5 text-left">Batch / Expiry</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {purchase.items.map((item) => (
                <tr key={item.id} className="hover:bg-slate-50/70">
                  <td className="px-4 py-2.5">
                    <Link to={`/inventory/${item.inventoryItemId}`} className="font-medium text-blue-600 hover:underline">
                      {item.itemName}
                    </Link>
                    <div className="text-xs font-mono text-slate-500">{item.itemCode}</div>
                  </td>
                  <td className="px-3 py-2.5 text-xs text-slate-600">{item.itemType}</td>
                  <td className="px-3 py-2.5 text-right tabular-nums">
                    {formatQty(item.quantity)} {item.unitCode}
                  </td>
                  <td className="px-3 py-2.5 text-right tabular-nums text-slate-600">
                    {formatQty(item.baseQuantity)} {item.baseUnitCode}
                  </td>
                  <td className="px-3 py-2.5 text-right tabular-nums">{formatInr(item.unitRate)}</td>
                  <td className="px-4 py-2.5 text-right font-semibold tabular-nums">{formatInr(item.lineTotal)}</td>
                  <td className="px-3 py-2.5 text-xs text-slate-500">
                    {item.batchNumber || '—'}
                    {item.expiryDate ? ` / Exp: ${item.expiryDate}` : ''}
                  </td>
                </tr>
              ))}
            </tbody>
            <tfoot className="bg-slate-50 border-t border-slate-200 text-sm">
              <tr>
                <td colSpan={5} className="px-4 py-2 text-right text-slate-600">Subtotal</td>
                <td className="px-4 py-2 text-right font-medium tabular-nums">{formatInr(purchase.subtotal)}</td>
                <td />
              </tr>
              <tr>
                <td colSpan={5} className="px-4 py-2 text-right text-slate-600">Tax Amount</td>
                <td className="px-4 py-2 text-right font-medium tabular-nums">{formatInr(purchase.taxAmount)}</td>
                <td />
              </tr>
              <tr>
                <td colSpan={5} className="px-4 py-2.5 text-right font-bold text-slate-900">Grand Total</td>
                <td className="px-4 py-2.5 text-right font-bold text-slate-900 tabular-nums">{formatInr(purchase.totalAmount)}</td>
                <td />
              </tr>
            </tfoot>
          </table>
        </div>
      </div>
    </div>
  );
}
