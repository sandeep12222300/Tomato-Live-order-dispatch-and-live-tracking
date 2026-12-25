import React, { useCallback, useEffect, useState } from 'react';
import { Bike, Clock, Loader2, MapPin, Navigation, RefreshCw } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import { extractApiError } from '../services/api';
import { updateOrderStatus } from '../services/orderService';
import {
  acceptRiderOffer,
  listRiderAssignments,
  listRiderOffers,
  updateRiderLocation,
} from '../services/riderService';
import StatusBadge from '../components/StatusBadge';
import { EmptyState, Spinner } from '../components/Feedback';

function formatCountdown(expiresAt, nowMs) {
  if (!expiresAt) return '—';
  const diffSec = Math.max(0, Math.floor((new Date(expiresAt).getTime() - nowMs) / 1000));
  return diffSec > 0 ? `${diffSec}s left` : 'Expired';
}

export default function RiderDashboard() {
  const { user, profile, refreshProfile } = useAuth();
  const toast = useToast();

  const [offers, setOffers] = useState([]);
  const [assignments, setAssignments] = useState([]);
  const [loading, setLoading] = useState(true);
  const [actingId, setActingId] = useState(null);
  const [nowMs, setNowMs] = useState(Date.now());

  const [lat, setLat] = useState('12.9718');
  const [lng, setLng] = useState('77.5948');
  const [sendingGps, setSendingGps] = useState(false);

  const riderId = profile?.id;

  const loadData = useCallback(async () => {
    if (!riderId) {
      setLoading(false);
      return;
    }
    try {
      const [offerList, assignmentList] = await Promise.all([
        listRiderOffers(riderId),
        listRiderAssignments(riderId),
      ]);
      setOffers(offerList);
      setAssignments(assignmentList);
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setLoading(false);
    }
  }, [riderId, toast]);

  useEffect(() => {
    loadData();
    const pollTimer = setInterval(loadData, 4000);
    const tickTimer = setInterval(() => setNowMs(Date.now()), 1000);
    return () => {
      clearInterval(pollTimer);
      clearInterval(tickTimer);
    };
  }, [loadData]);

  const handleAcceptOffer = async (offerId) => {
    setActingId(offerId);
    try {
      await acceptRiderOffer(riderId, offerId);
      toast.success('Offer accepted and assigned');
      await Promise.all([loadData(), refreshProfile()]);
    } catch (err) {
      toast.error(extractApiError(err));
      await loadData();
    } finally {
      setActingId(null);
    }
  };

  const handleOrderTransition = async (orderId, targetStatus) => {
    setActingId(`${orderId}:${targetStatus}`);
    try {
      await updateOrderStatus(orderId, targetStatus);
      toast.success(`Order updated to ${targetStatus}`);
      await Promise.all([loadData(), refreshProfile()]);
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setActingId(null);
    }
  };

  const handleSendGps = async (e) => {
    e.preventDefault();
    if (!riderId) return;
    setSendingGps(true);
    try {
      const res = await updateRiderLocation(riderId, {
        latitude: Number(lat),
        longitude: Number(lng),
        timestamp: new Date().toISOString(),
      });
      toast.success(`GPS ping ${res.status} (${Number(res.latitude).toFixed(4)}, ${Number(res.longitude).toFixed(4)})`);
      await refreshProfile();
    } catch (err) {
      toast.error(extractApiError(err));
    } finally {
      setSendingGps(false);
    }
  };

  if (loading) {
    return <Spinner label="Loading rider workspace..." />;
  }

  const maxCap = profile?.maxCapacity ?? 0;
  const activeCount = profile?.activeOrderCount ?? 0;
  const utilPct = maxCap > 0 ? Math.min(100, Math.round((activeCount / maxCap) * 100)) : 0;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-bold text-slate-900">Rider Dashboard</h1>
          <p className="text-sm text-slate-500">
            {profile?.fullName || user?.email}
            {riderId ? ` · ${riderId}` : ''}
          </p>
        </div>
        <button type="button" onClick={() => { loadData(); refreshProfile(); }} className="btn-secondary">
          <RefreshCw className="h-4 w-4" />
          <span>Refresh</span>
        </button>
      </div>

      {/* Status + Capacity + GPS Update */}
      <div className="grid gap-6 lg:grid-cols-12">
        <section className="card p-5 lg:col-span-5">
          <div className="flex items-center justify-between">
            <h2 className="text-base font-semibold text-slate-900">Availability &amp; Capacity</h2>
            <StatusBadge status={profile?.status} />
          </div>
          <div className="mt-4">
            <div className="mb-1.5 flex justify-between text-sm">
              <span className="text-slate-600">Active Orders</span>
              <span className="font-semibold text-slate-900">
                {activeCount} / {maxCap}
              </span>
            </div>
            <div className="h-2.5 w-full overflow-hidden rounded-full bg-slate-100">
              <div
                className="h-full rounded-full bg-tomato-600 transition-all"
                style={{ width: `${utilPct}%` }}
              />
            </div>
          </div>
        </section>

        <section className="card p-5 lg:col-span-7">
          <div className="mb-3 flex items-center gap-2">
            <Navigation className="h-4 w-4 text-tomato-600" />
            <h2 className="text-base font-semibold text-slate-900">Send GPS Location Update</h2>
          </div>
          <form onSubmit={handleSendGps} className="grid gap-3 sm:grid-cols-3">
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">Latitude</label>
              <input
                type="number"
                step="any"
                required
                className="input-field font-mono"
                value={lat}
                onChange={(e) => setLat(e.target.value)}
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">Longitude</label>
              <input
                type="number"
                step="any"
                required
                className="input-field font-mono"
                value={lng}
                onChange={(e) => setLng(e.target.value)}
              />
            </div>
            <div className="flex items-end">
              <button type="submit" disabled={sendingGps} className="btn-primary w-full">
                {sendingGps ? (
                  <Loader2 className="h-4 w-4 animate-spin" />
                ) : (
                  <MapPin className="h-4 w-4" />
                )}
                <span>Send Ping</span>
              </button>
            </div>
          </form>
        </section>
      </div>

      {/* Dispatch Offers */}
      <section className="card overflow-hidden">
        <div className="border-b border-slate-200 px-5 py-4">
          <h2 className="text-base font-semibold text-slate-900">Delivery Offers ({offers.length})</h2>
        </div>
        {offers.length === 0 ? (
          <EmptyState
            icon={Clock}
            title="No delivery offers right now"
            description="Send a GPS ping near a restaurant and wait for orders to become READY."
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase text-slate-500">
                <tr>
                  <th className="px-5 py-3">Offer ID</th>
                  <th className="px-5 py-3">Order ID</th>
                  <th className="px-5 py-3">Status</th>
                  <th className="px-5 py-3">Expiry</th>
                  <th className="px-5 py-3 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {offers.map((offer) => {
                  const countdown = formatCountdown(offer.expires_at, nowMs);
                  const canAccept = offer.status === 'PENDING' && countdown !== 'Expired';
                  return (
                    <tr key={offer.offer_id}>
                      <td className="px-5 py-3 font-mono text-xs text-slate-700">
                        {offer.offer_id.slice(0, 8)}…
                      </td>
                      <td className="px-5 py-3 font-mono text-xs text-slate-700">
                        {offer.order_id.slice(0, 8)}…
                      </td>
                      <td className="px-5 py-3">
                        <StatusBadge status={offer.status} />
                      </td>
                      <td className="px-5 py-3 text-xs font-medium text-slate-600">
                        {offer.status === 'PENDING' ? countdown : '—'}
                      </td>
                      <td className="px-5 py-3 text-right">
                        {canAccept && (
                          <button
                            type="button"
                            disabled={actingId === offer.offer_id}
                            onClick={() => handleAcceptOffer(offer.offer_id)}
                            className="btn-primary py-1 text-xs"
                          >
                            {actingId === offer.offer_id && (
                              <Loader2 className="h-3.5 w-3.5 animate-spin" />
                            )}
                            Accept Offer
                          </button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {/* Assigned Deliveries */}
      <section className="card overflow-hidden">
        <div className="border-b border-slate-200 px-5 py-4">
          <h2 className="text-base font-semibold text-slate-900">
            Assigned Deliveries ({assignments.length})
          </h2>
        </div>
        {assignments.length === 0 ? (
          <EmptyState
            icon={Bike}
            title="No assigned deliveries"
            description="Accepted offers appear here with pickup and delivery controls."
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <thead className="bg-slate-50 text-xs font-semibold uppercase text-slate-500">
                <tr>
                  <th className="px-5 py-3">Order</th>
                  <th className="px-5 py-3">Restaurant</th>
                  <th className="px-5 py-3">Address</th>
                  <th className="px-5 py-3">Order Status</th>
                  <th className="px-5 py-3 text-right">Action</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {assignments.map((a) => (
                  <tr key={a.assignmentId}>
                    <td className="px-5 py-3 font-mono text-xs text-slate-700">
                      {a.orderId.slice(0, 8)}…
                    </td>
                    <td className="px-5 py-3 font-medium text-slate-900">{a.restaurantName}</td>
                    <td className="px-5 py-3 text-slate-600">{a.deliveryAddress}</td>
                    <td className="px-5 py-3">
                      <StatusBadge status={a.orderStatus} />
                    </td>
                    <td className="px-5 py-3 text-right">
                      {a.orderStatus === 'ASSIGNED' && (
                        <button
                          type="button"
                          disabled={actingId === `${a.orderId}:PICKED_UP`}
                          onClick={() => handleOrderTransition(a.orderId, 'PICKED_UP')}
                          className="btn-primary py-1 text-xs"
                        >
                          {actingId === `${a.orderId}:PICKED_UP` && (
                            <Loader2 className="h-3.5 w-3.5 animate-spin" />
                          )}
                          Pick Up
                        </button>
                      )}
                      {a.orderStatus === 'PICKED_UP' && (
                        <button
                          type="button"
                          disabled={actingId === `${a.orderId}:DELIVERED`}
                          onClick={() => handleOrderTransition(a.orderId, 'DELIVERED')}
                          className="btn-primary py-1 text-xs"
                        >
                          {actingId === `${a.orderId}:DELIVERED` && (
                            <Loader2 className="h-3.5 w-3.5 animate-spin" />
                          )}
                          Mark Delivered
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
    </div>
  );
}
