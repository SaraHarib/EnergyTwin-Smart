export type ForecastModel = { id: string; available: boolean };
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
  forecast_for: string;
  predicted_kwh?: number | string | null;
  actual_kwh?: number | string | null;
  latency_ms?: number | string | null;
};

export type ForecastList = { forecasts: Forecast[]; status?: string; total_pages?: number };

export async function gatewayRequest<T>(path: string, options?: RequestInit): Promise<T> {
  const baseUrl = process.env.ENERGYTWIN_GATEWAY_URL ?? "http://api-gateway:8080";
  const response = await fetch(`${baseUrl}${path}`, {
    ...options,
    cache: "no-store",
    signal: AbortSignal.timeout(8_000),
  });

  if (!response.ok) throw new Error(`Gateway HTTP ${response.status}`);
  return response.json() as Promise<T>;
}
