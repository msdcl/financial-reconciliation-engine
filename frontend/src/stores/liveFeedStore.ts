import { create } from "zustand";

export interface LiveEvent {
  id: string;
  aggregateId: string;
  eventType: string;
  version: number | null;
  timestamp: number;
  payload: unknown;
}

interface LiveFeedState {
  connected: boolean;
  events: LiveEvent[];
  setConnected: (connected: boolean) => void;
  pushEvent: (event: LiveEvent) => void;
  clear: () => void;
}

const MAX_EVENTS = 50;

export const useLiveFeedStore = create<LiveFeedState>((set) => ({
  connected: false,
  events: [],
  setConnected: (connected) => set({ connected }),
  pushEvent: (event) =>
    set((state) => ({
      events: [event, ...state.events].slice(0, MAX_EVENTS),
    })),
  clear: () => set({ events: [] }),
}));
