import React, { useEffect, useState } from 'react';
import { Plus } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Product } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner } from '../../components/ui';

export default function ProductsPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [products, setProducts] = useState<Product[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [showForm, setShowForm] = useState(false);
  const [sku, setSku] = useState('');
  const [name, setName] = useState('');
  const [category, setCategory] = useState('Traditional Snacks');
  const [hsnCode, setHsnCode] = useState('19059090');
  const [gstRate, setGstRate] = useState('5.00');
  const [baseSellingPrice, setBaseSellingPrice] = useState('');

  const load = async () => {
    setLoading(true);
    try {
      const res = await api.get<ApiResponse<Product[]>>('/products');
      setProducts(res.data.data);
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
      await api.post('/products', {
        sku,
        name,
        category,
        hsnCode,
        gstRate: Number(gstRate),
        baseSellingPrice: Number(baseSellingPrice),
        unitCode: 'packet',
        packetsPerCarton: 20,
      });
      setSuccess('Product created along with its finished goods inventory ledger.');
      setShowForm(false);
      setSku('');
      setName('');
      setBaseSellingPrice('');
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
          <h1 className="text-xl font-bold text-slate-900">Products &amp; Price List</h1>
          <p className="text-sm text-slate-500">Finished snack SKUs, HSN codes, GST rates, and available stock</p>
        </div>
        {isAdmin && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold"
          >
            <Plus className="w-4 h-4" /> Add Product
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {showForm && (
        <form onSubmit={handleCreate} className="bg-white rounded-xl border border-slate-200 p-5 shadow-sm grid sm:grid-cols-3 gap-3">
          <input value={sku} onChange={(e) => setSku(e.target.value)} placeholder="SKU (e.g. MIX-200G)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Product Name" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={category} onChange={(e) => setCategory(e.target.value)} placeholder="Category" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={hsnCode} onChange={(e) => setHsnCode(e.target.value)} placeholder="HSN Code" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input type="number" step="0.01" value={gstRate} onChange={(e) => setGstRate(e.target.value)} placeholder="GST %" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input type="number" step="0.01" value={baseSellingPrice} onChange={(e) => setBaseSellingPrice(e.target.value)} placeholder="Selling Price (Ex-Tax)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <button type="submit" className="px-4 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold">Save Product</button>
        </form>
      )}

      <div className="bg-white rounded-xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">SKU</th>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">Category</th>
                <th className="px-4 py-3">HSN</th>
                <th className="px-4 py-3 text-right">GST %</th>
                <th className="px-4 py-3 text-right">Selling Price (Ex-Tax)</th>
                <th className="px-4 py-3 text-right">Pkts / Carton</th>
                <th className="px-4 py-3 text-right">Available Stock</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {products.map((p) => (
                <tr key={p.id}>
                  <td className="px-4 py-3 font-mono">{p.sku}</td>
                  <td className="px-4 py-3 font-semibold text-slate-900">{p.name}</td>
                  <td className="px-4 py-3">{p.category}</td>
                  <td className="px-4 py-3 font-mono">{p.hsnCode}</td>
                  <td className="px-4 py-3 text-right">{p.gstRate}%</td>
                  <td className="px-4 py-3 text-right font-semibold">{formatInr(p.baseSellingPrice)}/{p.unitCode}</td>
                  <td className="px-4 py-3 text-right">{p.packetsPerCarton}</td>
                  <td className="px-4 py-3 text-right font-bold text-emerald-700">{formatQty(p.availableStock)} {p.unitCode}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
