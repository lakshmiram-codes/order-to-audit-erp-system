import React, { useEffect, useState } from 'react';
import { Check, X, Edit3, FileText, AlertTriangle, Eye, Plus, Send } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, SalesOrder } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';
import { Link, useNavigate } from 'react-router-dom';

export default function OrdersPage() {
  const { hasRole } = useAuth();
  const navigate = useNavigate();
  const isAdmin = hasRole('ADMIN');
  const canCreate = hasRole('SALESMAN', 'ADMIN');

  const [orders, setOrders] = useState<SalesOrder[]>([]);
  const [statusFilter, setStatusFilter] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  // Edit modal state for Admin before approval
  const [editingOrder, setEditingOrder] = useState<SalesOrder | null>(null);
  const [editItems, setEditItems] = useState<{ productId: number; packSizeId?: number; productName: string; quantity: number; unitPriceOverride: number }[]>([]);

  // Reject modal state
  const [rejectOrder, setRejectOrder] = useState<SalesOrder | null>(null);
  const [rejectReason, setRejectReason] = useState('');

  const loadOrders = async () => {
    setLoading(true);
    try {
      const params: Record<string, string> = {};
      if (statusFilter) params.status = statusFilter;
      const res = await api.get<ApiResponse<SalesOrder[]>>('/orders', { params });
      setOrders(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadOrders();
  }, [statusFilter]);

  const handleApprove = async (orderId: number, allowShortage = false) => {
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/orders/${orderId}/approve?allowShortage=${allowShortage}`);
      setSuccess('Order approved successfully.');
      loadOrders();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleSubmitDraft = async (orderId: number) => {
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/orders/${orderId}/submit`);
      setSuccess('Draft order submitted for ADMIN approval.');
      loadOrders();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const confirmReject = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!rejectOrder || !rejectReason.trim()) return;
    setError(null);
    try {
      await api.post(`/orders/${rejectOrder.id}/reject`, { reason: rejectReason.trim() });
      setRejectOrder(null);
      setRejectReason('');
      setSuccess('Order rejected.');
      loadOrders();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleGenerateInvoice = async (orderId: number) => {
    setError(null);
    try {
      const res = await api.post<ApiResponse<{ id: number; invoiceNumber: string }>>('/invoices', { salesOrderId: orderId });
      setSuccess(`GST Invoice ${res.data.data.invoiceNumber} generated!`);
      loadOrders();
      setTimeout(() => navigate(`/invoices/${res.data.data.id}`), 700);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const openEdit = (order: SalesOrder) => {
    setEditingOrder(order);
    setEditItems(
      order.items.map((i) => ({
        productId: i.productId,
        packSizeId: i.packSizeId,
        productName: i.productName,
        quantity: i.quantity,
        unitPriceOverride: i.unitPrice,
      }))
    );
  };

  const saveEdit = async () => {
    if (!editingOrder) return;
    setError(null);
    try {
      await api.put(`/orders/${editingOrder.id}`, {
        notes: editingOrder.notes,
        items: editItems.map((i) => ({
          productId: i.productId,
          packSizeId: i.packSizeId,
          quantity: Number(i.quantity),
          unitPriceOverride: Number(i.unitPriceOverride),
        })),
      });
      setEditingOrder(null);
      setSuccess('Order quantities and prices updated.');
      loadOrders();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Sales Orders</h1>
          <p className="text-sm text-slate-500">
            {isAdmin ? 'Review incoming salesman orders, check finished stock, approve & generate GST invoices' : 'Track your submitted field orders'}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <select
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
          >
            <option value="">All Statuses</option>
            <option value="DRAFT">DRAFT</option>
            <option value="SUBMITTED">SUBMITTED</option>
            <option value="APPROVED">APPROVED</option>
            <option value="INVOICED">INVOICED</option>
            <option value="PARTIALLY_DISPATCHED">PARTIALLY_DISPATCHED</option>
            <option value="DISPATCHED">DISPATCHED</option>
            <option value="REJECTED">REJECTED</option>
            <option value="CANCELLED">CANCELLED</option>
          </select>
          {canCreate && (
            <Link
              to="/orders/new"
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
            >
              <Plus className="w-4 h-4" /> New Order
            </Link>
          )}
        </div>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="space-y-4">
        {orders.length === 0 ? (
          <div className="bg-white rounded-lg border border-slate-200 p-8 text-center text-sm text-slate-400">
            No sales orders found.
          </div>
        ) : (
          orders.map((order) => (
            <div key={order.id} className="bg-white rounded-lg border border-slate-200 shadow-sm p-5 space-y-3">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2.5">
                    <Link to={`/orders/${order.id}`} className="font-bold text-blue-700 hover:underline font-mono">
                      {order.orderNumber}
                    </Link>
                    <StatusBadge status={order.status} />
                    <span className="text-xs px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-medium">
                      {order.applicableGstType}
                    </span>
                  </div>
                  <div className="text-sm text-slate-600 mt-1">
                    <span className="font-semibold text-slate-800">{order.customerName}</span> ({order.customerState}) • By {order.salesmanName} • {order.orderDate}
                  </div>
                </div>
                <div className="text-right">
                  <div className="text-xs text-slate-500">Taxable: {formatInr(order.subtotal)} | Est. Tax: {formatInr(order.estimatedTax)}</div>
                  <div className="text-lg font-bold text-slate-900">{formatInr(order.estimatedTotal)}</div>
                </div>
              </div>

              {/* Line items & Stock Check */}
              <div className="overflow-x-auto border border-slate-100 rounded-lg">
                <table className="w-full text-xs text-left">
                  <thead className="bg-slate-50 text-slate-500 uppercase">
                    <tr>
                      <th className="px-3 py-2">Product</th>
                      <th className="px-3 py-2 text-right">Qty</th>
                      <th className="px-3 py-2 text-right">Rate</th>
                      <th className="px-3 py-2 text-right">Subtotal</th>
                      <th className="px-3 py-2 text-right">Available FG Stock</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {order.items.map((item) => {
                      const check = order.stockChecks.find(
                        (c) => c.productId === item.productId && (c.packSizeId ?? null) === (item.packSizeId ?? null)
                      );
                      return (
                        <tr key={item.id}>
                          <td className="px-3 py-2 font-medium text-slate-900">
                            {item.productName}{item.packLabel ? ` (${item.packLabel})` : ''}
                          </td>
                          <td className="px-3 py-2 text-right">{formatQty(item.quantity)} {item.unitCode}</td>
                          <td className="px-3 py-2 text-right">{formatInr(item.unitPrice)}</td>
                          <td className="px-3 py-2 text-right font-semibold">{formatInr(item.lineSubtotal)}</td>
                          <td className="px-3 py-2 text-right">
                            {check ? (
                              check.sufficient ? (
                                <span className="text-emerald-700 font-medium">
                                  {formatQty(check.availableQty)} avail (OK)
                                </span>
                              ) : (
                                <span className="inline-flex items-center gap-1 text-rose-700 font-semibold">
                                  <AlertTriangle className="w-3.5 h-3.5" />
                                  {formatQty(check.availableQty)} avail (Short {formatQty(check.shortageQty)} pkts!)
                                </span>
                              )
                            ) : '-'}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>

              {!order.stockSufficient && order.status !== 'DISPATCHED' && order.status !== 'REJECTED' && (
                <div className="p-3 rounded-lg bg-rose-50 border border-rose-200 text-xs text-rose-800 flex items-center gap-2">
                  <AlertTriangle className="w-4 h-4 shrink-0" />
                  <span>
                    <strong>Insufficient Finished Goods Stock:</strong>{' '}
                    {order.stockChecks
                      .filter((c) => !c.sufficient)
                      .map((c) => `${c.productName}: requested ${formatQty(c.requestedQty)}, available ${formatQty(c.availableQty)}, shortage ${formatQty(c.shortageQty)}`)
                      .join('; ')}
                    . Dispatch is blocked until production replenishes stock.
                  </span>
                </div>
              )}

              <div className="flex flex-wrap gap-2 pt-1">
                <Link
                  to={`/orders/${order.id}`}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 text-xs font-medium"
                >
                  <Eye className="w-3.5 h-3.5" /> View Details
                </Link>
                {canCreate && order.status === 'DRAFT' && (
                  <button
                    onClick={() => handleSubmitDraft(order.id)}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
                  >
                    <Send className="w-3.5 h-3.5" /> Submit Draft
                  </button>
                )}
                {isAdmin && (
                  <>
                    {order.status === 'SUBMITTED' && (
                      <>
                        <button
                          onClick={() => openEdit(order)}
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 text-xs font-medium"
                        >
                          <Edit3 className="w-3.5 h-3.5" /> Edit Qty / Price
                        </button>
                        <button
                          onClick={() => handleApprove(order.id, false)}
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-semibold"
                        >
                          <Check className="w-3.5 h-3.5" /> Approve Order
                        </button>
                        {!order.stockSufficient && (
                          <button
                            onClick={() => handleApprove(order.id, true)}
                            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-amber-600 hover:bg-amber-700 text-white text-xs font-semibold"
                          >
                            Approve as Backorder (Invoice Only)
                          </button>
                        )}
                        <button
                          onClick={() => {
                            setRejectOrder(order);
                            setRejectReason('');
                          }}
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-rose-600 hover:bg-rose-700 text-white text-xs font-semibold"
                        >
                          <X className="w-3.5 h-3.5" /> Reject
                        </button>
                      </>
                    )}
                    {order.status === 'APPROVED' && (
                      <button
                        onClick={() => handleGenerateInvoice(order.id)}
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
                      >
                        <FileText className="w-3.5 h-3.5" /> Generate GST Invoice ({order.applicableGstType})
                      </button>
                    )}
                  </>
                )}
              </div>
            </div>
          ))
        )}
      </div>

      {/* Reject Modal */}
      {rejectOrder && (
        <div className="fixed inset-0 z-50 bg-slate-500/40 flex items-center justify-center p-4">
          <form onSubmit={confirmReject} className="bg-white rounded-lg max-w-md w-full p-5 space-y-4 border border-slate-200 shadow-md">
            <h3 className="font-bold text-slate-900">Reject Order {rejectOrder.orderNumber}</h3>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Mandatory Rejection Reason</label>
              <textarea
                required
                rows={3}
                value={rejectReason}
                onChange={(e) => setRejectReason(e.target.value)}
                placeholder="Enter rejection reason..."
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setRejectOrder(null)}
                className="px-3 py-1.5 border border-slate-300 rounded-lg text-xs font-medium"
              >
                Cancel
              </button>
              <button
                type="submit"
                className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white rounded-lg text-xs font-semibold"
              >
                Confirm Reject
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Edit Modal */}
      {editingOrder && (
        <div className="fixed inset-0 z-50 bg-slate-500/40 flex items-center justify-center p-4">
          <div className="bg-white rounded-lg max-w-lg w-full p-5 space-y-4 shadow-md">
            <h3 className="font-bold text-slate-900">Edit Order {editingOrder.orderNumber}</h3>
            <div className="space-y-3">
              {editItems.map((it, idx) => (
                <div key={it.productId} className="grid grid-cols-3 gap-2 items-center text-xs">
                  <div className="font-medium text-slate-800">{it.productName}</div>
                  <div>
                    <label className="block text-slate-500 mb-0.5">Quantity</label>
                    <input
                      type="number"
                      min="1"
                      value={it.quantity}
                      onChange={(e) => {
                        const next = [...editItems];
                        next[idx].quantity = Number(e.target.value);
                        setEditItems(next);
                      }}
                      className="w-full px-2 py-1.5 border border-slate-300 rounded-md"
                    />
                  </div>
                  <div>
                    <label className="block text-slate-500 mb-0.5">Unit Price (â‚¹)</label>
                    <input
                      type="number"
                      min="0.01"
                      step="0.01"
                      value={it.unitPriceOverride}
                      onChange={(e) => {
                        const next = [...editItems];
                        next[idx].unitPriceOverride = Number(e.target.value);
                        setEditItems(next);
                      }}
                      className="w-full px-2 py-1.5 border border-slate-300 rounded-md"
                    />
                  </div>
                </div>
              ))}
            </div>
            <div className="flex justify-end gap-2 pt-2">
              <button
                onClick={() => setEditingOrder(null)}
                className="px-3 py-1.5 border border-slate-300 rounded-lg text-xs font-medium"
              >
                Cancel
              </button>
              <button
                onClick={saveEdit}
                className="px-4 py-1.5 bg-blue-600 text-white rounded-lg text-xs font-semibold"
              >
                Save Changes
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
