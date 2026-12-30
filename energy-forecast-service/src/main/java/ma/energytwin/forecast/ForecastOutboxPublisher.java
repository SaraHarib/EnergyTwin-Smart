package ma.energytwin.forecast;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@EnableScheduling
@ConditionalOnProperty(
    name = "energytwin.messaging.enabled",
    havingValue = "true"
)
class ForecastOutboxPublisher {

    private final JdbcClient jdbc;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate tx;

    ForecastOutboxPublisher(
            JdbcClient jdbc,
            RabbitTemplate rabbit,
            TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.tx = tx;
    }

    @Scheduled(fixedDelay = 1000)
    public void publish() {
        tx.executeWithoutResult(status -> publishOne());
    }

    private void publishOne() {

        var pending = jdbc.sql("""
            SELECT o.event_id, o.request_id, r.meter_id,
                   r.forecast_for, r.policy_version
            FROM forecast_outbox o
            JOIN prediction_requests r ON r.id = o.request_id
            WHERE o.published_at IS NULL
              AND o.next_attempt_at <= now()
              AND r.status = 'PENDING'
            ORDER BY o.created_at
            LIMIT 1
            FOR UPDATE OF o SKIP LOCKED
            """)
            .query((rs, row) -> new Event(
                rs.getObject("event_id", UUID.class),
                rs.getObject("request_id", UUID.class),
                rs.getObject("meter_id", UUID.class),
                rs.getObject("forecast_for", OffsetDateTime.class),
                rs.getString("policy_version")
            ))
            .optional();

        if (pending.isEmpty()) return;

        Event e = pending.get();

        boolean confirmed = false;

        try {
            String payload = """
                {
                  "event_id": "%s",
                  "request_id": "%s",
                  "meter_id": "%s",
                  "forecast_for": "%s",
                  "policy_version": "%s"
                }
                """.formatted(
                    e.id(), e.requestId(), e.meterId(),
                    e.forecastFor().toInstant(), e.policyVersion()
                );

            var message = MessageBuilder
                .withBody(payload.getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .setMessageId(e.id().toString())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .build();

            var correlation = new CorrelationData(e.id().toString());

            rabbit.send(
                ForecastMessagingConfiguration.EXCHANGE,
                ForecastMessagingConfiguration.ROUTING_KEY,
                message,
                correlation
            );

            var confirmation =
                correlation.getFuture().get(5, TimeUnit.SECONDS);

            confirmed = confirmation.isAck()
                && correlation.getReturned() == null;

        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception error) {
            // Keep the event pending for a later publication attempt.
        }

        if (confirmed) {
            jdbc.sql("""
                UPDATE forecast_outbox
                SET published_at = now(), last_error = NULL
                WHERE event_id = :id
                """)
                .param("id", e.id()).update();
        } else {
            jdbc.sql("""
                UPDATE forecast_outbox
                SET attempt_count = attempt_count + 1,
                    next_attempt_at = now() + interval '15 seconds',
                    last_error = 'PUBLISH_NOT_CONFIRMED'
                WHERE event_id = :id
                """)
                .param("id", e.id()).update();
        }
    }

    private record Event(
        UUID id,
        UUID requestId,
        UUID meterId,
        OffsetDateTime forecastFor,
        String policyVersion
    ) {}
}