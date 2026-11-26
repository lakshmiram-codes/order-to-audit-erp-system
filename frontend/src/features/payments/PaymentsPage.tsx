import React, { useEffect, useState } from 'react';
import { CreditCard } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Customer, CustomerReceivable, Invoice, Payment } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, LoadingSpinner } from '../../components/ui';

export default function PaymentsPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [payments, setPayments] = useState<Payment[]>([]);
  const [receivables, setReceivables] = useState<CustomerReceivable[]>([]);
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [invoices, setInvoices] = useState<Invoice[]>([]);

  const [customerId, setCustomerId] = useState<number>(0);
  const [invoiceId, setInvoiceId] = useState<number>(0);
  const [amount, setAmount] = useState<string>('');
  const [paymentMode, setPaymentMode] = useState('UPI');
  const [referenceNumber, setReferenceNumber] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    try {
      const [payRes, recRes, invRes, custRes] = await Promise.all([
        api.get<ApiResponse<Payment[]>>('/payments'),
        api.get<ApiResponse<CustomerReceivable[]>>('/payments/receivables'),
        api.get<ApiResponse<Invoice[]>>('/invoices'),
        api.get<ApiResponse<Customer[]>>('/customers'),
      ]);
      setPayments(payRes.data.data);
      setReceivables(recRes.data.data);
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
  }, []);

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
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-bold text-slate-900">Payments &amp; Receivables Ageing</h1>
        <p className="text-sm text-slate-500">Customer collections, invoice allocations, and outstanding balances</p>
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
                <option value={0}>Unallocated (On Account)</option>
                {openCustomerInvoices.map((inv) => (
                  <option key={inv.id} value={inv.id}>
                    {inv.invoiceNumber} (Due: {formatInr(inv.outstandingAmount)})
                  </option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Amount (â‚¹)</label>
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

      {/* Customer Receivables & Ageing */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 font-semibold text-sm text-slate-900">
          Customer Receivables &amp; Ageing
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Customer</th>
                <th className="px-4 py-3 text-right">Invoiced</th>
                <th className="px-4 py-3 text-right">Paid</th>
                <th className="px-4 py-3 text-right">Outstanding</th>
                <th className="px-4 py-3 text-right">0-30 Days</th>
                <th className="px-4 py-3 text-right">31-60 Days</th>
                <th className="px-4 py-3 text-right">61-90 Days</th>
                <th className="px-4 py-3 text-right">90+ Days</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {receivables.length === 0 ? (
                <tr><td colSpan={8} className="px-4 py-8 text-center text-slate-400">No receivables yet.</td></tr>
              ) : (
                receivables.map((r) => (
                  <tr key={r.customerId}>
                    <td className="px-4 py-3 font-medium text-slate-900">{r.customerName}</td>
                    <td className="px-4 py-3 text-right">{formatInr(r.totalInvoiced)}</td>
                    <td className="px-4 py-3 text-right text-emerald-700">{formatInr(r.totalPaid)}</td>
                    <td className="px-4 py-3 text-right font-bold text-rose-700">{formatInr(r.outstandingBalance)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(r.bucket0To30)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(r.bucket31To60)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(r.bucket61To90)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(r.bucket90Plus)}</td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Payment History */}
      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 font-semibold text-sm text-slate-900">
          Payment Receipts History
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Payment No</th>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Customer</th>
                <th className="px-4 py-3">Mode</th>
                <th className="px-4 py-3">Allocations</th>
                <th className="px-4 py-3 text-right">Amount</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {payments.length === 0 ? (
                <tr><td colSpan={6} className="px-4 py-8 text-center text-slate-400">No payments recorded yet.</td></tr>
              ) : (
                payments.map((p) => (
                  <tr key={p.id}>
                    <td className="px-4 py-3 font-mono font-semibold">{p.paymentNumber}</td>
                    <td className="px-4 py-3">{p.paymentDate}</td>
                    <td className="px-4 py-3">{p.customerName}</td>
                    <td className="px-4 py-3">{p.paymentMode} {p.referenceNumber ? `(${p.referenceNumber})` : ''}</td>
                    <td className="px-4 py-3">
                      {p.allocations.map((a) => `${a.invoiceNumber}: ${formatInr(a.allocatedAmount)}`).join(', ') || 'Unallocated'}
                    </td>
                    <td className="px-4 py-3 text-right font-bold text-emerald-700">{formatInr(p.amount)}</td>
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
