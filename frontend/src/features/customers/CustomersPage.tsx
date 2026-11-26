import React, { useEffect, useState } from 'react';
import { Plus } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Customer } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function CustomersPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [showForm, setShowForm] = useState(false);
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [customerType, setCustomerType] = useState<'RETAILER' | 'DISTRIBUTOR'>('RETAILER');
  const [gstin, setGstin] = useState('');
  const [state, setState] = useState('Tamil Nadu');
  const [stateCode, setStateCode] = useState('33');
  const [phone, setPhone] = useState('');

  const load = async () => {
    setLoading(true);
    try {
      const res = await api.get<ApiResponse<Customer[]>>('/customers');
      setCustomers(res.data.data);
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
    try {
      await api.post('/customers', { code, name, customerType, gstin, state, stateCode, phone, creditLimit: 25000 });
      setSuccess('Customer created.');
      setShowForm(false);
      setCode('');
      setName('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Customers</h1>
          <p className="text-sm text-slate-500">Retailers and distributors with GST state codes and assigned salesmen</p>
        </div>
        {isAdmin && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold"
          >
            <Plus className="w-4 h-4" /> Add Customer
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {showForm && (
        <form onSubmit={handleCreate} className="bg-white rounded-xl border border-slate-200 p-5 shadow-sm grid sm:grid-cols-3 gap-3">
          <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="Code (e.g. CUST-003)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Customer Name" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <select value={customerType} onChange={(e) => setCustomerType(e.target.value as 'RETAILER' | 'DISTRIBUTOR')} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
            <option value="RETAILER">RETAILER</option>
            <option value="DISTRIBUTOR">DISTRIBUTOR</option>
          </select>
          <input value={gstin} onChange={(e) => setGstin(e.target.value)} placeholder="GSTIN (Optional)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={state} onChange={(e) => setState(e.target.value)} placeholder="State" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={stateCode} onChange={(e) => setStateCode(e.target.value)} placeholder="State Code (e.g. 33)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Phone" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <button type="submit" className="px-4 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold">Save Customer</button>
        </form>
      )}

      <div className="bg-white rounded-xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Code</th>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">Type</th>
                <th className="px-4 py-3">State</th>
                <th className="px-4 py-3">GSTIN</th>
                <th className="px-4 py-3">Assigned Salesman</th>
                <th className="px-4 py-3 text-right">Credit Limit</th>
                <th className="px-4 py-3">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {customers.map((c) => (
                <tr key={c.id}>
                  <td className="px-4 py-3 font-mono">{c.code}</td>
                  <td className="px-4 py-3 font-semibold text-slate-900">{c.name}</td>
                  <td className="px-4 py-3">{c.customerType}</td>
                  <td className="px-4 py-3">{c.state} ({c.stateCode})</td>
                  <td className="px-4 py-3 font-mono">{c.gstin || '-'}</td>
                  <td className="px-4 py-3">{c.assignedSalesmanName || '-'}</td>
                  <td className="px-4 py-3 text-right">{formatInr(c.creditLimit)}</td>
                  <td className="px-4 py-3"><StatusBadge status={c.active ? 'OK' : 'DRAFT'} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
