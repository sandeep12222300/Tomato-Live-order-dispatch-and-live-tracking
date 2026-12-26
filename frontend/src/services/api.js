import axios from 'axios';

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '');

const TOKEN_STORAGE_KEY = 'tomatolive_token';

export function getStoredToken() {
  return localStorage.getItem(TOKEN_STORAGE_KEY);
}

export function setStoredToken(token) {
  if (token) {
    localStorage.setItem(TOKEN_STORAGE_KEY, token);
  } else {
    localStorage.removeItem(TOKEN_STORAGE_KEY);
  }
}

export const api = axios.create({
  baseURL: API_BASE_URL,
  headers: { 'Content-Type': 'application/json' },
  timeout: 15000,
});

api.interceptors.request.use((config) => {
  const token = getStoredToken();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

/**
 * Extracts a clean human-readable message from RFC 9457 Problem Details or generic Axios errors.
 */
export function extractApiError(error) {
  if (error?.response?.data) {
    const data = error.response.data;
    if (typeof data === 'string' && data.trim()) return data;
    if (data.detail) return data.detail;
    if (data.message) return data.message;
    if (data.title) return `${data.title} (${error.response.status})`;
  }
  if (error?.code === 'ECONNABORTED') {
    return 'Request timed out. Please verify the backend is running.';
  }
  if (error?.message === 'Network Error') {
    const target = API_BASE_URL || 'configured API endpoint';
    return `Cannot reach the Tomato Live backend (${target}). Please verify the server is running.`;
  }
  return error?.message || 'Unexpected error occurred';
}
