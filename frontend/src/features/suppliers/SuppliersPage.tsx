import React, { useEffect, useState } from 'react';
import { Plus } from 'lucide-react';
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

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [gstin, setGstin] = useState('');
  const [state, setState] = useState('Tamil Nadu');
  const [stateCode, setStateCode] = useState('33');
  const [phone, setPhone] = useState('');

  const load = async () => {
    setLoading(true);
    try {
      const res = await api.get<ApiResponse<Supplier[]>>('/suppliers');
      setSuppliers(res.data.data);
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
      await api.post('/suppliers', { code, name, gstin, state, stateCode, phone });
      setSuccess('Supplier added.');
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
          <h1 className="text-xl font-bold text-slate-900">Suppliers</h1>
          <p className="text-sm text-slate-500">Raw material and packaging vendors</p>
        </div>
        {isAdmin && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold"
          >
            <Plus className="w-4 h-4" /> Add Supplier
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {showForm && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm grid sm:grid-cols-3 gap-3">
          <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="Supplier Code" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Supplier Name" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={gstin} onChange={(e) => setGstin(e.target.value)} placeholder="GSTIN" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={state} onChange={(e) => setState(e.target.value)} placeholder="State" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={stateCode} onChange={(e) => setStateCode(e.target.value)} placeholder="State Code" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Phone" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <button type="submit" className="px-4 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold">Save Supplier</button>
        </form>
      )}

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Code</th>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">State</th>
                <th className="px-4 py-3">GSTIN</th>
                <th className="px-4 py-3">Phone</th>
                <th className="px-4 py-3">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {suppliers.map((s) => (
                <tr key={s.id}>
                  <td className="px-4 py-3 font-mono">{s.code}</td>
                  <td className="px-4 py-3 font-semibold text-slate-900">{s.name}</td>
                  <td className="px-4 py-3">{s.state} ({s.stateCode})</td>
                  <td className="px-4 py-3 font-mono">{s.gstin || '-'}</td>
                  <td className="px-4 py-3">{s.phone || '-'}</td>
                  <td className="px-4 py-3"><StatusBadge status={s.active ? 'OK' : 'DRAFT'} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
