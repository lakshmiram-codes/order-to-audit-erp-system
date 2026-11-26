import React, { createContext, useContext, useState, useCallback, useEffect } from 'react';
import { api } from '../api/client';
import { ApiResponse, AuthUser, RoleName } from '../types';

interface AuthContextValue {
  user: AuthUser | null;
  token: string | null;
  loading: boolean;
  isAuthenticated: boolean;
  login: (username: string, password: string) => Promise<AuthUser>;
  logout: () => Promise<void>;
  hasRole: (...roles: RoleName[]) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [token, setToken] = useState<string | null>(() => localStorage.getItem('erp_token'));
  const [user, setUser] = useState<AuthUser | null>(null);
  const [loading, setLoading] = useState<boolean>(() => Boolean(localStorage.getItem('erp_token')));

  const clearSession = useCallback(() => {
    localStorage.removeItem('erp_token');
    localStorage.removeItem('erp_user');
    setToken(null);
    setUser(null);
  }, []);

  // Always verify token and hydrate authoritative user + roles from backend (/auth/me)
  // rather than trusting mutable browser storage role values.
  useEffect(() => {
    let active = true;
    const verifySession = async () => {
      if (!token) {
        if (active) {
          setUser(null);
          setLoading(false);
        }
        return;
      }
      try {
        const res = await api.get<ApiResponse<AuthUser & { id?: number }>>('/auth/me');
        if (!active) return;
        const me = res.data.data;
        setUser({
          userId: me.userId ?? me.id ?? 0,
          username: me.username,
          fullName: me.fullName,
          email: me.email,
          roles: me.roles,
        });
      } catch {
        if (active) {
          clearSession();
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    };
    verifySession();
    return () => {
      active = false;
    };
  }, [token, clearSession]);

  useEffect(() => {
    const onUnauthorized = () => {
      clearSession();
    };
    window.addEventListener('erp:unauthorized', onUnauthorized);
    return () => window.removeEventListener('erp:unauthorized', onUnauthorized);
  }, [clearSession]);

  const login = useCallback(async (username: string, password: string) => {
    const res = await api.post<ApiResponse<AuthUser & { token: string }>>('/auth/login', {
      username: username.trim(),
      password,
    });
    const payload = res.data.data;
    const authUser: AuthUser = {
      userId: payload.userId,
      username: payload.username,
      fullName: payload.fullName,
      email: payload.email,
      roles: payload.roles,
    };
    // Trade-off: JWT is stored in localStorage for SPA Bearer authorization;
    // roles are re-verified via /auth/me on reload and enforced per-request on backend.
    localStorage.setItem('erp_token', payload.token);
    setToken(payload.token);
    setUser(authUser);
    setLoading(false);
    return authUser;
  }, []);

  const logout = useCallback(async () => {
    try {
      if (localStorage.getItem('erp_token')) {
        await api.post('/auth/logout');
      }
    } catch {
      // Ignore network/expiry errors on logout; client token removal still proceeds
    } finally {
      clearSession();
    }
  }, [clearSession]);

  const hasRole = useCallback(
    (...roles: RoleName[]) => {
      if (!user) return false;
      return roles.some((r) => user.roles.includes(r));
    },
    [user]
  );

  return (
    <AuthContext.Provider
      value={{
        user,
        token,
        loading,
        isAuthenticated: Boolean(token && user),
        login,
        logout,
        hasRole,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
