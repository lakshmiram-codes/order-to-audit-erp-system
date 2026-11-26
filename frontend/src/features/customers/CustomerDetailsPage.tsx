import React, { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ArrowLeft, Edit3, Plus, Power } from 'lucide-react';
import { api, extractErrorMessage } from '../../api/client';
import { ApiResponse, AuthUser, Customer, CustomerPrice, CustomerType, Product } from '../../types';
import { useAuth } from '../../contexts/AuthContext';
import { AlertBanner, formatInr, LoadingSpinner, StatusBadge } from '../../components/ui';

export default function CustomerDetailsPage() {
  const { id } = useParams();
  const { hasRole } = useAuth();
  const isAdmin = hasRole('ADMIN');

  const [customer, setCustomer] = useState<Customer | null>(null);
  const [prices, setPrices] = useState<CustomerPrice[]>([]);
  const [products, setProducts] = useState<Product[]>([]);
  const [salesmen, setSalesmen] = useState<{ id: number; fullName: string; username: string }[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [confirmToggle, setConfirmToggle] = useState(false);

  // Edit form
  const [name, setName] = useState('');
  const [customerType, setCustomerType] = useState<CustomerType>('RETAILER');
  const [gstin, setGstin] = useState('');
  const [pan, setPan] = useState('');
  const [contactPerson, setContactPerson] = useState('');
  const [state, setState] = useState('');
  const [stateCode, setStateCode] = useState('');
  const [city, setCity] = useState('');
  const [pincode, setPincode] = useState('');
  const [billingAddress, setBillingAddress] = useState('');
  const [shippingAddress, setShippingAddress] = useState('');
  const [phone, setPhone] = useState('');
  const [email, setEmail] = useState('');
  const [paymentTerms, setPaymentTerms] = useState('Net 30');
  const [creditLimit, setCreditLimit] = useState('0');
  const [assignedSalesmanId, setAssignedSalesmanId] = useState('');

  // Custom pricing form
  const [priceProductId, setPriceProductId] = useState('');
  const [pricePackSizeId, setPricePackSizeId] = useState('');
  const [customPrice, setCustomPrice] = useState('');
  const [effectiveFrom, setEffectiveFrom] = useState(() => new Date().toISOString().slice(0, 10));
  const [effectiveTo, setEffectiveTo] = useState('');

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const [custRes, priceRes, prodRes] = await Promise.all([
        api.get<ApiResponse<Customer>>(`/customers/${id}`),
        api.get<ApiResponse<CustomerPrice[]>>(`/customers/${id}/prices`),
        api.get<ApiResponse<Product[]>>('/products'),
      ]);
      const c = custRes.data.data;
      setCustomer(c);
      setPrices(priceRes.data.data);
      setProducts(prodRes.data.data.filter((p) => p.productType === 'FINISHED_GOOD'));

      setName(c.name);
      setCustomerType(c.customerType);
      setGstin(c.gstin || '');
      setPan(c.pan || '');
      setContactPerson(c.contactPerson || '');
      setState(c.state);
      setStateCode(c.stateCode);
      setCity(c.city || '');
      setPincode(c.pincode || '');
      setBillingAddress(c.billingAddress || '');
      setShippingAddress(c.shippingAddress || '');
      setPhone(c.phone || '');
      setEmail(c.email || '');
      setPaymentTerms(c.paymentTerms || 'Net 30');
      setCreditLimit(String(c.creditLimit));
      setAssignedSalesmanId(c.assignedSalesmanId ? String(c.assignedSalesmanId) : '');

      if (isAdmin) {
        const usersRes = await api.get<ApiResponse<(AuthUser & { id: number })[]>>('/users', {
          params: { role: 'SALESMAN' },
        });
        setSalesmen(usersRes.data.data.map((u) => ({ id: u.id ?? u.userId, fullName: u.fullName, username: u.username })));
      }
    } catch (err) {
      setError(extractErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [id]);

  const handleUpdate = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!customer) return;
    setError(null);
    setSuccess(null);
    try {
      await api.put(`/customers/${customer.id}`, {
        code: customer.code,
        name,
        customerType,
        gstin: gstin || null,
        pan: pan || null,
        contactPerson: contactPerson || null,
        state,
        stateCode,
        phone: phone || null,
        email: email || null,
        creditLimit: Number(creditLimit || 0),
        assignedSalesmanId: assignedSalesmanId ? Number(assignedSalesmanId) : null,
        addressLine1: billingAddress || null,
        shippingAddress: shippingAddress || billingAddress || null,
        city: city || null,
        pincode: pincode || null,
        country: customer.country || 'India',
        paymentTerms: paymentTerms || 'Net 30',
      });
      setSuccess('Customer updated successfully.');
      setEditing(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleToggleStatus = async () => {
    if (!customer) return;
    setError(null);
    try {
      await api.patch(`/customers/${customer.id}/status`, null, { params: { active: !customer.active } });
      setSuccess(`Customer ${customer.active ? 'deactivated' : 'activated'}.`);
      setConfirmToggle(false);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
      setConfirmToggle(false);
    }
  };

  const handleAddPrice = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!customer) return;
    setError(null);
    setSuccess(null);
    try {
      await api.post(`/customers/${customer.id}/prices`, {
        productId: Number(priceProductId),
        packSizeId: pricePackSizeId ? Number(pricePackSizeId) : null,
        customPrice: Number(customPrice),
        effectiveFrom,
        effectiveTo: effectiveTo || null,
      });
      setSuccess('Customer-specific price added.');
      setCustomPrice('');
      setEffectiveTo('');
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const handleTogglePriceStatus = async (priceId: number, currentActive: boolean) => {
    setError(null);
    try {
      await api.patch(`/customers/prices/${priceId}/status`, null, { params: { active: !currentActive } });
      setSuccess(`Customer price ${currentActive ? 'deactivated' : 'activated'}.`);
      load();
    } catch (err) {
      setError(extractErrorMessage(err));
    }
  };

  const selectedProduct = products.find((p) => String(p.id) === priceProductId);

  if (loading) return <LoadingSpinner />;
  if (!customer) {
    return (
      <div className="space-y-4">
        <Link to="/customers" className="inline-flex items-center gap-1.5 text-xs font-medium text-blue-700 hover:underline">
          <ArrowLeft className="w-3.5 h-3.5" /> Back to Customers
        </Link>
        {error && <AlertBanner type="error" message={error} />}
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <Link to="/customers" className="inline-flex items-center gap-1 text-xs font-medium text-blue-700 hover:underline mb-1">
            <ArrowLeft className="w-3.5 h-3.5" /> Customers
          </Link>
          <div className="flex items-center gap-2.5">
            <h1 className="text-xl font-bold text-slate-900">{customer.name}</h1>
            <span className="font-mono text-xs px-2 py-0.5 bg-slate-100 rounded border border-slate-200">{customer.code}</span>
            <StatusBadge status={customer.active ? 'ACTIVE' : 'INACTIVE'} />
          </div>
        </div>
        {isAdmin && (
          <div className="flex items-center gap-2">
            <button
              onClick={() => setEditing((v) => !v)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-white border border-slate-300 hover:bg-slate-50 text-slate-700 rounded-lg text-xs font-semibold"
            >
              <Edit3 className="w-3.5 h-3.5" /> {editing ? 'Cancel Edit' : 'Edit Customer'}
            </button>
            <button
              onClick={() => setConfirmToggle(true)}
              className="inline-flex items-center gap-1.5 px-3 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold"
            >
              <Power className="w-3.5 h-3.5" /> {customer.active ? 'Deactivate' : 'Activate'}
            </button>
          </div>
        )}
      </div>

      {error && <AlertBanner type="error" message={error} onDismiss={() => setError(null)} />}
      {success && <AlertBanner type="success" message={success} onDismiss={() => setSuccess(null)} />}

      {confirmToggle && (
        <div className="bg-amber-50 border border-amber-200 rounded-lg p-4 flex flex-wrap items-center justify-between gap-3">
          <div className="text-xs text-amber-900">
            Are you sure you want to {customer.active ? 'deactivate' : 'activate'} <strong>{customer.name}</strong>?
          </div>
          <div className="flex gap-2">
            <button onClick={() => setConfirmToggle(false)} className="px-3 py-1.5 bg-white border border-slate-300 rounded-md text-xs">
              Cancel
            </button>
            <button onClick={handleToggleStatus} className="px-3 py-1.5 bg-blue-600 text-white rounded-md text-xs font-semibold">
              Confirm
            </button>
          </div>
        </div>
      )}

      {editing && isAdmin ? (
        <form onSubmit={handleUpdate} className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
          <h2 className="text-sm font-semibold text-slate-900">Update Customer Details</h2>
          <div className="grid sm:grid-cols-3 gap-3">
            <input value={name} onChange={(e) => setName(e.target.value)} placeholder="Customer Name *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={customerType} onChange={(e) => setCustomerType(e.target.value as CustomerType)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="RETAILER">RETAILER</option>
              <option value="DISTRIBUTOR">DISTRIBUTOR</option>
              <option value="WHOLESALER">WHOLESALER</option>
              <option value="OTHER">OTHER</option>
            </select>
            <input value={gstin} onChange={(e) => setGstin(e.target.value)} placeholder="GSTIN" className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input value={pan} onChange={(e) => setPan(e.target.value)} placeholder="PAN" className="px-3 py-2 border border-slate-300 rounded-lg text-sm font-mono" />
            <input value={contactPerson} onChange={(e) => setContactPerson(e.target.value)} placeholder="Contact Person" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={state} onChange={(e) => setState(e.target.value)} placeholder="State *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={stateCode} onChange={(e) => setStateCode(e.target.value)} placeholder="State Code *" required className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={city} onChange={(e) => setCity(e.target.value)} placeholder="City" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={pincode} onChange={(e) => setPincode(e.target.value)} placeholder="PIN Code" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="Phone" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="Email" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={billingAddress} onChange={(e) => setBillingAddress(e.target.value)} placeholder="Billing Address" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={shippingAddress} onChange={(e) => setShippingAddress(e.target.value)} placeholder="Shipping Address" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input value={paymentTerms} onChange={(e) => setPaymentTerms(e.target.value)} placeholder="Payment Terms" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <input type="number" min="0" step="0.01" value={creditLimit} onChange={(e) => setCreditLimit(e.target.value)} placeholder="Credit Limit" className="px-3 py-2 border border-slate-300 rounded-lg text-sm" />
            <select value={assignedSalesmanId} onChange={(e) => setAssignedSalesmanId(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-lg text-sm bg-white">
              <option value="">-- Unassigned --</option>
              {salesmen.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.fullName} ({s.username})
                </option>
              ))}
            </select>
          </div>
          <button type="submit" className="px-4 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-lg text-xs font-semibold">
            Save Changes
          </button>
        </form>
      ) : (
        <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm grid sm:grid-cols-3 gap-4 text-xs">
          <div><span className="text-slate-500 block">Customer Type</span><span className="font-semibold text-slate-900">{customer.customerType}</span></div>
          <div><span className="text-slate-500 block">GSTIN</span><span className="font-mono font-medium">{customer.gstin || '-'}</span></div>
          <div><span className="text-slate-500 block">PAN</span><span className="font-mono font-medium">{customer.pan || '-'}</span></div>
          <div><span className="text-slate-500 block">Contact Person</span><span className="font-medium">{customer.contactPerson || '-'}</span></div>
          <div><span className="text-slate-500 block">Mobile / Phone</span><span className="font-medium">{customer.phone || '-'}</span></div>
          <div><span className="text-slate-500 block">Email</span><span className="font-medium">{customer.email || '-'}</span></div>
          <div><span className="text-slate-500 block">State &amp; Code</span><span className="font-medium">{customer.state} ({customer.stateCode})</span></div>
          <div><span className="text-slate-500 block">City / PIN / Country</span><span className="font-medium">{[customer.city, customer.pincode, customer.country].filter(Boolean).join(', ') || '-'}</span></div>
          <div><span className="text-slate-500 block">Assigned Salesman</span><span className="font-medium">{customer.assignedSalesmanName || '-'}</span></div>
          <div><span className="text-slate-500 block">Payment Terms</span><span className="font-medium">{customer.paymentTerms || 'Net 30'}</span></div>
          <div><span className="text-slate-500 block">Credit Limit</span><span className="font-semibold text-slate-900">{formatInr(customer.creditLimit)}</span></div>
          <div><span className="text-slate-500 block">Billing Address</span><span className="font-medium">{customer.billingAddress || '-'}</span></div>
          <div className="sm:col-span-3"><span className="text-slate-500 block">Shipping Address</span><span className="font-medium">{customer.shippingAddress || '-'}</span></div>
        </div>
      )}

      {/* Customer-Specific Pricing Section */}
      <div className="bg-white rounded-lg border border-slate-200 p-5 shadow-sm space-y-4">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-sm font-semibold text-slate-900">Customer-Specific Pricing</h2>
            <p className="text-xs text-slate-500">Contract rates override default product prices for active effective dates</p>
          </div>
        </div>

        {isAdmin && (
          <form onSubmit={handleAddPrice} className="bg-slate-50 border border-slate-200 rounded-lg p-3.5 grid sm:grid-cols-6 gap-2.5 items-end">
            <select
              value={priceProductId}
              onChange={(e) => {
                setPriceProductId(e.target.value);
                setPricePackSizeId('');
              }}
              required
              className="sm:col-span-2 px-3 py-2 border border-slate-300 rounded-md text-xs bg-white"
            >
              <option value="">-- Select Product --</option>
              {products.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name} ({p.sku})
                </option>
              ))}
            </select>
            <select
              value={pricePackSizeId}
              onChange={(e) => setPricePackSizeId(e.target.value)}
              className="px-3 py-2 border border-slate-300 rounded-md text-xs bg-white"
            >
              <option value="">All Pack Sizes</option>
              {(selectedProduct?.packSizes || []).map((ps) => (
                <option key={ps.id} value={ps.id}>
                  {ps.packLabel}
                </option>
              ))}
            </select>
            <input
              type="number"
              min="0"
              step="0.01"
              required
              value={customPrice}
              onChange={(e) => setCustomPrice(e.target.value)}
              placeholder="Custom Price"
              className="px-3 py-2 border border-slate-300 rounded-md text-xs"
            />
            <input type="date" required value={effectiveFrom} onChange={(e) => setEffectiveFrom(e.target.value)} className="px-3 py-2 border border-slate-300 rounded-md text-xs" />
            <div className="flex gap-2">
              <input type="date" value={effectiveTo} onChange={(e) => setEffectiveTo(e.target.value)} title="Effective To (Optional)" className="w-full px-2 py-2 border border-slate-300 rounded-md text-xs" />
              <button type="submit" className="inline-flex items-center gap-1 px-3 py-2 bg-blue-600 hover:bg-blue-700 text-white rounded-md text-xs font-semibold shrink-0">
                <Plus className="w-3.5 h-3.5" /> Add
              </button>
            </div>
          </form>
        )}

        <div className="overflow-x-auto border border-slate-200 rounded-lg">
          <table className="w-full text-xs text-left">
            <thead className="bg-slate-50 text-slate-500 uppercase border-b border-slate-200">
              <tr>
                <th className="px-3 py-2.5">Product</th>
                <th className="px-3 py-2.5">Pack Size</th>
                <th className="px-3 py-2.5 text-right">Custom Price</th>
                <th className="px-3 py-2.5">Effective From</th>
                <th className="px-3 py-2.5">Effective To</th>
                <th className="px-3 py-2.5">Status</th>
                {isAdmin && <th className="px-3 py-2.5 text-right">Action</th>}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {prices.length === 0 ? (
                <tr>
                  <td colSpan={isAdmin ? 7 : 6} className="px-3 py-5 text-center text-slate-500">
                    No customer-specific price overrides configured; default product pricing applies.
                  </td>
                </tr>
              ) : (
                prices.map((pr) => (
                  <tr key={pr.id}>
                    <td className="px-3 py-2.5 font-medium text-slate-900">{pr.productName} ({pr.productSku})</td>
                    <td className="px-3 py-2.5">{pr.packLabel || 'All Pack Sizes'}</td>
                    <td className="px-3 py-2.5 text-right font-semibold">{formatInr(pr.customPrice)}</td>
                    <td className="px-3 py-2.5">{pr.effectiveFrom}</td>
                    <td className="px-3 py-2.5">{pr.effectiveTo || 'Open'}</td>
                    <td className="px-3 py-2.5"><StatusBadge status={pr.active ? 'ACTIVE' : 'INACTIVE'} /></td>
                    {isAdmin && (
                      <td className="px-3 py-2.5 text-right">
                        <button
                          onClick={() => handleTogglePriceStatus(pr.id, pr.active)}
                          className="px-2.5 py-1 bg-white border border-slate-300 hover:bg-slate-50 rounded text-[11px]"
                        >
                          {pr.active ? 'Deactivate' : 'Activate'}
                        </button>
                      </td>
                    )}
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
