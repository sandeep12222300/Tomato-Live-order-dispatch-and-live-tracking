import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Check, Loader2, RefreshCw, Store, XCircle } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import { extractApiError } from '../services/api';
import { getOrder, listOrders, updateOrderStatus } from '../services/orderService';
import StatusBadge from '../components/StatusBadge';
import { EmptyState, Spinner } from '../components/Feedback';

export default function RestaurantDashboard() {
  const { user, profile } = useAuth();
  const toast = useToast();

  const [orders, setOrders] = useState([]);
  const [selectedOrder, setSelectedOrder] = useState(null);
  const selectedOrderIdRef = useRef(null);
  const [loading, setLoading] = useState(true);
  const [actingId, setActingId] = useState(null);

  useEffect(() => {
    selectedOrderIdRef.current = selectedOrder?.id || null;
  }, [selectedOrder?.id]);

  const loadOrders = useCallback(async () => {
    setLoading(true);
    try {
      const list = await listOrders();
      setOrders(list);
      const currentSelectedId = selectedOrderIdRef.current;
      if (currentSelectedId) {
        const refreshed = await getOrder(currentSelectedId).catch(() => null);
        if (refreshed) setSelectedOrder(refreshed);
      } else if (list.length > 0) {
        const detail = await getOrder(list[0].id).catch(() => null);
        setSelectedOrder(detail);
      }
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setLoading(false);
    }
  }, [toast]);

  useEffect(() => {
    loadOrders();
    const timer = setInterval(loadOrders, 8000);
    return () => clearInterval(timer);
  }, [loadOrders]);

  const handleSelect = async (orderId) => {
    try {
      const detail = await getOrder(orderId);
      setSelectedOrder(detail);
    } catch (err) {
      toast.error(extractApiError(err));
    }
  };

  const handleTransition = async (orderId, targetStatus) => {
    setActingId(`${orderId}:${targetStatus}`);
    try {
      const updated = await updateOrderStatus(orderId, targetStatus);
      setSelectedOrder(updated);
      toast.success(`Order moved to ${targetStatus}`);
      await loadOrders();
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setActingId(null);
    }
  };

  if (loading && orders.length === 0) {
    return <Spinner label="Loading restaurant orders..." />;
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Restaurant Dashboard</h1>
          <p className="text-sm text-slate-500">
            {profile?.name || user?.email}
            {profile?.address ? ` · ${profile.address}` : ''}
          </p>
        </div>
        <button type="button" onClick={loadOrders} className="btn-secondary">
          <RefreshCw className="h-4 w-4" />
          <span>Refresh</span>
        </button>
      </div>

      <div className="grid gap-6 xl:grid-cols-12">
        <section className="card overflow-hidden xl:col-span-7">
          <div className="border-b border-slate-200 px-5 py-4">
            <h2 className="text-base font-semibold text-slate-900">
              Incoming Orders ({orders.length})
            </h2>
          </div>

          {orders.length === 0 ? (
            <EmptyState
              icon={Store}
              title="No incoming orders"
              description="Orders placed against your restaurant will appear here automatically."
            />
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="bg-slate-50 text-xs font-semibold uppercase text-slate-500">
                  <tr>
                    <th className="px-5 py-3">Order ID</th>
                    <th className="px-5 py-3">Status</th>
                    <th className="px-5 py-3">Payment</th>
                    <th className="px-5 py-3 text-right">Total</th>
                    <th className="px-5 py-3 text-right">Action</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {orders.map((order) => (
                    <tr
                      key={order.id}
                      onClick={() => handleSelect(order.id)}
                      className={`cursor-pointer transition hover:bg-slate-50 ${
                        selectedOrder?.id === order.id ? 'bg-tomato-50/40' : ''
                      }`}
                    >
                      <td className="px-5 py-3 font-mono text-xs text-slate-700">
                        {order.id.slice(0, 8)}…
                      </td>
                      <td className="px-5 py-3">
                        <StatusBadge status={order.status} />
                      </td>
                      <td className="px-5 py-3">
                        <StatusBadge status={order.paymentStatus} />
                      </td>
                      <td className="px-5 py-3 text-right font-mono text-xs font-semibold">
                        {order.total} {order.currency}
                      </td>
                      <td
                        className="px-5 py-3 text-right"
                        onClick={(e) => e.stopPropagation()}
                      >
                        {order.status === 'PLACED' && (
                          <button
                            type="button"
                            disabled={actingId === `${order.id}:ACCEPTED`}
                            onClick={() => handleTransition(order.id, 'ACCEPTED')}
                            className="btn-primary py-1 text-xs"
                          >
                            {actingId === `${order.id}:ACCEPTED` ? (
                              <Loader2 className="h-3.5 w-3.5 animate-spin" />
                            ) : (
                              <Check className="h-3.5 w-3.5" />
                            )}
                            Accept
                          </button>
                        )}
                        {order.status === 'ACCEPTED' && (
                          <button
                            type="button"
                            disabled={actingId === `${order.id}:READY`}
                            onClick={() => handleTransition(order.id, 'READY')}
                            className="btn-primary py-1 text-xs"
                          >
                            {actingId === `${order.id}:READY` && (
                              <Loader2 className="h-3.5 w-3.5 animate-spin" />
                            )}
                            Mark READY
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>

        <section className="card p-5 xl:col-span-5">
          <h2 className="mb-4 text-base font-semibold text-slate-900">Order Details</h2>
          {!selectedOrder ? (
            <EmptyState
              icon={Store}
              title="Select an order"
              description="Inspect line items and update kitchen preparation status."
            />
          ) : (
            <div className="space-y-4">
              <div className="flex items-start justify-between gap-2">
                <div>
                  <p className="font-mono text-xs text-slate-500">{selectedOrder.id}</p>
                  <p className="mt-1 text-sm text-slate-700">{selectedOrder.deliveryAddress}</p>
                </div>
                <StatusBadge status={selectedOrder.status} />
              </div>

              <div className="rounded-lg border border-slate-200 bg-slate-50 p-3 text-sm">
                {selectedOrder.items?.map((item, idx) => (
                  <div key={idx} className="flex justify-between py-1">
                    <span className="text-slate-700">
                      {item.quantity}× {item.name}
                    </span>
                    <span className="font-mono text-xs text-slate-600">{item.lineTotal}</span>
                  </div>
                ))}
                <div className="mt-2 flex justify-between border-t border-slate-200 pt-2 font-semibold">
                  <span>Total</span>
                  <span className="font-mono text-xs">
                    {selectedOrder.total} {selectedOrder.currency}
                  </span>
                </div>
              </div>

              <div className="flex flex-wrap gap-2">
                {selectedOrder.status === 'PLACED' && (
                  <button
                    type="button"
                    disabled={Boolean(actingId)}
                    onClick={() => handleTransition(selectedOrder.id, 'ACCEPTED')}
                    className="btn-primary flex-1"
                  >
                    Accept Order
                  </button>
                )}
                {selectedOrder.status === 'ACCEPTED' && (
                  <button
                    type="button"
                    disabled={Boolean(actingId)}
                    onClick={() => handleTransition(selectedOrder.id, 'READY')}
                    className="btn-primary flex-1"
                  >
                    Mark READY (Triggers Dispatch)
                  </button>
                )}
                {(selectedOrder.status === 'PLACED' || selectedOrder.status === 'ACCEPTED') && (
                  <button
                    type="button"
                    disabled={Boolean(actingId)}
                    onClick={() => handleTransition(selectedOrder.id, 'CANCELLED')}
                    className="btn-danger"
                  >
                    <XCircle className="h-4 w-4" />
                    Cancel
                  </button>
                )}
              </div>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
