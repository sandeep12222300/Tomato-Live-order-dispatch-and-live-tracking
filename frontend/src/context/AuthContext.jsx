import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { getStoredToken, setStoredToken } from '../services/api';
import {
  fetchCurrentUser,
  fetchMyCustomerProfile,
  fetchMyRestaurantProfile,
  fetchMyRiderProfile,
  loginUser,
  registerUser,
} from '../services/authService';

const AuthContext = createContext(null);
const EVAL_ACTORS_KEY = 'tomatolive_eval_actors';

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [profile, setProfile] = useState(null);
  const [loading, setLoading] = useState(true);
  const [evalActors, setEvalActors] = useState(() => {
    try {
      const saved = localStorage.getItem(EVAL_ACTORS_KEY);
      return saved ? JSON.parse(saved) : null;
    } catch {
      return null;
    }
  });

  const loadProfileForRole = useCallback(async (role) => {
    try {
      if (role === 'CUSTOMER') return await fetchMyCustomerProfile();
      if (role === 'RESTAURANT') return await fetchMyRestaurantProfile();
      if (role === 'RIDER') return await fetchMyRiderProfile();
      return null;
    } catch (err) {
      if (err?.response?.status === 404) return null;
      throw err;
    }
  }, []);

  const refreshProfile = useCallback(async () => {
    if (!user?.role) return null;
    const loaded = await loadProfileForRole(user.role);
    setProfile(loaded);
    return loaded;
  }, [user, loadProfileForRole]);

  const hydrateSession = useCallback(async () => {
    const token = getStoredToken();
    if (!token) {
      setUser(null);
      setProfile(null);
      setLoading(false);
      return;
    }
    try {
      const me = await fetchCurrentUser();
      setUser(me);
      const prof = await loadProfileForRole(me.role);
      setProfile(prof);
    } catch {
      setStoredToken(null);
      setUser(null);
      setProfile(null);
    } finally {
      setLoading(false);
    }
  }, [loadProfileForRole]);

  useEffect(() => {
    hydrateSession();
  }, [hydrateSession]);

  const login = useCallback(async (credentials) => {
    const data = await loginUser(credentials);
    setStoredToken(data.accessToken);
    const me = { userId: data.userId, email: data.email, role: data.role };
    setUser(me);
    const prof = await loadProfileForRole(me.role);
    setProfile(prof);
    return me;
  }, [loadProfileForRole]);

  const register = useCallback(async (payload) => {
    const data = await registerUser(payload);
    setStoredToken(data.accessToken);
    const me = { userId: data.userId, email: data.email, role: data.role };
    setUser(me);
    setProfile(null);
    return me;
  }, []);

  const switchToToken = useCallback(async (token) => {
    setStoredToken(token);
    setLoading(true);
    try {
      const me = await fetchCurrentUser();
      setUser(me);
      const prof = await loadProfileForRole(me.role);
      setProfile(prof);
      return me;
    } finally {
      setLoading(false);
    }
  }, [loadProfileForRole]);

  const saveEvalActors = useCallback((actors) => {
    setEvalActors(actors);
    if (actors) {
      localStorage.setItem(EVAL_ACTORS_KEY, JSON.stringify(actors));
    } else {
      localStorage.removeItem(EVAL_ACTORS_KEY);
    }
  }, []);

  const logout = useCallback(() => {
    setStoredToken(null);
    setUser(null);
    setProfile(null);
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        profile,
        setProfile,
        loading,
        evalActors,
        saveEvalActors,
        login,
        register,
        logout,
        refreshProfile,
        switchToToken,
        isAuthenticated: Boolean(user),
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used within AuthProvider');
  return ctx;
}
