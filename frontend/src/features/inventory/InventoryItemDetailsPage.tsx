import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, AlertTriangle, Package, Layers } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, InventoryItemDetails } from '../../types';
import { AlertBanner, formatInr, formatQty, KpiCard, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function InventoryItemDetailsPage() {
  const { id } = useParams();
  const [details, setDetails] = useState<InventoryItemDetails | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const load = async () => {
      setLoading(true);
      setError(null);
      try {
        const res = await api.get<ApiResponse<InventoryItemDetails>>(`/inventory/items/${id}`);
        setDetails(res.data.data);
      } catch (err) {
        setError(extractErrorMessage(err));
      } finally {
        setLoading(false);
      }
    };
    load();
  }, [id]);

  if (loading) return <LoadingSpinner label="Loading inventory item details..." />;
  if (error || !details) {
    return (
      <div className="space-y-4">
        <Link to="/inventory" className="inline-flex items-center gap-1.5 text-sm text-blue-600 hover:underline">
          <ArrowLeft className="w-4 h-4" /> Back to Inventory
        </Link>
        <AlertBanner type="error" message={error || 'Inventory item not found'} />
      </div>
    );
  }

  const { item, recentMovements } = details;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <Link to="/inventory" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-600 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Back to Inventory
          </Link>
          <div className="flex flex-wrap items-center gap-2.5">
            <h1 className="text-xl font-bold text-slate-900">{item.name}</h1>
            <span className="font-mono text-xs px-2 py-0.5 rounded bg-slate-100 text-slate-700 border border-slate-200">
              {item.code}
            </span>
            <StatusBadge status={item.itemType} />
            {item.packLabel && (
              <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-xs font-medium bg-indigo-50 text-indigo-700 border border-indigo-200">
                <Layers className="w-3 h-3" /> {item.packLabel}
              </span>
            )}
            {!item.active && (
              <span className="px-2 py-0.5 rounded-full text-xs font-medium bg-slate-100 text-slate-600 border border-slate-200">
                INACTIVE
              </span>
            )}
            {item.outOfStock ? (
              <span className="px-2.5 py-0.5 rounded-full text-xs font-medium bg-rose-50 text-rose-700 border border-rose-200">
                OUT OF STOCK
              </span>
            ) : item.lowStock ? (
              <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-medium bg-amber-50 text-amber-700 border border-amber-200">
                <AlertTriangle className="w-3 h-3" /> LOW STOCK
              </span>
            ) : (
              <StatusBadge status="OK" />
            )}
          </div>
        </div>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4">
        <KpiCard
          label="Quantity On Hand"
          value={`${formatQty(item.quantityOnHand)} ${item.unitCode}`}
          subtext={item.packLabel ? `Pack size: ${item.packLabel}` : 'Base tracking unit'}
          accent={item.outOfStock ? 'rose' : item.lowStock ? 'amber' : 'emerald'}
          icon={<Package className="w-4 h-4" />}
        />
        <KpiCard
          label="Weighted Avg Cost"
          value={`${formatInr(item.avgUnitCost)} / ${item.unitCode}`}
          subtext="Calculated from immutable ledger"
          accent="blue"
        />
        <KpiCard
          label="Total Stock Value"
          value={formatInr(item.totalValue)}
          subtext="Current balance valuation"
          accent="slate"
        />
        <KpiCard
          label="Reorder Level"
          value={`${formatQty(item.reorderLevel)} ${item.unitCode}`}
          subtext={item.lowStock ? 'Below or at threshold' : 'Threshold healthy'}
          accent={item.lowStock ? 'amber' : 'slate'}
        />
      </div>

      <div className="bg-white rounded-lg border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-4 py-3 border-b border-slate-200 flex items-center justify-between">
          <div>
            <h2 className="text-sm font-semibold text-slate-900">Recent Stock Ledger Movements</h2>
            <p className="text-xs text-slate-500">Append-only audit trail for {item.code} (latest 50 movements)</p>
          </div>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-3 py-2.5 text-left">Date</th>
                <th className="px-3 py-2.5 text-left">Txn Type</th>
                <th className="px-3 py-2.5 text-right">Qty In</th>
                <th className="px-3 py-2.5 text-right">Qty Out</th>
                <th className="px-3 py-2.5 text-right">Balance After</th>
                <th className="px-3 py-2.5 text-right">Unit Cost</th>
                <th className="px-3 py-2.5 text-right">Total Cost</th>
                <th className="px-3 py-2.5 text-left">Source Doc</th>
                <th className="px-3 py-2.5 text-left">User</th>
                <th className="px-3 py-2.5 text-left">Remarks</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {recentMovements.length === 0 ? (
                <tr>
                  <td colSpan={10} className="px-4 py-6 text-center text-slate-400">
                    No ledger movements recorded for this item yet.
                  </td>
                </tr>
              ) : (
                recentMovements.map((m) => (
                  <tr key={m.id} className="hover:bg-slate-50/70">
                    <td className="px-3 py-2 text-slate-600">{m.transactionDate}</td>
                    <td className="px-3 py-2">
                      <span className="font-mono text-xs px-2 py-0.5 rounded bg-slate-100 text-slate-700">
                        {m.transactionType}
                      </span>
                    </td>
                    <td className="px-3 py-2 text-right font-semibold tabular-nums text-emerald-700">
                      {m.quantityIn > 0 ? `+${formatQty(m.quantityIn)} ${m.unitCode}` : '—'}
                    </td>
                    <td className="px-3 py-2 text-right font-semibold tabular-nums text-rose-700">
                      {m.quantityOut > 0 ? `-${formatQty(m.quantityOut)} ${m.unitCode}` : '—'}
                    </td>
                    <td className="px-3 py-2 text-right font-medium tabular-nums text-slate-900">
                      {formatQty(m.balanceAfter)} {m.unitCode}
                    </td>
                    <td className="px-3 py-2 text-right tabular-nums text-slate-700">{formatInr(m.unitCost)}</td>
                    <td className="px-3 py-2 text-right font-medium tabular-nums text-slate-900">{formatInr(m.totalCost)}</td>
                    <td className="px-3 py-2 text-xs font-mono text-slate-700">
                      {m.sourceDocType === 'PURCHASE' ? (
                        <Link to={`/purchases/${m.sourceDocId}`} className="text-blue-600 hover:underline">
                          {m.sourceDocNumber}
                        </Link>
                      ) : (
                        `${m.sourceDocType}: ${m.sourceDocNumber}`
                      )}
                    </td>
                    <td className="px-3 py-2 text-xs text-slate-600">{m.createdByUsername}</td>
                    <td className="px-3 py-2 text-xs text-slate-500">{m.remarks || '—'}</td>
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
