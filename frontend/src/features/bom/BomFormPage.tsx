import React, { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, Plus, Save, Trash2 } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Bom, PackagingRule, Product, StockSummary, UnitOfMeasure } from '../../types';
import { AlertBanner, LoadingSpinner } from '../../components/ui';

interface ComponentRow {
  inventoryItemId: number;
  standardQty: string;
  unitCode: string;
  packagingRule: PackagingRule;
  remarks: string;
}

function compatibleUnits(baseUnit: string): string[] {
  switch ((baseUnit || '').toLowerCase()) {
    case 'kg':
      return ['kg', 'g'];
    case 'g':
      return ['g', 'kg'];
    case 'litre':
      return ['litre', 'ml'];
    case 'ml':
      return ['ml', 'litre'];
    case 'packet':
      return ['packet', 'carton'];
    case 'carton':
      return ['carton', 'packet'];
    default:
      return [baseUnit || 'piece'];
  }
}

export default function BomFormPage() {
  const { id } = useParams();
  const isEdit = Boolean(id);
  const navigate = useNavigate();

  const [products, setProducts] = useState<Product[]>([]);
  const [materials, setMaterials] = useState<StockSummary[]>([]);
  const [units, setUnits] = useState<UnitOfMeasure[]>([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [bomCode, setBomCode] = useState('');
  const [productId, setProductId] = useState<number>(0);
  const [packSizeId, setPackSizeId] = useState<string>('');
  const [batchSize, setBatchSize] = useState('1');
  const [expectedOutputQty, setExpectedOutputQty] = useState('200');
  const [outputUnitCode, setOutputUnitCode] = useState('packet');
  const [effectiveDate, setEffectiveDate] = useState(new Date().toISOString().slice(0, 10));
  const [effectiveUntil, setEffectiveUntil] = useState('');
  const [description, setDescription] = useState('');
  const [activateImmediately, setActivateImmediately] = useState(false);
  const [rows, setRows] = useState<ComponentRow[]>([]);

  useEffect(() => {
    const load = async () => {
      setLoading(true);
      setError(null);
      try {
        const [prodRes, stockRes, unitRes] = await Promise.all([
          api.get<ApiResponse<Product[]>>('/products', { params: { activeOnly: true } }),
          api.get<ApiResponse<StockSummary[]>>('/inventory/summary'),
          api.get<ApiResponse<UnitOfMeasure[]>>('/units'),
        ]);

        const fgProducts = prodRes.data.data.filter(
          (p) => p.active && p.productType === 'FINISHED_GOOD'
        );
        const rawPkg = stockRes.data.data.filter(
          (s) => s.active && (s.itemType === 'RAW_MATERIAL' || s.itemType === 'PACKAGING_MATERIAL')
        );
        setProducts(fgProducts);
        setMaterials(rawPkg);
        setUnits(unitRes.data.data);

        if (isEdit && id) {
          const bomRes = await api.get<ApiResponse<Bom>>(`/boms/${id}`);
          const b = bomRes.data.data;
          if (b.status !== 'DRAFT') {
            setError(`Only DRAFT BOMs can be edited (current status: ${b.status}). Create a new version from details instead.`);
          }
          setBomCode(b.bomCode);
          setProductId(b.productId);
          setPackSizeId(b.packSizeId ? String(b.packSizeId) : '');
          setBatchSize(String(b.batchSize));
          setExpectedOutputQty(String(b.expectedOutputQty));
          setOutputUnitCode(b.outputUnitCode);
          setEffectiveDate(b.effectiveDate || '');
          setEffectiveUntil(b.effectiveUntil || '');
          setDescription(b.description || b.notes || '');
          setRows(
            b.items.map((item) => ({
              inventoryItemId: item.inventoryItemId,
              standardQty: String(item.standardQty),
              unitCode: item.unitCode,
              packagingRule: item.packagingRule || 'BOM_PROPORTIONAL',
              remarks: item.remarks || '',
            }))
          );
        } else {
          if (fgProducts.length > 0) {
            const firstProd = fgProducts[0];
            setProductId(firstProd.id);
            setOutputUnitCode(firstProd.unitCode || 'packet');
            const firstPack = firstProd.packSizes?.find((ps) => ps.active);
            setPackSizeId(firstPack ? String(firstPack.id) : '');
            setBomCode(`BOM-${firstProd.sku.toUpperCase()}`);
          }
          if (rawPkg.length > 0) {
            setRows([
              {
                inventoryItemId: rawPkg[0].inventoryItemId,
                standardQty: '1',
                unitCode: rawPkg[0].unitCode,
                packagingRule:
                  rawPkg[0].itemType === 'PACKAGING_MATERIAL' ? 'UNIT_PACK' : 'BOM_PROPORTIONAL',
                remarks: '',
              },
            ]);
          }
        }
      } catch (err) {
        setError(extractErrorMessage(err));
      } finally {
        setLoading(false);
      }
    };
    load();
  }, [id, isEdit]);

  const selectedProduct = products.find((p) => p.id === productId);
  const availablePackSizes = selectedProduct?.packSizes?.filter((ps) => ps.active) || [];

  const handleProductChange = (nextProdId: number) => {
    setProductId(nextProdId);
    const prod = products.find((p) => p.id === nextProdId);
    if (prod) {
      setOutputUnitCode(prod.unitCode || 'packet');
      const activePacks = prod.packSizes?.filter((ps) => ps.active) || [];
      setPackSizeId(activePacks.length > 0 ? String(activePacks[0].id) : '');
      if (!isEdit) {
        setBomCode(`BOM-${prod.sku.toUpperCase()}`);
      }
    } else {
      setPackSizeId('');
    }
  };

  const handleAddRow = () => {
    const unused = materials.find((m) => !rows.some((r) => r.inventoryItemId === m.inventoryItemId));
    const pick = unused || materials[0];
    if (!pick) return;
    setRows((prev) => [
      ...prev,
      {
        inventoryItemId: pick.inventoryItemId,
        standardQty: '1',
        unitCode: pick.unitCode,
        packagingRule: pick.itemType === 'PACKAGING_MATERIAL' ? 'UNIT_PACK' : 'BOM_PROPORTIONAL',
        remarks: '',
      },
    ]);
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);

    if (!productId) {
      setError('Please select an active FINISHED_GOOD product.');
      return;
    }
    if (Number(expectedOutputQty) <= 0 || Number(batchSize) <= 0) {
      setError('Expected output quantity and batch size must be greater than zero.');
      return;
    }
    if (rows.length === 0 && activateImmediately) {
      setError('At least one component is required before activating a BOM.');
      return;
    }

    const seen = new Set<number>();
    for (const r of rows) {
      if (seen.has(r.inventoryItemId)) {
        setError('Duplicate components are not allowed in the same BOM version.');
        return;
      }
      seen.add(r.inventoryItemId);
      if (!r.standardQty || Number(r.standardQty) <= 0) {
        setError('All component quantities must be greater than zero.');
        return;
      }
    }

    const payload = {
      bomCode: bomCode.trim() || null,
      productId,
      packSizeId: packSizeId ? Number(packSizeId) : null,
      batchSize: Number(batchSize),
      expectedOutputQty: Number(expectedOutputQty),
      outputUnitCode,
      effectiveDate: effectiveDate || null,
      effectiveUntil: effectiveUntil || null,
      description: description.trim() || null,
      notes: description.trim() || null,
      deactivatePrevious: !isEdit && activateImmediately,
      activateImmediately: !isEdit && activateImmediately,
      items: rows.map((r) => ({
        inventoryItemId: Number(r.inventoryItemId),
        standardQty: Number(r.standardQty),
        unitCode: r.unitCode,
        packagingRule: r.packagingRule,
        remarks: r.remarks.trim() || null,
      })),
    };

    setSubmitting(true);
    try {
      const res = isEdit && id
        ? await api.put<ApiResponse<Bom>>(`/boms/${id}`, payload)
        : await api.post<ApiResponse<Bom>>('/boms', payload);
      navigate(`/bom/${res.data.data.id}`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) return <LoadingSpinner label="Loading BOM editor..." />;

  return (
    <div className="space-y-5">
      <div>
        <Link to="/bom" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-600 hover:underline mb-1">
          <ArrowLeft className="w-3.5 h-3.5" /> Back to Bills of Materials
        </Link>
        <h1 className="text-xl font-bold text-slate-900">
          {isEdit ? `Edit Draft BOM (${bomCode})` : 'Create New Bill of Materials'}
        </h1>
        <p className="text-sm text-slate-500">
          Define finished product recipe, pack size, expected output, raw materials, and packaging requirements
        </p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

      <form onSubmit={handleSubmit} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-5">
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">BOM Code *</label>
            <input
              type="text"
              required
              disabled={isEdit}
              value={bomCode}
              onChange={(e) => setBomCode(e.target.value)}
              placeholder="BOM-MRK-200G"
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm disabled:bg-slate-100"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Finished Product *</label>
            <select
              value={productId}
              disabled={isEdit}
              onChange={(e) => handleProductChange(Number(e.target.value))}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white disabled:bg-slate-100"
            >
              {products.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.sku} — {p.name}
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Pack Size (Optional)</label>
            <select
              value={packSizeId}
              onChange={(e) => setPackSizeId(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
            >
              <option value="">All Pack Sizes / Shared Recipe</option>
              {availablePackSizes.map((ps) => (
                <option key={ps.id} value={ps.id}>
                  {ps.packLabel} ({ps.packetsPerCarton} pkts/carton)
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Expected Output Qty *</label>
            <input
              type="number"
              step="0.0001"
              min="0.0001"
              required
              value={expectedOutputQty}
              onChange={(e) => setExpectedOutputQty(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Expected Output Unit *</label>
            <select
              value={outputUnitCode}
              onChange={(e) => setOutputUnitCode(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
            >
              {units.map((u) => (
                <option key={u.code} value={u.code}>
                  {u.code} ({u.name})
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Reference Batch Size *</label>
            <input
              type="number"
              step="0.0001"
              min="0.0001"
              required
              value={batchSize}
              onChange={(e) => setBatchSize(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Effective From *</label>
            <input
              type="date"
              required
              value={effectiveDate}
              onChange={(e) => setEffectiveDate(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Effective Until (Optional)</label>
            <input
              type="date"
              value={effectiveUntil}
              onChange={(e) => setEffectiveUntil(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Description / Production Notes</label>
            <input
              type="text"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="e.g., Benchmark Murukku 200g recipe (10 cartons)"
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>
        </div>

        <div className="space-y-3 pt-2 border-t border-slate-200">
          <div className="flex items-center justify-between">
            <div>
              <h2 className="text-sm font-semibold text-slate-900">BOM Components (Raw & Packaging Materials)</h2>
              <p className="text-xs text-slate-500">Only active RAW_MATERIAL and PACKAGING_MATERIAL items are permitted; duplicates are disallowed</p>
            </div>
            <button
              type="button"
              onClick={handleAddRow}
              className="inline-flex items-center gap-1 px-3 py-1.5 bg-slate-100 hover:bg-slate-200 text-slate-800 text-xs font-medium rounded-lg"
            >
              <Plus className="w-3.5 h-3.5" /> Add Component
            </button>
          </div>

          <div className="overflow-x-auto border border-slate-200 rounded-lg">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-3 py-2 text-left">Material</th>
                  <th className="px-3 py-2 text-left">Classification</th>
                  <th className="px-3 py-2 text-left">Required Qty</th>
                  <th className="px-3 py-2 text-left">Unit</th>
                  <th className="px-3 py-2 text-left">Packaging Rule</th>
                  <th className="px-3 py-2 text-left">Remarks</th>
                  <th className="px-3 py-2 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {rows.length === 0 ? (
                  <tr>
                    <td colSpan={7} className="px-4 py-6 text-center text-slate-400">
                      No components added yet. Add at least one component before activation.
                    </td>
                  </tr>
                ) : (
                  rows.map((row, idx) => {
                    const mat = materials.find((m) => m.inventoryItemId === row.inventoryItemId);
                    const allowedUnits = compatibleUnits(mat?.unitCode || row.unitCode);
                    return (
                      <tr key={idx}>
                        <td className="px-3 py-2 min-w-[220px]">
                          <select
                            value={row.inventoryItemId}
                            onChange={(e) => {
                              const nextId = Number(e.target.value);
                              const nextMat = materials.find((m) => m.inventoryItemId === nextId);
                              setRows((prev) =>
                                prev.map((r, i) =>
                                  i === idx
                                    ? {
                                        ...r,
                                        inventoryItemId: nextId,
                                        unitCode: nextMat?.unitCode || r.unitCode,
                                        packagingRule:
                                          nextMat?.itemType === 'PACKAGING_MATERIAL'
                                            ? r.packagingRule === 'BOM_PROPORTIONAL'
                                              ? 'UNIT_PACK'
                                              : r.packagingRule
                                            : 'BOM_PROPORTIONAL',
                                      }
                                    : r
                                )
                              );
                            }}
                            className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs bg-white"
                          >
                            {materials.map((m) => (
                              <option key={m.inventoryItemId} value={m.inventoryItemId}>
                                {m.code} — {m.name} ({m.unitCode})
                              </option>
                            ))}
                          </select>
                        </td>
                        <td className="px-3 py-2 text-xs">
                          <span className="px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-medium">
                            {mat?.itemType || '—'}
                          </span>
                        </td>
                        <td className="px-3 py-2 w-32">
                          <input
                            type="number"
                            step="0.0001"
                            min="0.0001"
                            required
                            value={row.standardQty}
                            onChange={(e) =>
                              setRows((prev) =>
                                prev.map((r, i) => (i === idx ? { ...r, standardQty: e.target.value } : r))
                              )
                            }
                            className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs"
                          />
                        </td>
                        <td className="px-3 py-2 w-28">
                          <select
                            value={row.unitCode}
                            onChange={(e) =>
                              setRows((prev) =>
                                prev.map((r, i) => (i === idx ? { ...r, unitCode: e.target.value } : r))
                              )
                            }
                            className="w-full border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                          >
                            {allowedUnits.map((u) => (
                              <option key={u} value={u}>
                                {u}
                              </option>
                            ))}
                          </select>
                        </td>
                        <td className="px-3 py-2 w-40">
                          <select
                            value={row.packagingRule}
                            onChange={(e) =>
                              setRows((prev) =>
                                prev.map((r, i) =>
                                  i === idx ? { ...r, packagingRule: e.target.value as PackagingRule } : r
                                )
                              )
                            }
                            className="w-full border border-slate-300 rounded px-2 py-1.5 text-xs bg-white"
                          >
                            <option value="BOM_PROPORTIONAL">BOM_PROPORTIONAL</option>
                            <option value="UNIT_PACK">UNIT_PACK</option>
                            <option value="OUTER_CARTON">OUTER_CARTON</option>
                          </select>
                        </td>
                        <td className="px-3 py-2">
                          <input
                            type="text"
                            value={row.remarks}
                            onChange={(e) =>
                              setRows((prev) =>
                                prev.map((r, i) => (i === idx ? { ...r, remarks: e.target.value } : r))
                              )
                            }
                            placeholder="Optional remarks"
                            className="w-full border border-slate-300 rounded px-2.5 py-1.5 text-xs"
                          />
                        </td>
                        <td className="px-3 py-2 text-right">
                          <button
                            type="button"
                            onClick={() => setRows((prev) => prev.filter((_, i) => i !== idx))}
                            className="p-1 text-rose-600 hover:bg-rose-50 rounded"
                            title="Remove row"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                        </td>
                      </tr>
                    );
                  })
                )}
              </tbody>
            </table>
          </div>
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 pt-2 border-t border-slate-200">
          {!isEdit ? (
            <label className="inline-flex items-center gap-2 text-sm text-slate-700 cursor-pointer">
              <input
                type="checkbox"
                checked={activateImmediately}
                onChange={(e) => setActivateImmediately(e.target.checked)}
              />
              Activate immediately (supersedes any previous active BOM for this product & pack size)
            </label>
          ) : (
            <span className="text-xs text-slate-500">Editing DRAFT BOM version. Use BOM Details to activate after saving.</span>
          )}

          <div className="flex items-center gap-2">
            <Link to="/bom" className="px-4 py-2 bg-slate-100 hover:bg-slate-200 text-slate-700 text-sm rounded-lg">
              Cancel
            </Link>
            <button
              type="submit"
              disabled={submitting}
              className="inline-flex items-center gap-1.5 px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium rounded-lg disabled:opacity-50"
            >
              <Save className="w-4 h-4" /> {isEdit ? 'Save Draft Changes' : activateImmediately ? 'Create & Activate BOM' : 'Save as Draft'}
            </button>
          </div>
        </div>
      </form>
    </div>
  );
}
