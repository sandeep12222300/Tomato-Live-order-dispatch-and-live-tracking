import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Flame, Loader2, Sparkles } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useToast } from '../context/ToastContext';
import { extractApiError } from '../services/api';
import {
  createCustomerProfile,
  createRestaurantProfile,
  createRiderProfile,
} from '../services/authService';
import { provisionEvalActors } from '../services/supportService';
import { defaultHomeForRole } from '../components/ProtectedRoute';

export default function AuthPage() {
  const { login, register, setProfile, saveEvalActors, switchToToken } = useAuth();
  const toast = useToast();
  const navigate = useNavigate();

  const [mode, setMode] = useState('login');
  const [role, setRole] = useState('CUSTOMER');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fullName, setFullName] = useState('');
  const [phoneNumber, setPhoneNumber] = useState('');
  const [address, setAddress] = useState('12 MG Road, Bengaluru');
  const [latitude, setLatitude] = useState('12.9716');
  const [longitude, setLongitude] = useState('77.5946');
  const [maxCapacity, setMaxCapacity] = useState('2');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');

  const [evalOpen, setEvalOpen] = useState(false);
  const [evalLoading, setEvalLoading] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setSubmitting(true);
    try {
      if (mode === 'login') {
        const me = await login({ email, password });
        toast.success(`Signed in as ${me.role}`);
        navigate(defaultHomeForRole(me.role));
        return;
      }

      const me = await register({ email, password, role });
      let createdProfile = null;
      if (role === 'CUSTOMER') {
        createdProfile = await createCustomerProfile({
          fullName,
          phoneNumber,
          defaultDeliveryAddress: address,
        });
      } else if (role === 'RESTAURANT') {
        createdProfile = await createRestaurantProfile({
          name: fullName,
          address,
          phoneNumber,
          latitude: Number(latitude),
          longitude: Number(longitude),
          open: true,
        });
      } else if (role === 'RIDER') {
        createdProfile = await createRiderProfile({
          fullName,
          phoneNumber,
          maxCapacity: Number(maxCapacity),
        });
      }
      setProfile(createdProfile);
      toast.success('Account and profile created');
      navigate(defaultHomeForRole(me.role));
    } catch (err) {
      setError(extractApiError(err));
    } finally {
      setSubmitting(false);
    }
  };

  const handleProvisionEval = async () => {
    setError('');
    setEvalLoading(true);
    try {
      const actors = await provisionEvalActors({
        riders: 2,
        restaurants: 1,
        customers: 1,
        near: { lat: 12.9716, lng: 77.5946 },
        rider_capacity: 2,
      });
      saveEvalActors(actors);
      const firstCustomer = actors.customers?.[0];
      if (firstCustomer?.token) {
        await switchToToken(firstCustomer.token);
        toast.success('Evaluation actors created. Use sidebar switcher to jump roles.');
        navigate('/customer');
      }
    } catch (err) {
      setError(extractApiError(err));
    } finally {
      setEvalLoading(false);
    }
  };

  const showEvalMode = import.meta.env.DEV || import.meta.env.VITE_SHOW_EVAL_MODE === 'true';

  return (
    <div className="flex min-h-screen items-center justify-center bg-slate-50 px-4 py-10">
      <div className="w-full max-w-md space-y-6">
        <div className="text-center">
          <div className="mx-auto mb-3 flex h-12 w-12 items-center justify-center rounded-2xl bg-tomato-600 text-white shadow-md">
            <Flame className="h-6 w-6" />
          </div>
          <h1 className="text-2xl font-bold tracking-tight text-slate-900">Tomato Live</h1>
          <p className="mt-1 text-sm text-slate-500">
            Real-time food ordering, concurrent dispatch &amp; live tracking
          </p>
        </div>

        <div className="card p-6">
          <div className="mb-5 grid grid-cols-2 rounded-lg bg-slate-100 p-1">
            <button
              type="button"
              onClick={() => { setMode('login'); setError(''); }}
              className={`rounded-md py-1.5 text-sm font-medium transition ${
                mode === 'login' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-500'
              }`}
            >
              Sign In
            </button>
            <button
              type="button"
              onClick={() => { setMode('register'); setError(''); }}
              className={`rounded-md py-1.5 text-sm font-medium transition ${
                mode === 'register' ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-500'
              }`}
            >
              Register
            </button>
          </div>

          {error && (
            <div className="mb-4 rounded-lg border border-rose-200 bg-rose-50 px-3 py-2 text-sm text-rose-700">
              {error}
            </div>
          )}

          <form onSubmit={handleSubmit} className="space-y-4">
            {mode === 'register' && (
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-700">Role</label>
                <select
                  className="input-field"
                  value={role}
                  onChange={(e) => setRole(e.target.value)}
                >
                  <option value="CUSTOMER">Customer</option>
                  <option value="RESTAURANT">Restaurant</option>
                  <option value="RIDER">Rider</option>
                </select>
              </div>
            )}

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">Email</label>
              <input
                type="email"
                required
                className="input-field"
                placeholder="you@example.com"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
            </div>

            <div>
              <label className="mb-1 block text-xs font-medium text-slate-700">Password</label>
              <input
                type="password"
                required
                minLength={8}
                className="input-field"
                placeholder="Minimum 8 characters"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            </div>

            {mode === 'register' && (
              <>
                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-700">
                    {role === 'RESTAURANT' ? 'Restaurant Name' : 'Full Name'}
                  </label>
                  <input
                    type="text"
                    required
                    className="input-field"
                    value={fullName}
                    onChange={(e) => setFullName(e.target.value)}
                  />
                </div>

                <div>
                  <label className="mb-1 block text-xs font-medium text-slate-700">Phone Number</label>
                  <input
                    type="text"
                    required
                    className="input-field"
                    placeholder="9100000001"
                    value={phoneNumber}
                    onChange={(e) => setPhoneNumber(e.target.value)}
                  />
                </div>

                {(role === 'CUSTOMER' || role === 'RESTAURANT') && (
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-700">Address</label>
                    <input
                      type="text"
                      required={role === 'RESTAURANT'}
                      className="input-field"
                      value={address}
                      onChange={(e) => setAddress(e.target.value)}
                    />
                  </div>
                )}

                {role === 'RESTAURANT' && (
                  <div className="grid grid-cols-2 gap-3">
                    <div>
                      <label className="mb-1 block text-xs font-medium text-slate-700">Latitude</label>
                      <input
                        type="number"
                        step="any"
                        required
                        className="input-field"
                        value={latitude}
                        onChange={(e) => setLatitude(e.target.value)}
                      />
                    </div>
                    <div>
                      <label className="mb-1 block text-xs font-medium text-slate-700">Longitude</label>
                      <input
                        type="number"
                        step="any"
                        required
                        className="input-field"
                        value={longitude}
                        onChange={(e) => setLongitude(e.target.value)}
                      />
                    </div>
                  </div>
                )}

                {role === 'RIDER' && (
                  <div>
                    <label className="mb-1 block text-xs font-medium text-slate-700">
                      Max Concurrent Capacity
                    </label>
                    <input
                      type="number"
                      min={1}
                      max={10}
                      required
                      className="input-field"
                      value={maxCapacity}
                      onChange={(e) => setMaxCapacity(e.target.value)}
                    />
                  </div>
                )}
              </>
            )}

            <button type="submit" disabled={submitting} className="btn-primary w-full py-2.5">
              {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
              <span>{mode === 'login' ? 'Sign In' : 'Create Account'}</span>
            </button>
          </form>
        </div>

        {showEvalMode && (
          <div className="card p-4">
            <button
              type="button"
              onClick={() => setEvalOpen((v) => !v)}
              className="flex w-full items-center justify-between text-xs font-semibold text-slate-700"
            >
              <span className="flex items-center gap-1.5">
                <Sparkles className="h-4 w-4 text-tomato-600" />
                Evaluation Mode — Quick Actor Provisioning
              </span>
              <span className="text-slate-400">{evalOpen ? 'Hide' : 'Show'}</span>
            </button>
            {evalOpen && (
              <div className="mt-3 space-y-3 border-t border-slate-100 pt-3 text-xs text-slate-600">
                <p>
                  Calls <code className="rounded bg-slate-100 px-1 py-0.5">POST /api/eval/actors</code>{' '}
                  to create 1 customer, 1 restaurant, and 2 riders near Bengaluru (requires backend{' '}
                  <code className="rounded bg-slate-100 px-1 py-0.5">EVAL_ACTORS_ENABLED=true</code>).
                </p>
                <button
                  type="button"
                  disabled={evalLoading}
                  onClick={handleProvisionEval}
                  className="btn-secondary w-full"
                >
                  {evalLoading && <Loader2 className="h-4 w-4 animate-spin" />}
                  <span>Create Eval Actors &amp; Enter</span>
                </button>
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
