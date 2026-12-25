import { api } from './api';

export async function createOrder(payload, idempotencyKey) {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {};
  const response = await api.post('/api/orders', payload, { headers });
  return {
    order: response.data,
    replayed: response.headers['idempotency-replayed'] === 'true',
  };
}

export async function listOrders() {
  const { data } = await api.get('/api/orders');
  return data;
}

export async function getOrder(orderId) {
  const { data } = await api.get(`/api/orders/${orderId}`);
  return data;
}

export async function updateOrderStatus(orderId, status, reason = '') {
  const { data } = await api.post(`/api/orders/${orderId}/status`, {
    status,
    reason: reason || undefined,
  });
  return data;
}
