import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Plus, CheckCircle2, Eye, Truck, X } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, DispatchInfo, Invoice, SalesOrder } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

interface DispatchDraftLine {
  salesOrderItemId: number;
  label: string;
  unitCode: string;
  orderedQty: number;
  dispatchedQty: number;
  remainingQty: number;
  dispatchQty: number;
}

export default function DispatchesPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [dispatches, setDispatches] = useState<DispatchInfo[]>([]);
  const [invoices, setInvoices] = useState<Invoice[]>([]);
  const [ordersById, setOrdersById] = useState<Record<number, SalesOrder>>({});
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  // Create dispatch modal state
  const [showCreateModal, setShowCreateModal] = useState(false);
  const [selectedInvoiceId, setSelectedInvoiceId] = useState<number | ''>('');
  const [dispatchDate, setDispatchDate] = useState(new Date().toISOString().slice(0, 10));
  const [vehicleNumber, setVehicleNumber] = useState('');
  const [transporterName, setTransporterName] = useState('');
  const [remarks, setRemarks] = useState('');
  const [draftLines, setDraftLines] = useState<DispatchDraftLine[]>([]);

  const loadData = async () => {
    setLoading(true);
    try {
      const [dispRes, invRes, ordRes] = await Promise.all([
        api.get<ApiResponse<DispatchInfo[]>>('/dispatches'),
        api.get<ApiResponse<Invoice[]>>('/invoices'),
        api.get<ApiResponse<SalesOrder[]>>('/orders'),
      ]);
      setDispatches(dispRes.data.data);
      const pendingInvs = invRes.data.data.filter((inv) => !inv.dispatched && inv.status !== 'CANCELLED');
      setInvoices(pendingInvs);
      const map: Record<number, SalesOrder> = {};
      ordRes.data.data.forEach((o) => {
        map[o.id] = o;
      });
      setOrdersById(map);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  const populateLinesForInvoice = (invoiceId: number) => {
    const inv = invoices.find((i) => i.id === invoiceId);
    if (!inv) {
      setDraftLines([]);
      return;
    }
    const order = ordersById[inv.salesOrderId];
    if (!order) {
      setDraftLines([]);
      return;
    }
    const lines: DispatchDraftLine[] = order.items
      .filter((item) => (item.remainingQuantity ?? item.quantity) > 0)
      .map((item) => {
        const rem = item.remainingQuantity ?? item.quantity;
        return {
          salesOrderItemId: item.id,
          label: `${item.productName}${item.packLabel ? ` (${item.packLabel})` : ''}`,
          unitCode: item.unitCode,
          orderedQty: item.quantity,
          dispatchedQty: item.dispatchedQuantity ?? 0,
          remainingQty: rem,
          dispatchQty: rem,
        };
      });
    setDraftLines(lines);
  };

  const openCreateModal = () => {
    const firstInv = invoices[0];
    setSelectedInvoiceId(firstInv ? firstInv.id : '');
    if (firstInv) {
      populateLinesForInvoice(firstInv.id);
    } else {
      setDraftLines([]);
    }
    setDispatchDate(new Date().toISOString().slice(0, 10));
    setVehicleNumber('');
    setTransporterName('');
    setRemarks('');
    setShowCreateModal(true);
  };

  const handleCreateDispatch = async (confirmImmediately: boolean) => {
    if (!selectedInvoiceId) {
      setError('Select an invoiced order to dispatch');
      return;
    }
    const nonZeroLines = draftLines.filter((l) => l.dispatchQty > 0);
    if (nonZeroLines.length === 0) {
      setError('Enter a positive dispatch quantity for at least one line item');
      return;
    }
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<DispatchInfo>>('/dispatches', {
        invoiceId: Number(selectedInvoiceId),
        dispatchDate,
        vehicleNumber,
        transporterName,
        remarks,
        confirmImmediately,
        items: nonZeroLines.map((l) => ({
          salesOrderItemId: l.salesOrderItemId,
          quantity: Number(l.dispatchQty),
          unitCode: l.unitCode,
        })),
      });
      setShowCreateModal(false);
      setSuccess(
        confirmImmediately
          ? `Dispatch ${res.data.data.dispatchNumber} confirmed and finished goods stock deducted.`
          : `Dispatch ${res.data.data.dispatchNumber} saved as DRAFT.`
      );
      await loadData();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleConfirmDraft = async (dispatchId: number) => {
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<DispatchInfo>>(`/dispatches/${dispatchId}/confirm`);
      setSuccess(`Dispatch ${res.data.data.dispatchNumber} confirmed and finished goods stock deducted.`);
      await loadData();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900 flex items-center gap-2">
            <Truck className="w-5 h-5 text-blue-600" /> Dispatch Management
          </h1>
          <p className="text-sm text-slate-500">
            Create full or partial dispatches for invoiced orders, confirm shipments, and deduct finished-goods stock
          </p>
        </div>
        {isAdmin && (
          <button
            onClick={openCreateModal}
            disabled={invoices.length === 0}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 disabled:bg-slate-300 text-white text-xs font-semibold"
          >
            <Plus className="w-4 h-4" /> Create Dispatch ({invoices.length} Ready)
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        {dispatches.length === 0 ? (
          <div className="p-8 text-center text-sm text-slate-400">No dispatch records created yet.</div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs text-left">
              <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
                <tr>
                  <th className="px-4 py-3">Dispatch #</th>
                  <th className="px-4 py-3">Date</th>
                  <th className="px-4 py-3">Customer</th>
                  <th className="px-4 py-3">Invoice</th>
                  <th className="px-4 py-3">Order</th>
                  <th className="px-4 py-3">Vehicle / Transporter</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {dispatches.map((d) => (
                  <tr key={d.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3 font-mono font-bold text-slate-900">
                      <Link to={`/dispatches/${d.id}`} className="text-blue-700 hover:underline">
                        {d.dispatchNumber}
                      </Link>
                    </td>
                    <td className="px-4 py-3 text-slate-600">{d.dispatchDate}</td>
                    <td className="px-4 py-3 font-medium text-slate-800">{d.customerName}</td>
                    <td className="px-4 py-3 font-mono">
                      <Link to={`/invoices/${d.invoiceId}`} className="text-blue-600 hover:underline">
                        {d.invoiceNumber}
                      </Link>
                    </td>
                    <td className="px-4 py-3 font-mono">
                      <Link to={`/orders/${d.salesOrderId}`} className="text-slate-700 hover:underline">
                        {d.orderNumber}
                      </Link>
                    </td>
                    <td className="px-4 py-3 text-slate-600">
                      {[d.vehicleNumber, d.transporterName].filter(Boolean).join(' • ') || '-'}
                    </td>
                    <td className="px-4 py-3">
                      <StatusBadge status={d.status} />
                    </td>
                    <td className="px-4 py-3 text-right">
                      <div className="inline-flex items-center gap-2">
                        <Link
                          to={`/dispatches/${d.id}`}
                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded border border-slate-300 text-slate-700 hover:bg-slate-50 font-medium"
                        >
                          <Eye className="w-3.5 h-3.5" /> Details
                        </Link>
                        {isAdmin && d.status === 'DRAFT' && (
                          <button
                            disabled={busy}
                            onClick={() => handleConfirmDraft(d.id)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 rounded bg-emerald-600 hover:bg-emerald-700 text-white font-semibold"
                          >
                            <CheckCircle2 className="w-3.5 h-3.5" /> Confirm &amp; Deduct Stock
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* Create Dispatch Modal */}
      {showCreateModal && (
        <div className="fixed inset-0 z-50 bg-slate-500/40 flex items-center justify-center p-4">
          <div className="bg-white rounded-lg max-w-2xl w-full p-5 space-y-4 border border-slate-200 shadow-md max-h-[90vh] overflow-y-auto">
            <div className="flex items-center justify-between">
              <h3 className="font-bold text-slate-900">Create Dispatch Shipment</h3>
              <button onClick={() => setShowCreateModal(false)} className="p-1 rounded hover:bg-slate-100 text-slate-500">
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
              <div>
                <label className="block font-semibold text-slate-600 mb-1">Invoiced Order</label>
                <select
                  value={selectedInvoiceId}
                  onChange={(e) => {
                    const nextId = Number(e.target.value);
                    setSelectedInvoiceId(nextId);
                    populateLinesForInvoice(nextId);
                  }}
                  className="w-full px-3 py-2 border border-slate-300 rounded-lg bg-white text-sm"
                >
                  {invoices.map((inv) => (
                    <option key={inv.id} value={inv.id}>
                      {inv.invoiceNumber} — {inv.customerName} ({inv.orderNumber})
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block font-semibold text-slate-600 mb-1">Dispatch Date</label>
                <input
                  type="date"
                  value={dispatchDate}
                  onChange={(e) => setDispatchDate(e.target.value)}
                  className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
                />
              </div>
              <div>
                <label className="block font-semibold text-slate-600 mb-1">Vehicle Number</label>
                <input
                  value={vehicleNumber}
                  onChange={(e) => setVehicleNumber(e.target.value)}
                  placeholder="TN45AB1234"
                  className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
                />
              </div>
              <div>
                <label className="block font-semibold text-slate-600 mb-1">Transporter Name</label>
                <input
                  value={transporterName}
                  onChange={(e) => setTransporterName(e.target.value)}
                  placeholder="Cauvery Freight Carriers"
                  className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
                />
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Line Quantities (Partial or Full)</label>
              <div className="border border-slate-200 rounded-lg overflow-hidden">
                <table className="w-full text-xs text-left">
                  <thead className="bg-slate-50 text-slate-500 uppercase">
                    <tr>
                      <th className="px-3 py-2">Product</th>
                      <th className="px-3 py-2 text-right">Ordered</th>
                      <th className="px-3 py-2 text-right">Remaining</th>
                      <th className="px-3 py-2 text-right">Dispatch Now</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {draftLines.map((line, idx) => (
                      <tr key={line.salesOrderItemId}>
                        <td className="px-3 py-2 font-medium text-slate-800">{line.label}</td>
                        <td className="px-3 py-2 text-right">
                          {formatQty(line.orderedQty)} {line.unitCode}
                        </td>
                        <td className="px-3 py-2 text-right font-semibold">
                          {formatQty(line.remainingQty)} {line.unitCode}
                        </td>
                        <td className="px-3 py-2 text-right">
                          <input
                            type="number"
                            min="0"
                            max={line.remainingQty}
                            step="1"
                            value={line.dispatchQty}
                            onChange={(e) => {
                              const next = [...draftLines];
                              next[idx].dispatchQty = Number(e.target.value);
                              setDraftLines(next);
                            }}
                            className="w-24 px-2 py-1 border border-slate-300 rounded text-right font-semibold"
                          />
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Remarks</label>
              <input
                value={remarks}
                onChange={(e) => setRemarks(e.target.value)}
                placeholder="Loading dock / seal notes"
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>

            <div className="flex flex-wrap justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setShowCreateModal(false)}
                className="px-3 py-2 border border-slate-300 rounded-lg text-xs font-medium text-slate-700"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() => handleCreateDispatch(false)}
                className="px-4 py-2 border border-blue-300 bg-blue-50 hover:bg-blue-100 text-blue-800 rounded-lg text-xs font-semibold"
              >
                Save as Draft Dispatch
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() => handleCreateDispatch(true)}
                className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold"
              >
                Create &amp; Confirm (Deduct FG Stock)
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
