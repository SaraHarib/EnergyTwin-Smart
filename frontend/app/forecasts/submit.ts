"use server";

import { randomUUID } from "node:crypto";
import { revalidatePath } from "next/cache";
import { GatewayError, gatewayRequest, type Forecast, type ForecastSubmission } from "./gateway";

const errors: Partial<Record<number, string>> = {
  400: "Vérifie les champs et sélectionne une heure UTC déjà commencée.",
  401: "Ta session a expiré. Reconnecte-toi pour lancer une prévision.",
  403: "Tes droits ne permettent pas de lancer une exécution technique directe.",
  404: "Le compteur est introuvable.",
  409: "Cette clé de prévision correspond à une autre demande.",
  422: "Il manque des mesures horaires dans la fenêtre du modèle.",
  503: "La prévision est momentanément indisponible. Réessaie plus tard.",
};

export async function submitForecast(previous: ForecastSubmission, form: FormData): Promise<ForecastSubmission> {
  const meter = form.get("meter_id");
  const model = form.get("model_id");
  const hour = form.get("forecast_for");
  if (typeof meter !== "string" || !meter || typeof model !== "string" || !model
      || typeof hour !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:00$/.test(hour)) {
    return { error: "Choisis un compteur, un modèle et une heure entière en UTC." };
  }

  const instant = new Date(`${hour}:00Z`);
  if (Number.isNaN(instant.getTime()) || !instant.toISOString().startsWith(hour)) {
    return { error: "Choisis une date valide." };
  }

  const request = { meter_id: meter, model_id: model, forecast_for: instant.toISOString() };
  const fingerprint = JSON.stringify(request);
  const attempt = previous.attempt?.fingerprint === fingerprint ? previous.attempt : { fingerprint, key: randomUUID() };
  let forecast: Forecast;
  try {
    forecast = await gatewayRequest<Forecast>("/api/v1/forecasts", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ ...request, request_key: attempt.key }),
    });
  } catch (error) {
    if (error instanceof GatewayError && error.status === 503) revalidatePath("/forecasts");
    return { error: (error instanceof GatewayError ? errors[error.status] : undefined) ?? "Impossible de lancer la prévision.", attempt };
  }

  revalidatePath("/forecasts");
  return { forecast };
}
