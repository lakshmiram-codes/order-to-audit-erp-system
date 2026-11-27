import React, { useEffect, useState } from 'react';
import { Download, FileSpreadsheet, FileText } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Customer, Product, ReportTable, Supplier } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, LoadingSpinner } from '../../components/ui';

const REPORT_LIST = [
  { key: 'SALES_REGISTER', label: '1. Sales Register' },
  { key: 'CUSTOMER_SALES', label: '2. Customer-wise Sales' },
  { key: 'PRODUCT_SALES', label: '3. Product-wise Sales' },
  { key: 'GST_SUMMARY', label: '4. GST Outward Summary (GSTR-1/3B)' },
  { key: 'PURCHASE_REGISTER', label: '5. Purchase Register' },
  { key: 'RAW_STOCK_SUMMARY', label: '6. Raw Material Closing Stock' },
  { key: 'PACKAGING_STOCK_SUMMARY', label: '7. Packaging Closing Stock' },
  { key: 'FG_STOCK_SUMMARY', label: '8. Finished Goods Closing Stock' },
  { key: 'STOCK_LEDGER', label: '9. Stock Ledger' },
  { key: 'PRODUCTION_REPORT', label: '10. Production Report' },
  { key: 'CONSUMPTION_VARIANCE', label: '11. Planned vs Actual Consumption' },
  { key: 'YIELD_WASTAGE', label: '12. Yield & Wastage' },
  { key: 'COST_PER_PACKET', label: '13. Cost per Packet & Variance' },
  { key: 'PAYMENTS_COLLECTIONS', label: '14. Payments & Collections' },
  { key: 'OUTSTANDING_RECEIVABLES', label: '15. Outstanding Receivables' },
  { key: 'RECEIVABLES_AGEING', label: '16. Receivables Ageing' },
];

export default function ReportsCenterPage() {
  const { hasRole } = useAuth();
  const canLoadCustomers = hasRole('ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR');
  const canLoadSuppliers = hasRole('ADMIN', 'OWNER', 'ACCOUNTANT_AUDITOR', 'PRODUCTION_SUPERVISOR');

  const [selectedKey, setSelectedKey] = useState('SALES_REGISTER');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [month, setMonth] = useState('');
  const [financialYear, setFinancialYear] = useState('');
  const [customerId, setCustomerId] = useState('');
  const [supplierId, setSupplierId] = useState('');
  const [productId, setProductId] = useState('');

  const [customers, setCustomers] = useState<Customer[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [products, setProducts] = useState<Product[]>([]);

  const [report, setReport] = useState<ReportTable | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    Promise.all([
      canLoadCustomers ? api.get<ApiResponse<Customer[]>>('/customers').then((r) => setCustomers(r.data.data)).catch(() => {}) : Promise.resolve(),
      canLoadSuppliers ? api.get<ApiResponse<Supplier[]>>('/suppliers').then((r) => setSuppliers(r.data.data)).catch(() => {}) : Promise.resolve(),
      api.get<ApiResponse<Product[]>>('/products').then((r) => setProducts(r.data.data)).catch(() => {}),
    ]);
  }, []);

  const buildParams = (extra?: Record<string, string>) => {
    const params: Record<string, string> = { ...(extra || {}) };
    if (fromDate) params.fromDate = fromDate;
    if (toDate) params.toDate = toDate;
    if (month) params.month = month;
    if (financialYear) params.financialYear = financialYear;
    if (customerId) params.customerId = customerId;
    if (supplierId) params.supplierId = supplierId;
    if (productId) params.productId = productId;
    return params;
  };

  const loadReport = async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await api.get<ApiResponse<ReportTable>>(`/reports/${selectedKey}`, { params: buildParams() });
      setReport(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadReport();
  }, [selectedKey, fromDate, toDate, month, financialYear, customerId, supplierId, productId]);

  const downloadExport = async (format: 'csv' | 'xlsx' | 'pdf') => {
    try {
      const res = await api.get(`/reports/${selectedKey}/export`, {
        params: buildParams({ format }),
        responseType: 'blob',
      });
      const url = URL.createObjectURL(new Blob([res.data]));
      const a = document.createElement('a');
      a.href = url;
      a.download = `${selectedKey.toLowerCase()}.${format}`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const clearFilters = () => {
    setFromDate('');
    setToDate('');
    setMonth('');
    setFinancialYear('');
    setCustomerId('');
    setSupplierId('');
    setProductId('');
  };

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-bold text-slate-900">Reports &amp; Audit Export Center</h1>
        <p className="text-sm text-slate-500">
          All 16 mandatory audit reports backed by persisted database transactions with multi-axis filters
        </p>
      </div>

      {/* Filters Toolbar */}
      <div className="bg-white rounded-lg border border-slate-200 p-4 shadow-sm grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-8 gap-2.5 text-xs items-end">
        <div>
          <label className="block font-semibold text-slate-600 mb-1">From Date</label>
          <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg" />
        </div>
        <div>
          <label className="block font-semibold text-slate-600 mb-1">To Date</label>
          <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg" />
        </div>
        <div>
          <label className="block font-semibold text-slate-600 mb-1">Month</label>
          <input type="month" value={month} onChange={(e) => setMonth(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg" />
        </div>
        <div>
          <label className="block font-semibold text-slate-600 mb-1">Financial Year</label>
          <select value={financialYear} onChange={(e) => setFinancialYear(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg">
            <option value="">All FY</option>
            <option value="2025-26">2025-26</option>
            <option value="2026-27">2026-27</option>
            <option value="2027-28">2027-28</option>
          </select>
        </div>
        {canLoadCustomers && (
          <div>
            <label className="block font-semibold text-slate-600 mb-1">Customer</label>
            <select value={customerId} onChange={(e) => setCustomerId(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg">
              <option value="">All Customers</option>
              {customers.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
          </div>
        )}
        {canLoadSuppliers && (
          <div>
            <label className="block font-semibold text-slate-600 mb-1">Supplier</label>
            <select value={supplierId} onChange={(e) => setSupplierId(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg">
              <option value="">All Suppliers</option>
              {suppliers.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
            </select>
          </div>
        )}
        <div>
          <label className="block font-semibold text-slate-600 mb-1">Product</label>
          <select value={productId} onChange={(e) => setProductId(e.target.value)} className="w-full px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg">
            <option value="">All Products</option>
            {products.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </select>
        </div>
        <div>
          <button
            type="button"
            onClick={clearFilters}
            className="w-full px-3 py-1.5 bg-slate-100 hover:bg-slate-200 text-slate-700 font-semibold rounded-lg border border-slate-300"
          >
            Reset Filters
          </button>
        </div>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

      <div className="grid lg:grid-cols-12 gap-5">
        {/* Report Selector */}
        <div className="lg:col-span-3 bg-white rounded-lg border border-slate-200 p-3 shadow-sm space-y-1 h-fit">
          {REPORT_LIST.map((r) => (
            <button
              key={r.key}
              onClick={() => setSelectedKey(r.key)}
              className={`w-full text-left px-3 py-2 rounded-lg text-xs font-medium transition-colors ${
                selectedKey === r.key
                  ? 'bg-blue-600 text-white'
                  : 'text-slate-700 hover:bg-slate-100'
              }`}
            >
              {r.label}
            </button>
          ))}
        </div>

        {/* Report Content */}
        <div className="lg:col-span-9 bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
          {loading ? (
            <LoadingSpinner />
          ) : report ? (
            <div>
              <div className="px-5 py-4 border-b border-slate-200 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="font-bold text-slate-900">{report.title}</h2>
                  <p className="text-xs text-slate-500">{report.subtitle}</p>
                </div>
                <div className="flex flex-wrap gap-2">
                  <button
                    onClick={() => downloadExport('csv')}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 border border-slate-300 rounded-lg text-xs font-medium hover:bg-slate-50"
                  >
                    <Download className="w-3.5 h-3.5" /> CSV
                  </button>
                  <button
                    onClick={() => downloadExport('xlsx')}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 border border-emerald-300 bg-emerald-50 text-emerald-800 rounded-lg text-xs font-medium hover:bg-emerald-100"
                  >
                    <FileSpreadsheet className="w-3.5 h-3.5" /> Excel (.xlsx)
                  </button>
                  <button
                    onClick={() => downloadExport('pdf')}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 border border-blue-300 bg-blue-50 text-blue-800 rounded-lg text-xs font-medium hover:bg-blue-100"
                  >
                    <FileText className="w-3.5 h-3.5" /> PDF
                  </button>
                </div>
              </div>

              {report.totals && Object.keys(report.totals).length > 0 && (
                <div className="px-5 py-2.5 bg-slate-50 border-b border-slate-200 flex flex-wrap gap-3 text-xs">
                  {Object.entries(report.totals).map(([k, v]) => (
                    <span key={k} className="px-2.5 py-1 bg-white border border-slate-200 rounded font-medium text-slate-700">
                      <span className="text-slate-500">{k}:</span>{' '}
                      <span className="font-semibold text-slate-900">{String(v)}</span>
                    </span>
                  ))}
                </div>
              )}

              <div className="overflow-x-auto">
                <table className="w-full text-xs text-left">
                  <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
                    <tr>
                      {report.columns.map((c) => (
                        <th key={c} className="px-4 py-3 whitespace-nowrap">{c}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {report.rows.length === 0 ? (
                      <tr>
                        <td colSpan={report.columns.length} className="px-4 py-8 text-center text-slate-400">
                          No rows for this report / filter selection.
                        </td>
                      </tr>
                    ) : (
                      report.rows.map((row, idx) => (
                        <tr key={idx} className="hover:bg-slate-50">
                          {row.map((cell, ci) => (
                            <td key={ci} className="px-4 py-2.5 whitespace-nowrap">{cell}</td>
                          ))}
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          ) : null}
        </div>
      </div>
    </div>
  );
}
