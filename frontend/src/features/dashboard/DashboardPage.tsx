import React, { useEffect, useState } from 'react';
import {
  ResponsiveContainer,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  Tooltip,
  CartesianGrid,
  PieChart,
  Pie,
  Cell,
  LineChart,
  Line,
  Legend,
} from 'recharts';
import {
  AlertTriangle,
  IndianRupee,
  PackageCheck,
  ShoppingCart,
  Factory,
  Boxes,
  TrendingUp,
} from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, DashboardSummary } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, formatQty, KpiCard, LoadingSpinner, StatusBadge } from '../../components/ui';

const PIE_COLORS = ['#2563eb', '#059669', '#d97706', '#475569', '#7c3aed'];

export default function DashboardPage() {
  const { hasRole, user } = useAuth();
  const [summary, setSummary] = useState<DashboardSummary | null>(null);
  const [salesmanSummary, setSalesmanSummary] = useState<{
    totalOrders: number;
    pendingOrders: number;
    dispatchedOrders: number;
    totalOrderValue: number;
    customerWiseSales: { customerName: string; orderCount: number; totalValue: number }[];
  } | null>(null);
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const isSalesmanOnly = user?.roles.length === 1 && user.roles[0] === 'SALESMAN';

  const loadData = async () => {
    setLoading(true);
    setError(null);
    try {
      if (isSalesmanOnly) {
        const res = await api.get<ApiResponse<typeof salesmanSummary>>('/reports/salesman-summary');
        setSalesmanSummary(res.data.data);
      } else {
        const params: Record<string, string> = {};
        if (fromDate) params.fromDate = fromDate;
        if (toDate) params.toDate = toDate;
        const res = await api.get<ApiResponse<DashboardSummary>>('/reports/dashboard', { params });
        setSummary(res.data.data);
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, [fromDate, toDate]);

  if (loading) return <LoadingSpinner />;
  if (error) return <AlertBanner type="error" message={error} />;

  if (isSalesmanOnly && salesmanSummary) {
    return (
      <div className="space-y-6">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Salesman Dashboard</h1>
          <p className="text-sm text-slate-500">Your field orders and customer-wise sales summary</p>
        </div>

        <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
          <KpiCard label="My Total Orders" value={String(salesmanSummary.totalOrders)} accent="blue" icon={<ShoppingCart className="w-4 h-4" />} />
          <KpiCard label="Pending Approval / Dispatch" value={String(salesmanSummary.pendingOrders)} accent="amber" />
          <KpiCard label="Dispatched" value={String(salesmanSummary.dispatchedOrders)} accent="emerald" icon={<PackageCheck className="w-4 h-4" />} />
          <KpiCard label="Total Order Value" value={formatInr(salesmanSummary.totalOrderValue)} accent="slate" icon={<IndianRupee className="w-4 h-4" />} />
        </div>

        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-5 py-4 border-b border-slate-200 font-semibold text-slate-900 text-sm">
            Customer-wise Sales (Your Accounts)
          </div>
          <div className="overflow-x-auto">
            <table className="w-full text-sm text-left">
              <thead className="bg-slate-50 text-xs uppercase text-slate-500 border-b border-slate-200">
                <tr>
                  <th className="px-5 py-3">Customer</th>
                  <th className="px-5 py-3 text-right">Orders</th>
                  <th className="px-5 py-3 text-right">Order Value</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {salesmanSummary.customerWiseSales.length === 0 ? (
                  <tr>
                    <td colSpan={3} className="px-5 py-8 text-center text-slate-400">
                      No orders placed yet. Tap &ldquo;New Order (Mobile)&rdquo; to create your first order.
                    </td>
                  </tr>
                ) : (
                  salesmanSummary.customerWiseSales.map((row) => (
                    <tr key={row.customerName}>
                      <td className="px-5 py-3 font-medium text-slate-900">{row.customerName}</td>
                      <td className="px-5 py-3 text-right tabular-nums">{row.orderCount}</td>
                      <td className="px-5 py-3 text-right font-semibold tabular-nums">{formatInr(row.totalValue)}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      </div>
    );
  }

  if (!summary) return null;

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Executive Owner &amp; Operations Dashboard</h1>
          <p className="text-sm text-slate-500">
            Real-time view across monthly sales, purchases, collections, margins, receivables ageing, stock, and costing
          </p>
        </div>
        <div className="flex items-center gap-2 text-sm">
          <input
            type="date"
            value={fromDate}
            onChange={(e) => setFromDate(e.target.value)}
            className="px-3 py-1.5 bg-white border border-slate-300 rounded-lg text-xs"
          />
          <span className="text-slate-400">to</span>
          <input
            type="date"
            value={toDate}
            onChange={(e) => setToDate(e.target.value)}
            className="px-3 py-1.5 bg-white border border-slate-300 rounded-lg text-xs"
          />
          {(fromDate || toDate) && (
            <button
              onClick={() => {
                setFromDate('');
                setToDate('');
              }}
              className="px-2.5 py-1.5 text-xs bg-slate-200 hover:bg-slate-300 rounded-lg"
            >
              Reset
            </button>
          )}
        </div>
      </div>

      {/* Primary Financial & Commercial KPI Grid */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          label="Net Sales (Monthly / Range)"
          value={formatInr(summary.monthlySales)}
          subtext={`Period total: ${formatInr(summary.totalSales)} • ${summary.todaysOrders} today`}
          accent="emerald"
          icon={<TrendingUp className="w-4 h-4" />}
        />
        <KpiCard
          label="Purchases (Monthly / Range)"
          value={formatInr(summary.monthlyPurchases)}
          subtext={`Period total: ${formatInr(summary.totalPurchases)}`}
          accent="slate"
          icon={<Boxes className="w-4 h-4" />}
        />
        <KpiCard
          label="Collections (Monthly / Range)"
          value={formatInr(summary.monthlyCollections)}
          subtext={`Period active: ${formatInr(summary.totalCollections)} • Adv: ${formatInr(summary.unallocatedAdvances)}`}
          accent="blue"
          icon={<IndianRupee className="w-4 h-4" />}
        />
        <KpiCard
          label="Gross Margin"
          value={`${formatInr(summary.grossMargin)} (${summary.grossMarginPct}%)`}
          subtext="Net taxable sales minus production COGS"
          accent={summary.grossMargin >= 0 ? 'emerald' : 'rose'}
          icon={<TrendingUp className="w-4 h-4" />}
        />
      </div>

      {/* Receivables, Stock & Production Variance KPI Grid */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          label="Receivables (Due / Overdue)"
          value={formatInr(summary.outstandingReceivables)}
          subtext={`Overdue past due date: ${formatInr(summary.overdueReceivables)}`}
          accent="amber"
          icon={<IndianRupee className="w-4 h-4" />}
        />
        <KpiCard
          label="Raw Material Closing Value"
          value={formatInr(summary.rawMaterialStockValue)}
          subtext={`Low-stock alerts: ${summary.lowStockAlertCount}`}
          accent="slate"
        />
        <KpiCard
          label="Finished Goods Closing Stock"
          value={`${formatQty(summary.finishedGoodsPackets)} pkts`}
          subtext={`${summary.totalProductionRuns} runs • Latest: ${formatInr(summary.latestCostPerPacket)}/pkt`}
          accent="emerald"
          icon={<PackageCheck className="w-4 h-4" />}
        />
        <KpiCard
          label="Variances &amp; Costing Locks"
          value={String(summary.yieldVarianceAlertCount + summary.consumptionVarianceAlertCount)}
          subtext={`${summary.finalizedCostingCount} finalized • ${summary.provisionalCostingCount} provisional`}
          accent={summary.yieldVarianceAlertCount + summary.consumptionVarianceAlertCount > 0 ? 'rose' : 'blue'}
          icon={<Factory className="w-4 h-4" />}
        />
      </div>

      {/* Charts Row 1: Monthly Sales Trend & Collections Trend */}
      <div className="grid lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Monthly Sales vs Credit Notes Trend</h3>
          {summary.monthlySalesTrend.length === 0 ? (
            <div className="h-56 flex items-center justify-center text-xs text-slate-400">No monthly sales data</div>
          ) : (
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={summary.monthlySalesTrend}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="month" tick={{ fontSize: 11 }} />
                  <YAxis tick={{ fontSize: 11 }} />
                  <Tooltip formatter={(v: number) => formatInr(v)} />
                  <Legend wrapperStyle={{ fontSize: 11 }} />
                  <Bar dataKey="sales" name="Gross Sales" fill="#2563eb" radius={[4, 4, 0, 0]} />
                  <Bar dataKey="netSales" name="Net Sales" fill="#059669" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          )}
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Monthly Collections vs Sales &amp; Purchases</h3>
          {summary.salesVsPurchases.length === 0 ? (
            <div className="h-56 flex items-center justify-center text-xs text-slate-400">No monthly transactions</div>
          ) : (
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <LineChart data={summary.salesVsPurchases.map((row, idx) => ({
                  ...row,
                  collections: summary.monthlyCollectionTrend[idx]?.collections ?? 0,
                }))}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="month" tick={{ fontSize: 11 }} />
                  <YAxis tick={{ fontSize: 11 }} />
                  <Tooltip formatter={(v: number) => formatInr(v)} />
                  <Legend wrapperStyle={{ fontSize: 11 }} />
                  <Line type="monotone" dataKey="sales" name="Net Sales" stroke="#2563eb" strokeWidth={2} />
                  <Line type="monotone" dataKey="purchases" name="Purchases" stroke="#d97706" strokeWidth={2} />
                  <Line type="monotone" dataKey="collections" name="Collections" stroke="#059669" strokeWidth={2} />
                </LineChart>
              </ResponsiveContainer>
            </div>
          )}
        </div>
      </div>

      {/* Charts Row 2: Product-wise Sales & Receivables Ageing */}
      <div className="grid lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Product-wise Net Sales</h3>
          {summary.productWiseSales.length === 0 ? (
            <div className="h-56 flex items-center justify-center text-xs text-slate-400">No product sales in selected range</div>
          ) : (
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={summary.productWiseSales}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="productName" tick={{ fontSize: 11 }} />
                  <YAxis tick={{ fontSize: 11 }} />
                  <Tooltip formatter={(v: number) => formatInr(v)} />
                  <Bar dataKey="netSales" name="Net Sales" fill="#2563eb" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          )}
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Receivables Due-Date Ageing Buckets</h3>
          <div className="h-56">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={summary.receivablesAgeing}>
                <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                <XAxis dataKey="bucket" tick={{ fontSize: 10 }} />
                <YAxis tick={{ fontSize: 11 }} />
                <Tooltip formatter={(v: number) => formatInr(v)} />
                <Bar dataKey="amount" name="Receivable" fill="#d97706" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
        </div>
      </div>

      {/* Charts Row 3: Planned vs Actual Production Cost & Cost Breakdown */}
      <div className="grid lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Planned vs Actual Production Cost</h3>
          {summary.plannedVsActualProduction.length === 0 ? (
            <div className="h-56 flex items-center justify-center text-xs text-slate-400">No completed production cost records</div>
          ) : (
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={summary.plannedVsActualProduction}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="runNumber" tick={{ fontSize: 10 }} />
                  <YAxis tick={{ fontSize: 11 }} />
                  <Tooltip formatter={(v: number) => formatInr(v)} />
                  <Legend wrapperStyle={{ fontSize: 11 }} />
                  <Bar dataKey="plannedCost" name="Planned Cost" fill="#475569" radius={[4, 4, 0, 0]} />
                  <Bar dataKey="actualCost" name="Actual Cost" fill="#2563eb" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          )}
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Production Cost Breakdown &amp; Stock Composition</h3>
          <div className="grid grid-cols-2 gap-2 h-56">
            <ResponsiveContainer width="100%" height="100%">
              <PieChart>
                <Pie data={summary.productionCostBreakdown.filter((x) => x.amount > 0)} dataKey="amount" nameKey="category" cx="50%" cy="50%" outerRadius={60} label={(e) => e.category}>
                  {summary.productionCostBreakdown.map((_, idx) => (
                    <Cell key={idx} fill={PIE_COLORS[idx % PIE_COLORS.length]} />
                  ))}
                </Pie>
                <Tooltip formatter={(v: number) => formatInr(v)} />
              </PieChart>
            </ResponsiveContainer>
            <ResponsiveContainer width="100%" height="100%">
              <PieChart>
                <Pie data={summary.stockComposition} dataKey="value" nameKey="type" cx="50%" cy="50%" outerRadius={60} label={(e) => e.type}>
                  {summary.stockComposition.map((_, idx) => (
                    <Cell key={idx} fill={PIE_COLORS[idx % PIE_COLORS.length]} />
                  ))}
                </Pie>
                <Tooltip formatter={(v: number) => formatInr(v)} />
              </PieChart>
            </ResponsiveContainer>
          </div>
        </div>
      </div>

      {/* Variance Alerts & Recent Activity */}
      <div className="grid lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-5 py-3.5 border-b border-slate-200 flex items-center justify-between">
            <h3 className="text-sm font-semibold text-slate-900 flex items-center gap-1.5">
              <AlertTriangle className="w-4 h-4 text-rose-600" /> Production Variance Alerts (&gt; 3%)
            </h3>
            <span className="text-xs text-slate-500">{summary.varianceAlerts.length} alerts</span>
          </div>
          <div className="divide-y divide-slate-100">
            {summary.varianceAlerts.length === 0 ? (
              <div className="p-6 text-center text-xs text-slate-400">No variance alerts exceeding 3% tolerance.</div>
            ) : (
              summary.varianceAlerts.map((a, i) => (
                <div key={i} className="px-5 py-3 flex items-center justify-between text-xs">
                  <div>
                    <div className="font-semibold text-slate-900">
                      {a.runNumber} • {a.alertType}: {a.itemName}
                    </div>
                    <div className="text-slate-500">{a.details}</div>
                  </div>
                  <span className="px-2 py-1 rounded bg-rose-50 text-rose-700 font-semibold border border-rose-200">
                    {a.variancePct > 0 ? `+${a.variancePct}%` : `${a.variancePct}%`}
                  </span>
                </div>
              ))
            )}
          </div>
        </div>

        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-5 py-3.5 border-b border-slate-200 flex items-center justify-between">
            <h3 className="text-sm font-semibold text-slate-900">Recent Transactions</h3>
            {hasRole('OWNER', 'ADMIN', 'ACCOUNTANT_AUDITOR') && <span className="text-xs text-slate-500">Persisted ledger events</span>}
          </div>
          <div className="divide-y divide-slate-100">
            {summary.recentTransactions.length === 0 ? (
              <div className="p-6 text-center text-xs text-slate-400">No recent transactions yet.</div>
            ) : (
              summary.recentTransactions.map((t, i) => (
                <div key={i} className="px-5 py-3 flex items-center justify-between text-xs">
                  <div>
                    <div className="font-semibold text-slate-900">
                      {t.type} • {t.referenceNumber}
                    </div>
                    <div className="text-slate-500">
                      {t.partyOrProduct} • {t.date}
                    </div>
                  </div>
                  <StatusBadge status={t.status} />
                </div>
              ))
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
