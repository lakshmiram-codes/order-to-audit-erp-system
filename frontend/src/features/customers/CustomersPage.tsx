import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Plus, Search, Eye, Power } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, AuthUser, Customer, CustomerType } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function CustomersPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [salesmen, setSalesmen] = useState<{ id: number; fullName: string; username: string }[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [search, setSearch] = useState('');
  const [typeFilter, setTypeFilter] = useState<string>('');
  const [statusFilter, setStatusFilter] = useState<string>('');
  const [confirmTarget, setConfirmTarget] = useState<Customer | null>(null);

  const [showForm, setShowForm] = useState(false);
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [customerType, setCustomerType] = useState<CustomerType>('RETAILER');
  const [gstin, setGstin] = useState('');
  const [pan, setPan] = useState('');
  const [contactPerson, setContactPerson] = useState('');
  const [state, setState] = useState('Tamil Nadu');
  const [stateCode, setStateCode] = useState('33');
  const [city, setCity] = useState('');
  const [pincode, setPincode] = useState('');
  const [addressLine1, setAddressLine1] = useState('');
  const [shippingAddress, setShippingAddress] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [paymentTerms, setPaymentTerms] = useState('Net 30');
  const [creditLimit, setCreditLimit] = useState('25000');
  const [assignedSalesmanId, setAssignedSalesmanId] = useState('');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const params: Record<string, string | boolean> = {};
      if (search.trim()) params.search = search.trim();
      if (typeFilter) params.customerType = typeFilter;
      if (statusFilter !== '') params.active = statusFilter === 'active';

      const res = await api.get<ApiResponse<Customer[]>>('/customers', { params });
      setCustomers(res.data.data);

      if (isAdmin) {
        const usersRes = await api.get<ApiResponse<(AuthUser & { id: number })[]>>('/users', {
          params: { role: 'SALESMAN' },
        });
        setSalesmen(usersRes.data.data.map((u) => ({ id: u.id ?? u.userId, fullName: u.fullName, username: u.username })));
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [typeFilter, statusFilter]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    try {
      await api.post('/customers', {
        code,
        name,
        customerType,
        gstin: gstin || null,
        pan: pan || null,
        contactPerson: contactPerson || null,
        state,
        stateCode,
        phone: phone || null,
        email: email || null,
        creditLimit: Number(creditLimit || 0),
        assignedSalesmanId: assignedSalesmanId ? Number(assignedSalesmanId) : null,
        addressLine1: addressLine1 || null,
        shippingAddress: shippingAddress || addressLine1 || null,
        city: city || null,
        pincode: pincode || null,
        country: 'India',
        paymentTerms: paymentTerms || 'Net 30',
      });
      setSuccess('Customer created successfully.');
      setShowForm(false);
      setCode('');
      setName('');
      setGstin('');
      setPan('');
      setContactPerson('');
      setPhone('');
      setEmail('');
      setCity('');
      setPincode('');
      setAddressLine1('');
      setShippingAddress('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleToggleStatus = async (c: Customer) => {
    setError(null);
    setSuccess(null);
    try {
      await api.patch(`/customers/${c.id}/status`, null, { params: { active: !c.active } });
      setSuccess(`Customer ${c.name} ${c.active ? 'deactivated' : 'activated'}.`);
      setConfirmTarget(null);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
      setConfirmTarget(null);
    }
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Customers</h1>
          <p className="text-sm text-slate-500">
            Retailers, distributors, wholesalers, GST state codes, credit limits, and assigned salesmen
          </p>
        </div>
        {isAdmin && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold shadow-sm"
          >
            <Plus className="w-4 h-4" /> Add Customer
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {confirmTarget && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-amber-900">
            Confirm {confirmTarget.active ? 'deactivation' : 'activation'} of customer{' '}
            <strong>{confirmTarget.name}</strong> ({confirmTarget.code})?{' '}
            {confirmTarget.active && 'Historical orders and invoices will be preserved.'}
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={() => setConfirmTarget(null)}
              className="px-3 py-1.5 bg-white border border-slate-300 rounded-md text-xs font-medium text-slate-700"
            >
              Cancel
            </button>
            <button
              onClick={() => handleToggleStatus(confirmTarget)}
              className="px-3 py-1.5 bg-blue-600 hover:bg-blue-700 text-white rounded-md text-xs font-semibold"
            >
              Confirm
            </button>
          </div>
        </div>
      )}

      {showForm && isAdmin && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <h2 className="text-sm font-semibold text-slate-900">New Customer Record</h2>
          <div className="grid sm:grid-cols-3 gap-3">
            <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="Customer Code *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Customer Name *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={customerType} onChange={(e) => setCustomerType(e.target.value as CustomerType)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="RETAILER">RETAILER</option>
              <option value="DISTRIBUTOR">DISTRIBUTOR</option>
              <option value="WHOLESALER">WHOLESALER</option>
              <option value="OTHER">OTHER</option>
            </select>
            <input value={gstin} onChange={(e) => setGstin(e.target.value)} placeholder="GSTIN (15-char, optional)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input value={pan} onChange={(e) => setPan(e.target.value)} placeholder="PAN (10-char, optional)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input value={contactPerson} onChange={(e) => setContactPerson(e.target.value)} placeholder="Contact Person" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={state} onChange={(e) => setState(e.target.value)} placeholder="State *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={stateCode} onChange={(e) => setStateCode(e.target.value)} placeholder="GST State Code (e.g. 33) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={city} onChange={(e) => setCity(e.target.value)} placeholder="City" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={pincode} onChange={(e) => setPincode(e.target.value)} placeholder="6-digit PIN Code" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Mobile / Phone (10+ digits)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="Email Address" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={addressLine1} onChange={(e) => setAddressLine1(e.target.value)} placeholder="Billing Address" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={shippingAddress} onChange={(e) => setShippingAddress(e.target.value)} placeholder="Shipping Address (optional)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={paymentTerms} onChange={(e) => setPaymentTerms(e.target.value)} placeholder="Payment Terms (e.g. Net 30)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="0" step="0.01" value={creditLimit} onChange={(e) => setCreditLimit(e.target.value)} placeholder="Credit Limit" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={assignedSalesmanId} onChange={(e) => setAssignedSalesmanId(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="">-- Unassigned Salesman --</option>
              {salesmen.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.fullName} ({s.username})
                </option>
              ))}
            </select>
          </div>
          <div className="flex gap-2">
            <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">
              Save Customer
            </button>
            <button type="button" onClick={() => setShowForm(false)} className="px-4 py-2 bg-slate-100 text-slate-700 rounded-lg text-xs font-medium">
              Cancel
            </button>
          </div>
        </form>
      )}

      {/* Search & Filters */}
      <div className="bg-white rounded-lg border border-slate-200 p-3.5 shadow-sm flex flex-wrap items-center gap-3">
        <div className="relative flex-1 min-w-[200px]">
          <Search className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') load(); }}
            placeholder="Search by code, name, GSTIN, city, or phone..."
            className="w-full pl-9 pr-3 py-1.5 border border-slate-300 rounded-md text-xs"
          />
        </div>
        <select value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)} className="px-3 py-1.5 border border-slate-300 rounded-md text-xs bg-white">
          <option value="">All Types</option>
          <option value="RETAILER">RETAILER</option>
          <option value="DISTRIBUTOR">DISTRIBUTOR</option>
          <option value="WHOLESALER">WHOLESALER</option>
          <option value="OTHER">OTHER</option>
        </select>
        <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="px-3 py-1.5 border border-slate-300 rounded-md text-xs bg-white">
          <option value="">All Statuses</option>
          <option value="active">Active</option>
          <option value="inactive">Inactive</option>
        </select>
        <button onClick={load} className="px-3 py-1.5 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded-md text-xs font-medium">
          Search
        </button>
      </div>

      {loading ? (
        <LoadingSpinner />
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-xs text-left">
              <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
                <tr>
                  <th className="px-4 py-3">Code</th>
                  <th className="px-4 py-3">Name</th>
                  <th className="px-4 py-3">Type</th>
                  <th className="px-4 py-3">Location</th>
                  <th className="px-4 py-3">GSTIN</th>
                  <th className="px-4 py-3">Assigned Salesman</th>
                  <th className="px-4 py-3 text-right">Credit Limit</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {customers.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="px-4 py-8 text-center text-slate-500">
                      No matching customers found.
                    </td>
                  </tr>
                ) : (
                  customers.map((c) => (
                    <tr key={c.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-slate-700">{c.code}</td>
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        <Link to={`/customers/${c.id}`} className="text-blue-700 hover:underline">
                          {c.name}
                        </Link>
                      </td>
                      <td className="px-4 py-3">{c.customerType}</td>
                      <td className="px-4 py-3">
                        {c.city ? `${c.city}, ` : ''}{c.state} ({c.stateCode})
                      </td>
                      <td className="px-4 py-3 font-mono">{c.gstin || '-'}</td>
                      <td className="px-4 py-3">{c.assignedSalesmanName || '-'}</td>
                      <td className="px-4 py-3 text-right">{formatInr(c.creditLimit)}</td>
                      <td className="px-4 py-3">
                        <StatusBadge status={c.active ? 'ACTIVE' : 'INACTIVE'} />
                      </td>
                      <td className="px-4 py-3 text-right space-x-2">
                        <Link
                          to={`/customers/${c.id}`}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded text-[11px] font-medium"
                        >
                          <Eye className="w-3 h-3" /> Details
                        </Link>
                        {isAdmin && (
                          <button
                            onClick={() => setConfirmTarget(c)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 rounded text-[11px] font-medium"
                          >
                            <Power className="w-3 h-3" /> {c.active ? 'Deactivate' : 'Activate'}
                          </button>
                        )}
                      </td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </div>
  );
}
