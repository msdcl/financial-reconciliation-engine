import { Radio } from "lucide-react";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { Badge } from "@/components/ui/Badge";
import { useLiveFeedStore } from "@/stores/liveFeedStore";
import { formatRelative } from "@/lib/utils";
import { useLiveFeed } from "@/lib/useLiveFeed";

export function LiveFeed() {
  // Activates the shared STOMP client for as long as this card is mounted.
  useLiveFeed();
  const connected = useLiveFeedStore((s) => s.connected);
  const events = useLiveFeedStore((s) => s.events);

  return (
    <Card>
      <CardHeader className="flex flex-row items-start justify-between space-y-0">
        <div>
          <CardTitle className="flex items-center gap-2 text-base">
            <Radio className="h-4 w-4" />
            Live event feed
          </CardTitle>
          <CardDescription>
            STOMP subscription to <code className="font-mono">/topic/transactions</code>
          </CardDescription>
        </div>
        <div className="flex items-center gap-2">
          <span
            className={`relative flex h-2.5 w-2.5 ${
              connected ? "" : "opacity-40"
            }`}
          >
            {connected ? (
              <span className="absolute inline-flex h-full w-full animate-pulse-dot rounded-full bg-success/60" />
            ) : null}
            <span
              className={`relative inline-flex h-2.5 w-2.5 rounded-full ${
                connected ? "bg-success" : "bg-muted-foreground"
              }`}
            />
          </span>
          <span className="text-xs text-muted-foreground">
            {connected ? "Connected" : "Disconnected"}
          </span>
        </div>
      </CardHeader>
      <CardContent className="p-0">
        {events.length === 0 ? (
          <div className="p-6 text-sm text-muted-foreground">
            Waiting for events… Post a deposit or run a transfer to see activity here.
          </div>
        ) : (
          <div className="max-h-80 divide-y divide-border overflow-y-auto scrollbar-thin">
            {events.map((event) => (
              <div
                key={event.id}
                className="flex items-center gap-3 px-6 py-2.5 animate-fade-in"
              >
                <Badge variant="outline" className="font-mono text-[10px]">
                  {event.eventType}
                </Badge>
                <div className="min-w-0 flex-1 font-mono text-xs text-muted-foreground">
                  {event.aggregateId.slice(0, 12)}…
                  {event.version != null ? ` · v${event.version}` : ""}
                </div>
                <div className="text-xs text-muted-foreground">
                  {formatRelative(new Date(event.timestamp))}
                </div>
              </div>
            ))}
          </div>
        )}
      </CardContent>
    </Card>
  );
}
