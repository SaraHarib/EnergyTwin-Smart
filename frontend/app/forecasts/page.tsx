import Link from "next/link";
import ForecastComparison from "../../components/forecasts/ForecastComparison";
import ForecastHistory from "../../components/forecasts/ForecastHistory";
import MeterObservations from "../../components/forecasts/MeterObservations";
import { modelName } from "../../components/forecasts/presentation";
import { gatewayRequest, type ForecastList, type ForecastModel, type MeterPage } from "./gateway";
import styles from "./forecasts.module.css";

export const metadata = { title: "Prévisions énergétiques | EnergyTwin Smart" };

export default async function ForecastPage({ searchParams }: { searchParams: Promise<{ page?: string; meter?: string; from?: string; to?: string; observationPage?: string }> }) {
  const filters = await searchParams;
  const requestedPage = Number(filters.page ?? "1");
  const page = Number.isSafeInteger(requestedPage) && requestedPage > 0 ? requestedPage : 1;

  const [catalog, meterList, history] = await Promise.allSettled([
    gatewayRequest<ForecastModel[]>("/api/v1/forecasts/models"),
    gatewayRequest<MeterPage | { status: "FOUNDATION_ONLY" }>("/api/v1/meters"),
    gatewayRequest<ForecastList>(`/api/v1/forecasts?page=${page - 1}&size=12`),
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
        <p>Consulte les mesures horaires en kWh et l’état des modèles.</p>
      </header>

      <div className={styles.overview}>
        <section className={styles.panel} aria-labelledby="forecast-title">
          <h2 id="forecast-title">Prévision indisponible</h2>
          <p>Le lancement sera disponible après validation des poids LSTM et de leur prétraitement.</p>
        </section>

        <section className={styles.panel} aria-labelledby="models-title">
          <h2 id="models-title">Modèles</h2>
          {catalog.status === "rejected" ? <p role="alert">Le catalogue des modèles est inaccessible.</p> : (
            models.length ? (
              <ul className={styles.models}>
                {models.map((model) => (
                  <li key={model.id}>
                    <div><strong>{modelName(model.id)}</strong><small>{model.id}</small></div>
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
      <ForecastHistory runs={runs} page={page} />
      <ForecastComparison forecasts={runs?.forecasts ?? []} />
    </main>
  );
}
