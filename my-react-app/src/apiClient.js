import axios from "axios";

const baseURL = import.meta.env.VITE_API_URL;

export const apiClient = axios.create({ baseURL });

// The access token lives only in this module's memory, never in localStorage.
// That's deliberate: it disappears on tab close/refresh, and an XSS payload
// that reads localStorage only gets a (revocable) refresh token, not a live
// bearer token it could replay immediately.
let accessToken = null;
let onAuthChange = null; // wired up by AuthContext so it can react to silent refresh/logout

export function setAccessToken(token) {
  accessToken = token;
}

export function getAccessToken() {
  return accessToken;
}

export function setAuthChangeHandler(handler) {
  onAuthChange = handler;
}

apiClient.interceptors.request.use((config) => {
  if (accessToken) {
    config.headers.Authorization = `Bearer ${accessToken}`;
  }
  return config;
});

// Several requests can fail with 401 at the same moment (e.g. a page that
// fires 3 calls on mount, all using an access token that just expired).
// They share one in-flight refresh: each refresh rotates the refresh token
// (the one sent stops working), so three parallel refreshes would fail two.
let refreshPromise = null;

const refreshWith = (refreshToken) => axios.post(`${baseURL ?? ""}/api/auth/refresh`, { refreshToken });

// The refresh token is shared by the tabs (localStorage). If another tab rotated it
// meanwhile, ours was refused but the new one is already stored: retry once with it.
async function refreshSession() {
  const tried = localStorage.getItem("refreshToken");
  try {
    return { ...(await refreshWith(tried)), tried };
  } catch (error) {
    const now = localStorage.getItem("refreshToken");
    if (now && now !== tried) return { ...(await refreshWith(now)), tried: now };
    throw Object.assign(error, { tried });
  }
}

apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const { response, config } = error;

    if (!response || response.status !== 401 || config._retried) {
      return Promise.reject(error);
    }
    if (!localStorage.getItem("refreshToken")) {
      return Promise.reject(error);
    }

    config._retried = true;

    try {
      if (!refreshPromise) {
        refreshPromise = refreshSession().finally(() => {
          refreshPromise = null;
        });
      }
      const { data } = await refreshPromise;
      accessToken = data.accessToken;
      localStorage.setItem("refreshToken", data.refreshToken);
      onAuthChange?.(data.accessToken);
      config.headers.Authorization = `Bearer ${data.accessToken}`;
      return apiClient(config);
    } catch (refreshError) {
      accessToken = null;
      // only forget the token we tried: a newer one may belong to another tab's live session
      if (localStorage.getItem("refreshToken") === refreshError.tried) localStorage.removeItem("refreshToken");
      onAuthChange?.(null);
      return Promise.reject(refreshError);
    }
  }
);
