import { useMemo, useRef, useState, type FormEvent } from "react";
import { FileCheck2, Loader2, Upload } from "lucide-react";
import { Button } from "@/components/ui/Button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { Input } from "@/components/ui/Input";
import { Label } from "@/components/ui/Label";
import { Badge } from "@/components/ui/Badge";
import {
  useDiscrepancies,
  useReconciliationRuns,
  useRunReconciliation,
  useUploadStatement,
} from "@/lib/queries";
import { extractErrorMessage } from "@/lib/api";
import { formatDateTime, formatRelative } from "@/lib/utils";
import type { ReconciliationRun, Discrepancy } from "@/lib/types";

const discrepancyTone: Record<string, "destructive" | "warning" | "secondary"> = {
  MISSING_INTERNAL: "destructive",
  MISSING_EXTERNAL: "warning",
  AMOUNT_MISMATCH: "warning",
  DATE_MISMATCH: "secondary",
  DUPLICATE: "secondary",
};

export function ReconciliationPage() {
  const runs = useReconciliationRuns();
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);

  const selected = useMemo(
    () => runs.data?.find((r) => r.runId === selectedRunId) ?? null,
    [runs.data, selectedRunId],
  );

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">Reconciliation</h1>
        <p className="text-sm text-muted-foreground">
          Upload bank statements, run reconciliation over a period, and triage discrepancies.
        </p>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <UploadCard />
        <RunCard />
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Recent runs</CardTitle>
          <CardDescription>Click a run to inspect discrepancies.</CardDescription>
        </CardHeader>
        <CardContent className="p-0">
          {runs.isLoading ? (
            <div className="p-6 text-sm text-muted-foreground">Loading…</div>
          ) : !runs.data || runs.data.length === 0 ? (
            <div className="flex flex-col items-center gap-2 p-10 text-center">
              <FileCheck2 className="h-6 w-6 text-muted-foreground" />
              <div className="text-sm text-muted-foreground">No runs yet.</div>
            </div>
          ) : (
            <div className="divide-y divide-border">
              {runs.data.map((r) => (
                <RunRow
                  key={r.runId}
                  run={r}
                  selected={r.runId === selectedRunId}
                  onSelect={() => setSelectedRunId(r.runId)}
                />
              ))}
            </div>
          )}
        </CardContent>
      </Card>

      {selected ? <DiscrepanciesCard run={selected} /> : null}
    </div>
  );
}

function UploadCard() {
  const upload = useUploadStatement();
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [file, setFile] = useState<File | null>(null);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (!file) return;
    try {
      await upload.mutateAsync(file);
      setFile(null);
      if (fileRef.current) fileRef.current.value = "";
    } catch {
      // rendered below
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <Upload className="h-4 w-4" />
          Upload statement CSV
        </CardTitle>
        <CardDescription>
          Parses rows and inserts any the engine hasn't seen before.
        </CardDescription>
      </CardHeader>
      <form onSubmit={handleSubmit}>
        <CardContent className="space-y-3">
          <Input
            ref={fileRef}
            type="file"
            accept=".csv,text/csv"
            onChange={(e) => setFile(e.target.files?.[0] ?? null)}
            required
          />
          {upload.isSuccess && upload.data ? (
            <div className="rounded-md border border-success/30 bg-success/10 px-3 py-2 text-xs text-success">
              Parsed {upload.data.parsed}, inserted {upload.data.inserted}, skipped{" "}
              {upload.data.skipped} duplicates.
            </div>
          ) : null}
          {upload.isError ? (
            <div className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-xs text-destructive">
              {extractErrorMessage(upload.error, "Upload failed")}
            </div>
          ) : null}
          <Button type="submit" disabled={!file || upload.isPending} className="w-full">
            {upload.isPending ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                Uploading…
              </>
            ) : (
              "Upload"
            )}
          </Button>
        </CardContent>
      </form>
    </Card>
  );
}

function RunCard() {
  const run = useRunReconciliation();
  const [periodStart, setPeriodStart] = useState(() => {
    const d = new Date();
    d.setDate(d.getDate() - 7);
    d.setHours(0, 0, 0, 0);
    return d.toISOString().slice(0, 16);
  });
  const [periodEnd, setPeriodEnd] = useState(() => {
    const d = new Date();
    d.setHours(23, 59, 0, 0);
    return d.toISOString().slice(0, 16);
  });

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    try {
      await run.mutateAsync({
        periodStart: new Date(periodStart).toISOString(),
        periodEnd: new Date(periodEnd).toISOString(),
      });
    } catch {
      // handled below
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <FileCheck2 className="h-4 w-4" />
          Run reconciliation
        </CardTitle>
        <CardDescription>
          Matches internal transactions against uploaded statements for the window.
        </CardDescription>
      </CardHeader>
      <form onSubmit={handleSubmit}>
        <CardContent className="space-y-3">
          <div className="grid gap-3 md:grid-cols-2">
            <div className="space-y-2">
              <Label htmlFor="periodStart">Period start</Label>
              <Input
                id="periodStart"
                type="datetime-local"
                value={periodStart}
                onChange={(e) => setPeriodStart(e.target.value)}
                required
              />
            </div>
            <div className="space-y-2">
              <Label htmlFor="periodEnd">Period end</Label>
              <Input
                id="periodEnd"
                type="datetime-local"
                value={periodEnd}
                onChange={(e) => setPeriodEnd(e.target.value)}
                required
              />
            </div>
          </div>
          {run.isError ? (
            <div className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-xs text-destructive">
              {extractErrorMessage(run.error, "Run failed")}
            </div>
          ) : null}
          {run.isSuccess && run.data ? (
            <div className="rounded-md border border-border bg-muted/40 px-3 py-2 text-xs">
              Matched {run.data.matchedCount} · {run.data.discrepancyCount} discrepancies
            </div>
          ) : null}
          <Button type="submit" disabled={run.isPending} className="w-full">
            {run.isPending ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                Running…
              </>
            ) : (
              "Run reconciliation"
            )}
          </Button>
        </CardContent>
      </form>
    </Card>
  );
}

function RunRow({
  run,
  selected,
  onSelect,
}: {
  run: ReconciliationRun;
  selected: boolean;
  onSelect: () => void;
}) {
  const statusVariant =
    run.status === "COMPLETED"
      ? "success"
      : run.status === "FAILED"
        ? "destructive"
        : "secondary";
  return (
    <button
      type="button"
      onClick={onSelect}
      className={`flex w-full items-center gap-4 px-6 py-3 text-left transition-colors hover:bg-accent/40 ${
        selected ? "bg-accent/30" : ""
      }`}
    >
      <div className="min-w-0 flex-1">
        <div className="flex items-center gap-2">
          <span className="font-mono text-xs text-muted-foreground">
            {run.runId.slice(0, 8)}…
          </span>
          <Badge variant={statusVariant}>{run.status}</Badge>
        </div>
        <div className="mt-1 text-xs text-muted-foreground">
          {formatDateTime(run.periodStart)} → {formatDateTime(run.periodEnd)} ·{" "}
          {formatRelative(run.startedAt)}
        </div>
      </div>
      <div className="flex items-center gap-4 text-xs tabular-nums">
        <Stat label="Matched" value={run.matchedCount} />
        <Stat label="Discrepancies" value={run.discrepancyCount} tone={run.discrepancyCount > 0 ? "destructive" : undefined} />
      </div>
    </button>
  );
}

function Stat({
  label,
  value,
  tone,
}: {
  label: string;
  value: number;
  tone?: "destructive";
}) {
  return (
    <div className="text-right">
      <div className={`text-sm font-semibold ${tone === "destructive" ? "text-destructive" : ""}`}>
        {value}
      </div>
      <div className="text-[10px] uppercase tracking-wide text-muted-foreground">{label}</div>
    </div>
  );
}

function DiscrepanciesCard({ run }: { run: ReconciliationRun }) {
  const discrepancies = useDiscrepancies(run.runId);
  return (
    <Card>
      <CardHeader>
        <CardTitle>Discrepancies · {run.runId.slice(0, 8)}…</CardTitle>
        <CardDescription>
          {run.discrepancyCount} total · {run.matchedCount} matched ·{" "}
          {run.internalCount} internal · {run.externalCount} external
        </CardDescription>
      </CardHeader>
      <CardContent className="p-0">
        {discrepancies.isLoading ? (
          <div className="p-6 text-sm text-muted-foreground">Loading…</div>
        ) : !discrepancies.data || discrepancies.data.length === 0 ? (
          <div className="p-6 text-sm text-muted-foreground">No discrepancies in this run.</div>
        ) : (
          <div className="divide-y divide-border">
            {discrepancies.data.map((d) => (
              <DiscrepancyRow key={d.discrepancyId} discrepancy={d} />
            ))}
          </div>
        )}
      </CardContent>
    </Card>
  );
}

function DiscrepancyRow({ discrepancy }: { discrepancy: Discrepancy }) {
  const tone = discrepancyTone[discrepancy.type] ?? "secondary";
  return (
    <div className="flex items-center gap-4 px-6 py-3">
      <Badge variant={tone}>{discrepancy.type.replaceAll("_", " ")}</Badge>
      <div className="min-w-0 flex-1 text-xs text-muted-foreground">
        <div className="font-mono">
          {discrepancy.accountId ?? "—"} · {formatRelative(discrepancy.createdAt)}
        </div>
        {discrepancy.amountDiff ? (
          <div>Δ {discrepancy.amountDiff}</div>
        ) : null}
      </div>
      <Badge variant={discrepancy.status === "RESOLVED" ? "success" : "outline"}>
        {discrepancy.status}
      </Badge>
    </div>
  );
}
