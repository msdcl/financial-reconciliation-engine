import { useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { Loader2, Plus, Wallet } from "lucide-react";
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
import { useAccounts, useOpenAccount } from "@/lib/queries";
import { formatCurrency, formatRelative } from "@/lib/utils";
import { extractErrorMessage } from "@/lib/api";

export function AccountsPage() {
  const { data: accounts, isLoading, isError, error } = useAccounts();
  const [showForm, setShowForm] = useState(false);

  return (
    <div className="space-y-6">
      <div className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold tracking-tight">Accounts</h1>
          <p className="text-sm text-muted-foreground">
            Browse balances, drill into transactions, and time-travel into account history.
          </p>
        </div>
        <Button onClick={() => setShowForm((v) => !v)}>
          <Plus className="h-4 w-4" />
          {showForm ? "Cancel" : "New account"}
        </Button>
      </div>

      {showForm ? <NewAccountForm onDone={() => setShowForm(false)} /> : null}

      {isLoading ? (
        <div className="flex items-center gap-2 text-sm text-muted-foreground">
          <Loader2 className="h-4 w-4 animate-spin" />
          Loading accounts…
        </div>
      ) : isError ? (
        <Card className="border-destructive/40">
          <CardContent className="pt-6 text-sm text-destructive">
            {extractErrorMessage(error, "Failed to load accounts")}
          </CardContent>
        </Card>
      ) : !accounts || accounts.length === 0 ? (
        <Card>
          <CardContent className="flex flex-col items-center gap-3 py-12 text-center">
            <div className="flex h-12 w-12 items-center justify-center rounded-full bg-muted">
              <Wallet className="h-5 w-5 text-muted-foreground" />
            </div>
            <div>
              <div className="font-medium">No accounts yet</div>
              <div className="mt-1 text-sm text-muted-foreground">
                Open one to start posting transactions.
              </div>
            </div>
          </CardContent>
        </Card>
      ) : (
        <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
          {accounts.map((a) => (
            <Link key={a.accountId} to={`/accounts/${a.accountId}`} className="block">
              <Card className="h-full transition-colors hover:border-primary/60 hover:bg-accent/40">
                <CardHeader className="pb-3">
                  <div className="flex items-center justify-between">
                    <CardTitle className="text-base">{a.ownerName}</CardTitle>
                    <Badge variant={a.status === "OPEN" ? "success" : "secondary"}>
                      {a.status}
                    </Badge>
                  </div>
                  <CardDescription className="font-mono text-xs">
                    {a.accountId.slice(0, 8)}… · v{a.version}
                  </CardDescription>
                </CardHeader>
                <CardContent className="pt-0">
                  <div className="text-2xl font-semibold tabular-nums">
                    {formatCurrency(a.balance, a.currency)}
                  </div>
                  <div className="mt-2 text-xs text-muted-foreground">
                    Updated {formatRelative(a.updatedAt)}
                  </div>
                </CardContent>
              </Card>
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}

function NewAccountForm({ onDone }: { onDone: () => void }) {
  const openAccount = useOpenAccount();
  const [ownerName, setOwnerName] = useState("");
  const [ownerId, setOwnerId] = useState("");
  const [currency, setCurrency] = useState("USD");

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    try {
      await openAccount.mutateAsync({ ownerName, ownerId, currency });
      onDone();
    } catch {
      // mutation state exposes error below
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Open new account</CardTitle>
        <CardDescription>Creates an OPEN account with a zero balance.</CardDescription>
      </CardHeader>
      <form onSubmit={handleSubmit}>
        <CardContent className="grid gap-4 md:grid-cols-3">
          <div className="space-y-2">
            <Label htmlFor="ownerId">Owner ID</Label>
            <Input
              id="ownerId"
              value={ownerId}
              onChange={(e) => setOwnerId(e.target.value)}
              placeholder="user-123"
              required
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="ownerName">Owner name</Label>
            <Input
              id="ownerName"
              value={ownerName}
              onChange={(e) => setOwnerName(e.target.value)}
              placeholder="Ada Lovelace"
              required
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="currency">Currency</Label>
            <Input
              id="currency"
              value={currency}
              onChange={(e) => setCurrency(e.target.value.toUpperCase())}
              maxLength={3}
              minLength={3}
              required
            />
          </div>
          {openAccount.isError ? (
            <div className="md:col-span-3 rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm text-destructive">
              {extractErrorMessage(openAccount.error, "Failed to open account")}
            </div>
          ) : null}
        </CardContent>
        <div className="flex justify-end gap-2 px-6 pb-6">
          <Button type="button" variant="ghost" onClick={onDone}>
            Cancel
          </Button>
          <Button type="submit" disabled={openAccount.isPending}>
            {openAccount.isPending ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                Opening…
              </>
            ) : (
              "Open account"
            )}
          </Button>
        </div>
      </form>
    </Card>
  );
}
