import React from 'react';
import { Check, XCircle } from 'lucide-react';

const FLOW = ['PLACED', 'ACCEPTED', 'READY', 'ASSIGNED', 'PICKED_UP', 'DELIVERED'];

export default function OrderProgressStepper({ status }) {
  if (status === 'CANCELLED') {
    return (
      <div className="flex items-center gap-2 rounded-lg border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
        <XCircle className="h-4 w-4 shrink-0" />
        <span className="font-medium">This order has been cancelled.</span>
      </div>
    );
  }

  const currentIdx = FLOW.indexOf(status);

  return (
    <div className="flex items-center overflow-x-auto py-2">
      {FLOW.map((step, idx) => {
        const done = idx < currentIdx || status === 'DELIVERED';
        const active = idx === currentIdx && status !== 'DELIVERED';
        return (
          <React.Fragment key={step}>
            <div className="flex flex-col items-center gap-1.5 min-w-[78px]">
              <div
                className={`flex h-7 w-7 items-center justify-center rounded-full border text-xs font-semibold transition ${
                  done
                    ? 'border-emerald-600 bg-emerald-600 text-white'
                    : active
                      ? 'border-tomato-600 bg-tomato-600 text-white ring-4 ring-tomato-100'
                      : 'border-slate-300 bg-white text-slate-400'
                }`}
              >
                {done ? <Check className="h-3.5 w-3.5" /> : idx + 1}
              </div>
              <span
                className={`text-[11px] font-medium whitespace-nowrap ${
                  active ? 'text-tomato-700' : done ? 'text-emerald-700' : 'text-slate-400'
                }`}
              >
                {step.replace('_', ' ')}
              </span>
            </div>
            {idx < FLOW.length - 1 && (
              <div
                className={`mx-1 mb-5 h-0.5 flex-1 min-w-[16px] ${
                  idx < currentIdx ? 'bg-emerald-500' : 'bg-slate-200'
                }`}
              />
            )}
          </React.Fragment>
        );
      })}
    </div>
  );
}
