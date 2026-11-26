import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Eye, Plus, Power, Search } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Product, ProductType, UnitOfMeasure } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function ProductsPage() {
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');
  const [products, setProducts] = useState<Product[]>([]);
  const [categories, setCategories] = useState<string[]>([]);
  const [units, setUnits] = useState<UnitOfMeasure[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [search, setSearch] = useState('');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [typeFilter, setTypeFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [confirmTarget, setConfirmTarget] = useState<Product | null>(null);

  const [showForm, setShowForm] = useState(false);
  const [sku, setSku] = useState('');
  const [name, setName] = useState('');
  const [category, setCategory] = useState('Traditional Snacks');
  const [productType, setProductType] = useState<ProductType>('FINISHED_GOOD');
  const [description, setDescription] = useState('');
  const [hsnCode, setHsnCode] = useState('19059090');
  const [gstRate, setGstRate] = useState('5.00');
  const [baseSellingPrice, setBaseSellingPrice] = useState('');
  const [unitCode, setUnitCode] = useState('packet');
  const [packWeightGrams, setPackWeightGrams] = useState('200');
  const [packetsPerCarton, setPacketsPerCarton] = useState('20');
  const [reorderLevel, setReorderLevel] = useState('20');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const params: Record<string, string | boolean> = {};
      if (search.trim()) params.search = search.trim();
      if (categoryFilter) params.category = categoryFilter;
      if (typeFilter) params.productType = typeFilter;
      if (statusFilter !== '') params.active = statusFilter === 'active';

      const [prodRes, catRes, unitRes] = await Promise.all([
        api.get<ApiResponse<Product[]>>('/products', { params }),
        api.get<ApiResponse<string[]>>('/products/categories'),
        api.get<ApiResponse<UnitOfMeasure[]>>('/units'),
      ]);
      setProducts(prodRes.data.data);
      setCategories(catRes.data.data);
      setUnits(unitRes.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [categoryFilter, typeFilter, statusFilter]);

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    try {
      await api.post('/products', {
        sku,
        name,
        category,
        productType,
        description: description || null,
        hsnCode,
        gstRate: Number(gstRate),
        baseSellingPrice: Number(baseSellingPrice || 0),
        unitCode,
        packWeightGrams: productType === 'FINISHED_GOOD' ? Number(packWeightGrams || 200) : null,
        packetsPerCarton: Number(packetsPerCarton || 20),
        reorderLevel: Number(reorderLevel || 20),
      });
      setSuccess('Product created along with its linked inventory record.');
      setShowForm(false);
      setSku('');
      setName('');
      setDescription('');
      setBaseSellingPrice('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleToggleStatus = async (p: Product) => {
    setError(null);
    setSuccess(null);
    try {
      await api.patch(`/products/${p.id}/status`, null, { params: { active: !p.active } });
      setSuccess(`Product ${p.name} ${p.active ? 'deactivated' : 'activated'}.`);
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
          <h1 className="text-xl font-bold text-slate-900">Products, Pack Sizes &amp; Pricing</h1>
          <p className="text-sm text-slate-500">
            Finished goods, raw/packaging classifications, isolated pack-size stock, HSN codes, GST rates, and units
          </p>
        </div>
        {isAdmin && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold shadow-sm"
          >
            <Plus className="w-4 h-4" /> Add Product
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {confirmTarget && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-amber-900">
            Confirm {confirmTarget.active ? 'deactivation' : 'activation'} of product{' '}
            <strong>{confirmTarget.name}</strong> ({confirmTarget.sku})?{' '}
            {confirmTarget.active && 'Historical orders and invoices will remain preserved.'}
          </div>
          <div className="flex gap-2">
            <button onClick={() => setConfirmTarget(null)} className="px-3 py-1.5 bg-white border border-slate-300 rounded-md text-xs">Cancel</button>
            <button onClick={() => handleToggleStatus(confirmTarget)} className="px-3 py-1.5 bg-blue-600 text-white rounded-md text-xs font-semibold">Confirm</button>
          </div>
        </div>
      )}

      {showForm && isAdmin && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <h2 className="text-sm font-semibold text-slate-900">New Product Record</h2>
          <div className="grid sm:grid-cols-3 gap-3">
            <input value={sku} onChange={(e) => setSku(e.target.value)} placeholder="SKU (e.g. MIX-200G) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Product Name *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={productType} onChange={(e) => setProductType(e.target.value as ProductType)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="FINISHED_GOOD">FINISHED_GOOD</option>
              <option value="RAW_MATERIAL">RAW_MATERIAL</option>
              <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
            </select>
            <input
              list="product-categories"
              value={category}
              onChange={(e) => setCategory(e.target.value)}
              placeholder="Category *"
              required
              className="px-3 py-2 border border-slate-300 rounded-lg text-sm"
            />
            <datalist id="product-categories">
              {categories.map((cat) => (
                <option key={cat} value={cat} />
              ))}
            </datalist>
            <select value={unitCode} onChange={(e) => setUnitCode(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              {units.map((u) => (
                <option key={u.code} value={u.code}>
                  {u.code} — {u.name} ({u.category})
                </option>
              ))}
            </select>
            <input value={hsnCode} onChange={(e) => setHsnCode(e.target.value)} placeholder="HSN Code (4-8 digits) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input type="number" min="0" max="100" step="0.01" value={gstRate} onChange={(e) => setGstRate(e.target.value)} placeholder="GST Rate (%) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="0" step="0.01" value={baseSellingPrice} onChange={(e) => setBaseSellingPrice(e.target.value)} placeholder="Base Price (INR) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="0" step="0.01" value={reorderLevel} onChange={(e) => setReorderLevel(e.target.value)} placeholder="Min Stock / Reorder Level" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            {productType === 'FINISHED_GOOD' && (
              <>
                <input type="number" min="1" step="0.001" value={packWeightGrams} onChange={(e) => setPackWeightGrams(e.target.value)} placeholder="Default Pack Weight (g)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
                <input type="number" min="1" value={packetsPerCarton} onChange={(e) => setPacketsPerCarton(e.target.value)} placeholder="Packets per Carton" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
              </>
            )}
            <input value={description} onChange={(e) => setDescription(e.target.value)} placeholder="Description (optional)" className="sm:col-span-2 px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          </div>
          <div className="flex gap-2">
            <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">Save Product</button>
            <button type="button" onClick={() => setShowForm(false)} className="px-4 py-2 bg-slate-100 text-slate-700 rounded-lg text-xs">Cancel</button>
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
            placeholder="Search by SKU, product name, or HSN code..."
            className="w-full pl-9 pr-3 py-1.5 border border-slate-300 rounded-md text-xs"
          />
        </div>
        <select value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)} className="px-3 py-1.5 border border-slate-300 rounded-md text-xs bg-white">
          <option value="">All Types</option>
          <option value="FINISHED_GOOD">FINISHED_GOOD</option>
          <option value="RAW_MATERIAL">RAW_MATERIAL</option>
          <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
        </select>
        <select value={categoryFilter} onChange={(e) => setCategoryFilter(e.target.value)} className="px-3 py-1.5 border border-slate-300 rounded-md text-xs bg-white">
          <option value="">All Categories</option>
          {categories.map((cat) => (
            <option key={cat} value={cat}>{cat}</option>
          ))}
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
                  <th className="px-4 py-3">SKU</th>
                  <th className="px-4 py-3">Product</th>
                  <th className="px-4 py-3">Type / Category</th>
                  <th className="px-4 py-3">HSN</th>
                  <th className="px-4 py-3 text-right">GST</th>
                  <th className="px-4 py-3 text-right">Base Price</th>
                  <th className="px-4 py-3">Pack Sizes &amp; Stock</th>
                  <th className="px-4 py-3">Status</th>
                  <th className="px-4 py-3 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {products.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="px-4 py-8 text-center text-slate-500">No matching products found.</td>
                  </tr>
                ) : (
                  products.map((p) => (
                    <tr key={p.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 font-mono text-slate-700">{p.sku}</td>
                      <td className="px-4 py-3 font-semibold text-slate-900">
                        <Link to={`/products/${p.id}`} className="text-blue-700 hover:underline">{p.name}</Link>
                      </td>
                      <td className="px-4 py-3">
                        <div className="font-medium text-slate-800">{p.productType}</div>
                        <div className="text-[11px] text-slate-500">{p.category}</div>
                      </td>
                      <td className="px-4 py-3 font-mono">{p.hsnCode}</td>
                      <td className="px-4 py-3 text-right">{p.gstRate}%</td>
                      <td className="px-4 py-3 text-right font-semibold">{formatInr(p.baseSellingPrice)} / {p.unitCode}</td>
                      <td className="px-4 py-3">
                        {p.packSizes && p.packSizes.length > 0 ? (
                          <div className="space-y-0.5">
                            {p.packSizes.map((ps) => (
                              <div key={ps.id} className="flex items-center gap-2 text-[11px]">
                                <span className="font-semibold text-slate-800">{ps.packLabel}</span>
                                <span className="text-slate-500">{formatInr(ps.sellingPrice)}</span>
                                <span className="text-blue-700 font-medium">{formatQty(ps.availableStock)} {ps.unitCode}</span>
                              </div>
                            ))}
                          </div>
                        ) : (
                          <span>{formatQty(p.availableStock)} {p.unitCode}</span>
                        )}
                      </td>
                      <td className="px-4 py-3"><StatusBadge status={p.active ? 'ACTIVE' : 'INACTIVE'} /></td>
                      <td className="px-4 py-3 text-right space-x-2">
                        <Link
                          to={`/products/${p.id}`}
                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded text-[11px] font-medium"
                        >
                          <Eye className="w-3 h-3" /> Details &amp; Pricing
                        </Link>
                        {isAdmin && (
                          <button
                            onClick={() => setConfirmTarget(p)}
                            className="inline-flex items-center gap-1 px-2.5 py-1 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 rounded text-[11px] font-medium"
                          >
                            <Power className="w-3 h-3" /> {p.active ? 'Deactivate' : 'Activate'}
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
