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
  const [packWeightGrams, setPackWeightGrams] = useState('200');

  // Add Pack Size modal/inline state
  const [packTargetId, setPackTargetId] = useState<number | null>(null);
  const [packLabel, setPackLabel] = useState('500 g');
  const [packGrams, setPackGrams] = useState('500');
  const [packCartons, setPackCartons] = useState('10');
  const [packPrice, setPackPrice] = useState('120');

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
        packWeightGrams: Number(packWeightGrams || 200),
        packetsPerCarton: 20,
      });
      setSuccess('Product created along with its default pack size and finished goods inventory ledger.');
      setShowForm(false);
      setSku('');
      setName('');
      setBaseSellingPrice('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleAddPackSize = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!packTargetId) return;
    setError(null);
    try {
      await api.post(`/products/${packTargetId}/pack-sizes`, {
        packLabel,
        netWeightGrams: Number(packGrams),
        packetsPerCarton: Number(packCartons),
        sellingPrice: Number(packPrice),
      });
      setSuccess(`Pack size "${packLabel}" added with its own finished-goods inventory ledger.`);
      setPackTargetId(null);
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
          <h1 className="text-xl font-bold text-slate-900">Products, Pack Sizes &amp; Price List</h1>
          <p className="text-sm text-slate-500">Finished snack SKUs, pack-size variants with isolated stock, HSN codes, and GST rates</p>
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
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm grid sm:grid-cols-3 gap-3">
          <input value={sku} onChange={(e) => setSku(e.target.value)} placeholder="SKU (e.g. MIX-200G)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Product Name" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={category} onChange={(e) => setCategory(e.target.value)} placeholder="Category" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input value={hsnCode} onChange={(e) => setHsnCode(e.target.value)} placeholder="HSN Code" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input type="number" step="0.01" value={gstRate} onChange={(e) => setGstRate(e.target.value)} placeholder="GST %" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input type="number" step="0.01" value={baseSellingPrice} onChange={(e) => setBaseSellingPrice(e.target.value)} placeholder="Selling Price (Ex-Tax)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <input type="number" step="1" value={packWeightGrams} onChange={(e) => setPackWeightGrams(e.target.value)} placeholder="Default Weight (g)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          <button type="submit" className="px-4 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold">Save Product</button>
        </form>
      )}

      {packTargetId && (
        <form onSubmit={handleAddPackSize} className="bg-blue-50/60 rounded-lg border border-blue-200 p-4 space-y-3">
          <div className="text-xs font-bold text-blue-900 uppercase">
            Add New Pack Size for {products.find((p) => p.id === packTargetId)?.name}
          </div>
          <div className="grid sm:grid-cols-5 gap-2">
            <input value={packLabel} onChange={(e) => setPackLabel(e.target.value)} placeholder="Label (e.g. 500 g)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white" />
            <input type="number" step="0.1" value={packGrams} onChange={(e) => setPackGrams(e.target.value)} placeholder="Weight (g)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white" />
            <input type="number" step="1" value={packCartons} onChange={(e) => setPackCartons(e.target.value)} placeholder="Pkts/Carton" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white" />
            <input type="number" step="0.01" value={packPrice} onChange={(e) => setPackPrice(e.target.value)} placeholder="Selling Price (â‚¹)" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white" />
            <div className="flex gap-2">
              <button type="submit" className="flex-1 px-3 py-2 bg-blue-600 text-white rounded-lg text-xs font-semibold">Save Pack</button>
              <button type="button" onClick={() => setPackTargetId(null)} className="px-3 py-2 border border-slate-300 bg-white rounded-lg text-xs">Cancel</button>
            </div>
          </div>
        </form>
      )}

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">SKU</th>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">HSN / GST</th>
                <th className="px-4 py-3">Pack Sizes &amp; Stock</th>
                <th className="px-4 py-3 text-right">Total Stock</th>
                {isAdmin && <th className="px-4 py-3">Action</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {products.map((p) => (
                <tr key={p.id}>
                  <td className="px-4 py-3 font-mono">{p.sku}</td>
                  <td className="px-4 py-3 font-semibold text-slate-900">
                    {p.name}
                    <div className="text-[11px] text-slate-500 font-normal">{p.category}</div>
                  </td>
                  <td className="px-4 py-3 font-mono">{p.hsnCode} ({p.gstRate}%)</td>
                  <td className="px-4 py-3">
                    {p.packSizes && p.packSizes.length > 0 ? (
                      <div className="space-y-1">
                        {p.packSizes.map((ps) => (
                          <div key={ps.id} className="inline-flex items-center gap-2 mr-2 px-2 py-0.5 rounded bg-slate-100 text-slate-700">
                            <span className="font-semibold">{ps.packLabel}</span>
                            <span>{formatInr(ps.sellingPrice)}</span>
                            <span className="text-emerald-700 font-bold">{formatQty(ps.availableStock)} pkts</span>
                          </div>
                        ))}
                      </div>
                    ) : (
                      <span>{formatInr(p.baseSellingPrice)}/{p.unitCode}</span>
                    )}
                  </td>
                  <td className="px-4 py-3 text-right font-bold text-emerald-700">{formatQty(p.availableStock)} {p.unitCode}</td>
                  {isAdmin && (
                    <td className="px-4 py-3">
                      <button
                        onClick={() => setPackTargetId(p.id)}
                        className="px-2.5 py-1 border border-slate-300 rounded text-xs font-medium hover:bg-slate-50"
                      >
                        + Pack Size
                      </button>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
