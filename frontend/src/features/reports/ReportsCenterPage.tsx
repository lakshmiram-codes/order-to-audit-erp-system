import React, { useEffect, useState } from 'react';
import { Download, FileSpreadsheet, FileText } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, ReportTable } from '../../types';
import { AlertBanner, LoadingSpinner } from '../../components/ui';

const REPORT_LIST = [
  { key: 'SALES_REGISTER', label: '1. Sales Register' },
  { key: 'CUSTOMER_SALES', label: '2. Customer-wise Sales' },
  { key: 'PRODUCT_SALES', label: '3. Product-wise Sales' },
  { key: 'GST_SUMMARY', label: '4. GST Outward Summary (GSTR-1/3B)' },
  { key: 'PURCHASE_REGISTER', label: '5. Purchase Register' },
  { key: 'RAW_STOCK_SUMMARY', label: '6. Raw Material Stock' },
  { key: 'PACKAGING_STOCK_SUMMARY', label: '7. Packaging Stock' },
  { key: 'FG_STOCK_SUMMARY', label: '8. Finished Goods Stock' },
  { key: 'STOCK_LEDGER', label: '9. Stock Ledger' },
  { key: 'PRODUCTION_REPORT', label: '10. Production Report' },
  { key: 'CONSUMPTION_VARIANCE', label: '11. Planned vs Actual Consumption' },
  { key: 'YIELD_WASTAGE', label: '12. Yield & Wastage' },
  { key: 'COST_PER_PACKET', label: '13. Cost per Packet' },
  { key: 'PAYMENTS_COLLECTIONS', label: '14. Payments & Collections' },
  { key: 'OUTSTANDING_RECEIVABLES', label: '15. Outstanding Receivables' },
  { key: 'RECEIVABLES_AGEING', label: '16. Receivables Ageing' },
];

export default function ReportsCenterPage() {
  const [selectedKey, setSelectedKey] = useState('SALES_REGISTER');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [report, setReport] = useState<ReportTable | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadReport = async () => {
    setLoading(true);
    setError(null);
    try {
      const params: Record<string, string> = {};
      if (fromDate) params.fromDate = fromDate;
      if (toDate) params.toDate = toDate;
      const res = await api.get<ApiResponse<ReportTable>>(`/reports/${selectedKey}`, { params });
      setReport(res.data.data);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadReport();
  }, [selectedKey, fromDate, toDate]);

  const downloadExport = async (format: 'csv' | 'xlsx' | 'pdf') => {
    try {
      const params: Record<string, string> = { format };
      if (fromDate) params.fromDate = fromDate;
      if (toDate) params.toDate = toDate;
      const res = await api.get(`/reports/${selectedKey}/export`, { params, responseType: 'blob' });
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

  return (
    <div className="space-y-5">
      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Reports &amp; Audit Export Center</h1>
          <p className="text-sm text-slate-500">All 16 mandatory audit reports backed by persisted database transactions</p>
        </div>
        <div className="flex flex-wrap items-center gap-2 text-xs">
          <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} className="px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg" />
          <span className="text-slate-400">to</span>
          <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} className="px-2.5 py-1.5 bg-white border border-slate-300 rounded-lg" />
        </div>
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}

      <div className="grid lg:grid-cols-12 gap-5">
        {/* Report Selector */}
        <div className="lg:col-span-3 bg-white rounded-xl border border-slate-200 p-3 shadow-sm space-y-1 h-fit">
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
        <div className="lg:col-span-9 bg-white rounded-xl border border-slate-200 shadow-sm overflow-hidden">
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
                          No rows for this report / date filter.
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
