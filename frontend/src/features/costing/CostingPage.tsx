import React, { useEffect, useState } from 'react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, CostingRecord } from '../../types';
import { AlertBanner, formatInr, formatQty, LoadingSpinner } from '../../components/ui';

export default function CostingPage() {
  const [records, setRecords] = useState<CostingRecord[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api
      .get<ApiResponse<CostingRecord[]>>('/costing')
      .then((res) => setRecords(res.data.data))
      .catch((err) => setError(extractErrorMessage(err)))
      .finally(() => setLoading(false));
  }, []);

  if (loading) return <LoadingSpinner />;
  if (error) return <AlertBanner type="error" message={error} />;

  return (
    <div className="space-y-5">
      <div>
        <h1 className="text-xl font-bold text-slate-900">Production Costing &amp; Margin Estimates</h1>
        <p className="text-sm text-slate-500">
          Weighted average raw material &amp; packaging valuation + direct run overheads allocated across actual good packets produced
        </p>
      </div>

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="overflow-x-auto">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-4 py-3">Run No</th>
                <th className="px-4 py-3">Date</th>
                <th className="px-4 py-3">Product</th>
                <th className="px-4 py-3 text-right">Raw Mat</th>
                <th className="px-4 py-3 text-right">Packaging</th>
                <th className="px-4 py-3 text-right">Labour</th>
                <th className="px-4 py-3 text-right">Gas/Power</th>
                <th className="px-4 py-3 text-right">Total Cost</th>
                <th className="px-4 py-3 text-right">Good Output</th>
                <th className="px-4 py-3 text-right">Cost / Pkt</th>
                <th className="px-4 py-3 text-right">Price (Ex-Tax)</th>
                <th className="px-4 py-3 text-right">Est. Margin</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {records.length === 0 ? (
                <tr><td colSpan={12} className="px-4 py-8 text-center text-slate-400">No posted production runs yet.</td></tr>
              ) : (
                records.map((c) => (
                  <tr key={c.id}>
                    <td className="px-4 py-3 font-mono font-semibold">{c.runNumber}</td>
                    <td className="px-4 py-3">{c.productionDate}</td>
                    <td className="px-4 py-3 font-medium">{c.productName}</td>
                    <td className="px-4 py-3 text-right">{formatInr(c.rawMaterialCost)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(c.packagingCost)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(c.labourCost)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(c.gasPowerCost)}</td>
                    <td className="px-4 py-3 text-right font-bold">{formatInr(c.totalProductionCost)}</td>
                    <td className="px-4 py-3 text-right">{formatQty(c.goodOutputQty)}</td>
                    <td className="px-4 py-3 text-right font-bold text-blue-700">â‚¹{Number(c.costPerPacket).toFixed(4)}</td>
                    <td className="px-4 py-3 text-right">{formatInr(c.sellingPricePerPacket)}</td>
                    <td className="px-4 py-3 text-right font-semibold text-emerald-700">
                      {formatInr(c.estimatedMarginPerPacket)} ({c.estimatedMarginPct}%)
                    </td>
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
