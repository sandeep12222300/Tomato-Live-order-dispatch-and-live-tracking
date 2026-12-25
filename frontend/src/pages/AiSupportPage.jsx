import React, { useEffect, useState } from 'react';
import { Bot, Loader2, Send, User } from 'lucide-react';
import { useToast } from '../context/ToastContext';
import { extractApiError } from '../services/api';
import { listOrders } from '../services/orderService';
import { askSupport } from '../services/supportService';
import StatusBadge from '../components/StatusBadge';
import { EmptyState, Spinner } from '../components/Feedback';

const QUICK_PROMPTS = ['Where is my order?', 'Why is my order late?'];

export default function AiSupportPage() {
  const toast = useToast();
  const [orders, setOrders] = useState([]);
  const [orderId, setOrderId] = useState('');
  const [question, setQuestion] = useState('');
  const [messages, setMessages] = useState([]);
  const [loadingOrders, setLoadingOrders] = useState(true);
  const [asking, setAsking] = useState(false);

  useEffect(() => {
    (async () => {
      try {
        const list = await listOrders();
        setOrders(list);
        if (list.length > 0) setOrderId(list[0].id);
      } catch (err) {
        toast.error(extractApiError(err));
      } finally {
        setLoadingOrders(false);
      }
    })();
  }, [toast]);

  const sendQuestion = async (promptText) => {
    const text = (promptText ?? question).trim();
    if (!orderId || !text) return;
    setMessages((prev) => [...prev, { role: 'user', text }]);
    if (!promptText) setQuestion('');
    setAsking(true);
    try {
      const res = await askSupport(orderId, text);
      setMessages((prev) => [...prev, { role: 'assistant', data: res }]);
    } catch (err) {
      const message = extractApiError(err);
      toast.error(message);
      setMessages((prev) => [...prev, { role: 'error', text: message }]);
    } finally {
      setAsking(false);
    }
  };

  if (loadingOrders) {
    return <Spinner label="Loading orders for support..." />;
  }

  return (
    <div className="mx-auto max-w-4xl space-y-6">
      <div>
        <h1 className="text-xl font-bold text-slate-900">AI Order Support</h1>
        <p className="text-sm text-slate-500">
          Grounded answers powered by read-only PostgreSQL, Redis GEO, ETA, and delay-classification tools.
        </p>
      </div>

      {orders.length === 0 ? (
        <div className="card">
          <EmptyState
            icon={Bot}
            title="No orders available"
            description="Place an order from the Customer Dashboard first so AI Support can look up real facts."
          />
        </div>
      ) : (
        <div className="card flex min-h-[540px] flex-col overflow-hidden">
          <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 bg-slate-50 px-5 py-3">
            <div className="flex items-center gap-2">
              <label className="text-xs font-semibold text-slate-600">Order:</label>
              <select
                className="input-field max-w-xs py-1.5 text-xs"
                value={orderId}
                onChange={(e) => setOrderId(e.target.value)}
              >
                {orders.map((o) => (
                  <option key={o.id} value={o.id}>
                    {o.restaurantName} · {o.status} · {o.id.slice(0, 8)}
                  </option>
                ))}
              </select>
            </div>
            <div className="flex flex-wrap gap-2">
              {QUICK_PROMPTS.map((p) => (
                <button
                  key={p}
                  type="button"
                  disabled={asking}
                  onClick={() => sendQuestion(p)}
                  className="rounded-full border border-slate-300 bg-white px-3 py-1 text-xs font-medium text-slate-700 hover:border-tomato-400 hover:text-tomato-700"
                >
                  {p}
                </button>
              ))}
            </div>
          </div>

          <div className="flex-1 space-y-4 overflow-y-auto p-5">
            {messages.length === 0 && (
              <EmptyState
                icon={Bot}
                title="Ask about your selected order"
                description="Responses are strictly grounded in live backend data and never fabricated."
              />
            )}

            {messages.map((msg, idx) => (
              <div
                key={idx}
                className={`flex gap-3 ${msg.role === 'user' ? 'justify-end' : 'justify-start'}`}
              >
                {msg.role !== 'user' && (
                  <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-tomato-50 text-tomato-600">
                    <Bot className="h-4 w-4" />
                  </div>
                )}

                {msg.role === 'user' && (
                  <div className="max-w-md rounded-2xl rounded-tr-sm bg-tomato-600 px-4 py-2.5 text-sm text-white">
                    {msg.text}
                  </div>
                )}

                {msg.role === 'error' && (
                  <div className="max-w-md rounded-2xl rounded-tl-sm border border-rose-200 bg-rose-50 px-4 py-2.5 text-sm text-rose-700">
                    {msg.text}
                  </div>
                )}

                {msg.role === 'assistant' && (
                  <div className="max-w-xl space-y-2 rounded-2xl rounded-tl-sm border border-slate-200 bg-white px-4 py-3 text-sm text-slate-800 shadow-sm">
                    <p className="leading-relaxed">{msg.data.answer}</p>
                    <div className="flex flex-wrap items-center gap-2 border-t border-slate-100 pt-2">
                      <StatusBadge status={msg.data.orderStatus} />
                      <StatusBadge status={msg.data.delayCategory} />
                      <span className="rounded-full bg-slate-100 px-2 py-0.5 text-[11px] font-medium text-slate-600">
                        {msg.data.aiGenerated ? 'LLM (validated)' : 'Grounded fallback'}
                      </span>
                    </div>
                    {Array.isArray(msg.data.toolsUsed) && (
                      <p className="text-[11px] text-slate-400">
                        Tools: {msg.data.toolsUsed.join(', ')}
                      </p>
                    )}
                  </div>
                )}

                {msg.role === 'user' && (
                  <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-slate-200 text-slate-600">
                    <User className="h-4 w-4" />
                  </div>
                )}
              </div>
            ))}

            {asking && (
              <div className="flex items-center gap-2 text-sm text-slate-500">
                <Loader2 className="h-4 w-4 animate-spin text-tomato-600" />
                <span>Checking live order, GPS, ETA, and operational timestamps...</span>
              </div>
            )}
          </div>

          <form
            onSubmit={(e) => {
              e.preventDefault();
              sendQuestion();
            }}
            className="flex gap-2 border-t border-slate-200 p-4"
          >
            <input
              className="input-field flex-1"
              placeholder="Ask e.g. Where is my order?"
              value={question}
              disabled={asking}
              onChange={(e) => setQuestion(e.target.value)}
            />
            <button type="submit" disabled={asking || !question.trim()} className="btn-primary">
              <Send className="h-4 w-4" />
              <span>Send</span>
            </button>
          </form>
        </div>
      )}
    </div>
  );
}
