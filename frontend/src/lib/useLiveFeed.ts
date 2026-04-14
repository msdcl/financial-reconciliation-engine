import { useEffect } from "react";
import { Client, type IMessage } from "@stomp/stompjs";
import { useQueryClient } from "@tanstack/react-query";
import { useLiveFeedStore, type LiveEvent } from "@/stores/liveFeedStore";
import { queryKeys } from "@/lib/queries";

interface BroadcastPayload {
  aggregateId: string;
  eventType: string | null;
  version: string | null;
  payload: string | null;
  timestamp: number;
}

// Singleton client so multiple mounted components share one WebSocket.
let sharedClient: Client | null = null;
let refCount = 0;

function buildClient(
  onMessage: (msg: IMessage) => void,
  setConnected: (connected: boolean) => void,
): Client {
  const wsProtocol = window.location.protocol === "https:" ? "wss:" : "ws:";
  const brokerURL = `${wsProtocol}//${window.location.host}/ws`;

  const client = new Client({
    brokerURL,
    reconnectDelay: 2_000,
    heartbeatIncoming: 10_000,
    heartbeatOutgoing: 10_000,
    onConnect: () => {
      setConnected(true);
      client.subscribe("/topic/transactions", onMessage);
    },
    onDisconnect: () => setConnected(false),
    onWebSocketClose: () => setConnected(false),
    onStompError: (frame) => {
      // eslint-disable-next-line no-console
      console.warn("STOMP error", frame.headers["message"]);
    },
  });
  return client;
}

/**
 * Subscribes the calling component to the live transaction feed. Reference
 * counts the shared STOMP client so the connection lifecycle matches the
 * first-mount / last-unmount window.
 */
export function useLiveFeed() {
  const pushEvent = useLiveFeedStore((s) => s.pushEvent);
  const setConnected = useLiveFeedStore((s) => s.setConnected);
  const queryClient = useQueryClient();

  useEffect(() => {
    refCount += 1;
    if (!sharedClient) {
      sharedClient = buildClient(
        (message: IMessage) => {
          try {
            const body = JSON.parse(message.body) as BroadcastPayload;
            const versionStr = body.version;
            const parsedVersion = versionStr != null ? Number(versionStr) : null;
            const event: LiveEvent = {
              id: `${body.aggregateId}-${versionStr ?? body.timestamp}-${Math.random()
                .toString(36)
                .slice(2, 8)}`,
              aggregateId: body.aggregateId,
              eventType: body.eventType ?? "unknown",
              version: Number.isFinite(parsedVersion) ? parsedVersion : null,
              timestamp: body.timestamp,
              payload: body.payload ? safeParse(body.payload) : null,
            };
            pushEvent(event);
            // Refresh read-model queries so UI reflects the new state.
            queryClient.invalidateQueries({ queryKey: queryKeys.accounts });
            if (body.aggregateId) {
              queryClient.invalidateQueries({
                queryKey: queryKeys.account(body.aggregateId),
              });
              queryClient.invalidateQueries({
                queryKey: queryKeys.accountTransactions(body.aggregateId),
              });
            }
          } catch (err) {
            // eslint-disable-next-line no-console
            console.warn("Failed to parse live feed message", err);
          }
        },
        setConnected,
      );
      sharedClient.activate();
    }

    return () => {
      refCount -= 1;
      if (refCount <= 0 && sharedClient) {
        sharedClient.deactivate().catch(() => {});
        sharedClient = null;
        setConnected(false);
      }
    };
  }, [pushEvent, setConnected, queryClient]);
}

function safeParse(raw: string): unknown {
  try {
    return JSON.parse(raw);
  } catch {
    return raw;
  }
}
