import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { CheckCircle2, CopyPlus, Edit3, Eye, Layers, Plus, PowerOff } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Bom, BomStatus, Product } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, KpiCard, LoadingSpinner } from '../../components/ui';

function BomStatusPill({ status }: { status: BomStatus }) {
  const styles: Record<BomStatus, string> = {
    ACTIVE: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    DRAFT: 'bg-blue-50 text-blue-700 border-blue-200',
    INACTIVE: 'bg-slate-100 text-slate-600 border-slate-200',
    SUPERSEDED: 'bg-amber-50 text-amber-700 border-amber-200',
  };
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border ${styles[status] || styles.INACTIVE}`}>
      {status}
    </span>
  );
}

export default function BomPage() {
  const { hasRole } = useAuth();
  const canManage = hasRole('ADMIN', 'PRODUCTION_SUPERVISOR');
  const navigate = useNavigate();

  const [boms, setBoms] = useState<Bom[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const [search, setSearch] = useState('');
  const [productFilter, setProductFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const params: Record<string, string> = {};
      if (productFilter) params.productId = productFilter;
      if (statusFilter) params.status = statusFilter;
      if (search.trim()) params.search = search.trim();

      const [bomRes, prodRes] = await Promise.all([
        api.get<ApiResponse<Bom[]>>('/boms', { params }),
        api.get<ApiResponse<Product[]>>('/products'),
      ]);
      setBoms(bomRes.data.data);
      setProducts(prodRes.data.data.filter((p) => p.productType === 'FINISHED_GOOD'));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [productFilter, statusFilter]);

  const handleActivate = async (bomId: number) => {
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Bom>>(`/boms/${bomId}/activate`);
      setSuccess(`Activated ${res.data.data.bomCode} v${res.data.data.versionNumber}.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleDeactivate = async (bomId: number) => {
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Bom>>(`/boms/${bomId}/deactivate`);
      setSuccess(`Deactivated ${res.data.data.bomCode} v${res.data.data.versionNumber}.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleCreateVersion = async (bomId: number) => {
    setError(null);
    setSuccess(null);
    try {
      const res = await api.post<ApiResponse<Bom>>(`/boms/${bomId}/create-version`, {});
      navigate(`/bom/${res.data.data.id}/edit`);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const activeCount = boms.filter((b) => b.status === 'ACTIVE').length;
  const draftCount = boms.filter((b) => b.status === 'DRAFT').length;
  const supersededCount = boms.filter((b) => b.status === 'SUPERSEDED').length;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Bill of Materials (BOM)</h1>
          <p className="text-sm text-slate-500">
            Version-controlled production recipes, component specifications, and batch scaling calculator
          </p>
        </div>
        {canManage ? (
          <Link
            to="/bom/new"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold rounded-lg shadow-sm"
          >
            <Plus className="w-4 h-4" /> Create BOM
          </Link>
        ) : (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only access (ADMIN or PRODUCTION_SUPERVISOR required for BOM changes)
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard label="Listed BOM Versions" value={String(boms.length)} accent="slate" icon={<Layers className="w-4 h-4" />} />
        <KpiCard label="Active Recipes" value={String(activeCount)} accent="emerald" />
        <KpiCard label="Draft Versions" value={String(draftCount)} accent="blue" />
        <KpiCard label="Superseded History" value={String(supersededCount)} accent="amber" />
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          load();
        }}
        className="bg-white rounded-lg border border-slate-200 p-3 shadow-sm flex flex-wrap gap-2.5 items-center"
      >
        <input
          type="text"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Search BOM code, product SKU/name, pack size..."
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm flex-1 min-w-[200px]"
        />
        <select
          value={productFilter}
          onChange={(e) => setProductFilter(e.target.value)}
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm bg-white"
        >
          <option value="">All Finished Products</option>
          {products.map((p) => (
            <option key={p.id} value={p.id}>
              {p.sku} — {p.name}
            </option>
          ))}
        </select>
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm bg-white"
        >
          <option value="">All Statuses</option>
          <option value="ACTIVE">ACTIVE</option>
          <option value="DRAFT">DRAFT</option>
          <option value="INACTIVE">INACTIVE</option>
          <option value="SUPERSEDED">SUPERSEDED</option>
        </select>
        <button type="submit" className="px-3.5 py-1.5 bg-slate-900 hover:bg-slate-800 text-white text-sm rounded-lg">
          Search
        </button>
      </form>

      {loading ? (
        <LoadingSpinner label="Loading BOM versions..." />
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 text-left">BOM Code</th>
                  <th className="px-3 py-2.5 text-left">Finished Product</th>
                  <th className="px-3 py-2.5 text-left">Pack Size</th>
                  <th className="px-3 py-2.5 text-center">Version</th>
                  <th className="px-3 py-2.5 text-right">Expected Output</th>
                  <th className="px-3 py-2.5 text-center">Components</th>
                  <th className="px-3 py-2.5 text-center">Status</th>
                  <th className="px-3 py-2.5 text-left">Effective</th>
                  <th className="px-4 py-2.5 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {boms.length === 0 ? (
                  <tr>
                    <td colSpan={9} className="px-4 py-8 text-center text-slate-400">
                      No Bills of Materials match the active filter.
                    </td>
                  </tr>
                ) : (
                  boms.map((bom) => (
                    <tr key={bom.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-2.5 font-mono text-xs font-semibold text-slate-900">
                        <Link to={`/bom/${bom.id}`} className="text-blue-600 hover:underline">
                          {bom.bomCode}
                        </Link>
                      </td>
                      <td className="px-3 py-2.5">
                        <div className="font-medium text-slate-900">{bom.productName}</div>
                        <div className="text-xs font-mono text-slate-500">{bom.productSku}</div>
                      </td>
                      <td className="px-3 py-2.5 text-xs text-slate-700">
                        {bom.packLabel || <span className="text-slate-400">Shared</span>}
                      </td>
                      <td className="px-3 py-2.5 text-center">
                        <span className="px-2 py-0.5 rounded bg-slate-100 text-slate-700 font-mono text-xs">
                          v{bom.versionNumber}
                        </span>
                      </td>
                      <td className="px-3 py-2.5 text-right font-semibold tabular-nums">
                        {formatQty(bom.expectedOutputQty)} {bom.outputUnitCode}
                      </td>
                      <td className="px-3 py-2.5 text-center tabular-nums text-slate-700">
                        {bom.items.length}
                      </td>
                      <td className="px-3 py-2.5 text-center">
                        <BomStatusPill status={bom.status} />
                      </td>
                      <td className="px-3 py-2.5 text-xs text-slate-600">
                        {bom.effectiveDate}
                        {bom.effectiveUntil ? ` → ${bom.effectiveUntil}` : ''}
                      </td>
                      <td className="px-4 py-2.5 text-right space-x-2 whitespace-nowrap">
                        <Link
                          to={`/bom/${bom.id}`}
                          className="inline-flex items-center gap-1 text-xs font-medium text-blue-600 hover:underline"
                        >
                          <Eye className="w-3.5 h-3.5" /> View
                        </Link>
                        {canManage && bom.status === 'DRAFT' && (
                          <>
                            <Link
                              to={`/bom/${bom.id}/edit`}
                              className="inline-flex items-center gap-1 text-xs font-medium text-slate-700 hover:underline"
                            >
                              <Edit3 className="w-3.5 h-3.5" /> Edit
                            </Link>
                            <button
                              onClick={() => handleActivate(bom.id)}
                              className="inline-flex items-center gap-1 px-2 py-1 bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium rounded"
                            >
                              <CheckCircle2 className="w-3 h-3" /> Activate
                            </button>
                          </>
                        )}
                        {canManage && bom.status === 'ACTIVE' && (
                          <>
                            <button
                              onClick={() => handleCreateVersion(bom.id)}
                              className="inline-flex items-center gap-1 px-2 py-1 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 text-xs font-medium rounded"
                            >
                              <CopyPlus className="w-3 h-3" /> New Version
                            </button>
                            <button
                              onClick={() => handleDeactivate(bom.id)}
                              className="inline-flex items-center gap-1 px-2 py-1 bg-white border border-rose-300 hover:bg-rose-50 text-rose-700 text-xs font-medium rounded"
                            >
                              <PowerOff className="w-3 h-3" /> Deactivate
                            </button>
                          </>
                        )}
                        {canManage && bom.status === 'INACTIVE' && (
                          <button
                            onClick={() => handleActivate(bom.id)}
                            className="inline-flex items-center gap-1 px-2 py-1 bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-medium rounded"
                          >
                            <CheckCircle2 className="w-3 h-3" /> Re-activate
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
