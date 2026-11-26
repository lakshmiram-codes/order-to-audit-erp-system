import React, { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft, Calculator, Save } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import {
  ApiResponse,
  Bom,
  BomCalculationResponse,
  Product,
  ProductionRun,
  StockSummary,
} from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, LoadingSpinner } from '../../components/ui';

interface UserSummary {
  id: number;
  username: string;
  fullName: string;
  active: boolean;
  accountLocked?: boolean;
}

export default function ProductionCreatePage() {
  const { id } = useParams();
  const isEdit = Boolean(id);
  const navigate = useNavigate();
  const { user, hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [products, setProducts] = useState<Product[]>([]);
  const [productBoms, setProductBoms] = useState<Bom[]>([]);
  const [stockList, setStockList] = useState<StockSummary[]>([]);
  const [supervisors, setSupervisors] = useState<UserSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [productId, setProductId] = useState<number>(0);
  const [packSizeId, setPackSizeId] = useState<string>('');
  const [bomId, setBomId] = useState<number>(0);
  const [plannedOutputQty, setPlannedOutputQty] = useState('200');
  const [productionDate, setProductionDate] = useState(new Date().toISOString().slice(0, 10));
  const [supervisorId, setSupervisorId] = useState<string>('');
  const [initialStatus, setInitialStatus] = useState<'DRAFT' | 'PLANNED'>('PLANNED');
  const [notes, setNotes] = useState('');

  const [previewCalc, setPreviewCalc] = useState<BomCalculationResponse | null>(null);

  const loadProductBoms = async (pid: number, desiredBomId?: number, desiredPackId?: string) => {
    if (!pid) {
      setProductBoms([]);
      setBomId(0);
      return;
    }
    try {
      const res = await api.get<ApiResponse<Bom[]>>(`/boms/product/${pid}`);
      const activeBoms = res.data.data.filter((b) => b.status === 'ACTIVE');
      setProductBoms(activeBoms);

      const packNum = desiredPackId ? Number(desiredPackId) : null;
      const matchingBom =
        (desiredBomId && activeBoms.find((b) => b.id === desiredBomId)) ||
        (packNum && activeBoms.find((b) => b.packSizeId === packNum)) ||
        activeBoms.find((b) => !b.packSizeId) ||
        activeBoms[0];

      if (matchingBom) {
        setBomId(matchingBom.id);
        if (!desiredBomId) {
          setPlannedOutputQty(String(matchingBom.expectedOutputQty));
        }
      } else {
        setBomId(0);
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  useEffect(() => {
    const load = async () => {
      setLoading(true);
      setError(null);
      try {
        const requests: Promise<unknown>[] = [
          api.get<ApiResponse<Product[]>>('/products', { params: { activeOnly: true } }),
          api.get<ApiResponse<StockSummary[]>>('/inventory/summary'),
        ];
        if (isAdmin) {
          requests.push(api.get<ApiResponse<UserSummary[]>>('/users'));
        }

        const results = await Promise.all(requests);
        const prodData = (results[0] as { data: ApiResponse<Product[]> }).data.data.filter(
          (p) => p.active && p.productType === 'FINISHED_GOOD'
        );
        const stockData = (results[1] as { data: ApiResponse<StockSummary[]> }).data.data;
        setProducts(prodData);
        setStockList(stockData);
        if (isAdmin && results[2]) {
          const users = (results[2] as { data: ApiResponse<UserSummary[]> }).data.data.filter(
            (u) => u.active && !u.accountLocked
          );
          setSupervisors(users);
        }

        if (isEdit && id) {
          const runRes = await api.get<ApiResponse<ProductionRun>>(`/production/${id}`);
          const r = runRes.data.data;
          if (!['DRAFT', 'PLANNED', 'CREATED'].includes(r.status)) {
            setError(`Run ${r.runNumber} cannot be edited in status ${r.status}.`);
          }
          setProductId(r.productId);
          const pStr = r.packSizeId ? String(r.packSizeId) : '';
          setPackSizeId(pStr);
          setPlannedOutputQty(String(r.expectedOutputQty));
          setProductionDate(r.productionDate || new Date().toISOString().slice(0, 10));
          setSupervisorId(r.supervisorId ? String(r.supervisorId) : '');
          setInitialStatus(r.status === 'DRAFT' ? 'DRAFT' : 'PLANNED');
          setNotes(r.notes || '');
          await loadProductBoms(r.productId, r.bomId, pStr);
        } else if (prodData.length > 0) {
          const first = prodData[0];
          const firstPack = first.packSizes?.find((ps) => ps.active);
          const pStr = firstPack ? String(firstPack.id) : '';
          setProductId(first.id);
          setPackSizeId(pStr);
          await loadProductBoms(first.id, undefined, pStr);
        }
      } catch (err) {
        setError(extractErrorMessage(err));
      } finally {
        setLoading(false);
      }
    };
    load();
  }, [id, isEdit, isAdmin]);

  useEffect(() => {
    const fetchPreview = async () => {
      if (!bomId || !plannedOutputQty || Number(plannedOutputQty) <= 0) {
        setPreviewCalc(null);
        return;
      }
      try {
        const res = await api.post<ApiResponse<BomCalculationResponse>>(`/boms/${bomId}/calculate`, {
          requestedOutputQty: Number(plannedOutputQty),
        });
        setPreviewCalc(res.data.data);
      } catch {
        setPreviewCalc(null);
      }
    };
    fetchPreview();
  }, [bomId, plannedOutputQty]);

  const selectedProduct = products.find((p) => p.id === productId);
  const availablePacks = selectedProduct?.packSizes?.filter((ps) => ps.active) || [];

  const handleProductChange = async (nextPid: number) => {
    setProductId(nextPid);
    const prod = products.find((p) => p.id === nextPid);
    const activePacks = prod?.packSizes?.filter((ps) => ps.active) || [];
    const pStr = activePacks.length > 0 ? String(activePacks[0].id) : '';
    setPackSizeId(pStr);
    await loadProductBoms(nextPid, undefined, pStr);
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!productId || !bomId) {
      setError('Please select an active finished product and an active BOM version.');
      return;
    }
    if (!plannedOutputQty || Number(plannedOutputQty) <= 0) {
      setError('Planned output quantity must be greater than zero.');
      return;
    }
    setSubmitting(true);
    try {
      const payload = {
        productId,
        bomId,
        packSizeId: packSizeId ? Number(packSizeId) : null,
        plannedOutputQty: Number(plannedOutputQty),
        productionDate: productionDate || null,
        supervisorId: supervisorId ? Number(supervisorId) : null,
        initialStatus,
        notes: notes.trim() || null,
      };
      const res =
        isEdit && id
          ? await api.put<ApiResponse<ProductionRun>>(`/production/${id}`, payload)
          : await api.post<ApiResponse<ProductionRun>>('/production', payload);
      navigate(`/production/${res.data.data.id}`);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) return <LoadingSpinner label="Loading production planner..." />;

  return (
    <div className="space-y-5">
      <div>
        <Link to="/production" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-600 hover:underline mb-1">
          <ArrowLeft className="w-3.5 h-3.5" /> Back to Production Runs
        </Link>
        <h1 className="text-xl font-bold text-slate-900">
          {isEdit ? 'Edit Planned Production Run' : 'Create Production Run'}
        </h1>
        <p className="text-sm text-slate-500">
          Select finished product, pack size, and active BOM to snapshot planned material requirements
        </p>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

      <form onSubmit={handleSubmit} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-5">
        <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Finished Product *</label>
            <select
              value={productId}
              onChange={(e) => handleProductChange(Number(e.target.value))}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
            >
              {products.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.sku} — {p.name}
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Pack Size</label>
            <select
              value={packSizeId}
              onChange={(e) => {
                const nextPack = e.target.value;
                setPackSizeId(nextPack);
                loadProductBoms(productId, undefined, nextPack);
              }}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
            >
              <option value="">Default / Shared Pack</option>
              {availablePacks.map((ps) => (
                <option key={ps.id} value={ps.id}>
                  {ps.packLabel} ({ps.packetsPerCarton} pkts/carton)
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Active BOM Version *</label>
            <select
              value={bomId}
              onChange={(e) => setBomId(Number(e.target.value))}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
            >
              {productBoms.length === 0 ? (
                <option value={0}>No ACTIVE BOM found for product</option>
              ) : (
                productBoms.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.bomCode} v{b.versionNumber} ({formatQty(b.expectedOutputQty)} {b.outputUnitCode}
                    {b.packLabel ? ` — ${b.packLabel}` : ''})
                  </option>
                ))
              )}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">
              Planned Output Qty ({selectedProduct?.unitCode || 'packet'}) *
            </label>
            <input
              type="number"
              step="0.0001"
              min="0.0001"
              required
              value={plannedOutputQty}
              onChange={(e) => setPlannedOutputQty(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Production Date *</label>
            <input
              type="date"
              required
              value={productionDate}
              onChange={(e) => setProductionDate(e.target.value)}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Supervisor</label>
            {isAdmin && supervisors.length > 0 ? (
              <select
                value={supervisorId}
                onChange={(e) => setSupervisorId(e.target.value)}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
              >
                <option value="">Current User ({user?.fullName})</option>
                {supervisors.map((u) => (
                  <option key={u.id} value={u.id}>
                    {u.fullName} ({u.username})
                  </option>
                ))}
              </select>
            ) : (
              <input
                type="text"
                disabled
                value={user?.fullName || user?.username || 'Current Supervisor'}
                className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-slate-100 text-slate-700"
              />
            )}
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-700 mb-1">Initial Stage</label>
            <select
              value={initialStatus}
              onChange={(e) => setInitialStatus(e.target.value as 'DRAFT' | 'PLANNED')}
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm bg-white"
            >
              <option value="PLANNED">PLANNED (Ready to Start)</option>
              <option value="DRAFT">DRAFT</option>
            </select>
          </div>

          <div className="md:col-span-2">
            <label className="block text-xs font-medium text-slate-700 mb-1">Production Notes</label>
            <input
              type="text"
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Shift notes, batch reference, quality instructions"
              className="w-full border border-slate-300 rounded-lg px-3 py-2 text-sm"
            />
          </div>
        </div>

        {/* BOM Requirement & Availability Preview */}
        <div className="border border-slate-200 rounded-lg overflow-hidden">
          <div className="bg-slate-50 px-4 py-2.5 border-b border-slate-200 flex items-center justify-between">
            <span className="text-xs font-semibold text-slate-800 flex items-center gap-1.5">
              <Calculator className="w-4 h-4 text-blue-600" />
              Calculated Material Requirements Preview (Snapshot Locked on Save)
            </span>
            {previewCalc && (
              <span className="text-xs text-slate-500">Scale: {previewCalc.scaleFactor}x</span>
            )}
          </div>
          {!previewCalc ? (
            <div className="p-4 text-xs text-slate-500">
              Select an active BOM and positive planned output quantity to preview material requirements.
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-sm">
                <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                  <tr>
                    <th className="px-4 py-2 text-left">Material</th>
                    <th className="px-3 py-2 text-left">Classification</th>
                    <th className="px-3 py-2 text-right">Required Qty</th>
                    <th className="px-3 py-2 text-right">Live Stock Available</th>
                    <th className="px-4 py-2 text-center">Stock Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {previewCalc.components.map((c) => {
                    const inv = stockList.find((s) => s.inventoryItemId === c.inventoryItemId);
                    const avail = inv?.quantityOnHand ?? 0;
                    const sufficient = avail >= c.scaledBaseQty;
                    return (
                      <tr key={c.inventoryItemId}>
                        <td className="px-4 py-2 font-medium text-slate-900">
                          {c.itemName} <span className="text-xs font-mono text-slate-500">({c.itemCode})</span>
                        </td>
                        <td className="px-3 py-2 text-xs text-slate-600">{c.itemRole}</td>
                        <td className="px-3 py-2 text-right font-semibold tabular-nums">
                          {formatQty(c.scaledQty)} {c.unitCode}
                        </td>
                        <td className="px-3 py-2 text-right tabular-nums text-slate-700">
                          {formatQty(avail)} {c.baseUnitCode}
                        </td>
                        <td className="px-4 py-2 text-center">
                          <span
                            className={`inline-flex px-2 py-0.5 rounded-full text-xs font-medium border ${
                              sufficient
                                ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                                : 'bg-rose-50 text-rose-700 border-rose-200'
                            }`}
                          >
                            {sufficient ? 'SUFFICIENT' : 'SHORTAGE'}
                          </span>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </div>

        <div className="flex justify-end gap-2 pt-2 border-t border-slate-200">
          <Link to="/production" className="px-4 py-2 bg-slate-100 hover:bg-slate-200 text-slate-700 text-sm rounded-lg">
            Cancel
          </Link>
          <button
            type="submit"
            disabled={submitting || !bomId}
            className="inline-flex items-center gap-1.5 px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white text-sm font-medium rounded-lg disabled:opacity-50"
          >
            <Save className="w-4 h-4" /> {isEdit ? 'Save Run Plan' : 'Create Production Run'}
          </button>
        </div>
      </form>
    </div>
  );
}
