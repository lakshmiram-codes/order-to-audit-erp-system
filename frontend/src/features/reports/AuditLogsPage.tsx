import React, { useEffect, useState } from 'react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, AuditLogEntry, PageResponse } from '../../types';
import { AlertBanner, LoadingSpinner } from '../../components/ui';

export default function AuditLogsPage() {
  const [logs, setLogs] = useState<AuditLogEntry[]>([]);
  const [entityType, setEntityType] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    try {
      const params: Record<string, string | number> = { page: 0, size: 50 };
      if (entityType) params.entityType = entityType;
      const res = await api.get<ApiResponse<PageResponse<AuditLogEntry>>>('/audit-logs', { params });
      setLogs(res.data.data.content);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [entityType]);

  if (loading && logs.length === 0) return <LoadingSpinner />;

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Immutable Audit Trail</h1>
          <p className="text-sm text-slate-500">Every order edit, invoice, credit note, dispatch, purchase, production run, and stock adjustment</p>
        </div>
        <select
          value={entityType}
          onChange={(e) => setEntityType(e.target.value)}
          className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
        >
          <option value="">All Entities</option>
          <option value="SALES_ORDER">SALES_ORDER</option>
          <option value="INVOICE">INVOICE</option>
          <option value="DISPATCH">DISPATCH</option>
          <option value="PAYMENT">PAYMENT</option>
          <option value="PURCHASE">PURCHASE</option>
          <option value="PRODUCTION_RUN">PRODUCTION_RUN</option>
          <option value="BOM">BOM</option>
          <option value="STOCK_ADJUSTMENT">STOCK_ADJUSTMENT</option>
        </select>
      </div>

      {error && <AlertBanner type="error" message={error} />}

      <div className="bg-white rounded-xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Timestamp</th>
                <th className="px-4 py-3">Actor</th>
                <th className="px-4 py-3">Entity</th>
                <th className="px-4 py-3">Action</th>
                <th className="px-4 py-3">Details</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {logs.map((l) => (
                <tr key={l.id}>
                  <td className="px-4 py-2.5 whitespace-nowrap text-slate-500">{new Date(l.createdAt).toLocaleString()}</td>
                  <td className="px-4 py-2.5 font-mono font-semibold">{l.actorUsername}</td>
                  <td className="px-4 py-2.5">{l.entityType} #{l.entityId}</td>
                  <td className="px-4 py-2.5 font-semibold text-blue-700">{l.action}</td>
                  <td className="px-4 py-2.5">{l.details}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
