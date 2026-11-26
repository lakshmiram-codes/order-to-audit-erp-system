import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AlertTriangle, CheckCircle2, Edit3, Eye, Factory, Plus } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Product, ProductionRun, ProductionRunStatus } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatQty, KpiCard, LoadingSpinner } from '../../components/ui';

function RunStatusPill({ status }: { status: ProductionRunStatus }) {
  const cls: Record<ProductionRunStatus, string> = {
    DRAFT: 'bg-blue-50 text-blue-700 border-blue-200',
    PLANNED: 'bg-indigo-50 text-indigo-700 border-indigo-200',
    CREATED: 'bg-blue-50 text-blue-700 border-blue-200',
    IN_PROGRESS: 'bg-amber-50 text-amber-800 border-amber-200',
    MATERIALS_ISSUED: 'bg-amber-50 text-amber-800 border-amber-200',
    COMPLETED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    POSTED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    CANCELLED: 'bg-rose-50 text-rose-700 border-rose-200',
  };
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border ${cls[status] || cls.DRAFT}`}>
      {status}
    </span>
  );
}

export default function ProductionRunsPage() {
  const { hasRole } = useAuth();
  const canManage = hasRole('PRODUCTION_SUPERVISOR', 'ADMIN');

  const [runs, setRuns] = useState<ProductionRun[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  // History Filters
  const [search, setSearch] = useState('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [productFilter, setProductFilter] = useState('');
  const [packFilter, setPackFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const params: Record<string, string> = {};
      if (fromDate) params.fromDate = fromDate;
      if (toDate) params.toDate = toDate;
      if (productFilter) params.productId = productFilter;
      if (packFilter) params.packSizeId = packFilter;
      if (statusFilter) params.status = statusFilter;
      if (search.trim()) params.search = search.trim();

      const [runsRes, prodRes] = await Promise.all([
        api.get<ApiResponse<ProductionRun[]>>('/production', { params }),
        api.get<ApiResponse<Product[]>>('/products'),
      ]);
      setRuns(runsRes.data.data);
      setProducts(prodRes.data.data.filter((p) => p.productType === 'FINISHED_GOOD'));
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [fromDate, toDate, productFilter, packFilter, statusFilter]);

  const selectedFilterProduct = products.find((p) => String(p.id) === productFilter);
  const packOptions = selectedFilterProduct?.packSizes || [];

  const draftCount = runs.filter((r) => ['DRAFT', 'PLANNED', 'CREATED'].includes(r.status)).length;
  const inProgressCount = runs.filter((r) => ['IN_PROGRESS', 'MATERIALS_ISSUED'].includes(r.status)).length;
  const completedCount = runs.filter((r) => ['COMPLETED', 'POSTED'].includes(r.status)).length;
  const yieldAlerts = runs.filter((r) => r.yieldAlert).length;
  const materialAlerts = runs.filter((r) => r.consumptionAlert).length;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Production Management</h1>
          <p className="text-sm text-slate-500">
            Schedule runs from active BOMs, verify stock availability, issue materials, record output, and monitor variance
          </p>
        </div>
        {canManage ? (
          <Link
            to="/production/new"
            className="inline-flex items-center gap-1.5 px-3.5 py-2 bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold rounded-lg shadow-sm"
          >
            <Plus className="w-4 h-4" /> Create Production Run
          </Link>
        ) : (
          <span className="px-3 py-1.5 rounded-lg bg-slate-100 text-slate-600 text-xs font-medium border border-slate-200">
            Read-only mode (ADMIN or PRODUCTION_SUPERVISOR required for execution)
          </span>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
        <KpiCard label="Total Runs" value={String(runs.length)} accent="slate" icon={<Factory className="w-4 h-4" />} />
        <KpiCard label="Draft / Planned" value={String(draftCount)} accent="blue" />
        <KpiCard label="In Progress" value={String(inProgressCount)} accent="amber" />
        <KpiCard label="Completed Runs" value={String(completedCount)} accent="emerald" icon={<CheckCircle2 className="w-4 h-4" />} />
        <KpiCard
          label="Variance Alerts"
          value={`${yieldAlerts} yield / ${materialAlerts} mat`}
          accent={yieldAlerts + materialAlerts > 0 ? 'rose' : 'emerald'}
          icon={<AlertTriangle className="w-4 h-4" />}
        />
      </div>

      {/* Filters */}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          load();
        }}
        className="bg-white rounded-lg border border-slate-200 p-3 shadow-sm flex flex-wrap gap-2 items-center"
      >
        <input
          type="text"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Search run #, product, supervisor..."
          className="border border-slate-300 rounded-lg px-3 py-1.5 text-sm flex-1 min-w-[180px]"
        />
        <select
          value={productFilter}
          onChange={(e) => {
            setProductFilter(e.target.value);
            setPackFilter('');
          }}
          className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm bg-white"
        >
          <option value="">All Products</option>
          {products.map((p) => (
            <option key={p.id} value={p.id}>
              {p.name}
            </option>
          ))}
        </select>
        {packOptions.length > 0 && (
          <select
            value={packFilter}
            onChange={(e) => setPackFilter(e.target.value)}
            className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm bg-white"
          >
            <option value="">All Pack Sizes</option>
            {packOptions.map((ps) => (
              <option key={ps.id} value={ps.id}>
                {ps.packLabel}
              </option>
            ))}
          </select>
        )}
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm bg-white"
        >
          <option value="">All Statuses</option>
          <option value="DRAFT">DRAFT</option>
          <option value="PLANNED">PLANNED</option>
          <option value="IN_PROGRESS">IN_PROGRESS</option>
          <option value="COMPLETED">COMPLETED</option>
          <option value="POSTED">POSTED</option>
          <option value="CANCELLED">CANCELLED</option>
        </select>
        <input
          type="date"
          value={fromDate}
          onChange={(e) => setFromDate(e.target.value)}
          className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm"
        />
        <input
          type="date"
          value={toDate}
          onChange={(e) => setToDate(e.target.value)}
          className="border border-slate-300 rounded-lg px-2.5 py-1.5 text-sm"
        />
        <button type="submit" className="px-3.5 py-1.5 bg-slate-900 hover:bg-slate-800 text-white text-sm rounded-lg">
          Filter
        </button>
      </form>

      {loading ? (
        <LoadingSpinner label="Loading production runs..." />
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 text-left">Run #</th>
                  <th className="px-3 py-2.5 text-left">Date</th>
                  <th className="px-3 py-2.5 text-left">Product / Pack</th>
                  <th className="px-3 py-2.5 text-left">BOM Snapshot</th>
                  <th className="px-3 py-2.5 text-left">Supervisor</th>
                  <th className="px-3 py-2.5 text-right">Planned</th>
                  <th className="px-3 py-2.5 text-right">Actual Good</th>
                  <th className="px-3 py-2.5 text-right">Yield Var</th>
                  <th className="px-3 py-2.5 text-center">Status</th>
                  <th className="px-4 py-2.5 text-right">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {runs.length === 0 ? (
                  <tr>
                    <td colSpan={10} className="px-4 py-8 text-center text-slate-400">
                      No production runs found matching active filters.
                    </td>
                  </tr>
                ) : (
                  runs.map((r) => (
                    <tr key={r.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-2.5 font-mono text-xs font-semibold text-slate-900">
                        <Link to={`/production/${r.id}`} className="text-blue-600 hover:underline">
                          {r.runNumber}
                        </Link>
                      </td>
                      <td className="px-3 py-2.5 text-slate-600">{r.productionDate}</td>
                      <td className="px-3 py-2.5">
                        <div className="font-medium text-slate-900">{r.productName}</div>
                        <div className="text-xs text-slate-500">{r.packLabel || 'Default Pack'}</div>
                      </td>
                      <td className="px-3 py-2.5 font-mono text-xs text-slate-700">
                        {r.bomCode || 'BOM'} v{r.bomVersion}
                      </td>
                      <td className="px-3 py-2.5 text-xs text-slate-600">{r.supervisorName}</td>
                      <td className="px-3 py-2.5 text-right tabular-nums">
                        {formatQty(r.expectedOutputQty)} {r.expectedOutputUnitCode || 'packet'}
                      </td>
                      <td className="px-3 py-2.5 text-right font-semibold tabular-nums">
                        {r.actualGoodOutput != null ? formatQty(r.actualGoodOutput) : '—'}
                      </td>
                      <td className={`px-3 py-2.5 text-right tabular-nums font-medium ${r.yieldAlert ? 'text-rose-700' : 'text-slate-700'}`}>
                        {r.yieldVariancePct != null ? `${r.yieldVariancePct}%` : '—'}
                      </td>
                      <td className="px-3 py-2.5 text-center">
                        <RunStatusPill status={r.status} />
                      </td>
                      <td className="px-4 py-2.5 text-right space-x-2 whitespace-nowrap">
                        <Link
                          to={`/production/${r.id}`}
                          className="inline-flex items-center gap-1 text-xs font-medium text-blue-600 hover:underline"
                        >
                          <Eye className="w-3.5 h-3.5" /> Details
                        </Link>
                        {canManage && ['DRAFT', 'PLANNED', 'CREATED'].includes(r.status) && (
                          <Link
                            to={`/production/${r.id}/edit`}
                            className="inline-flex items-center gap-1 text-xs font-medium text-slate-700 hover:underline"
                          >
                            <Edit3 className="w-3.5 h-3.5" /> Edit
                          </Link>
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
