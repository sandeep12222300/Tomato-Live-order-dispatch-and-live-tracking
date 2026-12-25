import { API_BASE_URL, getStoredToken } from './api';

/**
 * Connects to the authenticated SSE endpoint GET /api/orders/{id}/track using fetch + ReadableStream.
 * Native EventSource cannot attach Authorization Bearer headers; fetch keeps the JWT out of URLs
 * and supports Last-Event-ID reconnection cleanly.
 */
export function connectOrderTrackingStream(orderId, { onEvent, onStatus, onError }) {
  const controller = new AbortController();
  let lastEventId = null;
  let stopped = false;
  let retryAttempt = 0;

  async function run() {
    while (!stopped && !controller.signal.aborted) {
      try {
        onStatus?.(retryAttempt === 0 ? 'connecting' : 'reconnecting');
        const token = getStoredToken();
        const headers = {
          Accept: 'text/event-stream',
          ...(token ? { Authorization: `Bearer ${token}` } : {}),
          ...(lastEventId ? { 'Last-Event-ID': lastEventId } : {}),
        };

        const response = await fetch(`${API_BASE_URL}/api/orders/${orderId}/track`, {
          method: 'GET',
          headers,
          signal: controller.signal,
        });

        if (!response.ok) {
          const text = await response.text().catch(() => '');
          onStatus?.('error');
          onError?.(`Tracking stream failed (HTTP ${response.status})${text ? `: ${text}` : ''}`);
          if (response.status === 401 || response.status === 403 || response.status === 404) {
            return;
          }
          throw new Error(`HTTP ${response.status}`);
        }

        retryAttempt = 0;
        onStatus?.('connected');

        const reader = response.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';

        while (!stopped) {
          const { value, done } = await reader.read();
          if (done) break;
          buffer += decoder.decode(value, { stream: true });

          const blocks = buffer.split(/\r?\n\r?\n/);
          buffer = blocks.pop() || '';

          for (const block of blocks) {
            const parsed = parseSseBlock(block);
            if (!parsed) continue;
            if (parsed.id) lastEventId = parsed.id;
            if (parsed.event && parsed.event !== 'heartbeat') {
              onEvent?.(parsed.event, parsed.data, parsed.id);
            }
          }
        }
      } catch (err) {
        if (stopped || controller.signal.aborted) return;
        onStatus?.('reconnecting');
        onError?.(err?.message || 'Connection lost. Reconnecting...');
      }

      if (stopped || controller.signal.aborted) return;
      retryAttempt += 1;
      const delayMs = Math.min(10000, 1000 * Math.pow(1.5, Math.min(retryAttempt, 5)));
      await new Promise((resolve) => setTimeout(resolve, delayMs));
    }
  }

  run();

  return () => {
    stopped = true;
    controller.abort();
  };
}

function parseSseBlock(block) {
  let id = null;
  let event = 'message';
  const dataLines = [];

  for (const rawLine of block.split(/\r?\n/)) {
    if (!rawLine || rawLine.startsWith(':')) continue;
    const colon = rawLine.indexOf(':');
    const field = colon === -1 ? rawLine : rawLine.slice(0, colon);
    let value = colon === -1 ? '' : rawLine.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1);

    if (field === 'id') id = value;
    else if (field === 'event') event = value;
    else if (field === 'data') dataLines.push(value);
  }

  if (dataLines.length === 0) return null;
  const rawData = dataLines.join('\n');
  let data = rawData;
  try {
    data = JSON.parse(rawData);
  } catch {
    // Keep non-JSON payload as text
  }
  return { id, event, data };
}
