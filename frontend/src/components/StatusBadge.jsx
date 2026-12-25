import React from 'react';

const STATUS_STYLES = {
  // OrderStatus
  PLACED: 'bg-sky-50 text-sky-700 border-sky-200',
  ACCEPTED: 'bg-indigo-50 text-indigo-700 border-indigo-200',
  READY: 'bg-amber-50 text-amber-800 border-amber-200',
  ASSIGNED: 'bg-violet-50 text-violet-700 border-violet-200',
  PICKED_UP: 'bg-orange-50 text-orange-700 border-orange-200',
  DELIVERED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  CANCELLED: 'bg-rose-50 text-rose-700 border-rose-200',

  // OfferStatus & RiderStatus
  PENDING: 'bg-amber-50 text-amber-800 border-amber-200',
  EXPIRED: 'bg-slate-100 text-slate-600 border-slate-200',
  REJECTED: 'bg-rose-50 text-rose-700 border-rose-200',
  AVAILABLE: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  ON_DELIVERY: 'bg-orange-50 text-orange-700 border-orange-200',
  OFFLINE: 'bg-slate-100 text-slate-600 border-slate-200',
  ACTIVE: 'bg-violet-50 text-violet-700 border-violet-200',
  COMPLETED: 'bg-emerald-50 text-emerald-700 border-emerald-200',

  // Payment status
  PAID: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  AWAITING_PAYMENT: 'bg-amber-50 text-amber-700 border-amber-200',

  // DelayCategory
  NONE: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  RESTAURANT_PREPARATION_DELAY: 'bg-amber-50 text-amber-800 border-amber-200',
  RIDER_ALLOCATION_DELAY: 'bg-orange-50 text-orange-700 border-orange-200',
  RIDER_ARRIVAL_DELAY: 'bg-rose-50 text-rose-700 border-rose-200',
  DELIVERY_DELAY: 'bg-rose-50 text-rose-700 border-rose-200',
  UNKNOWN: 'bg-slate-100 text-slate-600 border-slate-200',
};

export default function StatusBadge({ status, className = '' }) {
  const key = status || 'UNKNOWN';
  const style = STATUS_STYLES[key] || 'bg-slate-100 text-slate-700 border-slate-200';
  return (
    <span
      className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium whitespace-nowrap ${style} ${className}`}
    >
      {key.replaceAll('_', ' ')}
    </span>
  );
}
