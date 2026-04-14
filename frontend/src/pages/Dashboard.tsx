import { useMemo } from "react";
import { Link } from "react-router-dom";
import {
  ArrowRight,
  CircleDollarSign,
  FileCheck2,
  TrendingUp,
  Wallet,
} from "lucide-react";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { Badge } from "@/components/ui/Badge";
import { LiveFeed } from "@/components/LiveFeed";
import { useAccounts, useReconciliationRuns } from "@/lib/queries";
import { formatCurrency, formatRelative } from "@/lib/utils";

export function DashboardPage() {
  const accounts = useAccounts();
  const runs = useReconciliationRuns();

  const totals = useMemo(() => {
    if (!accounts.data) return { balance: 0, currency: "USD", open: 0 };
    const byCurrency = new Map<string, number>();
    let open = 0;
    for (const a of accounts.data) {
      byCurrency.set(a.currency, (byCurrency.get(a.currency) ?? 0) + Number(a.balance));
      if (a.status === "OPEN") open += 1;
    }
    // Show the dominant currency total; multi-currency totals aren't meaningful.
    const [currency, balance] = [...byCurrency.entries()].sort(
      (a, b) => b[1] - a[1],
    )[0] ?? ["USD", 0];
    return { balance, currency, open };
  }, [accounts.data]);

  const reconSummary = useMemo(() => {
    if (!runs.data || runs.data.length === 0) {
      return { runs: 0, matched: 0, discrepancies: 0 };
    }
    return runs.data.reduce(
      (acc, r) => ({
        runs: acc.runs + 1,
        matched: acc.matched + r.matchedCount,
        discrepancies: acc.discrepancies + r.discrepancyCount,
      }),
      { runs: 0, matched: 0, discrepancies: 0 },
    );
  }, [runs.data]);

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">Dashboard</h1>
        <p className="text-sm text-muted-foreground">
          Real-time view of balances, accounts, and reconciliation health.
        </p>
      </div>

      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-4">
        <KpiCard
          icon={<CircleDollarSign className="h-4 w-4" />}
          label="Dominant-currency balance"
          value={formatCurrency(totals.balance, totals.currency)}
          hint={totals.currency}
        />
        <KpiCard
          icon={<Wallet className="h-4 w-4" />}
          label="Open accounts"
          value={totals.open.toString()}
          hint={`${accounts.data?.length ?? 0} total`}
        />
        <KpiCard
          icon={<FileCheck2 className="h-4 w-4" />}
          label="Reconciliation runs"
          value={reconSummary.runs.toString()}
          hint={`${reconSummary.matched} matched`}
        />
        <KpiCard
          icon={<TrendingUp className="h-4 w-4" />}
          label="Open discrepancies"
          value={reconSummary.discrepancies.toString()}
          hint={reconSummary.discrepancies > 0 ? "Needs review" : "All clear"}
          tone={reconSummary.discrepancies > 0 ? "destructive" : "success"}
        />
      </div>

      <LiveFeed />

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader className="flex flex-row items-center justify-between space-y-0">
            <div>
              <CardTitle>Accounts</CardTitle>
              <CardDescription>Top balances across all accounts.</CardDescription>
            </div>
            <Link
              to="/accounts"
              className="text-xs text-primary hover:underline inline-flex items-center gap-1"
            >
              View all <ArrowRight className="h-3 w-3" />
            </Link>
          </CardHeader>
          <CardContent className="p-0">
            {accounts.isLoading ? (
              <div className="p-6 text-sm text-muted-foreground">Loading…</div>
            ) : !accounts.data || accounts.data.length === 0 ? (
              <div className="p-6 text-sm text-muted-foreground">
                No accounts yet. Open one from the Accounts tab.
              </div>
            ) : (
              <div className="divide-y divide-border">
                {[...accounts.data]
                  .sort((a, b) => Number(b.balance) - Number(a.balance))
                  .slice(0, 5)
                  .map((a) => (
                    <Link
                      key={a.accountId}
                      to={`/accounts/${a.accountId}`}
                      className="flex items-center gap-4 px-6 py-3 hover:bg-accent/40"
                    >
                      <div className="flex h-9 w-9 items-center justify-center rounded-full bg-primary/10 text-xs font-semibold text-primary">
                        {a.ownerName.charAt(0).toUpperCase()}
                      </div>
                      <div className="min-w-0 flex-1">
                        <div className="truncate text-sm font-medium">{a.ownerName}</div>
                        <div className="truncate font-mono text-xs text-muted-foreground">
                          {a.accountId.slice(0, 12)}…
                        </div>
                      </div>
                      <div className="text-right tabular-nums">
                        <div className="text-sm font-semibold">
                          {formatCurrency(a.balance, a.currency)}
                        </div>
                        <div className="text-xs text-muted-foreground">
                          {formatRelative(a.updatedAt)}
                        </div>
                      </div>
                    </Link>
                  ))}
              </div>
            )}
          </CardContent>
        </Card>

        <Card>
          <CardHeader className="flex flex-row items-center justify-between space-y-0">
            <div>
              <CardTitle>Recent reconciliation runs</CardTitle>
              <CardDescription>Most recent matching windows.</CardDescription>
            </div>
            <Link
              to="/reconciliation"
              className="text-xs text-primary hover:underline inline-flex items-center gap-1"
            >
              View all <ArrowRight className="h-3 w-3" />
            </Link>
          </CardHeader>
          <CardContent className="p-0">
            {runs.isLoading ? (
              <div className="p-6 text-sm text-muted-foreground">Loading…</div>
            ) : !runs.data || runs.data.length === 0 ? (
              <div className="p-6 text-sm text-muted-foreground">
                No runs yet. Upload a statement and kick off a run.
              </div>
            ) : (
              <div className="divide-y divide-border">
                {runs.data.slice(0, 5).map((r) => (
                  <div
                    key={r.runId}
                    className="flex items-center gap-4 px-6 py-3 text-sm"
                  >
                    <Badge
                      variant={
                        r.status === "COMPLETED"
                          ? "success"
                          : r.status === "FAILED"
                            ? "destructive"
                            : "secondary"
                      }
                    >
                      {r.status}
                    </Badge>
                    <div className="min-w-0 flex-1 font-mono text-xs text-muted-foreground">
                      {r.runId.slice(0, 12)}…
                    </div>
                    <div className="text-right">
                      <div className="font-semibold tabular-nums">{r.matchedCount}</div>
                      <div className="text-[10px] uppercase tracking-wide text-muted-foreground">
                        matched
                      </div>
                    </div>
                    <div className="text-right">
                      <div
                        className={`font-semibold tabular-nums ${
                          r.discrepancyCount > 0 ? "text-destructive" : ""
                        }`}
                      >
                        {r.discrepancyCount}
                      </div>
                      <div className="text-[10px] uppercase tracking-wide text-muted-foreground">
                        issues
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}

function KpiCard({
  icon,
  label,
  value,
  hint,
  tone,
}: {
  icon: React.ReactNode;
  label: string;
  value: string;
  hint?: string;
  tone?: "destructive" | "success";
}) {
  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between space-y-0 pb-2">
        <CardDescription className="text-xs uppercase tracking-wide">
          {label}
        </CardDescription>
        <div className="flex h-7 w-7 items-center justify-center rounded-md bg-primary/10 text-primary">
          {icon}
        </div>
      </CardHeader>
      <CardContent>
        <div
          className={`text-2xl font-semibold tabular-nums ${
            tone === "destructive" ? "text-destructive" : ""
          } ${tone === "success" ? "text-success" : ""}`}
        >
          {value}
        </div>
        {hint ? (
          <div className="mt-1 text-xs text-muted-foreground">{hint}</div>
        ) : null}
      </CardContent>
    </Card>
  );
}
