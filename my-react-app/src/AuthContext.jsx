import { createContext, useContext, useEffect, useState, useCallback } from "react";
import { apiClient, setAccessToken, setAuthChangeHandler } from "./apiClient";

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [isLoading, setIsLoading] = useState(true);

  // apiClient calls this from its 401 handler with the new access token after a silent
  // refresh (same person, same role: the user stays as is), or with null when the refresh
  // failed: then the session is over.
  useEffect(() => {
    setAuthChangeHandler((token) => {
      if (!token) setUser(null);
    });
  }, []);

  // On first load there's no access token in memory (page was refreshed or
  // this is a new tab) — try to mint one from the refresh token in
  // localStorage before rendering protected content.
  useEffect(() => {
    // Declare an inner async function inside the effect
    const initializeAuth = async () => {
      const refreshToken = localStorage.getItem("refreshToken");
      if (!refreshToken) {
        setIsLoading(false);
        return;
      }

      try {
        const { data } = await apiClient.post("/api/auth/refresh", { refreshToken });
        setAccessToken(data.accessToken);
        localStorage.setItem("refreshToken", data.refreshToken);
        setUser({ role: data.Role, mustChangePassword: data.mustChangePassword });
      } catch {
        localStorage.removeItem("refreshToken");
      } finally {
        setIsLoading(false);
      }
    };

    // Execute the async function immediately
    initializeAuth();
  }, []);

  const login = useCallback(async (email, password) => {
    
    const { data } = await apiClient.post("/api/auth/login", { email, password });
    
    setAccessToken(data.accessToken);
    
    localStorage.setItem("refreshToken", data.refreshToken);
    
    setUser({ email, role: data.Role, mustChangePassword: data.mustChangePassword });

    return data;
  }, []);

  // An owner's login link (LinkLogin.jsx, /t/:token): the server swaps its token for the
  // same tokens /login returns; the student must then choose a password (mustChangePassword).
  const loginWithLink = useCallback(async (token) => {
    const { data } = await apiClient.post("/api/auth/link", { token });
    setAccessToken(data.accessToken);
    localStorage.setItem("refreshToken", data.refreshToken);
    setUser({ role: data.Role, mustChangePassword: data.mustChangePassword });
    return data;
  }, []);

  // A new access token now (e.g. after the first password: the old one still says a password is due)
  const refreshSession = useCallback(async () => {
    const { data } = await apiClient.post("/api/auth/refresh", { refreshToken: localStorage.getItem("refreshToken") });
    setAccessToken(data.accessToken);
    localStorage.setItem("refreshToken", data.refreshToken);
    setUser((current) => ({ ...current, role: data.Role, mustChangePassword: data.mustChangePassword }));
    return data;
  }, []);

  const logout = useCallback(async () => {
    const refreshToken = localStorage.getItem("refreshToken");
    try {
      if (refreshToken) {
        await apiClient.post("/api/auth/logout", { "refreshToken" : refreshToken });
      }
    } finally {
      setAccessToken(null);
      localStorage.removeItem("refreshToken");
      setUser(null);
    }
  }, []);

  const value = {
    user,
    isLoading,
    isAuthenticated: !!user,
    isAdmin: user?.role === "SUPER_ADMIN",
    login,
    loginWithLink,
    refreshSession,
    logout,
  };

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside an AuthProvider");
  return ctx;
}
