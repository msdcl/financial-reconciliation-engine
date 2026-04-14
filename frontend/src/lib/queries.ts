import {
  useMutation,
  useQuery,
  useQueryClient,
  type UseQueryOptions,
} from "@tanstack/react-query";
import { api } from "@/lib/api";
import type {
  AccountResponse,
  AmountRequest,
  Discrepancy,
  OpenAccountRequest,
  ReconciliationRun,
  ReconciliationRunResult,
  StatementUploadResult,
  TransactionResponse,
  TransferRequest,
  TransferResponse,
} from "@/lib/types";

export const queryKeys = {
  accounts: ["accounts"] as const,
  account: (id: string) => ["accounts", id] as const,
  accountTransactions: (id: string) => ["accounts", id, "transactions"] as const,
  accountTemporal: (id: string, at: string) => ["accounts", id, "state", at] as const,
  reconciliationRuns: ["reconciliation", "runs"] as const,
  reconciliationRun: (runId: string) => ["reconciliation", "runs", runId] as const,
  reconciliationDiscrepancies: (runId: string) =>
    ["reconciliation", "runs", runId, "discrepancies"] as const,
};

// -------- Accounts --------

export function useAccounts(
  options?: Partial<UseQueryOptions<AccountResponse[]>>,
) {
  return useQuery<AccountResponse[]>({
    queryKey: queryKeys.accounts,
    queryFn: async () => (await api.get<AccountResponse[]>("/accounts")).data,
    ...options,
  });
}

export function useAccount(accountId: string | undefined) {
  return useQuery<AccountResponse>({
    queryKey: queryKeys.account(accountId ?? ""),
    queryFn: async () =>
      (await api.get<AccountResponse>(`/accounts/${accountId}`)).data,
    enabled: !!accountId,
  });
}

export function useAccountTransactions(accountId: string | undefined, limit = 25) {
  return useQuery<TransactionResponse[]>({
    queryKey: [...queryKeys.accountTransactions(accountId ?? ""), limit],
    queryFn: async () =>
      (
        await api.get<TransactionResponse[]>(
          `/accounts/${accountId}/transactions`,
          { params: { limit } },
        )
      ).data,
    enabled: !!accountId,
  });
}

export function useTemporalAccount(accountId: string | undefined, at: string | null) {
  return useQuery<AccountResponse>({
    queryKey: queryKeys.accountTemporal(accountId ?? "", at ?? ""),
    queryFn: async () =>
      (
        await api.get<AccountResponse>(`/accounts/${accountId}/state`, {
          params: { at },
        })
      ).data,
    enabled: !!accountId && !!at,
  });
}

export function useOpenAccount() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: OpenAccountRequest) =>
      (await api.post<{ accountId: string }>("/accounts", payload)).data,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: queryKeys.accounts });
    },
  });
}

export function useDeposit(accountId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: AmountRequest) =>
      (await api.post(`/accounts/${accountId}/deposit`, payload)).data,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: queryKeys.accounts });
      qc.invalidateQueries({ queryKey: queryKeys.account(accountId) });
      qc.invalidateQueries({ queryKey: queryKeys.accountTransactions(accountId) });
    },
  });
}

export function useWithdraw(accountId: string) {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: AmountRequest) =>
      (await api.post(`/accounts/${accountId}/withdraw`, payload)).data,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: queryKeys.accounts });
      qc.invalidateQueries({ queryKey: queryKeys.account(accountId) });
      qc.invalidateQueries({ queryKey: queryKeys.accountTransactions(accountId) });
    },
  });
}

// -------- Transfers --------

export function useTransfer() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: TransferRequest) =>
      (await api.post<TransferResponse>("/transfers", payload)).data,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: queryKeys.accounts });
    },
  });
}

// -------- Reconciliation --------

export function useReconciliationRuns() {
  return useQuery<ReconciliationRun[]>({
    queryKey: queryKeys.reconciliationRuns,
    queryFn: async () =>
      (await api.get<ReconciliationRun[]>("/reconciliation/runs")).data,
  });
}

export function useReconciliationRun(runId: string | undefined) {
  return useQuery<ReconciliationRun>({
    queryKey: queryKeys.reconciliationRun(runId ?? ""),
    queryFn: async () =>
      (await api.get<ReconciliationRun>(`/reconciliation/runs/${runId}`)).data,
    enabled: !!runId,
  });
}

export function useDiscrepancies(runId: string | undefined) {
  return useQuery<Discrepancy[]>({
    queryKey: queryKeys.reconciliationDiscrepancies(runId ?? ""),
    queryFn: async () =>
      (
        await api.get<Discrepancy[]>(
          `/reconciliation/runs/${runId}/discrepancies`,
        )
      ).data,
    enabled: !!runId,
  });
}

export function useUploadStatement() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (file: File) => {
      const form = new FormData();
      form.append("file", file);
      const { data } = await api.post<StatementUploadResult>(
        "/reconciliation/statements/upload",
        form,
        { headers: { "Content-Type": "multipart/form-data" } },
      );
      return data;
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: queryKeys.reconciliationRuns });
    },
  });
}

export function useRunReconciliation() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: async (payload: { periodStart: string; periodEnd: string }) =>
      (await api.post<ReconciliationRunResult>("/reconciliation/run", payload))
        .data,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: queryKeys.reconciliationRuns });
    },
  });
}
