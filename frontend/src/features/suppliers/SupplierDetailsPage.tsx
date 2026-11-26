import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Edit3, Power } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Supplier } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function SupplierDetailsPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [supplier, setSupplier] = useState<Supplier | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [confirmToggle, setConfirmToggle] = useState(false);

  const [name, setName] = useState('');
  const [gstin, setGstin] = useState('');
  const [contactPerson, setContactPerson] = useState('');
  const [state, setState] = useState('');
  const [stateCode, setStateCode] = useState('');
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
      const res = await api.get<ApiResponse<Supplier>>(`/suppliers/${id}`);
      const s = res.data.data;
      setSupplier(s);
      setName(s.name);
      setGstin(s.gstin || '');
      setContactPerson(s.contactPerson || '');
      setState(s.state);
      setStateCode(s.stateCode);
      setPincode(s.pincode || '');
      setPhone(s.phone || '');
      setEmail(s.email || '');
      setAddress(s.address || '');
      setPaymentTerms(s.paymentTerms || 'Net 30');
      setSupplierCategory(s.supplierCategory || 'RAW_MATERIAL');
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [id]);

  const handleUpdate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!supplier) return;
    setError(null);
    setSuccess(null);
    try {
      await api.put(`/suppliers/${supplier.id}`, {
        code: supplier.code,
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
      setSuccess('Supplier updated successfully.');
      setEditing(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleToggleStatus = async () => {
    if (!supplier) return;
    setError(null);
    try {
      await api.patch(`/suppliers/${supplier.id}/status`, null, { params: { active: !supplier.active } });
      setSuccess(`Supplier ${supplier.active ? 'deactivated' : 'activated'}.`);
      setConfirmToggle(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
      setConfirmToggle(false);
    }
  };

  if (loading) return <LoadingSpinner />;
  if (!supplier) {
    return (
      <div className="space-y-4">
        <Link to="/suppliers" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-700 hover:underline">
          <ArrowLeft className="w-3.5 h-3.5" /> Back to Suppliers
        </Link>
        {error && <AlertBanner type="error" message={error} />}
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <Link to="/suppliers" className="inline-flex items-center gap-1 text-xs font-medium text-blue-700 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Suppliers
          </Link>
          <div className="flex items-center gap-2.5">
            <h1 className="text-xl font-bold text-slate-900">{supplier.name}</h1>
            <span className="font-mono text-xs px-2 py-0.5 bg-slate-100 rounded border border-slate-200">{supplier.code}</span>
            <StatusBadge status={supplier.active ? 'ACTIVE' : 'INACTIVE'} />
          </div>
        </div>
        {isAdmin && (
          <div className="flex items-center gap-2">
            <button
              onClick={() => setEditing((v) => !v)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 rounded-lg text-xs font-semibold"
            >
              <Edit3 className="w-3.5 h-3.5" /> {editing ? 'Cancel Edit' : 'Edit Supplier'}
            </button>
            <button
              onClick={() => setConfirmToggle(true)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold"
            >
              <Power className="w-3.5 h-3.5" /> {supplier.active ? 'Deactivate' : 'Activate'}
            </button>
          </div>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {confirmToggle && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-amber-900">
            Confirm {supplier.active ? 'deactivation' : 'activation'} of supplier <strong>{supplier.name}</strong>?
          </div>
          <div className="flex gap-2">
            <button onClick={() => setConfirmToggle(false)} className="px-3 py-1.5 bg-white border border-slate-300 rounded-md text-xs">Cancel</button>
            <button onClick={handleToggleStatus} className="px-3 py-1.5 bg-blue-600 text-white rounded-md text-xs font-semibold">Confirm</button>
          </div>
        </div>
      )}

      {editing && isAdmin ? (
        <form onSubmit={handleUpdate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <h2 className="text-sm font-semibold text-slate-900">Update Supplier Details</h2>
          <div className="grid sm:grid-cols-3 gap-3">
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Supplier Name *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={supplierCategory} onChange={(e) => setSupplierCategory(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="RAW_MATERIAL">RAW_MATERIAL</option>
              <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
              <option value="GENERAL">GENERAL</option>
            </select>
            <input value={gstin} onChange={(e) => setGstin(e.target.value)} placeholder="GSTIN" className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input value={contactPerson} onChange={(e) => setContactPerson(e.target.value)} placeholder="Contact Person" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Phone" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="Email" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={state} onChange={(e) => setState(e.target.value)} placeholder="State *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={stateCode} onChange={(e) => setStateCode(e.target.value)} placeholder="State Code *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={pincode} onChange={(e) => setPincode(e.target.value)} placeholder="PIN Code" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={paymentTerms} onChange={(e) => setPaymentTerms(e.target.value)} placeholder="Payment Terms" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={address} onChange={(e) => setAddress(e.target.value)} placeholder="Billing Address" className="sm:col-span-2 px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          </div>
          <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">Save Changes</button>
        </form>
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm grid sm:grid-cols-3 gap-4 text-xs">
          <div><span className="text-slate-500 block">Supplier Category</span><span className="font-semibold text-slate-900">{supplier.supplierCategory || 'RAW_MATERIAL'}</span></div>
          <div><span className="text-slate-500 block">GSTIN</span><span className="font-mono font-medium">{supplier.gstin || '-'}</span></div>
          <div><span className="text-slate-500 block">Payment Terms</span><span className="font-medium">{supplier.paymentTerms || 'Net 30'}</span></div>
          <div><span className="text-slate-500 block">Contact Person</span><span className="font-medium">{supplier.contactPerson || '-'}</span></div>
          <div><span className="text-slate-500 block">Phone</span><span className="font-medium">{supplier.phone || '-'}</span></div>
          <div><span className="text-slate-500 block">Email</span><span className="font-medium">{supplier.email || '-'}</span></div>
          <div><span className="text-slate-500 block">State &amp; Code</span><span className="font-medium">{supplier.state} ({supplier.stateCode})</span></div>
          <div><span className="text-slate-500 block">PIN Code</span><span className="font-medium">{supplier.pincode || '-'}</span></div>
          <div className="sm:col-span-3"><span className="text-slate-500 block">Billing Address</span><span className="font-medium">{supplier.address || '-'}</span></div>
        </div>
      )}
    </div>
  );
}
