import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Bike,
  Clock,
  Loader2,
  MapPin,
  MessageSquare,
  Plus,
  Radio,
  RefreshCw,
  ShoppingBag,
  Trash2,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import { extractApiError } from '../services/api';
import { createOrder, getOrder, listOrders, updateOrderStatus } from '../services/orderService';
import { listOpenRestaurants } from '../services/restaurantService';
import { connectOrderTrackingStream } from '../services/sse';
import StatusBadge from '../components/StatusBadge';
import OrderProgressStepper from '../components/OrderProgressStepper';
import { EmptyState, Spinner } from '../components/Feedback';

const EMPTY_ITEM = { menuItemId: 'm-1', name: 'Masala Dosa', quantity: 1, unitPrice: 120 };

export default function CustomerDashboard() {
  const { user, profile } = useAuth();
  const toast = useToast();

  const [restaurants, setRestaurants] = useState([]);
  const [orders, setOrders] = useState([]);
  const [loading, setLoading] = useState(true);
  const [selectedOrderId, setSelectedOrderId] = useState(null);
  const [selectedOrder, setSelectedOrder] = useState(null);

  // Order creation form state
  const [restaurantId, setRestaurantId] = useState('');
  const [deliveryAddress, setDeliveryAddress] = useState(profile?.defaultDeliveryAddress || '12 Indiranagar');
  const [currency, setCurrency] = useState('INR');
  const [items, setItems] = useState([{ ...EMPTY_ITEM }]);
  const [submitting, setSubmitting] = useState(false);

  // SSE live tracking state
  const [sseStatus, setSseStatus] = useState('disconnected');
  const [sseError, setSseError] = useState('');
  const [liveStatus, setLiveStatus] = useState(null);
  const [liveLocation, setLiveLocation] = useState(null);
  const [liveEta, setLiveEta] = useState(null);

  const loadData = useCallback(async () => {
    setLoading(true);
    try {
      const [restList, orderList] = await Promise.all([listOpenRestaurants(), listOrders()]);
      setRestaurants(restList);
      if (restList.length > 0) {
        setRestaurantId((prev) => prev || restList[0].id);
      }
      setOrders(orderList);
      if (orderList.length > 0) {
        setSelectedOrderId((prev) => prev || orderList[0].id);
      }
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setLoading(false);
    }
  }, [toast]);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const loadOrderDetail = useCallback(async (orderId) => {
    if (!orderId) return;
    try {
      const detail = await getOrder(orderId);
      setSelectedOrder(detail);
    } catch (err) {
      toast.error(extractApiError(err));
    }
  }, [toast]);

  useEffect(() => {
    if (!selectedOrderId) {
      setSelectedOrder(null);
      return undefined;
    }

    setLiveStatus(null);
    setLiveLocation(null);
    setLiveEta(null);
    setSseError('');
    loadOrderDetail(selectedOrderId);

    const disconnect = connectOrderTrackingStream(selectedOrderId, {
      onStatus: (state) => setSseStatus(state),
      onError: (msg) => setSseError(msg),
      onEvent: (eventType, data) => {
        if (eventType === 'order_status') {
          setLiveStatus(data);
          setSseError('');
          if (data?.status) {
            setSelectedOrder((prev) => (prev ? { ...prev, status: data.status } : prev));
            setOrders((prev) =>
              prev.map((o) => (o.id === selectedOrderId ? { ...o, status: data.status } : o)),
            );
          }
        } else if (eventType === 'rider_location') {
          setLiveLocation(data);
        } else if (eventType === 'eta_update') {
          setLiveEta(data);
        }
      },
    });

    return () => {
      disconnect();
      setSseStatus('disconnected');
    };
  }, [selectedOrderId, loadOrderDetail]);

  const handleAddItem = () => {
    setItems((prev) => [
      ...prev,
      { menuItemId: `m-${prev.length + 1}`, name: '', quantity: 1, unitPrice: 100 },
    ]);
  };

  const handleUpdateItem = (idx, field, value) => {
    setItems((prev) => prev.map((item, i) => (i === idx ? { ...item, [field]: value } : item)));
  };

  const handleRemoveItem = (idx) => {
    setItems((prev) => prev.filter((_, i) => i !== idx));
  };

  const handleCreateOrder = async (e) => {
    e.preventDefault();
    if (!restaurantId) {
      toast.error('Select a restaurant first');
      return;
    }
    setSubmitting(true);
    try {
      const idempotencyKey = `web-${crypto.randomUUID()}`;
      const payload = {
        restaurantId,
        deliveryAddress,
        currency,
        items: items.map((i) => ({
          menuItemId: i.menuItemId || 'item',
          name: i.name.trim(),
          quantity: Number(i.quantity),
          unitPrice: Number(i.unitPrice),
        })),
      };
      const { order } = await createOrder(payload, idempotencyKey);
      toast.success(`Order placed (${order.total} ${order.currency})`);
      await loadData();
      setSelectedOrderId(order.id);
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleCancelOrder = async (orderId) => {
    try {
      const updated = await updateOrderStatus(orderId, 'CANCELLED', 'Cancelled by customer');
      setSelectedOrder(updated);
      setOrders((prev) => prev.map((o) => (o.id === orderId ? { ...o, status: updated.status } : o)));
      toast.success('Order cancelled');
    } catch (err) {
      toast.error(extractApiError(err));
    }
  };

  const selectedSummary = orders.find((o) => o.id === selectedOrderId);
  const currentStatus = liveStatus?.status || selectedOrder?.status || selectedSummary?.status;
  const activeRiderId = liveLocation?.riderId || selectedSummary?.activeRiderId;
  const activeRiderName = selectedSummary?.activeRiderName;

  if (loading) {
    return <Spinner label="Loading customer workspace..." />;
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Customer Dashboard</h1>
          <p className="text-sm text-slate-500">
            {profile?.fullName || user?.email}
            {profile?.phoneNumber ? ` · ${profile.phoneNumber}` : ''}
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Link to="/support" className="btn-secondary">
            <MessageSquare className="h-4 w-4" />
            <span>Ask AI Support</span>
          </Link>
          <button type="button" onClick={loadData} className="btn-secondary">
            <RefreshCw className="h-4 w-4" />
            <span>Refresh</span>
          </button>
        </div>
      </div>

      <div className="grid gap-6 xl:grid-cols-12">
        {/* Create Order Card */}
        <section className="card p-5 xl:col-span-5">
          <h2 className="mb-4 text-base font-semibold text-slate-900">Place New Order</h2>
          {restaurants.length === 0 ? (
            <EmptyState
              icon={ShoppingBag}
              title="No open restaurants found"
              description="Register a restaurant account first (or use Eval Mode) to place a real order."
            />
          ) : (
            <form onSubmit={handleCreateOrder} className="space-y-4">
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-700">Restaurant</label>
                <select
                  className="input-field"
                  value={restaurantId}
                  onChange={(e) => setRestaurantId(e.target.value)}
                  required
                >
                  {restaurants.map((r) => (
                    <option key={r.id} value={r.id}>
                      {r.name} — {r.address}
                    </option>
                  ))}
                </select>
              </div>

              <div className="grid grid-cols-3 gap-3">
                <div className="col-span-2">
                  <label className="mb-1 block text-xs font-medium text-slate-700">
                    Delivery Address
                  </label>
                  <input
                    className="input-field"
                    required
                    value={deliveryAddress}
                    onChange={(e) => setDeliveryAddress(e.target.value)}
                  />
                </div>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-700">Currency</label>
                  <input
                    className="input-field uppercase"
                    maxLength={3}
                    value={currency}
                    onChange={(e) => setCurrency(e.target.value.toUpperCase())}
                  />
                </div>
              </div>

              <div className="space-y-2">
                <div className="flex items-center justify-between">
                  <label className="text-xs font-medium text-slate-700">Items</label>
                  <button
                    type="button"
                    onClick={handleAddItem}
                    className="inline-flex items-center gap-1 text-xs font-medium text-tomato-600 hover:text-tomato-700"
                  >
                    <Plus className="h-3.5 w-3.5" /> Add item
                  </button>
                </div>
                {items.map((item, idx) => (
                  <div key={idx} className="grid grid-cols-12 items-center gap-2">
                    <input
                      className="input-field col-span-5"
                      placeholder="Item name"
                      required
                      value={item.name}
                      onChange={(e) => handleUpdateItem(idx, 'name', e.target.value)}
                    />
                    <input
                      type="number"
                      min={1}
                      className="input-field col-span-2"
                      value={item.quantity}
                      onChange={(e) => handleUpdateItem(idx, 'quantity', e.target.value)}
                    />
                    <input
                      type="number"
                      min={0}
                      step="0.01"
                      className="input-field col-span-4"
                      placeholder="Price"
                      value={item.unitPrice}
                      onChange={(e) => handleUpdateItem(idx, 'unitPrice', e.target.value)}
                    />
                    {items.length > 1 && (
                      <button
                        type="button"
                        onClick={() => handleRemoveItem(idx)}
                        className="col-span-1 flex justify-center text-slate-400 hover:text-rose-600"
                        aria-label="Remove item"
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    )}
                  </div>
                ))}
                <p className="text-[11px] text-slate-500">
                  Final totals (subtotal + delivery fee + tax) are calculated authoritatively on the server.
                </p>
              </div>

              <button type="submit" disabled={submitting} className="btn-primary w-full">
                {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
                <span>Create Order</span>
              </button>
            </form>
          )}
        </section>

        {/* Live Order Tracking & Details */}
        <section className="card p-5 xl:col-span-7">
          {!selectedOrderId ? (
            <EmptyState
              icon={Radio}
              title="Select an order to track"
              description="Live SSE updates for status, rider GPS coordinates, and ETA appear here."
            />
          ) : (
            <div className="space-y-5">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div>
                  <div className="flex items-center gap-2">
                    <h2 className="text-base font-semibold text-slate-900">Live Order Tracking</h2>
                    <StatusBadge status={currentStatus} />
                  </div>
                  <p className="mt-1 font-mono text-xs text-slate-500">{selectedOrderId}</p>
                </div>

                <div className="flex items-center gap-2">
                  <span
                    className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-medium ${
                      sseStatus === 'connected'
                        ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                        : sseStatus === 'error'
                          ? 'border-rose-200 bg-rose-50 text-rose-700'
                          : 'border-amber-200 bg-amber-50 text-amber-700'
                    }`}
                  >
                    <Radio className="h-3.5 w-3.5" />
                    SSE: {sseStatus}
                  </span>
                  {(currentStatus === 'PLACED' || currentStatus === 'ACCEPTED') && (
                    <button
                      type="button"
                      onClick={() => handleCancelOrder(selectedOrderId)}
                      className="btn-danger"
                    >
                      Cancel
                    </button>
                  )}
                </div>
              </div>

              {sseError && (
                <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">
                  {sseError}
                </div>
              )}

              <OrderProgressStepper status={currentStatus} />

              <div className="grid gap-3 sm:grid-cols-3">
                <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="flex items-center gap-1.5 text-xs font-medium text-slate-500">
                    <Bike className="h-3.5 w-3.5" /> Assigned Rider
                  </div>
                  <p className="mt-1.5 text-sm font-semibold text-slate-900">
                    {activeRiderId ? activeRiderName || `Rider ${activeRiderId.slice(0, 8)}` : 'Not assigned yet'}
                  </p>
                  {activeRiderId && (
                    <p className="font-mono text-[11px] text-slate-500">{activeRiderId}</p>
                  )}
                </div>

                <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="flex items-center gap-1.5 text-xs font-medium text-slate-500">
                    <MapPin className="h-3.5 w-3.5" /> Live Location
                  </div>
                  {liveLocation?.available ? (
                    <>
                      <p className="mt-1.5 font-mono text-sm font-semibold text-slate-900">
                        {Number(liveLocation.latitude).toFixed(5)},{' '}
                        {Number(liveLocation.longitude).toFixed(5)}
                      </p>
                      <p className="text-[11px] text-slate-500">
                        {liveLocation.recordedAt
                          ? new Date(liveLocation.recordedAt).toLocaleTimeString()
                          : 'Live'}
                      </p>
                    </>
                  ) : (
                    <p className="mt-1.5 text-xs font-medium text-slate-600">
                      {liveLocation?.reason || 'GPS_UNAVAILABLE'}
                    </p>
                  )}
                </div>

                <div className="rounded-lg border border-slate-200 bg-slate-50 p-3">
                  <div className="flex items-center gap-1.5 text-xs font-medium text-slate-500">
                    <Clock className="h-3.5 w-3.5" /> Estimated Arrival
                  </div>
                  {liveEta?.available ? (
                    <>
                      <p className="mt-1.5 text-sm font-semibold text-slate-900">
                        ~{liveEta.etaMinutes} min ({liveEta.distanceKm} km)
                      </p>
                      <p className="text-[11px] text-slate-500">{liveEta.method}</p>
                    </>
                  ) : (
                    <p className="mt-1.5 text-xs font-medium text-slate-600">
                      {liveEta?.reason || 'Waiting for rider GPS'}
                    </p>
                  )}
                </div>
              </div>

              {selectedOrder && (
                <div className="rounded-lg border border-slate-200 p-4">
                  <div className="mb-2 flex items-center justify-between text-xs font-semibold uppercase tracking-wide text-slate-500">
                    <span>Order Summary</span>
                    <span>
                      Total: {selectedOrder.total} {selectedOrder.currency}
                    </span>
                  </div>
                  <div className="space-y-1 text-sm">
                    {selectedOrder.items?.map((item, idx) => (
                      <div key={idx} className="flex justify-between text-slate-700">
                        <span>
                          {item.quantity}× {item.name}
                        </span>
                        <span className="font-mono text-xs">{item.lineTotal}</span>
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </section>
      </div>

      {/* Order History Table */}
      <section className="card overflow-hidden">
        <div className="flex items-center justify-between border-b border-slate-200 px-5 py-4">
          <h2 className="text-base font-semibold text-slate-900">Your Orders ({orders.length})</h2>
        </div>
        {orders.length === 0 ? (
          <EmptyState
            icon={ShoppingBag}
            title="No orders yet"
            description="Create your first order above to see live status and dispatch updates."
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase text-slate-500">
                <tr>
                  <th className="px-5 py-3">Order ID</th>
                  <th className="px-5 py-3">Restaurant</th>
                  <th className="px-5 py-3">Status</th>
                  <th className="px-5 py-3">Payment</th>
                  <th className="px-5 py-3 text-right">Total</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {orders.map((order) => (
                  <tr
                    key={order.id}
                    onClick={() => setSelectedOrderId(order.id)}
                    className={`cursor-pointer transition hover:bg-slate-50 ${
                      order.id === selectedOrderId ? 'bg-tomato-50/40' : ''
                    }`}
                  >
                    <td className="px-5 py-3 font-mono text-xs text-slate-700">
                      {order.id.slice(0, 8)}…
                    </td>
                    <td className="px-5 py-3 font-medium text-slate-900">{order.restaurantName}</td>
                    <td className="px-5 py-3">
                      <StatusBadge status={order.status} />
                    </td>
                    <td className="px-5 py-3">
                      <StatusBadge status={order.paymentStatus} />
                    </td>
                    <td className="px-5 py-3 text-right font-mono text-xs font-semibold text-slate-900">
                      {order.total} {order.currency}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
