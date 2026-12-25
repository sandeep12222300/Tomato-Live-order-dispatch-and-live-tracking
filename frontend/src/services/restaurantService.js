import { api } from './api';

export async function listOpenRestaurants() {
  const { data } = await api.get('/api/restaurants');
  return data;
}
