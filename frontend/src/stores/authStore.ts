import { create } from "zustand";
import { persist } from "zustand/middleware";
import type { LoginResponse, UserSummary } from "@/lib/types";

interface AuthState {
  token: string | null;
  user: UserSummary | null;
  expiresAt: number | null;
  setSession: (response: LoginResponse) => void;
  logout: () => void;
  isAuthenticated: () => boolean;
}

export const useAuthStore = create<AuthState>()(
  persist(
    (set, get) => ({
      token: null,
      user: null,
      expiresAt: null,
      setSession: (response) =>
        set({
          token: response.token,
          user: response.user,
          expiresAt: Date.now() + response.expiresInSeconds * 1000,
        }),
      logout: () => set({ token: null, user: null, expiresAt: null }),
      isAuthenticated: () => {
        const { token, expiresAt } = get();
        if (!token) return false;
        if (expiresAt && Date.now() > expiresAt) return false;
        return true;
      },
    }),
    { name: "recon-auth" },
  ),
);
