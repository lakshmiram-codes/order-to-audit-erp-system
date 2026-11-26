import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Edit3, Plus, Power } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Product, ProductPackSize, ProductPrice, ProductType, UnitOfMeasure } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function ProductDetailsPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [product, setProduct] = useState<Product | null>(null);
  const [packSizes, setPackSizes] = useState<ProductPackSize[]>([]);
  const [prices, setPrices] = useState<ProductPrice[]>([]);
  const [units, setUnits] = useState<UnitOfMeasure[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [editing, setEditing] = useState(false);
  const [confirmToggle, setConfirmToggle] = useState(false);

  // Edit product fields
  const [name, setName] = useState('');
  const [category, setCategory] = useState('');
  const [productType, setProductType] = useState<ProductType>('FINISHED_GOOD');
  const [description, setDescription] = useState('');
  const [hsnCode, setHsnCode] = useState('');
  const [gstRate, setGstRate] = useState('5.00');
  const [baseSellingPrice, setBaseSellingPrice] = useState('0');
  const [packWeightGrams, setPackWeightGrams] = useState('200');
  const [packetsPerCarton, setPacketsPerCarton] = useState('20');
  const [reorderLevel, setReorderLevel] = useState('20');

  // Add pack size fields
  const [packLabel, setPackLabel] = useState('');
  const [netWeightGrams, setNetWeightGrams] = useState('');
  const [packCartons, setPackCartons] = useState('10');
  const [packPrice, setPackPrice] = useState('');
  const [packUnitCode, setPackUnitCode] = useState('packet');

  // Add price list fields
  const [pricePackSizeId, setPricePackSizeId] = useState('');
  const [priceListName, setPriceListName] = useState('STANDARD');
  const [unitPrice, setUnitPrice] = useState('');
  const [effectiveFrom, setEffectiveFrom] = useState(() => new Date().toISOString().slice(0, 10));
  const [effectiveTo, setEffectiveTo] = useState('');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const [prodRes, psRes, priceRes, unitRes] = await Promise.all([
        api.get<ApiResponse<Product>>(`/products/${id}`),
        api.get<ApiResponse<ProductPackSize[]>>(`/products/${id}/pack-sizes`, { params: { includeInactive: true } }),
        api.get<ApiResponse<ProductPrice[]>>(`/products/${id}/prices`),
        api.get<ApiResponse<UnitOfMeasure[]>>('/units'),
      ]);
      const p = prodRes.data.data;
      setProduct(p);
      setPackSizes(psRes.data.data);
      setPrices(priceRes.data.data);
      setUnits(unitRes.data.data);

      setName(p.name);
      setCategory(p.category);
      setProductType(p.productType);
      setDescription(p.description || '');
      setHsnCode(p.hsnCode);
      setGstRate(String(p.gstRate));
      setBaseSellingPrice(String(p.baseSellingPrice));
      setPackWeightGrams(String(p.packWeightGrams ?? ''));
      setPacketsPerCarton(String(p.packetsPerCarton));
      setReorderLevel(String(p.reorderLevel ?? 20));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [id]);

  const handleUpdateProduct = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!product) return;
    setError(null);
    setSuccess(null);
    try {
      await api.put(`/products/${product.id}`, {
        name,
        category,
        productType,
        description: description || null,
        hsnCode,
        gstRate: Number(gstRate),
        baseSellingPrice: Number(baseSellingPrice),
        packWeightGrams: packWeightGrams ? Number(packWeightGrams) : null,
        packetsPerCarton: Number(packetsPerCarton || 20),
        reorderLevel: Number(reorderLevel || 0),
        active: product.active,
      });
      setSuccess('Product updated successfully.');
      setEditing(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleToggleProductStatus = async () => {
    if (!product) return;
    setError(null);
    try {
      await api.patch(`/products/${product.id}/status`, null, { params: { active: !product.active } });
      setSuccess(`Product ${product.active ? 'deactivated' : 'activated'}.`);
      setConfirmToggle(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
      setConfirmToggle(false);
    }
  };

  const handleAddPackSize = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!product) return;
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/products/${product.id}/pack-sizes`, {
        packLabel,
        netWeightGrams: Number(netWeightGrams),
        unitCode: packUnitCode,
        packetsPerCarton: Number(packCartons || 20),
        sellingPrice: Number(packPrice),
      });
      setSuccess(`Pack size "${packLabel}" added with isolated finished-goods stock.`);
      setPackLabel('');
      setNetWeightGrams('');
      setPackPrice('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleTogglePackSize = async (psId: number, active: boolean) => {
    if (!product) return;
    setError(null);
    try {
      await api.patch(`/products/${product.id}/pack-sizes/${psId}/status`, null, { params: { active: !active } });
      setSuccess(`Pack size ${active ? 'deactivated' : 'activated'}.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleAddPrice = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!product) return;
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/products/${product.id}/prices`, {
        packSizeId: pricePackSizeId ? Number(pricePackSizeId) : null,
        priceListName,
        unitPrice: Number(unitPrice),
        effectiveFrom,
        effectiveTo: effectiveTo || null,
      });
      setSuccess('Product price entry added.');
      setUnitPrice('');
      setEffectiveTo('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleTogglePrice = async (priceId: number, active: boolean) => {
    setError(null);
    try {
      await api.patch(`/products/prices/${priceId}/status`, null, { params: { active: !active } });
      setSuccess(`Product price ${active ? 'deactivated' : 'activated'}.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;
  if (!product) {
    return (
      <div className="space-y-4">
        <Link to="/products" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-700 hover:underline">
          <ArrowLeft className="w-3.5 h-3.5" /> Back to Products
        </Link>
        {error && <AlertBanner type="error" message={error} />}
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <Link to="/products" className="inline-flex items-center gap-1 text-xs font-medium text-blue-700 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Products
          </Link>
          <div className="flex items-center gap-2.5">
            <h1 className="text-xl font-bold text-slate-900">{product.name}</h1>
            <span className="font-mono text-xs px-2 py-0.5 bg-slate-100 rounded border border-slate-200">{product.sku}</span>
            <StatusBadge status={product.active ? 'ACTIVE' : 'INACTIVE'} />
          </div>
        </div>
        {isAdmin && (
          <div className="flex items-center gap-2">
            <button
              onClick={() => setEditing((v) => !v)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 rounded-lg text-xs font-semibold"
            >
              <Edit3 className="w-3.5 h-3.5" /> {editing ? 'Cancel Edit' : 'Edit Product'}
            </button>
            <button
              onClick={() => setConfirmToggle(true)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold"
            >
              <Power className="w-3.5 h-3.5" /> {product.active ? 'Deactivate' : 'Activate'}
            </button>
          </div>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {confirmToggle && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-amber-900">
            Confirm {product.active ? 'deactivation' : 'activation'} of <strong>{product.name}</strong>?
          </div>
          <div className="flex gap-2">
            <button onClick={() => setConfirmToggle(false)} className="px-3 py-1.5 bg-white border border-slate-300 rounded-md text-xs">Cancel</button>
            <button onClick={handleToggleProductStatus} className="px-3 py-1.5 bg-blue-600 text-white rounded-md text-xs font-semibold">Confirm</button>
          </div>
        </div>
      )}

      {editing && isAdmin ? (
        <form onSubmit={handleUpdateProduct} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <h2 className="text-sm font-semibold text-slate-900">Edit Product Attributes</h2>
          <div className="grid sm:grid-cols-3 gap-3">
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Name *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={category} onChange={(e) => setCategory(e.target.value)} placeholder="Category *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={productType} onChange={(e) => setProductType(e.target.value as ProductType)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="FINISHED_GOOD">FINISHED_GOOD</option>
              <option value="RAW_MATERIAL">RAW_MATERIAL</option>
              <option value="PACKAGING_MATERIAL">PACKAGING_MATERIAL</option>
            </select>
            <input value={hsnCode} onChange={(e) => setHsnCode(e.target.value)} placeholder="HSN Code *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input type="number" min="0" max="100" step="0.01" value={gstRate} onChange={(e) => setGstRate(e.target.value)} placeholder="GST Rate (%) *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="0" step="0.01" value={baseSellingPrice} onChange={(e) => setBaseSellingPrice(e.target.value)} placeholder="Base Price *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="0" step="0.01" value={reorderLevel} onChange={(e) => setReorderLevel(e.target.value)} placeholder="Min Stock / Reorder Level" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="1" step="0.001" value={packWeightGrams} onChange={(e) => setPackWeightGrams(e.target.value)} placeholder="Pack Weight (g)" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="1" value={packetsPerCarton} onChange={(e) => setPacketsPerCarton(e.target.value)} placeholder="Packets / Carton" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={description} onChange={(e) => setDescription(e.target.value)} placeholder="Description" className="sm:col-span-3 px-3 py-2 border border-slate-300 rounded-lg text-sm" />
          </div>
          <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">Save Changes</button>
        </form>
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm grid sm:grid-cols-4 gap-4 text-xs">
          <div><span className="text-slate-500 block">Product Type</span><span className="font-semibold text-slate-900">{product.productType}</span></div>
          <div><span className="text-slate-500 block">Category</span><span className="font-medium">{product.category}</span></div>
          <div><span className="text-slate-500 block">Base Unit</span><span className="font-mono font-medium">{product.unitCode}</span></div>
          <div><span className="text-slate-500 block">HSN &amp; GST</span><span className="font-mono font-medium">{product.hsnCode} ({product.gstRate}%)</span></div>
          <div><span className="text-slate-500 block">Default Selling Price</span><span className="font-semibold text-slate-900">{formatInr(product.baseSellingPrice)}</span></div>
          <div><span className="text-slate-500 block">Min Stock Level</span><span className="font-medium">{formatQty(product.reorderLevel)}</span></div>
          <div><span className="text-slate-500 block">Total Available Stock</span><span className="font-semibold text-blue-700">{formatQty(product.availableStock)} {product.unitCode}</span></div>
          <div><span className="text-slate-500 block">Packets / Carton</span><span className="font-medium">{product.packetsPerCarton}</span></div>
          {product.description && (
            <div className="sm:col-span-4"><span className="text-slate-500 block">Description</span><span className="text-slate-700">{product.description}</span></div>
          )}
        </div>
      )}

      {/* Pack Size Management Interface */}
      {product.productType === 'FINISHED_GOOD' && (
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <div>
            <h2 className="text-sm font-semibold text-slate-900">Product Pack Sizes (Isolated Inventory per SKU Size)</h2>
            <p className="text-xs text-slate-500">Each pack size maintains its own dedicated finished-goods stock balance and carton ratio.</p>
          </div>

          {isAdmin && (
            <form onSubmit={handleAddPackSize} className="bg-slate-50 border border-slate-200 rounded-lg p-3.5 grid sm:grid-cols-6 gap-2.5 items-end">
              <input value={packLabel} onChange={(e) => setPackLabel(e.target.value)} placeholder="Pack Label (e.g. 500 g) *" required className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
              <input type="number" min="0.01" step="0.001" value={netWeightGrams} onChange={(e) => setNetWeightGrams(e.target.value)} placeholder="Net Weight (g) *" required className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
              <select value={packUnitCode} onChange={(e) => setPackUnitCode(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-md text-xs bg-white">
                {units.map((u) => (
                  <option key={u.code} value={u.code}>{u.code}</option>
                ))}
              </select>
              <input type="number" min="1" value={packCartons} onChange={(e) => setPackCartons(e.target.value)} placeholder="Pkts / Carton *" required className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
              <input type="number" min="0" step="0.01" value={packPrice} onChange={(e) => setPackPrice(e.target.value)} placeholder="Selling Price *" required className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
              <button type="submit" className="inline-flex items-center justify-center gap-1 px-3 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-md text-xs font-semibold">
                <Plus className="w-3.5 h-3.5" /> Add Pack Size
              </button>
            </form>
          )}

          <div className="overflow-x-auto border border-slate-200 rounded-lg">
            <table className="w-full text-xs text-left">
              <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
                <tr>
                  <th className="px-3 py-2.5">Pack Label</th>
                  <th className="px-3 py-2.5 text-right">Net Weight (g)</th>
                  <th className="px-3 py-2.5">Unit</th>
                  <th className="px-3 py-2.5 text-right">Pkts / Carton</th>
                  <th className="px-3 py-2.5 text-right">Selling Price</th>
                  <th className="px-3 py-2.5 text-right">Stock On Hand</th>
                  <th className="px-3 py-2.5">Status</th>
                  {isAdmin && <th className="px-3 py-2.5 text-right">Action</th>}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {packSizes.length === 0 ? (
                  <tr>
                    <td colSpan={isAdmin ? 8 : 7} className="px-3 py-4 text-center text-slate-500">No pack sizes defined.</td>
                  </tr>
                ) : (
                  packSizes.map((ps) => (
                    <tr key={ps.id}>
                      <td className="px-3 py-2.5 font-semibold text-slate-900">{ps.packLabel}</td>
                      <td className="px-3 py-2.5 text-right">{ps.netWeightGrams}</td>
                      <td className="px-3 py-2.5 font-mono">{ps.unitCode}</td>
                      <td className="px-3 py-2.5 text-right">{ps.packetsPerCarton}</td>
                      <td className="px-3 py-2.5 text-right font-semibold">{formatInr(ps.sellingPrice)}</td>
                      <td className="px-3 py-2.5 text-right font-medium text-blue-700">{formatQty(ps.availableStock)}</td>
                      <td className="px-3 py-2.5"><StatusBadge status={ps.active ? 'ACTIVE' : 'INACTIVE'} /></td>
                      {isAdmin && (
                        <td className="px-3 py-2.5 text-right">
                          <button
                            onClick={() => handleTogglePackSize(ps.id, ps.active)}
                            className="px-2.5 py-1 bg-white border border-slate-300 hover:bg-slate-50 rounded text-[11px]"
                          >
                            {ps.active ? 'Deactivate' : 'Activate'}
                          </button>
                        </td>
                      )}
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Product Pricing Management Interface */}
      <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
        <div>
          <h2 className="text-sm font-semibold text-slate-900">Product Price Lists (Effective Date Schedules)</h2>
          <p className="text-xs text-slate-500">Standard and pack-specific price schedules applied when no active customer override exists.</p>
        </div>

        {isAdmin && (
          <form onSubmit={handleAddPrice} className="bg-slate-50 border border-slate-200 rounded-lg p-3.5 grid sm:grid-cols-6 gap-2.5 items-end">
            <input value={priceListName} onChange={(e) => setPriceListName(e.target.value)} placeholder="Price List (e.g. STANDARD) *" required className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
            <select value={pricePackSizeId} onChange={(e) => setPricePackSizeId(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-md text-xs bg-white">
              <option value="">All / Base Product</option>
              {packSizes.map((ps) => (
                <option key={ps.id} value={ps.id}>{ps.packLabel}</option>
              ))}
            </select>
            <input type="number" min="0" step="0.01" value={unitPrice} onChange={(e) => setUnitPrice(e.target.value)} placeholder="Unit Price *" required className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
            <input type="date" required value={effectiveFrom} onChange={(e) => setEffectiveFrom(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
            <input type="date" value={effectiveTo} onChange={(e) => setEffectiveTo(e.target.value)} title="Effective To (Optional)" className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
            <button type="submit" className="inline-flex items-center justify-center gap-1 px-3 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-md text-xs font-semibold">
              <Plus className="w-3.5 h-3.5" /> Add Price
            </button>
          </form>
        )}

        <div className="overflow-x-auto border border-slate-200 rounded-lg">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-3 py-2.5">Price List</th>
                <th className="px-3 py-2.5">Pack Size</th>
                <th className="px-3 py-2.5 text-right">Unit Price</th>
                <th className="px-3 py-2.5">Effective From</th>
                <th className="px-3 py-2.5">Effective To</th>
                <th className="px-3 py-2.5">Status</th>
                {isAdmin && <th className="px-3 py-2.5 text-right">Action</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {prices.length === 0 ? (
                <tr>
                  <td colSpan={isAdmin ? 7 : 6} className="px-3 py-4 text-center text-slate-500">
                    No scheduled product price lists; base price ({formatInr(product.baseSellingPrice)}) applies.
                  </td>
                </tr>
              ) : (
                prices.map((pr) => (
                  <tr key={pr.id}>
                    <td className="px-3 py-2.5 font-mono font-medium">{pr.priceListName}</td>
                    <td className="px-3 py-2.5">{pr.packLabel || 'Base Product'}</td>
                    <td className="px-3 py-2.5 text-right font-semibold">{formatInr(pr.unitPrice)}</td>
                    <td className="px-3 py-2.5">{pr.effectiveFrom}</td>
                    <td className="px-3 py-2.5">{pr.effectiveTo || 'Open'}</td>
                    <td className="px-3 py-2.5"><StatusBadge status={pr.active ? 'ACTIVE' : 'INACTIVE'} /></td>
                    {isAdmin && (
                      <td className="px-3 py-2.5 text-right">
                        <button
                          onClick={() => handleTogglePrice(pr.id, pr.active)}
                          className="px-2.5 py-1 bg-white border border-slate-300 hover:bg-slate-50 rounded text-[11px]"
                        >
                          {pr.active ? 'Deactivate' : 'Activate'}
                        </button>
                      </td>
                    )}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* Reference Units of Measure */}
      <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm">
        <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500 mb-2">Canonical Units of Measure</h3>
        <div className="flex flex-wrap gap-2">
          {units.map((u) => (
            <span key={u.code} className="px-2.5 py-1 rounded bg-slate-50 border border-slate-200 text-[11px] text-slate-700">
              <strong className="font-mono">{u.code}</strong> ({u.name}) → {u.conversionToBase} {u.baseUnitCode}
            </span>
          ))}
        </div>
      </div>
    </div>
  );
}
