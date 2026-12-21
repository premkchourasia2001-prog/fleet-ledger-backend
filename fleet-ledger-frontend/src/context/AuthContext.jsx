import React, { createContext, useContext, useState, useCallback } from 'react';
import {
  getBaseUrl,
  setBaseUrl as saveBaseUrl,
  getToken,
  getStoredUser,
  setSession,
  clearSession,
  authApi,
} from '../api/client';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [baseUrl, setBaseUrlState] = useState(getBaseUrl());
  const [token, setToken] = useState(getToken());
  const [user, setUser] = useState(getStoredUser());
  const [toast, setToast] = useState(null);

  const showToast = useCallback((message, type = 'success') => {
    setToast({ message, type, id: Date.now() });
    setTimeout(() => {
      setToast((prev) => (prev && Date.now() - prev.id >= 3400 ? null : prev));
    }, 3500);
  }, []);

  const updateBaseUrl = useCallback(
    (url) => {
      const clean = saveBaseUrl(url);
      setBaseUrlState(clean);
      showToast(`Backend URL updated to ${clean}`, 'info');
    },
    [showToast]
  );

  const login = useCallback(async (email, password) => {
    const data = await authApi.login(email, password);
    if (data?.token) {
      setSession(data.token, data.user || { email });
      setToken(data.token);
      setUser(data.user || { email });
    }
    return data;
  }, []);

  const applyAuthData = useCallback((data) => {
    if (data?.token) {
      setSession(data.token, data.user);
      setToken(data.token);
      setUser(data.user);
    }
  }, []);

  const logout = useCallback(() => {
    clearSession();
    setToken('');
    setUser(null);
  }, []);

  return (
    <AuthContext.Provider
      value={{
        baseUrl,
        updateBaseUrl,
        token,
        user,
        role: user?.role || null,
        isAuthenticated: Boolean(token),
        login,
        applyAuthData,
        logout,
        showToast,
        toast,
      }}
    >
      {children}
      {toast && (
        <div className="fixed bottom-5 right-5 z-50 max-w-sm animate-bounce-once">
          <div
            className={`rounded-xl px-4 py-3 text-sm font-medium text-white shadow-lg flex items-center gap-2 ${
              toast.type === 'error'
                ? 'bg-red-600'
                : toast.type === 'info'
                ? 'bg-slate-800'
                : 'bg-emerald-600'
            }`}
          >
            <span>{toast.message}</span>
          </div>
        </div>
      )}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  return useContext(AuthContext);
}
