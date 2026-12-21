export function numericValue(value: number | string | null | undefined): number | null {
  if (value == null || (typeof value === "string" && !value.trim())) return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

const number = new Intl.NumberFormat("fr-FR", { maximumFractionDigits: 3 });
const date = new Intl.DateTimeFormat("fr-FR", {
  dateStyle: "medium",
  timeStyle: "short",
  timeZone: "UTC",
});

export function measurement(value: number | string | null | undefined, unit: string): string {
  const parsed = numericValue(value);
  return parsed === null ? "—" : `${number.format(parsed)} ${unit}`;
}

export function forecastHour(iso: string): string {
  const time = Date.parse(iso);
  return Number.isNaN(time) ? "—" : `${date.format(time)} UTC`;
}

export function modelName(id: string): string {
  if (id === "persistence-v1") return "Persistence";
  if (id === "lstm-v4") return "LSTM";
  if (id === "attention-lstm-v4") return "LSTM avec attention";
  if (id === "global-lightgbm-v5") return "LightGBM global";
  return id;
}

export const runStatuses: Record<string, string> = {
  PENDING: "En attente",
  SUCCEEDED: "Terminée",
  FAILED: "Échec",
};
