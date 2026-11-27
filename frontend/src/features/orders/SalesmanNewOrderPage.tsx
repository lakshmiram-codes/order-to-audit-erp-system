import React, { useEffect, useState } from 'react';
import { ShoppingCart, Plus, Trash2, CloudOff, RefreshCw, Check } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, Customer, Product, ProductPackSize } from '../../types';
import { AlertBanner, formatInr, formatQty, LoadingSpinner } from '../../components/ui';
import {
  getPendingOfflineOrders,
  OfflineOrderPayload,
  queueOfflineOrder,
  removeOfflineOrder,
} from '../../utils/offlineQueue';
import { useNavigate } from 'react-router-dom';

interface OrderLineInput {
  productId: number;
  packSizeId?: number;
  quantity: number;
}

export default function SalesmanNewOrderPage() {
  const navigate = useNavigate();
  const [customers, setCustomers] = useState<Customer[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [customerId, setCustomerId] = useState<number | ''>('');
  const [requestedDeliveryDate, setRequestedDeliveryDate] = useState('');
  const [notes, setNotes] = useState('');
  const [lines, setLines] = useState<OrderLineInput[]>([{ productId: 0, quantity: 1 }]);
  const [resolvedPrices, setResolvedPrices] = useState<Record<string, number>>({});
  const [pendingOffline, setPendingOffline] = useState<OfflineOrderPayload[]>([]);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [syncing, setSyncing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);

  const loadMasterData = async () => {
    setLoading(true);
    try {
      const [custRes, prodRes, offline] = await Promise.all([
        api.get<ApiResponse<Customer[]>>('/customers', { params: { active: true } }),
        api.get<ApiResponse<Product[]>>('/products', { params: { activeOnly: true } }),
        getPendingOfflineOrders(),
      ]);
      const activeCustomers = custRes.data.data.filter((c) => c.active);
      const activeFinishedProducts = prodRes.data.data.filter((p) => p.active && p.productType === 'FINISHED_GOOD');
      setCustomers(activeCustomers);
      setProducts(activeFinishedProducts);
      setPendingOffline(offline);
      if (activeCustomers.length > 0 && customerId === '') {
        setCustomerId(activeCustomers[0].id);
      }
      if (activeFinishedProducts.length > 0) {
        const firstProd = activeFinishedProducts[0];
        const activePacks = firstProd.packSizes?.filter((ps) => ps.active) ?? [];
        setLines([{ productId: firstProd.id, packSizeId: activePacks[0]?.id, quantity: 1 }]);
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadMasterData();
  }, []);

  useEffect(() => {
    if (!customerId) return;
    lines.forEach(async (line) => {
      if (line.productId > 0) {
        const priceKey = `${customerId}-${line.productId}-${line.packSizeId ?? 'base'}`;
        try {
          const res = await api.get<ApiResponse<{ unitPrice: number }>>(
            `/customers/${customerId}/price/${line.productId}`,
            { params: line.packSizeId ? { packSizeId: line.packSizeId } : undefined }
          );
          setResolvedPrices((prev) => ({ ...prev, [priceKey]: res.data.data.unitPrice }));
        } catch {
          // fallback to pack/base price
        }
      }
    });
  }, [customerId, lines]);

  const syncOfflineQueue = async () => {
    if (!navigator.onLine) {
      setError('Cannot sync while offline.');
      return;
    }
    setSyncing(true);
    setError(null);
    let syncedCount = 0;
    try {
      const queue = await getPendingOfflineOrders();
      for (const item of queue) {
        await api.post('/orders', {
          customerId: item.customerId,
          orderDate: item.orderDate,
          notes: item.notes,
          idempotencyKey: item.idempotencyKey,
          items: item.items.map((i) => ({ productId: i.productId, packSizeId: i.packSizeId, quantity: i.quantity })),
        });
        await removeOfflineOrder(item.idempotencyKey);
        syncedCount++;
      }
      setPendingOffline(await getPendingOfflineOrders());
      if (syncedCount > 0) {
        setSuccess(`Synchronized ${syncedCount} offline order(s) to factory!`);
      }
    } catch (err) {
      setError('Sync failed: ' + extractErrorMessage(err));
    } finally {
      setSyncing(false);
    }
  };

  useEffect(() => {
    const handler = () => {
      syncOfflineQueue();
    };
    window.addEventListener('online', handler);
    return () => window.removeEventListener('online', handler);
  }, []);

  const selectedCustomer = customers.find((c) => c.id === Number(customerId));

  const getPackSize = (productId: number, packSizeId?: number): ProductPackSize | undefined => {
    const prod = products.find((p) => p.id === productId);
    return prod?.packSizes?.find((ps) => ps.id === packSizeId);
  };

  const getUnitPrice = (line: OrderLineInput) => {
    const prod = products.find((p) => p.id === line.productId);
    const pack = getPackSize(line.productId, line.packSizeId);
    const priceKey = `${customerId}-${line.productId}-${line.packSizeId ?? 'base'}`;
    if (resolvedPrices[priceKey] !== undefined) return resolvedPrices[priceKey];
    return pack?.sellingPrice ?? prod?.baseSellingPrice ?? 0;
  };

  const subtotal = lines.reduce((acc, l) => acc + (Number(l.quantity) || 0) * getUnitPrice(l), 0);
  const estTax = lines.reduce((acc, l) => {
    const prod = products.find((p) => p.id === l.productId);
    const rate = prod?.gstRate ?? 5;
    return acc + ((Number(l.quantity) || 0) * getUnitPrice(l) * rate) / 100;
  }, 0);

  const submitOrder = async (submitImmediately: boolean) => {
    setError(null);
    setSuccess(null);
    if (!customerId) {
      setError('Please select a customer');
      return;
    }
    const validLines = lines.filter((l) => l.productId > 0 && l.quantity > 0);
    if (validLines.length === 0) {
      setError('Add at least one product with quantity > 0');
      return;
    }

    const idempotencyKey = crypto.randomUUID ? crypto.randomUUID() : `ord-${Date.now()}`;
    setSubmitting(true);

    if (!navigator.onLine) {
      await queueOfflineOrder({
        idempotencyKey,
        customerId: Number(customerId),
        customerName: selectedCustomer?.name || 'Customer',
        orderDate: new Date().toISOString().slice(0, 10),
        notes,
        items: validLines.map((l) => ({
          productId: l.productId,
          packSizeId: l.packSizeId,
          productName: products.find((p) => p.id === l.productId)?.name || 'Product',
          quantity: l.quantity,
          unitPrice: getUnitPrice(l),
        })),
        createdAt: new Date().toISOString(),
      });
      setPendingOffline(await getPendingOfflineOrders());
      setSuccess('Network offline: Order saved safely in IndexedDB and will auto-sync when online.');
      setSubmitting(false);
      return;
    }

    try {
      const res = await api.post<ApiResponse<{ id: number; orderNumber: string; status: string }>>('/orders', {
        customerId: Number(customerId),
        requestedDeliveryDate: requestedDeliveryDate || undefined,
        notes,
        idempotencyKey,
        submitImmediately,
        items: validLines.map((l) => ({
          productId: l.productId,
          packSizeId: l.packSizeId,
          quantity: Number(l.quantity),
        })),
      });
      setSuccess(
        submitImmediately
          ? `Order ${res.data.data.orderNumber} submitted to factory!`
          : `Order ${res.data.data.orderNumber} saved as DRAFT.`
      );
      setNotes('');
      setRequestedDeliveryDate('');
      setTimeout(() => navigate(`/orders/${res.data.data.id}`), 750);
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    await submitOrder(true);
  };

  if (loading) return <LoadingSpinner />;

  return (
    <div className="max-w-2xl mx-auto space-y-5">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-bold text-slate-900 flex items-center gap-2">
            <ShoppingCart className="w-5 h-5 text-blue-600" /> Quick Field Order
          </h1>
          <p className="text-xs text-slate-500">Mobile-ready order entry — works online or offline via IndexedDB</p>
        </div>
        {pendingOffline.length > 0 && (
          <button
            type="button"
            onClick={syncOfflineQueue}
            disabled={syncing}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-amber-100 text-amber-800 border border-amber-300 text-xs font-semibold"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${syncing ? 'animate-spin' : ''}`} />
            Sync {pendingOffline.length} Offline
          </button>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {pendingOffline.length > 0 && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-3 text-xs text-amber-900 space-y-1">
          <div className="font-semibold flex items-center gap-1.5">
            <CloudOff className="w-4 h-4" /> Pending Offline Orders ({pendingOffline.length})
          </div>
          {pendingOffline.map((o) => (
            <div key={o.idempotencyKey} className="flex justify-between">
              <span>{o.customerName}</span>
              <span>{o.items.map((i) => `${i.productName} × ${i.quantity}`).join(', ')}</span>
            </div>
          ))}
        </div>
      )}

      <form onSubmit={handleSubmit} className="bg-white rounded-lg border border-slate-200 shadow-sm p-5 space-y-5">
        <div>
          <label className="block text-xs font-semibold uppercase text-slate-600 mb-1.5">Customer</label>
          <select
            value={customerId}
            onChange={(e) => setCustomerId(Number(e.target.value))}
            className="w-full px-3 py-2.5 border border-slate-300 rounded-lg text-sm bg-white focus:ring-2 focus:ring-blue-500"
          >
            {customers.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name} ({c.customerType} • {c.state})
              </option>
            ))}
          </select>
          {selectedCustomer && (
            <div className="mt-1.5 text-xs text-slate-500">
              GST Type: <span className="font-semibold text-slate-700">{selectedCustomer.stateCode === '33' ? 'CGST + SGST (Tamil Nadu)' : `IGST (${selectedCustomer.state})`}</span>
            </div>
          )}
        </div>

        <div className="space-y-3">
          <div className="flex items-center justify-between">
            <label className="text-xs font-semibold uppercase text-slate-600">Products, Pack Sizes &amp; Quantities</label>
            <button
              type="button"
              onClick={() => {
                const first = products[0];
                setLines([...lines, { productId: first?.id || 0, packSizeId: first?.packSizes?.[0]?.id, quantity: 1 }]);
              }}
              className="inline-flex items-center gap-1 text-xs font-semibold text-blue-600 hover:text-blue-700"
            >
              <Plus className="w-3.5 h-3.5" /> Add Product
            </button>
          </div>

          {lines.map((line, idx) => {
            const prod = products.find((p) => p.id === line.productId);
            const price = getUnitPrice(line);
            const selectedPack = getPackSize(line.productId, line.packSizeId);
            return (
              <div key={idx} className="p-3 bg-slate-50 rounded-lg border border-slate-200 space-y-2">
                <div className="flex gap-2">
                  <select
                    value={line.productId}
                    onChange={(e) => {
                      const nextPid = Number(e.target.value);
                      const nextProd = products.find((p) => p.id === nextPid);
                      const next = [...lines];
                      next[idx].productId = nextPid;
                      next[idx].packSizeId = nextProd?.packSizes?.[0]?.id;
                      setLines(next);
                    }}
                    className="flex-1 px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
                  >
                    {products.map((p) => (
                      <option key={p.id} value={p.id}>
                        {p.name}
                      </option>
                    ))}
                  </select>
                  {prod?.packSizes && prod.packSizes.length > 0 && (
                    <select
                      value={line.packSizeId ?? ''}
                      onChange={(e) => {
                        const next = [...lines];
                        next[idx].packSizeId = e.target.value ? Number(e.target.value) : undefined;
                        setLines(next);
                      }}
                      className="w-40 px-2.5 py-2 border border-slate-300 rounded-lg text-sm bg-white"
                    >
                      {prod.packSizes.filter((ps) => ps.active).map((ps) => (
                        <option key={ps.id} value={ps.id}>
                          {ps.packLabel} ({formatInr(ps.sellingPrice)} • {formatQty(ps.availableStock)} avail)
                        </option>
                      ))}
                    </select>
                  )}
                  {lines.length > 1 && (
                    <button
                      type="button"
                      onClick={() => setLines(lines.filter((_, i) => i !== idx))}
                      className="p-2 text-rose-600 hover:bg-rose-50 rounded-lg"
                    >
                      <Trash2 className="w-4 h-4" />
                    </button>
                  )}
                </div>
                <div className="grid grid-cols-3 gap-2 items-center text-xs">
                  <div>
                    <span className="text-slate-500 block mb-0.5">Qty ({prod?.unitCode || 'packet'})</span>
                    <input
                      type="number"
                      min="1"
                      step="1"
                      value={line.quantity}
                      onChange={(e) => {
                        const next = [...lines];
                        next[idx].quantity = Number(e.target.value);
                        setLines(next);
                      }}
                      className="w-full px-2.5 py-1.5 border border-slate-300 rounded-md bg-white text-sm font-semibold"
                    />
                  </div>
                  <div>
                    <span className="text-slate-500 block mb-0.5">Unit Price {selectedPack ? `(${selectedPack.packLabel})` : ''}</span>
                    <div className="font-semibold text-slate-800 py-1.5">{formatInr(price)}</div>
                  </div>
                  <div className="text-right">
                    <span className="text-slate-500 block mb-0.5">Line Subtotal</span>
                    <div className="font-bold text-slate-900 py-1.5">{formatInr((line.quantity || 0) * price)}</div>
                  </div>
                </div>
              </div>
            );
          })}
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <div>
            <label className="block text-xs font-semibold uppercase text-slate-600 mb-1">Requested Delivery Date</label>
            <input
              type="date"
              value={requestedDeliveryDate}
              onChange={(e) => setRequestedDeliveryDate(e.target.value)}
              className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white"
            />
          </div>
          <div>
            <label className="block text-xs font-semibold uppercase text-slate-600 mb-1">Remarks / Notes (Optional)</label>
            <input
              value={notes}
              onChange={(e) => setNotes(e.target.value)}
              placeholder="Delivery preference or scheme note"
              className="w-full px-3 py-2 border border-slate-300 rounded-lg text-sm"
            />
          </div>
        </div>

        <div className="bg-slate-50 border border-slate-200 text-slate-900 rounded-lg p-4 space-y-1.5 text-sm">
          <div className="flex justify-between text-slate-600">
            <span>Subtotal (Taxable)</span>
            <span>{formatInr(subtotal)}</span>
          </div>
          <div className="flex justify-between text-slate-600">
            <span>Est. GST (5%)</span>
            <span>{formatInr(estTax)}</span>
          </div>
          <div className="flex justify-between font-bold text-base pt-1.5 border-t border-slate-200">
            <span>Estimated Total</span>
            <span className="text-blue-700">{formatInr(subtotal + estTax)}</span>
          </div>
        </div>

        <div className="flex flex-col sm:flex-row gap-2.5">
          {navigator.onLine && (
            <button
              type="button"
              disabled={submitting}
              onClick={() => submitOrder(false)}
              className="sm:w-44 py-2.5 px-4 bg-white hover:bg-slate-50 border border-slate-300 text-slate-700 font-semibold rounded-lg text-sm"
            >
              Save as Draft
            </button>
          )}
          <button
            type="submit"
            disabled={submitting}
            className="flex-1 py-2.5 bg-blue-600 hover:bg-blue-700 disabled:bg-blue-400 text-white font-semibold rounded-lg text-sm flex items-center justify-center gap-2"
          >
            <Check className="w-4 h-4" />
            {submitting ? 'Submitting Order...' : navigator.onLine ? 'Submit Order to Factory' : 'Save Order Offline'}
          </button>
        </div>
      </form>
    </div>
  );
}
