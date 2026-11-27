import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Download, Eye, Ban, Truck, X } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, CreditNoteInfo, Invoice } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function InvoiceDetailsPage() {
  const { id } = useParams<{ id: string }>();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [invoice, setInvoice] = useState<Invoice | null>(null);
  const [creditNotes, setCreditNotes] = useState<CreditNoteInfo[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [pdfPreviewUrl, setPdfPreviewUrl] = useState<string | null>(null);
  const [showCnModal, setShowCnModal] = useState(false);
  const [cnAmount, setCnAmount] = useState('');
  const [cnReason, setCnReason] = useState('');

  const loadData = async () => {
    if (!id) return;
    setLoading(true);
    try {
      const [invRes, cnRes] = await Promise.all([
        api.get<ApiResponse<Invoice>>(`/invoices/${id}`),
        api.get<ApiResponse<CreditNoteInfo[]>>(`/invoices/${id}/credit-notes`),
      ]);
      const inv = invRes.data.data;
      setInvoice(inv);
      setCreditNotes(cnRes.data.data);
      setCnAmount(String(Math.max(0, Number((inv.grandTotal - inv.creditNoteAmount).toFixed(2)))));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
    return () => {
      if (pdfPreviewUrl) URL.revokeObjectURL(pdfPreviewUrl);
    };
  }, [id]);

  const downloadPdf = async () => {
    if (!invoice) return;
    try {
      const res = await api.get(`/invoices/${invoice.id}/pdf`, { responseType: 'blob' });
      const url = URL.createObjectURL(new Blob([res.data], { type: 'application/pdf' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = `${invoice.invoiceNumber.replace(/\//g, '-')}.pdf`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const openPdfPreview = async () => {
    if (!invoice) return;
    setError(null);
    try {
      const res = await api.get(`/invoices/${invoice.id}/pdf?inline=true`, { responseType: 'blob' });
      if (pdfPreviewUrl) URL.revokeObjectURL(pdfPreviewUrl);
      const url = URL.createObjectURL(new Blob([res.data], { type: 'application/pdf' }));
      setPdfPreviewUrl(url);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const closePdfPreview = () => {
    if (pdfPreviewUrl) URL.revokeObjectURL(pdfPreviewUrl);
    setPdfPreviewUrl(null);
  };

  const handleDispatchAll = async () => {
    if (!invoice) return;
    setBusy(true);
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<{ dispatchNumber: string }>>(`/invoices/${invoice.id}/dispatch`, {});
      setSuccess(`Dispatched remaining items (${res.data.data.dispatchNumber}) and updated FG stock.`);
      await loadData();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  const handleIssueCreditNote = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!invoice || !cnReason.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await api.post(`/invoices/${invoice.id}/credit-note`, {
        amount: Number(cnAmount),
        reason: cnReason.trim(),
      });
      setShowCnModal(false);
      setCnReason('');
      setSuccess(`Credit note issued against ${invoice.invoiceNumber}. Historical invoice preserved.`);
      await loadData();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <LoadingSpinner />;

  if (!invoice) {
    return (
      <div className="space-y-4">
        {error && <AlertBanner type="error" message={error} />}
        <Link to="/invoices" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to GST Invoices
        </Link>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Link
            to="/invoices"
            className="p-2 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-slate-600"
            title="Back to Invoices"
          >
            <ArrowLeft className="w-4 h-4" />
          </Link>
          <div>
            <div className="flex items-center gap-2.5 flex-wrap">
              <h1 className="text-xl font-bold text-slate-900 font-mono">{invoice.invoiceNumber}</h1>
              <StatusBadge status={invoice.status} />
              <StatusBadge status={invoice.fulfilmentStatus || (invoice.dispatched ? 'DISPATCHED' : 'PENDING_DISPATCH')} />
            </div>
            <p className="text-xs text-slate-500 mt-0.5">
              FY {invoice.financialYear} • Date: {invoice.invoiceDate}
              {invoice.dueDate ? ` • Due: ${invoice.dueDate}` : ''} • Sales Order:{' '}
              <Link to={`/orders/${invoice.salesOrderId}`} className="text-blue-600 hover:underline font-mono">
                {invoice.orderNumber}
              </Link>
            </p>
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          <button
            onClick={openPdfPreview}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-xs font-medium text-slate-700"
          >
            <Eye className="w-3.5 h-3.5" /> Preview PDF
          </button>
          <button
            onClick={downloadPdf}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
          >
            <Download className="w-3.5 h-3.5" /> Download PDF
          </button>
        </div>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {/* Immutable Tax Invoice Header Snapshot */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-1 text-xs">
          <div className="font-semibold uppercase tracking-wider text-slate-500">Supplier Snapshot</div>
          <div className="text-sm font-bold text-slate-900">{invoice.sellerName || 'Cauvery Traditional Snacks Pvt. Ltd.'}</div>
          {invoice.sellerAddress && <div className="text-slate-600">{invoice.sellerAddress}</div>}
          <div className="text-slate-700">
            GSTIN (Demo): <span className="font-mono font-semibold">{invoice.sellerGstin}</span> • State: {invoice.sellerState}
          </div>
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-1 text-xs">
          <div className="font-semibold uppercase tracking-wider text-slate-500">Bill To / Place of Supply Snapshot</div>
          <div className="text-sm font-bold text-slate-900">{invoice.customerName}</div>
          {invoice.customerBillingAddress && <div className="text-slate-600">{invoice.customerBillingAddress}</div>}
          <div className="text-slate-700">
            Customer GSTIN: <span className="font-mono">{invoice.customerGstin || 'Unregistered / B2C'}</span>
          </div>
          <div className="text-slate-700">
            Place of Supply: <strong>{invoice.placeOfSupply}</strong> ({invoice.interState ? 'Inter-State • IGST' : 'Intra-State • CGST + SGST'})
          </div>
        </div>
      </div>

      {/* Line Items Snapshot */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 bg-slate-50">
          <h2 className="text-sm font-semibold text-slate-800">GST Tax Invoice Line Items (Immutable Snapshot)</h2>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-3 py-2.5">Description &amp; Pack</th>
                <th className="px-3 py-2.5">HSN</th>
                <th className="px-3 py-2.5 text-right">Qty</th>
                <th className="px-3 py-2.5 text-right">Rate</th>
                <th className="px-3 py-2.5 text-right">Taxable</th>
                <th className="px-3 py-2.5 text-right">GST %</th>
                <th className="px-3 py-2.5 text-right">CGST</th>
                <th className="px-3 py-2.5 text-right">SGST</th>
                <th className="px-3 py-2.5 text-right">IGST</th>
                <th className="px-3 py-2.5 text-right">Line Total</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {invoice.items.map((it) => (
                <tr key={it.id} className="hover:bg-slate-50/70">
                  <td className="px-3 py-2.5 font-medium text-slate-900">
                    {it.description}
                    {it.packLabel && !it.description.includes(it.packLabel) ? ` (${it.packLabel})` : ''}
                  </td>
                  <td className="px-3 py-2.5 font-mono text-slate-600">{it.hsnCode}</td>
                  <td className="px-3 py-2.5 text-right">
                    {formatQty(it.quantity)} {it.unitCode}
                  </td>
                  <td className="px-3 py-2.5 text-right">{formatInr(it.unitPrice)}</td>
                  <td className="px-3 py-2.5 text-right">{formatInr(it.taxableValue)}</td>
                  <td className="px-3 py-2.5 text-right">{it.gstRate}%</td>
                  <td className="px-3 py-2.5 text-right">{formatInr(it.cgstAmount)}</td>
                  <td className="px-3 py-2.5 text-right">{formatInr(it.sgstAmount)}</td>
                  <td className="px-3 py-2.5 text-right">{formatInr(it.igstAmount)}</td>
                  <td className="px-3 py-2.5 text-right font-semibold text-slate-900">{formatInr(it.lineTotal)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>

      {/* GST Breakup + Terms */}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-2 text-xs">
          <div className="font-semibold uppercase tracking-wider text-slate-500">Terms &amp; Signatory</div>
          <p className="text-slate-600 whitespace-pre-line">
            {invoice.termsAndConditions || 'Demo GST Tax Invoice for internal ERP audit workflow.'}
          </p>
          <div className="pt-2 text-slate-700 font-medium">
            Authorized Signatory: For {invoice.sellerName || 'Cauvery Traditional Snacks Pvt. Ltd.'}
          </div>
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm space-y-1.5 text-xs">
          <div className="font-semibold uppercase tracking-wider text-slate-500">GST Summary</div>
          <div className="flex justify-between text-slate-600">
            <span>Taxable Value</span>
            <span>{formatInr(invoice.taxableTotal)}</span>
          </div>
          <div className="flex justify-between text-slate-600">
            <span>CGST</span>
            <span>{formatInr(invoice.cgstTotal)}</span>
          </div>
          <div className="flex justify-between text-slate-600">
            <span>SGST</span>
            <span>{formatInr(invoice.sgstTotal)}</span>
          </div>
          <div className="flex justify-between text-slate-600">
            <span>IGST</span>
            <span>{formatInr(invoice.igstTotal)}</span>
          </div>
          <div className="flex justify-between font-bold text-base text-slate-900 pt-2 border-t border-slate-100">
            <span>Grand Total</span>
            <span className="text-blue-700">{formatInr(invoice.grandTotal)}</span>
          </div>
          {invoice.creditNoteAmount > 0 && (
            <div className="flex justify-between text-rose-700 font-medium pt-1">
              <span>Credit Notes Applied</span>
              <span>- {formatInr(invoice.creditNoteAmount)}</span>
            </div>
          )}
        </div>
      </div>

      {/* Action Buttons */}
      {isAdmin && invoice.status !== 'CANCELLED' && (
        <div className="flex flex-wrap gap-2.5">
          {!invoice.dispatched && (
            <>
              <button
                disabled={busy}
                onClick={handleDispatchAll}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold"
              >
                <Truck className="w-3.5 h-3.5" /> Dispatch Remaining Stock Now
              </button>
              <Link
                to="/dispatches"
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg border border-slate-300 bg-white hover:bg-slate-50 text-slate-700 text-xs font-medium"
              >
                Manage Partial Dispatches
              </Link>
            </>
          )}
          <button
            disabled={busy}
            onClick={() => setShowCnModal(true)}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg border border-rose-300 bg-white hover:bg-rose-50 text-rose-700 text-xs font-medium"
          >
            <Ban className="w-3.5 h-3.5" /> Issue Credit Note / Reversal
          </button>
        </div>
      )}

      {/* Linked Dispatches */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 bg-slate-50 flex items-center justify-between">
          <h2 className="text-sm font-semibold text-slate-800">Linked Dispatches</h2>
          <Link to="/dispatches" className="text-xs text-blue-600 hover:underline">
            All Dispatches →
          </Link>
        </div>
        {invoice.dispatches && invoice.dispatches.length > 0 ? (
          <div className="divide-y divide-slate-100">
            {invoice.dispatches.map((d) => (
              <div key={d.id} className="px-4 py-3 flex flex-wrap items-center justify-between gap-2 text-xs">
                <div className="flex items-center gap-2.5">
                  <Link to={`/dispatches/${d.id}`} className="font-mono font-bold text-blue-700 hover:underline">
                    {d.dispatchNumber}
                  </Link>
                  <StatusBadge status={d.status} />
                  <span className="text-slate-600">
                    {d.dispatchDate} {d.vehicleNumber ? `• Vehicle: ${d.vehicleNumber}` : ''}{' '}
                    {d.transporterName ? `• ${d.transporterName}` : ''}
                  </span>
                </div>
                <Link to={`/dispatches/${d.id}`} className="text-blue-600 hover:underline font-medium">
                  View Dispatch Details
                </Link>
              </div>
            ))}
          </div>
        ) : (
          <div className="p-4 text-xs text-slate-500">No dispatches created yet for this invoice.</div>
        )}
      </div>

      {/* Credit Notes History */}
      {creditNotes.length > 0 && (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-4 py-3 border-b border-slate-200 bg-slate-50">
            <h2 className="text-sm font-semibold text-slate-800">Credit Notes &amp; Reversals</h2>
          </div>
          <div className="divide-y divide-slate-100">
            {creditNotes.map((cn) => (
              <div key={cn.id} className="px-4 py-3 flex flex-wrap items-center justify-between gap-2 text-xs">
                <div>
                  <span className="font-mono font-bold text-slate-900">{cn.creditNoteNumber}</span>
                  <span className="text-slate-500 ml-2">
                    {cn.creditDate} • By {cn.createdByUsername || '-'}
                  </span>
                  <div className="text-slate-600 mt-0.5">Reason: {cn.reason}</div>
                  {cn.taxableAmount !== undefined && (
                    <div className="text-[11px] text-slate-500 mt-0.5">
                      Taxable: {formatInr(cn.taxableAmount)} •{' '}
                      {cn.interState
                        ? `IGST: ${formatInr(cn.igstAmount || 0)}`
                        : `CGST: ${formatInr(cn.cgstAmount || 0)} • SGST: ${formatInr(cn.sgstAmount || 0)}`}
                    </div>
                  )}
                </div>
                <div className="font-bold text-rose-700">{formatInr(cn.amount)}</div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Inline PDF Preview Modal */}
      {pdfPreviewUrl && (
        <div className="fixed inset-0 z-50 bg-slate-900/50 flex items-center justify-center p-4">
          <div className="bg-white rounded-lg max-w-4xl w-full h-[85vh] flex flex-col shadow-lg border border-slate-200 overflow-hidden">
            <div className="px-4 py-3 border-b border-slate-200 flex items-center justify-between bg-slate-50">
              <div className="text-sm font-bold text-slate-900">
                GST Tax Invoice Preview — {invoice.invoiceNumber}
              </div>
              <div className="flex items-center gap-2">
                <button
                  onClick={downloadPdf}
                  className="inline-flex items-center gap-1 px-3 py-1.5 bg-blue-600 text-white rounded text-xs font-semibold"
                >
                  <Download className="w-3.5 h-3.5" /> Download
                </button>
                <button
                  onClick={closePdfPreview}
                  className="p-1.5 rounded hover:bg-slate-200 text-slate-600"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>
            </div>
            <iframe title="Invoice PDF Preview" src={pdfPreviewUrl} className="w-full flex-1 bg-slate-100" />
          </div>
        </div>
      )}

      {/* Credit Note Modal */}
      {showCnModal && (
        <div className="fixed inset-0 z-50 bg-slate-500/40 flex items-center justify-center p-4">
          <form onSubmit={handleIssueCreditNote} className="bg-white rounded-lg max-w-md w-full p-5 space-y-4 border border-slate-200 shadow-md">
            <h3 className="font-bold text-slate-900">Issue Credit Note ({invoice.invoiceNumber})</h3>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Credit Note Amount (INR)</label>
              <input
                type="number"
                step="0.01"
                min="0.01"
                max={Number((invoice.grandTotal - invoice.creditNoteAmount).toFixed(2))}
                required
                value={cnAmount}
                onChange={(e) => setCnAmount(e.target.value)}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Mandatory Reason</label>
              <textarea
                required
                rows={3}
                value={cnReason}
                onChange={(e) => setCnReason(e.target.value)}
                placeholder="Reason for credit note / invoice reversal..."
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setShowCnModal(false)}
                className="px-3 py-1.5 border border-slate-300 rounded-lg text-xs font-medium text-slate-700"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={busy}
                className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white rounded-lg text-xs font-semibold"
              >
                Confirm Credit Note
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
