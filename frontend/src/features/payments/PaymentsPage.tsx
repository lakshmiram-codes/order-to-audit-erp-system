import React, { useEffect, useState } from 'react';
import { CreditCard, RotateCcw, X } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Customer, CustomerReceivable, Invoice, InvoiceAgeing, Payment } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function PaymentsPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [payments, setPayments] = useState<Payment[]>([]);
  const [receivables, setReceivables] = useState<CustomerReceivable[]>([]);
  const [invoiceAgeing, setInvoiceAgeing] = useState<InvoiceAgeing[]>([]);
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [invoices, setInvoices] = useState<Invoice[]>([]);

  const [asOfDate, setAsOfDate] = useState<string>('');
  const [ageingTab, setAgeingTab] = useState<'customer' | 'invoice'>('customer');

  const [customerId, setCustomerId] = useState<number>(0);
  const [invoiceId, setInvoiceId] = useState<number>(0);
  const [amount, setAmount] = useState<string>('');
  const [paymentMode, setPaymentMode] = useState('UPI');
  const [referenceNumber, setReferenceNumber] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [reversingPayment, setReversingPayment] = useState<Payment | null>(null);
  const [reversalReason, setReversalReason] = useState('');
  const [submittingReverse, setSubmittingReverse] = useState(false);

  const load = async () => {
    setLoading(true);
    try {
      const params: Record<string, string> = {};
      if (asOfDate) params.asOfDate = asOfDate;

      const [payRes, recRes, invAgeRes, invRes, custRes] = await Promise.all([
        api.get<ApiResponse<Payment[]>>('/payments'),
        api.get<ApiResponse<CustomerReceivable[]>>('/payments/receivables', { params }),
        api.get<ApiResponse<InvoiceAgeing[]>>('/payments/receivables/invoices', { params }),
        api.get<ApiResponse<Invoice[]>>('/invoices'),
        api.get<ApiResponse<Customer[]>>('/customers'),
      ]);
      setPayments(payRes.data.data);
      setReceivables(recRes.data.data);
      setInvoiceAgeing(invAgeRes.data.data);
      setInvoices(invRes.data.data);
      setCustomers(custRes.data.data);
      if (custRes.data.data.length > 0 && customerId === 0) {
        setCustomerId(custRes.data.data[0].id);
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [asOfDate]);

  const openCustomerInvoices = invoices.filter(
    (i) => i.customerId === customerId && i.outstandingAmount > 0 && i.status !== 'CANCELLED'
  );

  useEffect(() => {
    if (openCustomerInvoices.length > 0) {
      setInvoiceId(openCustomerInvoices[0].id);
    } else {
      setInvoiceId(0);
    }
  }, [customerId, invoices]);

  const handleRecordPayment = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    const numAmt = Number(amount);
    if (!customerId || !numAmt || numAmt <= 0) {
      setError('Select customer and enter a valid positive amount');
      return;
    }
    try {
      await api.post('/payments', {
        customerId,
        amount: numAmt,
        paymentMode,
        referenceNumber,
        allocations: invoiceId > 0 ? [{ invoiceId, amount: numAmt }] : [],
      });
      setSuccess(`Recorded payment of ${formatInr(numAmt)}`);
      setAmount('');
      setReferenceNumber('');
      await load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleReverseSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reversingPayment || !reversalReason.trim()) return;
    setSubmittingReverse(true);
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/payments/${reversingPayment.id}/reverse`, {
        reason: reversalReason.trim(),
      });
      setSuccess(`Payment ${reversingPayment.paymentNumber} reversed and invoice balances recalculated.`);
      setReversingPayment(null);
      setReversalReason('');
      await load();
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmittingReverse(false);
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Payments, Reversals &amp; Due-Date Ageing</h1>
          <p className="text-sm text-slate-500">
            Customer collections, unallocated advances, safe payment reversals, and due-date receivable ageing
          </p>
        </div>
        <div className="flex items-center gap-2 text-xs">
          <label className="font-semibold text-slate-600">Ageing As Of:</label>
          <input
            type="date"
            value={asOfDate}
            onChange={(e) => setAsOfDate(e.target.value)}
            className="px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg"
          />
          {asOfDate && (
            <button
              onClick={() => setAsOfDate('')}
              className="px-2.5 py-1.5 bg-slate-100 hover:bg-slate-200 rounded-lg text-slate-700"
            >
              Today
            </button>
          )}
        </div>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {isAdmin && (
        <form onSubmit={handleRecordPayment} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <div className="flex items-center gap-2 font-semibold text-sm text-slate-900">
            <CreditCard className="w-4 h-4 text-blue-600" /> Record Customer Payment
          </div>
          <div className="grid sm:grid-cols-2 lg:grid-cols-5 gap-3">
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Customer</label>
              <select
                value={customerId}
                onChange={(e) => setCustomerId(Number(e.target.value))}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
              >
                {customers.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Allocate to Invoice</label>
              <select
                value={invoiceId}
                onChange={(e) => setInvoiceId(Number(e.target.value))}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
              >
                <option value={0}>Unallocated (On Account / Advance)</option>
                {openCustomerInvoices.map((inv) => (
                  <option key={inv.id} value={inv.id}>
                    {inv.invoiceNumber} (Due: {formatInr(inv.outstandingAmount)})
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Amount (INR)</label>
              <input
                type="number"
                step="0.01"
                min="0.01"
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                placeholder="4000"
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Mode</label>
              <select
                value={paymentMode}
                onChange={(e) => setPaymentMode(e.target.value)}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
              >
                <option value="UPI">UPI</option>
                <option value="NEFT">NEFT / RTGS</option>
                <option value="CASH">Cash</option>
                <option value="CHEQUE">Cheque</option>
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Reference No</label>
              <input
                value={referenceNumber}
                onChange={(e) => setReferenceNumber(e.target.value)}
                placeholder="UTR / Ref"
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
          </div>
          <button
            type="submit"
            className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold rounded-lg"
          >
            Post Payment
          </button>
        </form>
      )}

      {/* Receivables & Ageing Tabs */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
          <div className="font-semibold text-sm text-slate-900">Due-Date Receivables Ageing</div>
          <div className="flex gap-2">
            <button
              onClick={() => setAgeingTab('customer')}
              className={`px-3 py-1 rounded-md text-xs font-semibold ${
                ageingTab === 'customer' ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
              }`}
            >
              Customer-wise
            </button>
            <button
              onClick={() => setAgeingTab('invoice')}
              className={`px-3 py-1 rounded-md text-xs font-semibold ${
                ageingTab === 'invoice' ? 'bg-blue-600 text-white' : 'bg-slate-100 text-slate-700 hover:bg-slate-200'
              }`}
            >
              Invoice-wise
            </button>
          </div>
        </div>

        {ageingTab === 'customer' ? (
          <div className="overflow-x-auto">
            <table className="w-full text-xs text-left">
              <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
                <tr>
                  <th className="px-4 py-3">Customer</th>
                  <th className="px-4 py-3 text-right">Invoiced</th>
                  <th className="px-4 py-3 text-right">Receipts</th>
                  <th className="px-4 py-3 text-right">Unalloc Adv</th>
                  <th className="px-4 py-3 text-right">Credit Notes</th>
                  <th className="px-4 py-3 text-right">Outstanding</th>
                  <th className="px-4 py-3 text-right">Current</th>
                  <th className="px-4 py-3 text-right">1-30 Overdue</th>
                  <th className="px-4 py-3 text-right">31-60 Overdue</th>
                  <th className="px-4 py-3 text-right">61-90 Overdue</th>
                  <th className="px-4 py-3 text-right">90+ Overdue</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {receivables.length === 0 ? (
                  <tr><td colSpan={11} className="px-4 py-8 text-center text-slate-400">No receivables yet.</td></tr>
                ) : (
                  receivables.map((r) => (
                    <tr key={r.customerId}>
                      <td className="px-4 py-3 font-medium text-slate-900">{r.customerName}</td>
                      <td className="px-4 py-3 text-right">{formatInr(r.totalInvoiced)}</td>
                      <td className="px-4 py-3 text-right text-emerald-700">{formatInr(r.totalReceipts ?? r.totalPaid)}</td>
                      <td className="px-4 py-3 text-right text-blue-700">{formatInr(r.unallocatedAdvance ?? 0)}</td>
                      <td className="px-4 py-3 text-right text-slate-600">{formatInr(r.totalCreditNotes)}</td>
                      <td className="px-4 py-3 text-right font-bold text-rose-700">{formatInr(r.outstandingBalance)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(r.currentNotDue ?? 0)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(r.days1To30 ?? 0)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(r.days31To60 ?? 0)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(r.days61To90 ?? 0)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(r.days90Plus ?? 0)}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-xs text-left">
              <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
                <tr>
                  <th className="px-4 py-3">Invoice No</th>
                  <th className="px-4 py-3">Customer</th>
                  <th className="px-4 py-3">Inv Date</th>
                  <th className="px-4 py-3">Due Date</th>
                  <th className="px-4 py-3 text-right">Total</th>
                  <th className="px-4 py-3 text-right">Paid</th>
                  <th className="px-4 py-3 text-right">Credit Notes</th>
                  <th className="px-4 py-3 text-right">Outstanding</th>
                  <th className="px-4 py-3 text-right">Overdue Days</th>
                  <th className="px-4 py-3">Bucket</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {invoiceAgeing.length === 0 ? (
                  <tr><td colSpan={10} className="px-4 py-8 text-center text-slate-400">No invoices found.</td></tr>
                ) : (
                  invoiceAgeing.map((inv) => (
                    <tr key={inv.invoiceId}>
                      <td className="px-4 py-3 font-mono font-semibold">{inv.invoiceNumber}</td>
                      <td className="px-4 py-3">{inv.customerName}</td>
                      <td className="px-4 py-3">{inv.invoiceDate}</td>
                      <td className="px-4 py-3">{inv.dueDate}</td>
                      <td className="px-4 py-3 text-right">{formatInr(inv.grandTotal)}</td>
                      <td className="px-4 py-3 text-right text-emerald-700">{formatInr(inv.paidAmount)}</td>
                      <td className="px-4 py-3 text-right">{formatInr(inv.creditNoteAmount)}</td>
                      <td className="px-4 py-3 text-right font-bold text-rose-700">{formatInr(inv.outstandingAmount)}</td>
                      <td className="px-4 py-3 text-right">{inv.overdueDays}</td>
                      <td className="px-4 py-3"><StatusBadge status={inv.ageingBucket} /></td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* Payment History */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 font-semibold text-sm text-slate-900">
          Payment Receipts &amp; Reversal History
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Payment No</th>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Customer</th>
                <th className="px-4 py-3">Mode</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Allocations</th>
                <th className="px-4 py-3 text-right">Amount</th>
                {isAdmin && <th className="px-4 py-3 text-right">Action</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {payments.length === 0 ? (
                <tr><td colSpan={isAdmin ? 8 : 7} className="px-4 py-8 text-center text-slate-400">No payments recorded yet.</td></tr>
              ) : (
                payments.map((p) => (
                  <tr key={p.id} className={p.status === 'REVERSED' ? 'bg-rose-50/40' : ''}>
                    <td className="px-4 py-3 font-mono font-semibold">{p.paymentNumber}</td>
                    <td className="px-4 py-3">{p.paymentDate}</td>
                    <td className="px-4 py-3">{p.customerName}</td>
                    <td className="px-4 py-3">{p.paymentMode} {p.referenceNumber ? `(${p.referenceNumber})` : ''}</td>
                    <td className="px-4 py-3">
                      <StatusBadge status={p.status || 'RECORDED'} />
                      {p.reversalReason && (
                        <div className="text-[11px] text-rose-700 mt-0.5">Reason: {p.reversalReason}</div>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      {p.allocations.map((a) => `${a.invoiceNumber}: ${formatInr(a.allocatedAmount)}${a.reversed ? ' [REV]' : ''}`).join(', ')
                        || `Unallocated (${formatInr(p.unallocatedAmount ?? p.amount)})`}
                    </td>
                    <td className="px-4 py-3 text-right font-bold text-emerald-700">{formatInr(p.amount)}</td>
                    {isAdmin && (
                      <td className="px-4 py-3 text-right">
                        {p.status !== 'REVERSED' ? (
                          <button
                            onClick={() => {
                              setReversingPayment(p);
                              setReversalReason('');
                            }}
                            className="inline-flex items-center gap-1 px-2.5 py-1 border border-rose-300 text-rose-700 bg-rose-50 hover:bg-rose-100 rounded text-xs font-medium"
                          >
                            <RotateCcw className="w-3 h-3" /> Reverse
                          </button>
                        ) : (
                          <span className="text-slate-400">Reversed</span>
                        )}
                      </td>
                    )}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Reverse Payment Modal */}
      {reversingPayment && (
        <div className="fixed inset-0 z-50 bg-slate-500/40 flex items-center justify-center p-4">
          <form onSubmit={handleReverseSubmit} className="bg-white rounded-lg max-w-md w-full p-5 space-y-4 border border-slate-200 shadow-md">
            <div className="flex items-center justify-between">
              <h3 className="font-bold text-slate-900">Reverse Payment ({reversingPayment.paymentNumber})</h3>
              <button type="button" onClick={() => setReversingPayment(null)} className="text-slate-400 hover:text-slate-600">
                <X className="w-4 h-4" />
              </button>
            </div>
            <p className="text-xs text-slate-600">
              Reversing {formatInr(reversingPayment.amount)} for {reversingPayment.customerName} preserves payment history
              and restores allocated invoice dues.
            </p>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Mandatory Reversal Reason</label>
              <textarea
                required
                rows={3}
                value={reversalReason}
                onChange={(e) => setReversalReason(e.target.value)}
                placeholder="Cheque bounce / duplicate receipt / reconciliation adjustment..."
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
              />
            </div>
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setReversingPayment(null)}
                className="px-3 py-1.5 border border-slate-300 rounded-lg text-xs font-medium text-slate-700"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={submittingReverse}
                className="px-4 py-1.5 bg-rose-600 hover:bg-rose-700 text-white rounded-lg text-xs font-semibold"
              >
                Confirm Reversal
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
