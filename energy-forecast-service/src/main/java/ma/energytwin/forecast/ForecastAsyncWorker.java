package ma.energytwin.forecast;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(
    name = "energytwin.messaging.enabled",
    havingValue = "true"
)
class ForecastAsyncWorker {

    private final JdbcClient jdbc;
    private final ForecastExecution execution;
    private final AutoForecastSelector selector;
    private final TransactionTemplate tx;
    private final boolean enabled;

    ForecastAsyncWorker(
        JdbcClient jdbc,
        ForecastExecution execution,
        AutoForecastSelector selector,
        TransactionTemplate tx,
        @Value("${FORECAST_EXECUTION_ENABLED:false}") boolean enabled
    ) {
        this.jdbc = jdbc;
        this.execution = execution;
        this.selector = selector;
        this.tx = tx;
        this.enabled = enabled;
    }

    @RabbitListener(
        queues = ForecastMessagingConfiguration.QUEUE,
        ackMode = "AUTO"
    )
    public void consume(Message message) {

        UUID eventId;
        try {
            eventId = UUID.fromString(message.getMessageProperties()
                .getMessageId());
        } catch (RuntimeException error) {
            throw new AmqpRejectAndDontRequeueException("Invalid event ID");
        }

        var claimed = jdbc.sql("""
            UPDATE prediction_requests r
            SET status = 'RUNNING',
                attempt_count = r.attempt_count + 1,
                updated_at = now()
            FROM forecast_outbox o
            WHERE o.request_id = r.id
              AND o.event_id = :eventId
              AND r.status = 'PENDING'
              AND r.attempt_count < 3
              AND o.next_attempt_at <= now()
            RETURNING r.id, r.meter_id, r.forecast_for,
                      r.created_at, r.attempt_count
            """)
            .param("eventId", eventId)
            .query((rs, row) -> new Job(
                rs.getObject("id", UUID.class),
                rs.getObject("meter_id", UUID.class),
                rs.getObject("forecast_for", OffsetDateTime.class).toInstant(),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getInt("attempt_count")
            ))
            .optional();

        if (claimed.isEmpty()) return;

        Job job = claimed.get();
        AutoForecastSelector.Selection selected;

        try {
            if (!enabled) {
                throw new IllegalStateException("Models disabled");
            }

            var lstm = candidate(job, "lstm-v4");
            var attention = candidate(job, "attention-lstm-v4");

            selected = selector.select(lstm, attention, job.createdAt());

        } catch (RuntimeException error) {

            boolean exhausted = job.attempt() >= 3;

            tx.executeWithoutResult(status -> {
                int changed = jdbc.sql("""
                    UPDATE prediction_requests
                    SET status = :status,
                        error_code = 'FORECAST_PROCESSING_FAILED',
                        updated_at = now()
                    WHERE id = :id AND status = 'RUNNING'
                      AND attempt_count = :attempt
                    """)
                    .param("status", exhausted ? "FAILED" : "PENDING")
                    .param("id", job.id())
                    .param("attempt", job.attempt())
                    .update();

                if (changed == 1 && !exhausted) {
                    requeue(job.id());
                }
            });

            if (exhausted) {
                throw new AmqpRejectAndDontRequeueException(
                    "Forecast attempts exhausted"
                );
            }
            return;
        }

        jdbc.sql("""
            UPDATE prediction_requests
            SET status = 'COMPLETED',
                selected_run_id = :runId,
                predicted_kwh = :prediction,
                selection_reason = :reason,
                error_code = NULL,
                updated_at = now()
            WHERE id = :id AND status = 'RUNNING'
              AND attempt_count = :attempt
            """)
            .param("runId", selected.run().id())
            .param("prediction", selected.run().predictedKwh())
            .param("reason", selected.reason())
            .param("id", job.id())
            .param("attempt", job.attempt())
            .update();
    }

    private ForecastHistory.Run candidate(Job job, String model) {
        try {
            String key = "auto-" + job.id() + "-"
                + job.attempt() + "-" + model;

            var run = execution.run(new ForecastExecution.Request(
                job.meterId(), model, job.target(), key
            )).run();

            return "SUCCEEDED".equals(run.status())
                && run.predictedKwh() != null ? run : null;

        } catch (RuntimeException error) {
            return null;
        }
    }

    private void requeue(UUID requestId) {
        jdbc.sql("""
            UPDATE forecast_outbox
            SET published_at = NULL,
                next_attempt_at = now() + interval '10 seconds'
            WHERE request_id = :id
            """)
            .param("id", requestId)
            .update();
    }

    @Scheduled(fixedDelay = 30000)
    public void recoverInterruptedJobs() {
        tx.executeWithoutResult(status -> {

            var interrupted = jdbc.sql("""
                UPDATE prediction_requests
                SET status = CASE
                    WHEN attempt_count >= 3 THEN 'FAILED'
                    ELSE 'PENDING'
                END,
                error_code = 'WORKER_INTERRUPTED',
                updated_at = now()
                WHERE status = 'RUNNING'
                  AND updated_at < now() - interval '5 minutes'
                RETURNING id, status
                """)
                .query((rs, row) -> new Recovery(
                    rs.getObject("id", UUID.class),
                    rs.getString("status")
                ))
                .list();

            for (Recovery item : interrupted) {
                if ("PENDING".equals(item.status())) {
                    requeue(item.id());
                }
            }

            jdbc.sql("""
                UPDATE forecast_outbox o
                SET published_at = NULL, next_attempt_at = now()
                FROM prediction_requests r
                WHERE r.id = o.request_id
                  AND r.status = 'PENDING'
                  AND o.published_at < now() - interval '5 minutes'
                """).update();
        });
    }

    private record Job(
        UUID id,
        UUID meterId,
        Instant target,
        Instant createdAt,
        int attempt
    ) {}

    private record Recovery(UUID id, String status) {}
}