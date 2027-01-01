import Link from "next/link";
import { redirect } from "next/navigation";
import { getValidSession } from "../../lib/auth";
import ForecastComparison from "../../components/forecasts/ForecastComparison";
import ForecastForm from "../../components/forecasts/ForecastForm";
import ForecastHistory from "../../components/forecasts/ForecastHistory";
import MeterObservations from "../../components/forecasts/MeterObservations";
import { modelName } from "../../components/forecasts/presentation";
import { gatewayRequest, utcDateStart, type ForecastComparisonResult, type ForecastList, type ForecastModel, type ForecastPageQuery, type MeterPage } from "./gateway";
import styles from "./forecasts.module.css";

export const dynamic = "force-dynamic";
export const metadata = { title: "Prévisions énergétiques | EnergyTwin Smart" };

export default async function ForecastPage({ searchParams }: { searchParams: Promise<ForecastPageQuery> }) {
  const session = await getValidSession();
  if (!session) redirect("/login?next=/forecasts");
  const filters = await searchParams;
  const requestedPage = Number(filters.page ?? "1");
  const page = Number.isSafeInteger(requestedPage) && requestedPage > 0 ? requestedPage : 1;
  const from = utcDateStart(filters.historyFrom);
  const to = utcDateStart(filters.historyTo);
  const invalidRange = Boolean((filters.historyFrom && !from) || (filters.historyTo && !to) || (from && to && from >= to));
  const archiveFilters = new URLSearchParams();
  if (typeof filters.historyMeter === "string" && filters.historyMeter) archiveFilters.set("meter_id", filters.historyMeter);
  if (from) archiveFilters.set("from", from);
  if (to) archiveFilters.set("to", to);
  const historyQuery = new URLSearchParams(archiveFilters);
  historyQuery.set("page", String(page - 1));
  historyQuery.set("size", "12");

  const [catalog, meterList, history, comparison] = await Promise.allSettled([
    gatewayRequest<ForecastModel[]>("/api/v1/forecasts/models"),
    gatewayRequest<MeterPage | { status: "FOUNDATION_ONLY" }>("/api/v1/meters"),
    invalidRange ? undefined : gatewayRequest<ForecastList>(`/api/v1/forecasts?${historyQuery}`),
    invalidRange ? undefined : gatewayRequest<ForecastComparisonResult[]>(`/api/v1/forecasts/compare?${archiveFilters}`),
  ]);
  const models = catalog.status === "fulfilled" ? catalog.value : [];
  const meters = meterList.status === "fulfilled" && "content" in meterList.value ? meterList.value.content : [];
  const runs = history.status === "fulfilled" ? history.value : undefined;
  const meterUnavailable = meterList.status === "rejected" || !("content" in meterList.value);

  return (
    <main className={styles.dashboard}>
      <header className={styles.header}>
        <Link href="/" className={styles.brand}>EnergyTwin Smart</Link>
        <h1>Prévisions énergétiques</h1>
        <p>Visualisez vos consommations et découvrez les prévisions disponibles.</p>
      </header>

      <div className={styles.overview}>
        <section className={styles.panel} aria-labelledby="forecast-title">
          <h2 id="forecast-title">Nouvelle prévision</h2>
          <ForecastForm meters={meters} models={models.filter((model) => model.submission_enabled)} />
        </section>

        <section className={styles.panel} aria-labelledby="models-title">
          <h2 id="models-title">Modèles</h2>
          {catalog.status === "rejected" ? <p role="alert">Le catalogue des modèles est inaccessible.</p> : (
            models.length ? (
              <ul className={styles.models}>
                {models.map((model) => (
                  <li key={model.id}>
                    <div><strong>{modelName(model.id)}</strong></div>
                    <span className={model.available ? styles.available : styles.unavailable}>
                      {model.available ? "Disponible" : "Indisponible"}
                    </span>
                  </li>
                ))}
              </ul>
            ) : <p>Aucun modèle dans le catalogue.</p>
          )}
        </section>
      </div>

      <MeterObservations meters={meters} unavailable={meterUnavailable} filters={filters} />
      <ForecastHistory runs={runs} page={page} meters={meters} filters={filters} invalidRange={invalidRange} />
      <ForecastComparison results={comparison.status === "fulfilled" ? comparison.value : undefined} />
    </main>
  );
}
