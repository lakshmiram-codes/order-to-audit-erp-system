import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Truck } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, DispatchInfo } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function DispatchDetailsPage() {
  const { id } = useParams<{ id: string }>();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [dispatch, setDispatch] = useState<DispatchInfo | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const loadData = async () => {
    if (!id) return;
    setLoading(true);
    try {
      const res = await api.get<ApiResponse<DispatchInfo>>(`/dispatches/${id}`);
      setDispatch(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, [id]);

  const handleConfirm = async () => {
    if (!dispatch) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<DispatchInfo>>(`/dispatches/${dispatch.id}/confirm`);
      setDispatch(res.data.data);
      setSuccess(`Dispatch ${res.data.data.dispatchNumber} confirmed and finished-goods inventory updated.`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner />;

  if (!dispatch) {
    return (
      <div className="space-y-4">
        {error && <AlertBanner type="error" message={error} />}
        <Link to="/dispatches" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to Dispatches
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link
            to="/dispatches"
            className="p-2 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-slate-600"
          >
            <ArrowLeft className="w-4 h-4" />
          </Link>
          <div>
            <div className="flex items-center gap-2.5 flex-wrap">
              <Truck className="w-5 h-5 text-blue-600" />
              <h1 className="text-xl font-bold text-slate-900 font-mono">{dispatch.dispatchNumber}</h1>
              <StatusBadge status={dispatch.status} />
            </div>
            <p className="text-xs text-slate-500 mt-0.5">
              Dispatch Date: {dispatch.dispatchDate} • Customer: {dispatch.customerName}
            </p>
          </div>
        </div>

        {isAdmin && dispatch.status === 'DRAFT' && (
          <button
            disabled={busy}
            onClick={handleConfirm}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-semibold"
          >
            <CheckCircle2 className="w-4 h-4" /> Confirm Dispatch &amp; Deduct Stock
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm text-xs space-y-1.5">
          <div className="font-semibold uppercase tracking-wider text-slate-500">Document References</div>
          <div>
            Customer: <strong className="text-slate-900">{dispatch.customerName}</strong>
          </div>
          <div>
            Invoice:{' '}
            <Link to={`/invoices/${dispatch.invoiceId}`} className="font-mono font-bold text-blue-600 hover:underline">
              {dispatch.invoiceNumber}
            </Link>
          </div>
          <div>
            Sales Order:{' '}
            <Link to={`/orders/${dispatch.salesOrderId}`} className="font-mono font-bold text-blue-600 hover:underline">
              {dispatch.orderNumber}
            </Link>
          </div>
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm text-xs space-y-1.5">
          <div className="font-semibold uppercase tracking-wider text-slate-500">Logistics &amp; Audit</div>
          <div>Vehicle Number: {dispatch.vehicleNumber || '-'}</div>
          <div>Transporter: {dispatch.transporterName || '-'}</div>
          <div>Created By: {dispatch.dispatchedByName || '-'}</div>
          {dispatch.confirmedByName && (
            <div className="text-emerald-700 font-medium">
              Confirmed By: {dispatch.confirmedByName}
              {dispatch.confirmedAt ? ` (${new Date(dispatch.confirmedAt).toLocaleString()})` : ''}
            </div>
          )}
          {dispatch.remarks && <div>Remarks: {dispatch.remarks}</div>}
        </div>
      </div>

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 bg-slate-50">
          <h2 className="text-sm font-semibold text-slate-800">Dispatched Items &amp; Stock Ledger Links</h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-2.5">SKU</th>
                <th className="px-4 py-2.5">Product &amp; Pack Size</th>
                <th className="px-4 py-2.5 text-right">Dispatched Qty</th>
                <th className="px-4 py-2.5 text-right">Ordered Qty</th>
                <th className="px-4 py-2.5 text-right">Order Remaining</th>
                <th className="px-4 py-2.5 text-right">Stock Ledger ID</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {dispatch.items.map((item) => (
                <tr key={item.id} className="hover:bg-slate-50/70">
                  <td className="px-4 py-2.5 font-mono text-slate-600">{item.productSku}</td>
                  <td className="px-4 py-2.5 font-medium text-slate-900">
                    {item.productName}
                    {item.packLabel ? ` (${item.packLabel})` : ''}
                  </td>
                  <td className="px-4 py-2.5 text-right font-bold text-slate-900">
                    {formatQty(item.quantity)} {item.unitCode}
                  </td>
                  <td className="px-4 py-2.5 text-right text-slate-600">
                    {formatQty(item.orderedQuantity)} {item.unitCode}
                  </td>
                  <td className="px-4 py-2.5 text-right text-slate-700">
                    {formatQty(item.remainingQuantity)} {item.unitCode}
                  </td>
                  <td className="px-4 py-2.5 text-right font-mono text-slate-600">
                    {item.stockLedgerId ? `#${item.stockLedgerId}` : 'Pending confirmation'}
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
