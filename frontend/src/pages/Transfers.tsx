import { useState, type FormEvent } from "react";
import { ArrowRight, CheckCircle2, Loader2, XCircle } from "lucide-react";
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
import { useAccounts, useTransfer } from "@/lib/queries";
import { extractErrorMessage } from "@/lib/api";
import { formatCurrency } from "@/lib/utils";
import type { TransferResponse } from "@/lib/types";

export function TransfersPage() {
  const accounts = useAccounts();
  const transfer = useTransfer();
  const [sourceAccountId, setSource] = useState("");
  const [targetAccountId, setTarget] = useState("");
  const [amount, setAmount] = useState("");
  const [reference, setReference] = useState("");
  const [lastResult, setLastResult] = useState<TransferResponse | null>(null);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setLastResult(null);
    try {
      const result = await transfer.mutateAsync({
        sourceAccountId,
        targetAccountId,
        amount,
        reference: reference || undefined,
      });
      setLastResult(result);
      if (result.status === "COMPLETED") {
        setAmount("");
        setReference("");
      }
    } catch {
      // error shown below via mutation state
    }
  }

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">Transfers</h1>
        <p className="text-sm text-muted-foreground">
          Move money between accounts. The saga debits the source, credits the target, and
          notifies — compensating on failure.
        </p>
      </div>

      <Card className="max-w-2xl">
        <CardHeader>
          <CardTitle>New transfer</CardTitle>
          <CardDescription>Runs the transfer saga synchronously.</CardDescription>
        </CardHeader>
        <form onSubmit={handleSubmit}>
          <CardContent className="space-y-4">
            <div className="grid gap-4 md:grid-cols-[1fr_auto_1fr] md:items-end">
              <div className="space-y-2">
                <Label htmlFor="source">From</Label>
                <AccountSelect
                  id="source"
                  value={sourceAccountId}
                  onChange={setSource}
                  accounts={accounts.data ?? []}
                  placeholder="Source account"
                />
              </div>
              <ArrowRight className="mb-3 hidden h-4 w-4 text-muted-foreground md:block" />
              <div className="space-y-2">
                <Label htmlFor="target">To</Label>
                <AccountSelect
                  id="target"
                  value={targetAccountId}
                  onChange={setTarget}
                  accounts={accounts.data ?? []}
                  placeholder="Target account"
                />
              </div>
            </div>

            <div className="grid gap-4 md:grid-cols-2">
              <div className="space-y-2">
                <Label htmlFor="amount">Amount</Label>
                <Input
                  id="amount"
                  type="number"
                  min="0.01"
                  step="0.01"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                  required
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="ref">Reference</Label>
                <Input
                  id="ref"
                  value={reference}
                  onChange={(e) => setReference(e.target.value)}
                  placeholder="Optional"
                />
              </div>
            </div>

            {transfer.isError ? (
              <div className="rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive">
                {extractErrorMessage(transfer.error, "Transfer failed")}
              </div>
            ) : null}

            <Button
              type="submit"
              className="w-full"
              size="lg"
              disabled={
                transfer.isPending ||
                !sourceAccountId ||
                !targetAccountId ||
                sourceAccountId === targetAccountId
              }
            >
              {transfer.isPending ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  Running saga…
                </>
              ) : (
                "Transfer"
              )}
            </Button>
          </CardContent>
        </form>
      </Card>

      {lastResult ? <SagaResultCard result={lastResult} /> : null}
    </div>
  );
}

function AccountSelect({
  id,
  value,
  onChange,
  accounts,
  placeholder,
}: {
  id: string;
  value: string;
  onChange: (value: string) => void;
  accounts: Array<{ accountId: string; ownerName: string; balance: string; currency: string }>;
  placeholder: string;
}) {
  return (
    <select
      id={id}
      value={value}
      onChange={(e) => onChange(e.target.value)}
      required
      className="flex h-10 w-full rounded-md border border-input bg-background px-3 py-2 text-sm shadow-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-1 disabled:cursor-not-allowed disabled:opacity-50"
    >
      <option value="" disabled>
        {placeholder}
      </option>
      {accounts.map((a) => (
        <option key={a.accountId} value={a.accountId}>
          {a.ownerName} — {formatCurrency(a.balance, a.currency)}
        </option>
      ))}
    </select>
  );
}

function SagaResultCard({ result }: { result: TransferResponse }) {
  const success = result.status === "COMPLETED";
  return (
    <Card className={`max-w-2xl ${success ? "border-success/40" : "border-destructive/40"}`}>
      <CardHeader className="flex flex-row items-start gap-3 space-y-0">
        {success ? (
          <CheckCircle2 className="mt-0.5 h-5 w-5 text-success" />
        ) : (
          <XCircle className="mt-0.5 h-5 w-5 text-destructive" />
        )}
        <div className="flex-1">
          <CardTitle className="text-base">
            Saga {success ? "completed" : "did not complete"}
          </CardTitle>
          <CardDescription className="font-mono text-xs">
            {result.sagaId}
          </CardDescription>
        </div>
        <Badge variant={success ? "success" : "destructive"}>{result.status}</Badge>
      </CardHeader>
      {result.error ? (
        <CardContent className="pt-0 text-sm text-destructive">{result.error}</CardContent>
      ) : null}
    </Card>
  );
}
