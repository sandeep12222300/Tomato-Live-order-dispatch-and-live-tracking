import { api } from './api';

export async function askSupport(orderId, question) {
  const { data } = await api.post('/api/support/ask', { orderId, question });
  return data;
}

export async function provisionEvalActors(payload) {
  const { data } = await api.post('/api/eval/actors', payload);
  return data;
}
