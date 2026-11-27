import React, { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  ArrowLeft,
  Check,
  X,
  FileText,
  AlertTriangle,
  Send,
  Truck,
  Ban,
  RefreshCw,
} from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, OrderAvailability, SalesOrder } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function OrderDetailsPage() {
  const { id } = useParams<{ id: string }>();
  const navigate = useNavigate();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const canSubmit = hasRole('SALESMAN', 'ADMIN');

  const [order, setOrder] = useState<SalesOrder | null>(null);
  const [availability, setAvailability] = useState<OrderAvailability | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [showRejectModal, setShowRejectModal] = useState(false);
  const [rejectReason, setRejectReason] = useState('');

  const loadData = async () => {
    if (!id) return;
    setLoading(true);
    try {
      const [ordRes, availRes] = await Promise.all([
        api.get<ApiResponse<SalesOrder>>(`/orders/${id}`),
        api.get<ApiResponse<OrderAvailability>>(`/orders/${id}/availability`),
      ]);
      setOrder(ordRes.data.data);
      setAvailability(availRes.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, [id]);

  const runAction = async (fn: () => Promise<void>, okMessage: string) => {
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      await fn();
      setSuccess(okMessage);
      await loadData();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleSubmitDraft = () =>
    runAction(async () => {
      await api.post(`/orders/${id}/submit`);
    }, 'Sales order submitted for ADMIN approval.');

  const handleApprove = (allowShortage = false) =>
    runAction(async () => {
      await api.post(`/orders/${id}/approve?allowShortage=${allowShortage}`);
    }, allowShortage ? 'Order approved as backorder (invoice only).' : 'Sales order approved.');

  const handleReject = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!rejectReason.trim()) return;
    await runAction(async () => {
      await api.post(`/orders/${id}/reject`, { reason: rejectReason.trim() });
      setShowRejectModal(false);
      setRejectReason('');
    }, 'Sales order rejected.');
  };

  const handleCancel = () =>
    runAction(async () => {
      await api.post(`/orders/${id}/cancel`, { reason: 'Cancelled before invoicing' });
    }, 'Sales order cancelled.');

  const handleGenerateInvoice = async () => {
    setBusy(true);
    setError(null);
    try {
      const res = await api.post<ApiResponse<{ id: number; invoiceNumber: string }>>(`/invoices/generate/${id}`);
      setSuccess(`GST Invoice ${res.data.data.invoiceNumber} generated.`);
      setTimeout(() => navigate(`/invoices/${res.data.data.id}`), 600);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner />;

  if (!order) {
    return (
      <div className="space-y-4">
        {error && <AlertBanner type="error" message={error} />}
        <Link to="/orders" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to Sales Orders
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link
            to="/orders"
            className="p-2 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-slate-600"
            title="Back to Sales Orders"
          >
            <ArrowLeft className="w-4 h-4" />
          </Link>
          <div>
            <div className="flex items-center gap-2.5 flex-wrap">
              <h1 className="text-xl font-bold text-slate-900 font-mono">{order.orderNumber}</h1>
              <StatusBadge status={order.status} />
              <span className="text-xs px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-medium border border-slate-200">
                {order.applicableGstType}
              </span>
            </div>
            <p className="text-xs text-slate-500 mt-0.5">
              Order Date: {order.orderDate}
              {order.requestedDeliveryDate ? ` • Requested Delivery: ${order.requestedDeliveryDate}` : ''}
              {' • '}Salesman: {order.salesmanName}
            </p>
          </div>
        </div>
        <button
          onClick={loadData}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-xs font-medium text-slate-700"
        >
          <RefreshCw className="w-3.5 h-3.5" /> Refresh Stock Check
        </button>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm md:col-span-2 space-y-1">
          <div className="text-xs font-semibold uppercase tracking-wider text-slate-500">Customer &amp; Supply Details</div>
          <div className="text-base font-bold text-slate-900">{order.customerName}</div>
          <div className="text-xs text-slate-600">
            State: <strong>{order.customerState}</strong> (Code: {order.customerStateCode}) • GSTIN:{' '}
            <span className="font-mono">{order.customerGstin || 'Unregistered / B2C'}</span>
          </div>
          {order.notes && <div className="text-xs text-slate-600 pt-1">Notes: {order.notes}</div>}
          {order.rejectionReason && (
            <div className="mt-2 p-2.5 rounded bg-rose-50 border border-rose-200 text-xs text-rose-800">
              <strong>Rejection Reason:</strong> {order.rejectionReason}
            </div>
          )}
          {order.approvedByName && (
            <div className="text-xs text-emerald-700 pt-1">
              Approved by {order.approvedByName}
              {order.approvedAt ? ` on ${new Date(order.approvedAt).toLocaleString()}` : ''}
            </div>
          )}
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-1.5 text-sm">
          <div className="text-xs font-semibold uppercase tracking-wider text-slate-500">Order Totals</div>
          <div className="flex justify-between text-slate-600 text-xs">
            <span>Subtotal (Taxable)</span>
            <span>{formatInr(order.subtotal)}</span>
          </div>
          <div className="flex justify-between text-slate-600 text-xs">
            <span>Estimated GST ({order.applicableGstType})</span>
            <span>{formatInr(order.estimatedTax)}</span>
          </div>
          <div className="flex justify-between font-bold text-base text-slate-900 pt-2 border-t border-slate-100">
            <span>Estimated Total</span>
            <span className="text-blue-700">{formatInr(order.estimatedTotal)}</span>
          </div>
        </div>
      </div>

      {availability && !availability.allSufficient && order.status !== 'DISPATCHED' && order.status !== 'REJECTED' && order.status !== 'CANCELLED' && (
        <div className="p-3.5 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-900 flex items-start gap-2.5">
          <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5 text-rose-600" />
          <div className="space-y-1">
            <div className="font-semibold">Finished Goods Stock Shortage Detected</div>
            {availability.items
              .filter((c) => !c.sufficient)
              .map((c, idx) => (
                <div key={idx}>
                  {c.productName}: Requested <strong>{formatQty(c.requestedQty)}</strong>, Available{' '}
                  <strong>{formatQty(c.availableQty)}</strong>, Shortage{' '}
                  <strong className="text-rose-700">{formatQty(c.shortageQty)}</strong>
                </div>
              ))}
          </div>
        </div>
      )}

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 bg-slate-50 flex items-center justify-between">
          <h2 className="text-sm font-semibold text-slate-800">Line Items &amp; Fulfilment Status</h2>
          <span className="text-xs text-slate-500">{order.items.length} item(s)</span>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-2.5">SKU</th>
                <th className="px-4 py-2.5">Product &amp; Pack Size</th>
                <th className="px-4 py-2.5">HSN</th>
                <th className="px-4 py-2.5 text-right">Ordered</th>
                <th className="px-4 py-2.5 text-right">Dispatched</th>
                <th className="px-4 py-2.5 text-right">Remaining</th>
                <th className="px-4 py-2.5 text-right">Unit Price</th>
                <th className="px-4 py-2.5 text-right">Subtotal</th>
                <th className="px-4 py-2.5 text-right">Available FG Stock</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {order.items.map((item) => {
                const check = availability?.items.find(
                  (c) => c.productId === item.productId && (c.packSizeId ?? null) === (item.packSizeId ?? null)
                );
                return (
                  <tr key={item.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-2.5 font-mono text-slate-600">{item.productSku}</td>
                    <td className="px-4 py-2.5 font-medium text-slate-900">
                      {item.productName}
                      {item.packLabel ? ` (${item.packLabel})` : ''}
                    </td>
                    <td className="px-4 py-2.5 font-mono text-slate-600">{item.hsnCode}</td>
                    <td className="px-4 py-2.5 text-right font-medium">
                      {formatQty(item.quantity)} {item.unitCode}
                    </td>
                    <td className="px-4 py-2.5 text-right text-slate-600">
                      {formatQty(item.dispatchedQuantity ?? 0)} {item.unitCode}
                    </td>
                    <td className="px-4 py-2.5 text-right font-semibold text-slate-800">
                      {formatQty(item.remainingQuantity ?? item.quantity)} {item.unitCode}
                    </td>
                    <td className="px-4 py-2.5 text-right">{formatInr(item.unitPrice)}</td>
                    <td className="px-4 py-2.5 text-right font-semibold">{formatInr(item.lineSubtotal)}</td>
                    <td className="px-4 py-2.5 text-right">
                      {check ? (
                        check.sufficient ? (
                          <span className="text-emerald-700 font-medium">
                            {formatQty(check.availableQty)} avail (OK)
                          </span>
                        ) : (
                          <span className="text-rose-700 font-semibold">
                            {formatQty(check.availableQty)} avail (Short {formatQty(check.shortageQty)})
                          </span>
                        )
                      ) : (
                        '-'
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2.5">
        {canSubmit && order.status === 'DRAFT' && (
          <button
            disabled={busy}
            onClick={handleSubmitDraft}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
          >
            <Send className="w-3.5 h-3.5" /> Submit Draft for Approval
          </button>
        )}

        {isAdmin && order.status === 'SUBMITTED' && (
          <>
            <button
              disabled={busy}
              onClick={() => handleApprove(false)}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-semibold"
            >
              <Check className="w-3.5 h-3.5" /> Approve Order
            </button>
            {!order.stockSufficient && (
              <button
                disabled={busy}
                onClick={() => handleApprove(true)}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-amber-600 hover:bg-amber-700 text-white text-xs font-semibold"
              >
                Approve as Backorder (Invoice Only)
              </button>
            )}
            <button
              disabled={busy}
              onClick={() => setShowRejectModal(true)}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-rose-600 hover:bg-rose-700 text-white text-xs font-semibold"
            >
              <X className="w-3.5 h-3.5" /> Reject Order
            </button>
          </>
        )}

        {isAdmin && order.status === 'APPROVED' && (
          <button
            disabled={busy}
            onClick={handleGenerateInvoice}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
          >
            <FileText className="w-3.5 h-3.5" /> Generate GST Invoice ({order.applicableGstType})
          </button>
        )}

        {isAdmin && (order.status === 'INVOICED' || order.status === 'PARTIALLY_DISPATCHED') && (
          <Link
            to="/dispatches"
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
          >
            <Truck className="w-3.5 h-3.5" /> Go to Dispatch Management
          </Link>
        )}

        {((canSubmit && order.status === 'DRAFT') ||
          (isAdmin && (order.status === 'SUBMITTED' || order.status === 'APPROVED'))) && (
          <button
            disabled={busy}
            onClick={handleCancel}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-slate-700 text-xs font-medium"
          >
            <Ban className="w-3.5 h-3.5" /> Cancel Order
          </button>
        )}
      </div>

      {showRejectModal && (
        <div className="fixed inset-0 z-50 bg-slate-500/40 flex items-center justify-center p-4">
          <form onSubmit={handleReject} className="bg-white rounded-lg max-w-md w-full p-5 space-y-4 border border-slate-200 shadow-md">
            <h3 className="font-bold text-slate-900">Reject Sales Order {order.orderNumber}</h3>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Mandatory Rejection Reason</label>
              <textarea
                required
                rows={3}
                value={rejectReason}
                onChange={(e) => setRejectReason(e.target.value)}
                placeholder="Explain why this sales order is being rejected..."
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowRejectModal(false)}
                className="px-3 py-1.5 border border-slate-300 rounded-lg text-xs font-medium text-slate-700"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={busy}
                className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white rounded-lg text-xs font-semibold"
              >
                Confirm Rejection
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
