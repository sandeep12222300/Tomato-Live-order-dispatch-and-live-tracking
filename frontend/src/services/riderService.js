import { api } from './api';

export async function listRiderOffers(riderId) {
  const { data } = await api.get(`/api/riders/${riderId}/offers`, { params: { status: 'ALL' } });
  return Array.isArray(data?.offers) ? data.offers : [];
}

export async function acceptRiderOffer(riderId, offerId) {
  const { data } = await api.post(`/api/riders/${riderId}/offers/${offerId}/accept`);
  return data;
}

export async function listRiderAssignments(riderId) {
  const { data } = await api.get(`/api/riders/${riderId}/assignments`);
  return Array.isArray(data) ? data : [];
}

export async function updateRiderLocation(riderId, { latitude, longitude, timestamp }) {
  const body = { latitude, longitude };
  if (timestamp) body.timestamp = timestamp;
  const { data } = await api.post(`/api/riders/${riderId}/location`, body);
  return data;
}

export async function getRiderLocation(riderId) {
  const { data } = await api.get(`/api/v1/tracking/riders/${riderId}/location`);
  return data;
}
