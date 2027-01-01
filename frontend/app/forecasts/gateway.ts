import { getValidAccessToken } from "../../lib/auth";

export type ForecastModel = { id: string; available: boolean; version?: string; lookback?: number; submission_enabled?: boolean };
export type Meter = { id: string; displayName: string };
export type Observation = { id: string; intervalStartUtc: string; consumptionKwh: number | string };
export type MeterPage = { content: Meter[]; totalPages: number };
export type ObservationPage = { content: Observation[]; totalElements: number; totalPages: number };
export type Forecast = {
  id: string;
  meter_id?: string;
  model_id: string;
  model_version?: string;
  status: string;
  issued_at?: string;
  forecast_for: string;
  predicted_kwh?: number | string | null;
  actual_kwh?: number | string | null;
  latency_ms?: number | string | null;
};

export type ForecastList = { forecasts: Forecast[]; status?: string; total_pages?: number };

export type ForecastSubmission = {
  forecast?: Forecast;
  error?: string;
  attempt?: { fingerprint: string; key: string };
};

export class GatewayError extends Error {
  constructor(readonly status: number) {
    super(`Gateway HTTP ${status}`);
  }
}
export type ForecastMetrics = {
  model_id: string;
  model_version: string;
  mae_kwh: number | string;
  rmse_kwh: number | string;
  average_latency_ms: number | string | null;
};
export type ForecastComparisonResult = {
  sample_count: number;
  lstm: ForecastMetrics;
  lstm_attention: ForecastMetrics;
};

export type ForecastPageQuery = Partial<Record<
  "page" | "meter" | "from" | "to" | "observationPage" | "historyMeter" | "historyFrom" | "historyTo", string
>>;

export function pageQuery(filters: ForecastPageQuery): URLSearchParams {
  return new URLSearchParams(Object.entries(filters).filter((entry): entry is [string, string] => typeof entry[1] === "string" && !!entry[1]));
}

export function utcDateStart(value?: string): string | undefined {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return undefined;
  const date = new Date(`${value}T00:00:00Z`);
  if (!Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value) return `${value}T00:00:00Z`;
  return undefined;
}

export async function gatewayRequest<T>(path: string, options?: RequestInit): Promise<T> {
  const accessToken = await getValidAccessToken();
  if (!accessToken) {
    throw new GatewayError(401);
  }
  const baseUrl = (process.env.ENERGYTWIN_GATEWAY_URL
    ?? (process.env.NODE_ENV === "production" ? "http://api-gateway:8080" : "http://127.0.0.1:8090")).replace(/\/$/, "");
  const headers = new Headers(options?.headers);
  headers.set("Authorization", `Bearer ${accessToken}`);
  const response = await fetch(`${baseUrl}${path}`, {
    ...options,
    headers,
    cache: "no-store",
    signal: AbortSignal.timeout(8_000),
  });

  if (!response.ok) throw new GatewayError(response.status);
  return response.json() as Promise<T>;
}
