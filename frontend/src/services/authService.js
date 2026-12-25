import { api } from './api';

export async function registerUser({ email, password, role }) {
  const { data } = await api.post('/api/v1/auth/register', { email, password, role });
  return data;
}

export async function loginUser({ email, password }) {
  const { data } = await api.post('/api/v1/auth/login', { email, password });
  return data;
}

export async function fetchCurrentUser() {
  const { data } = await api.get('/api/v1/auth/me');
  return data;
}

export async function createCustomerProfile(payload) {
  const { data } = await api.post('/api/customers', payload);
  return data;
}

export async function createRestaurantProfile(payload) {
  const { data } = await api.post('/api/restaurants', payload);
  return data;
}

export async function createRiderProfile(payload) {
  const { data } = await api.post('/api/riders', payload);
  return data;
}

export async function fetchMyCustomerProfile() {
  const { data } = await api.get('/api/customers/me');
  return data;
}

export async function fetchMyRestaurantProfile() {
  const { data } = await api.get('/api/restaurants/me');
  return data;
}

export async function fetchMyRiderProfile() {
  const { data } = await api.get('/api/riders/me');
  return data;
}
