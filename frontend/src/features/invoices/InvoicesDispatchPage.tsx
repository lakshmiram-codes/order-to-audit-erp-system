import React, { useEffect, useState } from 'react';
import { Download, Truck, Ban, Share2, Eye } from 'lucide-react';
import { Link } from 'react-router-dom';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Invoice } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function InvoicesDispatchPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [invoices, setInvoices] = useState<Invoice[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    try {
      const res = await api.get<ApiResponse<Invoice[]>>('/invoices');
      setInvoices(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const downloadPdf = async (inv: Invoice) => {
    try {
      const res = await api.get(`/invoices/${inv.id}/pdf`, { responseType: 'blob' });
      const url = URL.createObjectURL(new Blob([res.data], { type: 'application/pdf' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = `${inv.invoiceNumber.replace(/\//g, '-')}.pdf`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleDispatch = async (inv: Invoice) => {
    const vehicle = window.prompt('Vehicle number (optional):', 'TN45AB1234') ?? '';
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<{ dispatchNumber: string }>>(`/invoices/${inv.id}/dispatch`, {
        vehicleNumber: vehicle,
      });
      setSuccess(`Dispatched (${res.data.data.dispatchNumber}) and finished goods stock deducted!`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleCreditNote = async (inv: Invoice) => {
    const reason = window.prompt('Enter cancellation / credit note reason:');
    if (!reason) return;
    setError(null);
    try {
      await api.post(`/invoices/${inv.id}/credit-note`, {
        amount: inv.grandTotal - inv.creditNoteAmount,
        reason,
      });
      setSuccess(`Credit note issued for ${inv.invoiceNumber}. Audit trail preserved.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const shareWhatsApp = (inv: Invoice) => {
    const text = encodeURIComponent(
      `Tax Invoice ${inv.invoiceNumber} (${inv.invoiceDate}) for ${inv.customerName}: Taxable ${formatInr(inv.taxableTotal)}, GST ${formatInr(inv.cgstTotal + inv.sgstTotal + inv.igstTotal)}, Total ${formatInr(inv.grandTotal)}. Balance Due: ${formatInr(inv.outstandingAmount)}.`
    );
    window.open(`https://wa.me/?text=${text}`, '_blank');
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-bold text-slate-900">GST Invoices &amp; Dispatch</h1>
        <p className="text-sm text-slate-500">Financial-year GST billing, PDF downloads, dispatch stock deduction, and credit notes</p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="space-y-4">
        {invoices.length === 0 ? (
          <div className="bg-white rounded-lg border border-slate-200 p-8 text-center text-sm text-slate-400">
            No GST invoices generated yet.
          </div>
        ) : (
          invoices.map((inv) => (
            <div key={inv.id} className="bg-white rounded-lg border border-slate-200 shadow-sm p-5 space-y-3">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2.5 flex-wrap">
                    <Link to={`/invoices/${inv.id}`} className="font-bold text-blue-700 hover:underline font-mono">
                      {inv.invoiceNumber}
                    </Link>
                    <StatusBadge status={inv.status} />
                    {inv.dispatched ? (
                      <span className="px-2 py-0.5 rounded bg-emerald-50 text-emerald-700 border border-emerald-200 text-xs font-medium">
                        Dispatched ({inv.dispatch?.dispatchNumber})
                      </span>
                    ) : inv.fulfilmentStatus === 'PARTIALLY_DISPATCHED' ? (
                      <span className="px-2 py-0.5 rounded bg-blue-50 text-blue-700 border border-blue-200 text-xs font-medium">
                        Partially Dispatched
                      </span>
                    ) : (
                      <span className="px-2 py-0.5 rounded bg-amber-50 text-amber-800 border border-amber-200 text-xs font-medium">
                        Pending Dispatch
                      </span>
                    )}
                  </div>
                  <div className="text-xs text-slate-600 mt-1">
                    {inv.customerName} • Place of Supply: <strong>{inv.placeOfSupply}</strong> ({inv.interState ? 'IGST' : 'CGST + SGST'}) • Order{' '}
                    <Link to={`/orders/${inv.salesOrderId}`} className="text-blue-600 hover:underline font-mono">
                      {inv.orderNumber}
                    </Link> • Date {inv.invoiceDate}
                  </div>
                </div>
                <div className="text-right text-xs space-y-0.5">
                  <div>Taxable: <strong>{formatInr(inv.taxableTotal)}</strong></div>
                  <div>
                    {inv.interState
                      ? `IGST: ${formatInr(inv.igstTotal)}`
                      : `CGST: ${formatInr(inv.cgstTotal)} + SGST: ${formatInr(inv.sgstTotal)}`}
                  </div>
                  <div className="text-base font-bold text-slate-900">Total: {formatInr(inv.grandTotal)}</div>
                  <div className="text-rose-700 font-semibold">Outstanding: {formatInr(inv.outstandingAmount)}</div>
                </div>
              </div>

              <div className="overflow-x-auto border border-slate-100 rounded-lg">
                <table className="w-full text-xs text-left">
                  <thead className="bg-slate-50 text-slate-500 uppercase">
                    <tr>
                      <th className="px-3 py-2">Item</th>
                      <th className="px-3 py-2">HSN</th>
                      <th className="px-3 py-2 text-right">Qty</th>
                      <th className="px-3 py-2 text-right">Rate</th>
                      <th className="px-3 py-2 text-right">Taxable</th>
                      <th className="px-3 py-2 text-right">CGST</th>
                      <th className="px-3 py-2 text-right">SGST</th>
                      <th className="px-3 py-2 text-right">IGST</th>
                      <th className="px-3 py-2 text-right">Total</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {inv.items.map((it) => (
                      <tr key={it.id}>
                        <td className="px-3 py-2 font-medium">{it.description}</td>
                        <td className="px-3 py-2 font-mono">{it.hsnCode}</td>
                        <td className="px-3 py-2 text-right">{formatQty(it.quantity)} {it.unitCode}</td>
                        <td className="px-3 py-2 text-right">{formatInr(it.unitPrice)}</td>
                        <td className="px-3 py-2 text-right">{formatInr(it.taxableValue)}</td>
                        <td className="px-3 py-2 text-right">{formatInr(it.cgstAmount)}</td>
                        <td className="px-3 py-2 text-right">{formatInr(it.sgstAmount)}</td>
                        <td className="px-3 py-2 text-right">{formatInr(it.igstAmount)}</td>
                        <td className="px-3 py-2 text-right font-semibold">{formatInr(it.lineTotal)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>

              <div className="flex flex-wrap gap-2 pt-1">
                <Link
                  to={`/invoices/${inv.id}`}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 hover:bg-slate-50 text-xs font-medium text-slate-700"
                >
                  <Eye className="w-3.5 h-3.5" /> Details &amp; PDF Preview
                </Link>
                <button
                  onClick={() => downloadPdf(inv)}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 hover:bg-slate-50 text-xs font-medium text-slate-700"
                >
                  <Download className="w-3.5 h-3.5" /> Download PDF
                </button>
                <button
                  onClick={() => shareWhatsApp(inv)}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-emerald-300 bg-emerald-50 hover:bg-emerald-100 text-xs font-medium text-emerald-800"
                >
                  <Share2 className="w-3.5 h-3.5" /> Share Summary
                </button>
                {isAdmin && !inv.dispatched && inv.status !== 'CANCELLED' && (
                  <>
                    <button
                      onClick={() => handleDispatch(inv)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
                    >
                      <Truck className="w-3.5 h-3.5" /> Record Dispatch
                    </button>
                    <Link
                      to="/dispatches"
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-blue-300 text-blue-700 hover:bg-blue-50 text-xs font-medium"
                    >
                      Partial Dispatch
                    </Link>
                  </>
                )}
                {isAdmin && inv.status !== 'CANCELLED' && (
                  <button
                    onClick={() => handleCreditNote(inv)}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-rose-300 text-rose-700 hover:bg-rose-50 text-xs font-medium"
                  >
                    <Ban className="w-3.5 h-3.5" /> Cancel via Credit Note
                  </button>
                )}
              </div>
            </div>
          ))
        )}
      </div>
    </div>
  );
}
