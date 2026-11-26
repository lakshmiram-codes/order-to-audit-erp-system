import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Eye, Plus, Power, Search } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Supplier } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function SuppliersPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [showForm, setShowForm] = useState(false);

  const [search, setSearch] = useState('');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [confirmTarget, setConfirmTarget] = useState<Supplier | null>(null);

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [gstin, setGstin] = useState('');
  const [contactPerson, setContactPerson] = useState('');
  const [state, setState] = useState('Tamil Nadu');
  const [stateCode, setStateCode] = useState('33');
  const [pincode, setPincode] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [address, setAddress] = useState('');
  const [paymentTerms, setPaymentTerms] = useState('Net 30');
  const [supplierCategory, setSupplierCategory] = useState('RAW_MATERIAL');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const params: Record<string, string | boolean> = {};
      if (search.trim()) params.search = search.trim();
      if (categoryFilter) params.category = categoryFilter;
      if (statusFilter !== '') params.active = statusFilter === 'active';
      const res = await api.get<ApiResponse<Supplier[]>>('/suppliers', { params });
      setSuppliers(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [categoryFilter, statusFilter]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    try {
      await api.post('/suppliers', {
        code,
        name,
        gstin: gstin || null,
        contactPerson: contactPerson || null,
        state,
        stateCode,
        pincode: pincode || null,
        phone: phone || null,
        email: email || null,
        address: address || null,
        paymentTerms: paymentTerms || 'Net 30',
        supplierCategory,
      });
      setSuccess('Supplier added successfully.');
      setShowForm(false);
      setCode('');
      setName('');
      setGstin('');
      setContactPerson('');
      setPincode('');
      setPhone('');
      setEmail('');
      setAddress('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleToggleStatus = async (s: Supplier) => {
    setError(null);
    setSuccess(null);
    try {
      await api.patch(`/suppliers/${s.id}/status`, null, { params: { active: !s.active } });
      setSuccess(`Supplier ${s.name} ${s.active ? 'deactivated' : 'activated'}.`);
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
          <h1 className="text-xl font-bold text-slate-900">Suppliers</h1>
          <p className="text-sm text-slate-500">Raw material and packaging vendors with GST compliance and payment terms</p>
        </div>
        {isAdmin && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold shadow-sm"
          >
            <Plus className="w-4 h-4" /> Add Supplier
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {confirmTarget && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-amber-900">
            Confirm {confirmTarget.active ? 'deactivation' : 'activation'} of supplier <strong>{confirmTarget.name}</strong>?{' '}
            {confirmTarget.active && 'Existing purchase history remains accessible.'}
          </div>
          <div className="flex gap-2">
            <button onClick={() => setConfirmTarget(null)} className="px-3 py-1.5 bg-white border border-slate-300 rounded-md text-xs">Cancel</button>
            <button onClick={() => handleToggleStatus(confirmTarget)} className="px-3 py-1.5 bg-blue-600 text-white rounded-md text-xs font-semibold">Confirm</button>
          </div>
        </div>
      )}

      {showForm && isAdmin && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <h2 className="text-sm font-semibold text-slate-900">New Supplier Record</h2>
          <div className="grid sm:grid-cols-3 gap-3">
            <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="Supplier Code *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Supplier Name *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={supplierCategory} onChange={(e) => setSupplierCategory(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="RAW_MATERIAL">RAW_MATERIAL</option>
              <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
              <option value="GENERAL">GENERAL</option>
            </select>
            <input value={gstin} onChange={(e) => setGstin(e.target.value)} placeholder="GSTIN (15-char, optional)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input value={contactPerson} onChange={(e) => setContactPerson(e.target.value)} placeholder="Contact Person" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Phone (10+ digits)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="Email" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={state} onChange={(e) => setState(e.target.value)} placeholder="State *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={stateCode} onChange={(e) => setStateCode(e.target.value)} placeholder="State Code (e.g. 33) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={pincode} onChange={(e) => setPincode(e.target.value)} placeholder="6-digit PIN Code" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={paymentTerms} onChange={(e) => setPaymentTerms(e.target.value)} placeholder="Payment Terms" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={address} onChange={(e) => setAddress(e.target.value)} placeholder="Billing Address" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          </div>
          <div className="flex gap-2">
            <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">Save Supplier</button>
            <button type="button" onClick={() => setShowForm(false)} className="px-4 py-2 bg-slate-100 text-slate-700 rounded-lg text-xs">Cancel</button>
          </div>
        </form>
      )}

      <div className="bg-white rounded-lg border border-slate-200 p-3.5 shadow-sm flex flex-wrap items-center gap-3">
        <div className="relative flex-1 min-w-[200px]">
          <Search className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
          <input
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') load(); }}
            placeholder="Search by code, name, contact person, GSTIN, or phone..."
            className="w-full pl-9 pr-3 py-1.5 border border-slate-300 rounded-md text-xs"
          />
        </div>
        <select value={categoryFilter} onChange={(e) => setCategoryFilter(e.target.value)} className="px-3 py-1.5 border border-slate-300 rounded-md text-xs bg-white">
          <option value="">All Categories</option>
          <option value="RAW_MATERIAL">RAW_MATERIAL</option>
          <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
          <option value="GENERAL">GENERAL</option>
        </select>
        <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="px-3 py-1.5 border border-slate-300 rounded-md text-xs bg-white">
          <option value="">All Statuses</option>
          <option value="active">Active</option>
          <option value="inactive">Inactive</option>
        </select>
        <button onClick={load} className="px-3 py-1.5 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded-md text-xs font-medium">Search</button>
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
                  <th className="px-4 py-3">Category</th>
                  <th className="px-4 py-3">Contact</th>
                  <th className="px-4 py-3">State</th>
                  <th className="px-4 py-3">GSTIN</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {suppliers.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="px-4 py-8 text-center text-slate-500">No matching suppliers found.</td>
                  </tr>
                ) : (
                  suppliers.map((s) => (
                    <tr key={s.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-slate-700">{s.code}</td>
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        <Link to={`/suppliers/${s.id}`} className="text-blue-700 hover:underline">{s.name}</Link>
                      </td>
                      <td className="px-4 py-3">{s.supplierCategory || 'RAW_MATERIAL'}</td>
                      <td className="px-4 py-3">{s.contactPerson || s.phone || '-'}</td>
                      <td className="px-4 py-3">{s.state} ({s.stateCode})</td>
                      <td className="px-4 py-3 font-mono">{s.gstin || '-'}</td>
                      <td className="px-4 py-3"><StatusBadge status={s.active ? 'ACTIVE' : 'INACTIVE'} /></td>
                      <td className="px-4 py-3 text-right space-x-2">
                        <Link
                          to={`/suppliers/${s.id}`}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded text-[11px] font-medium"
                        >
                          <Eye className="w-3 h-3" /> Details
                        </Link>
                        {isAdmin && (
                          <button
                            onClick={() => setConfirmTarget(s)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 rounded text-[11px] font-medium"
                          >
                            <Power className="w-3 h-3" /> {s.active ? 'Deactivate' : 'Activate'}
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
