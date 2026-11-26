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

const PIE_COLORS = ['#2563eb', '#059669', '#d97706', '#475569'];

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
          <h1 className="text-xl font-bold text-slate-900">Executive Operations Dashboard</h1>
          <p className="text-sm text-slate-500">Real-time view across orders, stock, production variances, costing, and receivables</p>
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

      {/* Primary KPI Grid */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard label="Today's Orders" value={String(summary.todaysOrders)} subtext={`${summary.pendingOrders} pending orders`} accent="blue" icon={<ShoppingCart className="w-4 h-4" />} />
        <KpiCard label="Total Sales (Invoiced)" value={formatInr(summary.totalSales)} subtext="Tax-inclusive GST bills" accent="emerald" icon={<TrendingUp className="w-4 h-4" />} />
        <KpiCard label="Total Purchases" value={formatInr(summary.totalPurchases)} subtext="Raw & packaging receipts" accent="slate" icon={<Boxes className="w-4 h-4" />} />
        <KpiCard label="Outstanding Receivables" value={formatInr(summary.outstandingReceivables)} subtext="Uncollected customer dues" accent="amber" icon={<IndianRupee className="w-4 h-4" />} />
      </div>

      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard label="Raw Material Value" value={formatInr(summary.rawMaterialStockValue)} accent="slate" />
        <KpiCard label="Finished Goods Stock" value={`${formatQty(summary.finishedGoodsPackets)} pkts`} accent="emerald" icon={<PackageCheck className="w-4 h-4" />} />
        <KpiCard label="Production Runs" value={String(summary.totalProductionRuns)} subtext={`Latest cost/pkt: ${formatInr(summary.latestCostPerPacket)}`} accent="blue" icon={<Factory className="w-4 h-4" />} />
        <KpiCard
          label="Variance Alerts (>3%)"
          value={String(summary.yieldVarianceAlertCount + summary.consumptionVarianceAlertCount)}
          subtext={`${summary.yieldVarianceAlertCount} yield â€¢ ${summary.consumptionVarianceAlertCount} consumption`}
          accent={summary.yieldVarianceAlertCount + summary.consumptionVarianceAlertCount > 0 ? 'rose' : 'emerald'}
          icon={<AlertTriangle className="w-4 h-4" />}
        />
      </div>

      {/* Charts Row (only rendered from real API data) */}
      <div className="grid lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Invoiced Sales by Date</h3>
          {summary.salesTrend.length === 0 ? (
            <div className="h-56 flex items-center justify-center text-xs text-slate-400">No posted invoices in selected range</div>
          ) : (
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={summary.salesTrend}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="date" tick={{ fontSize: 11 }} />
                  <YAxis tick={{ fontSize: 11 }} />
                  <Tooltip formatter={(v: number) => formatInr(v)} />
                  <Bar dataKey="sales" fill="#2563eb" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          )}
        </div>

        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm">
          <h3 className="text-sm font-semibold text-slate-900 mb-4">Inventory Valuation by Category</h3>
          {summary.stockComposition.length === 0 ? (
            <div className="h-56 flex items-center justify-center text-xs text-slate-400">No stock valuation data</div>
          ) : (
            <div className="h-56">
              <ResponsiveContainer width="100%" height="100%">
                <PieChart>
                  <Pie data={summary.stockComposition} dataKey="value" nameKey="type" cx="50%" cy="50%" outerRadius={75} label={(e) => e.type}>
                    {summary.stockComposition.map((_, idx) => (
                      <Cell key={idx} fill={PIE_COLORS[idx % PIE_COLORS.length]} />
                    ))}
                  </Pie>
                  <Tooltip formatter={(v: number) => formatInr(v)} />
                </PieChart>
              </ResponsiveContainer>
            </div>
          )}
        </div>
      </div>

      {/* Variance Alerts & Recent Activity */}
      <div className="grid lg:grid-cols-2 gap-6">
        <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          <div className="px-5 py-3.5 border-b border-slate-200 flex items-center justify-between">
            <h3 className="text-sm font-semibold text-slate-900">Production Variance Alerts (&gt; 3%)</h3>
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
                      {a.runNumber} â€¢ {a.alertType}: {a.itemName}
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
                      {t.type} â€¢ {t.referenceNumber}
                    </div>
                    <div className="text-slate-500">
                      {t.partyOrProduct} â€¢ {t.date}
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
