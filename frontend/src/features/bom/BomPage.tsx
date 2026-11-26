import React, { useEffect, useState } from 'react';
import { Plus, Trash2 } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Bom, Product, StockSummary } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function BomPage() {
  const { hasRole } = useAuth();
  const canEdit = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');

  const [boms, setBoms] = useState<Bom[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [materials, setMaterials] = useState<StockSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [showForm, setShowForm] = useState(false);
  const [productId, setProductId] = useState<number>(0);
  const [batchSize, setBatchSize] = useState('1');
  const [expectedOutputQty, setExpectedOutputQty] = useState('200');
  const [notes, setNotes] = useState('');
  const [bomItems, setBomItems] = useState<{ inventoryItemId: number; standardQty: number; unitCode: string }[]>([]);

  const load = async () => {
    setLoading(true);
    try {
      const [bomRes, prodRes, stockRes] = await Promise.all([
        api.get<ApiResponse<Bom[]>>('/boms'),
        api.get<ApiResponse<Product[]>>('/products'),
        api.get<ApiResponse<StockSummary[]>>('/inventory/summary'),
      ]);
      setBoms(bomRes.data.data);
      setProducts(prodRes.data.data);
      const rawPkg = stockRes.data.data.filter(
        (s) => s.itemType === 'RAW_MATERIAL' || s.itemType === 'PACKAGING_MATERIAL'
      );
      setMaterials(rawPkg);
      if (prodRes.data.data.length > 0 && productId === 0) setProductId(prodRes.data.data[0].id);
      if (rawPkg.length > 0 && bomItems.length === 0) {
        setBomItems([{ inventoryItemId: rawPkg[0].inventoryItemId, standardQty: 1, unitCode: rawPkg[0].unitCode }]);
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

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSuccess(null);
    try {
      await api.post('/boms', {
        productId,
        batchSize: Number(batchSize),
        expectedOutputQty: Number(expectedOutputQty),
        deactivatePrevious: true,
        notes,
        items: bomItems.map((i) => ({
          inventoryItemId: i.inventoryItemId,
          standardQty: Number(i.standardQty),
          unitCode: i.unitCode,
        })),
      });
      setSuccess('New BOM version created.');
      setShowForm(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Bill of Materials (BOM)</h1>
          <p className="text-sm text-slate-500">Versioned recipes linking finished products to raw materials and packaging</p>
        </div>
        {canEdit && (
          <button
            onClick={() => setShowForm((s) => !s)}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold rounded-lg"
          >
            <Plus className="w-4 h-4" /> New BOM Version
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {showForm && (
        <form onSubmit={handleCreate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <div className="grid sm:grid-cols-4 gap-3">
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Finished Product</label>
              <select
                value={productId}
                onChange={(e) => setProductId(Number(e.target.value))}
                className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
              >
                {products.map((p) => (
                  <option key={p.id} value={p.id}>{p.name}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Batch Size</label>
              <input type="number" step="0.01" value={batchSize} onChange={(e) => setBatchSize(e.target.value)} className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Expected Output (packets)</label>
              <input type="number" step="1" value={expectedOutputQty} onChange={(e) => setExpectedOutputQty(e.target.value)} className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            </div>
            <div>
              <label className="block text-xs font-semibold text-slate-600 mb-1">Notes</label>
              <input value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Recipe notes" className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex justify-between items-center">
              <span className="text-xs font-semibold uppercase text-slate-600">Recipe Ingredients &amp; Packaging</span>
              <button
                type="button"
                onClick={() => {
                  const first = materials[0];
                  if (first) setBomItems([...bomItems, { inventoryItemId: first.inventoryItemId, standardQty: 1, unitCode: first.unitCode }]);
                }}
                className="text-xs font-semibold text-blue-600"
              >
                + Add Ingredient
              </button>
            </div>
            {bomItems.map((bi, idx) => (
              <div key={idx} className="grid grid-cols-12 gap-2 items-center">
                <select
                  value={bi.inventoryItemId}
                  onChange={(e) => {
                    const id = Number(e.target.value);
                    const mat = materials.find((m) => m.inventoryItemId === id);
                    const next = [...bomItems];
                    next[idx].inventoryItemId = id;
                    if (mat) next[idx].unitCode = mat.unitCode;
                    setBomItems(next);
                  }}
                  className="col-span-6 px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
                >
                  {materials.map((m) => (
                    <option key={m.inventoryItemId} value={m.inventoryItemId}>
                      {m.name} ({m.itemType})
                    </option>
                  ))}
                </select>
                <input
                  type="number"
                  step="0.001"
                  value={bi.standardQty}
                  onChange={(e) => {
                    const next = [...bomItems];
                    next[idx].standardQty = Number(e.target.value);
                    setBomItems(next);
                  }}
                  className="col-span-3 px-3 py-2 border border-slate-300 rounded-lg text-sm"
                />
                <input
                  value={bi.unitCode}
                  onChange={(e) => {
                    const next = [...bomItems];
                    next[idx].unitCode = e.target.value;
                    setBomItems(next);
                  }}
                  className="col-span-2 px-3 py-2 border border-slate-300 rounded-lg text-sm"
                />
                <button
                  type="button"
                  onClick={() => setBomItems(bomItems.filter((_, i) => i !== idx))}
                  className="col-span-1 text-rose-600 p-2"
                >
                  <Trash2 className="w-4 h-4" />
                </button>
              </div>
            ))}
          </div>

          <button type="submit" className="px-4 py-2 bg-blue-600 text-white text-xs font-semibold rounded-lg">
            Save BOM Version
          </button>
        </form>
      )}

      <div className="space-y-4">
        {boms.map((bom) => (
          <div key={bom.id} className="bg-white rounded-lg border border-slate-200 shadow-sm p-5 space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2.5">
                <span className="font-bold text-slate-900">{bom.productName}</span>
                <span className="px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-mono text-xs">v{bom.versionNumber}</span>
                <StatusBadge status={bom.active ? 'POSTED' : 'DRAFT'} />
              </div>
              <div className="text-xs text-slate-600">
                Batch Size: <strong>{formatQty(bom.batchSize)}</strong> â†’ Expected Output: <strong>{formatQty(bom.expectedOutputQty)} {bom.outputUnitCode}</strong>
              </div>
            </div>
            <div className="overflow-x-auto border border-slate-100 rounded-lg">
              <table className="w-full text-xs text-left">
                <thead className="bg-slate-50 text-slate-500 uppercase">
                  <tr>
                    <th className="px-3 py-2">Code</th>
                    <th className="px-3 py-2">Ingredient / Packaging</th>
                    <th className="px-3 py-2">Category</th>
                    <th className="px-3 py-2 text-right">Standard Qty / Batch</th>
                    <th className="px-3 py-2">Unit</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {bom.items.map((item) => (
                    <tr key={item.id}>
                      <td className="px-3 py-2 font-mono">{item.itemCode}</td>
                      <td className="px-3 py-2 font-medium text-slate-900">{item.itemName}</td>
                      <td className="px-3 py-2">{item.itemRole}</td>
                      <td className="px-3 py-2 text-right font-semibold">{formatQty(item.standardQty)}</td>
                      <td className="px-3 py-2">{item.unitCode}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
