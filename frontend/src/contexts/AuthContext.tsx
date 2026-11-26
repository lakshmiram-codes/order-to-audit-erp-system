import React, { createContext, useContext, useState, useCallback } from 'react';
import { api } from '../api/client';
import { ApiResponse, AuthUser, RoleName } from '../types';

interface AuthContextValue {
  user: AuthUser | null;
  token: string | null;
  login: (username: string, password: string) => Promise<AuthUser>;
  logout: () => void;
  hasRole: (...roles: RoleName[]) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [token, setToken] = useState<string | null>(() => localStorage.getItem('erp_token'));
  const [user, setUser] = useState<AuthUser | null>(() => {
    const raw = localStorage.getItem('erp_user');
    return raw ? JSON.parse(raw) : null;
  });

  const login = useCallback(async (username: string, password: string) => {
    const res = await api.post<ApiResponse<AuthUser & { token: string }>>('/auth/login', {
      username,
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
    localStorage.setItem('erp_token', payload.token);
    localStorage.setItem('erp_user', JSON.stringify(authUser));
    setToken(payload.token);
    setUser(authUser);
    return authUser;
  }, []);

  const logout = useCallback(() => {
    localStorage.removeItem('erp_token');
    localStorage.removeItem('erp_user');
    setToken(null);
    setUser(null);
  }, []);

  const hasRole = useCallback(
    (...roles: RoleName[]) => {
      if (!user) return false;
      return roles.some((r) => user.roles.includes(r));
    },
    [user]
  );

  return (
    <AuthContext.Provider value={{ user, token, login, logout, hasRole }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
