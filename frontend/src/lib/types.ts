// Shared types mirroring the backend API shapes.

export interface UserSummary {
  userId: string;
  username: string;
  displayName: string;
}

export interface LoginResponse {
  token: string;
  expiresInSeconds: number;
  user: UserSummary;
}

export interface AccountResponse {
  accountId: string;
  ownerId: string;
  ownerName: string;
  balance: string;
  currency: string;
  status: string;
  version: number;
  updatedAt: string;
}

export interface TransactionResponse {
  transactionId: string;
  accountId: string;
  eventVersion: number;
  transactionType: string;
  amount: string;
  currency: string;
  runningBalance: string;
  description: string | null;
  occurredAt: string;
}

export interface OpenAccountRequest {
  ownerId: string;
  ownerName: string;
  currency: string;
}

export interface AmountRequest {
  amount: string | number;
  description?: string;
}

export interface TransferRequest {
  sourceAccountId: string;
  targetAccountId: string;
  amount: string | number;
  reference?: string;
}

export interface TransferResponse {
  transferId: string;
  sagaId: string;
  status: string;
  error: string | null;
}

export interface ReconciliationRun {
  runId: string;
  status: "RUNNING" | "COMPLETED" | "FAILED" | string;
  periodStart: string;
  periodEnd: string;
  internalCount: number;
  externalCount: number;
  matchedCount: number;
  discrepancyCount: number;
  startedAt: string;
  completedAt: string | null;
  errorMessage: string | null;
}

export interface Discrepancy {
  discrepancyId: string;
  runId: string;
  type: string;
  status: string;
  accountId: string | null;
  internalTxnId: string | null;
  externalStmtId: string | null;
  amountDiff: string | null;
  detailsJson: string | null;
  createdAt: string;
  resolvedAt: string | null;
  resolvedBy: string | null;
}

export interface ReconciliationRunResult {
  runId: string;
  status: string;
  internalCount: number;
  externalCount: number;
  matchedCount: number;
  discrepancyCount: number;
}

export interface StatementUploadResult {
  parsed: number;
  inserted: number;
  skipped: number;
}
