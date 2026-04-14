import { useMemo, useState, type FormEvent } from "react";
import { useNavigate, useParams } from "react-router-dom";
import {
  ArrowDownLeft,
  ArrowLeft,
  ArrowUpRight,
  Clock,
  Loader2,
} from "lucide-react";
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
  useAccount,
  useAccountTransactions,
  useDeposit,
  useTemporalAccount,
  useWithdraw,
} from "@/lib/queries";
import { extractErrorMessage } from "@/lib/api";
import { formatCurrency, formatDateTime, formatRelative } from "@/lib/utils";

export function AccountDetailPage() {
  const { accountId = "" } = useParams<{ accountId: string }>();
  const navigate = useNavigate();
  const account = useAccount(accountId);
  const txns = useAccountTransactions(accountId, 50);

  return (
    <div className="space-y-6">
      <div>
        <Button
          variant="ghost"
          size="sm"
          className="mb-2 -ml-2"
          onClick={() => navigate("/accounts")}
        >
          <ArrowLeft className="h-4 w-4" />
          Back to accounts
        </Button>
        {account.isLoading ? (
          <div className="flex items-center gap-2 text-sm text-muted-foreground">
            <Loader2 className="h-4 w-4 animate-spin" />
            Loading…
          </div>
        ) : account.isError || !account.data ? (
          <div className="text-sm text-destructive">
            {extractErrorMessage(account.error, "Account not found")}
          </div>
        ) : (
          <>
            <div className="flex items-baseline justify-between gap-4">
              <div>
                <h1 className="text-2xl font-semibold tracking-tight">
                  {account.data.ownerName}
                </h1>
                <p className="font-mono text-xs text-muted-foreground">
                  {account.data.accountId}
                </p>
              </div>
              <Badge variant={account.data.status === "OPEN" ? "success" : "secondary"}>
                {account.data.status}
              </Badge>
            </div>
            <div className="mt-4 grid gap-4 md:grid-cols-3">
              <Card>
                <CardHeader className="pb-2">
                  <CardDescription>Current balance</CardDescription>
                </CardHeader>
                <CardContent className="text-3xl font-semibold tabular-nums">
                  {formatCurrency(account.data.balance, account.data.currency)}
                </CardContent>
              </Card>
              <Card>
                <CardHeader className="pb-2">
                  <CardDescription>Version</CardDescription>
                </CardHeader>
                <CardContent className="text-3xl font-semibold tabular-nums">
                  {account.data.version}
                </CardContent>
              </Card>
              <Card>
                <CardHeader className="pb-2">
                  <CardDescription>Last updated</CardDescription>
                </CardHeader>
                <CardContent className="text-sm text-muted-foreground">
                  {formatDateTime(account.data.updatedAt)}
                  <div className="mt-0.5 text-xs">
                    ({formatRelative(account.data.updatedAt)})
                  </div>
                </CardContent>
              </Card>
            </div>
          </>
        )}
      </div>

      {account.data ? (
        <div className="grid gap-4 md:grid-cols-2">
          <MoveMoneyCard accountId={accountId} mode="deposit" />
          <MoveMoneyCard accountId={accountId} mode="withdraw" />
        </div>
      ) : null}

      {account.data ? <TemporalCard accountId={accountId} /> : null}

      <Card>
        <CardHeader>
          <CardTitle>Transactions</CardTitle>
          <CardDescription>Most recent activity for this account.</CardDescription>
        </CardHeader>
        <CardContent className="p-0">
          {txns.isLoading ? (
            <div className="p-6 text-sm text-muted-foreground">Loading…</div>
          ) : !txns.data || txns.data.length === 0 ? (
            <div className="p-6 text-sm text-muted-foreground">No transactions yet.</div>
          ) : (
            <div className="divide-y divide-border">
              {txns.data.map((t) => {
                const isDebit =
                  t.transactionType === "WITHDRAWAL" ||
                  t.transactionType === "TRANSFER_OUT";
                return (
                  <div
                    key={t.transactionId}
                    className="flex items-center gap-4 px-6 py-3"
                  >
                    <div
                      className={`flex h-8 w-8 items-center justify-center rounded-full ${
                        isDebit
                          ? "bg-destructive/10 text-destructive"
                          : "bg-success/10 text-success"
                      }`}
                    >
                      {isDebit ? (
                        <ArrowUpRight className="h-4 w-4" />
                      ) : (
                        <ArrowDownLeft className="h-4 w-4" />
                      )}
                    </div>
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2">
                        <span className="text-sm font-medium">
                          {t.transactionType}
                        </span>
                        <span className="text-xs text-muted-foreground">
                          v{t.eventVersion}
                        </span>
                      </div>
                      <div className="truncate text-xs text-muted-foreground">
                        {t.description ?? "—"} · {formatDateTime(t.occurredAt)}
                      </div>
                    </div>
                    <div className="text-right tabular-nums">
                      <div
                        className={`text-sm font-semibold ${
                          isDebit ? "text-destructive" : "text-success"
                        }`}
                      >
                        {isDebit ? "−" : "+"}
                        {formatCurrency(t.amount, t.currency)}
                      </div>
                      <div className="text-xs text-muted-foreground">
                        Bal {formatCurrency(t.runningBalance, t.currency)}
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

function MoveMoneyCard({
  accountId,
  mode,
}: {
  accountId: string;
  mode: "deposit" | "withdraw";
}) {
  const deposit = useDeposit(accountId);
  const withdraw = useWithdraw(accountId);
  const mutation = mode === "deposit" ? deposit : withdraw;
  const [amount, setAmount] = useState("");
  const [description, setDescription] = useState("");

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    try {
      await mutation.mutateAsync({ amount, description: description || undefined });
      setAmount("");
      setDescription("");
    } catch {
      // error rendered below
    }
  }

  const label = mode === "deposit" ? "Deposit" : "Withdraw";

  return (
    <Card>
      <CardHeader className="pb-3">
        <CardTitle className="text-base">{label}</CardTitle>
      </CardHeader>
      <form onSubmit={handleSubmit}>
        <CardContent className="space-y-3">
          <div className="space-y-2">
            <Label htmlFor={`${mode}-amount`}>Amount</Label>
            <Input
              id={`${mode}-amount`}
              type="number"
              min="0.01"
              step="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              required
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor={`${mode}-desc`}>Description</Label>
            <Input
              id={`${mode}-desc`}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Optional"
            />
          </div>
          {mutation.isError ? (
            <div className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-xs text-destructive">
              {extractErrorMessage(mutation.error, `${label} failed`)}
            </div>
          ) : null}
          <Button
            type="submit"
            className="w-full"
            variant={mode === "withdraw" ? "outline" : "default"}
            disabled={mutation.isPending}
          >
            {mutation.isPending ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                Submitting…
              </>
            ) : (
              label
            )}
          </Button>
        </CardContent>
      </form>
    </Card>
  );
}

function TemporalCard({ accountId }: { accountId: string }) {
  // Default to "now" in local ISO form (sliced to minute precision).
  const defaultAt = useMemo(() => {
    const d = new Date();
    d.setSeconds(0, 0);
    return d.toISOString().slice(0, 16);
  }, []);
  const [at, setAt] = useState<string>(defaultAt);
  const iso = useMemo(() => {
    if (!at) return null;
    const d = new Date(at);
    return Number.isNaN(d.getTime()) ? null : d.toISOString();
  }, [at]);

  const temporal = useTemporalAccount(accountId, iso);

  return (
    <Card>
      <CardHeader className="flex flex-row items-start justify-between space-y-0 pb-3">
        <div>
          <CardTitle className="flex items-center gap-2 text-base">
            <Clock className="h-4 w-4" />
            Temporal query
          </CardTitle>
          <CardDescription>
            Replay the event stream up to a point in time.
          </CardDescription>
        </div>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="flex flex-col gap-3 sm:flex-row sm:items-end">
          <div className="flex-1 space-y-2">
            <Label htmlFor="temporal-at">Point in time</Label>
            <Input
              id="temporal-at"
              type="datetime-local"
              value={at}
              onChange={(e) => setAt(e.target.value)}
            />
          </div>
        </div>
        {temporal.isFetching ? (
          <div className="text-xs text-muted-foreground">Replaying…</div>
        ) : temporal.isError ? (
          <div className="text-xs text-destructive">
            {extractErrorMessage(temporal.error, "No state available")}
          </div>
        ) : temporal.data ? (
          <div className="flex items-baseline gap-3 rounded-md border border-border bg-muted/30 px-4 py-3">
            <div className="text-xs uppercase tracking-wide text-muted-foreground">
              Balance at {formatDateTime(iso!)}
            </div>
            <div className="text-xl font-semibold tabular-nums">
              {formatCurrency(temporal.data.balance, temporal.data.currency)}
            </div>
            <div className="text-xs text-muted-foreground">
              v{temporal.data.version}
            </div>
          </div>
        ) : null}
      </CardContent>
    </Card>
  );
}
