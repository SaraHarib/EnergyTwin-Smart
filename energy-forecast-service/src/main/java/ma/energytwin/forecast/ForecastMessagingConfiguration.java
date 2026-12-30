package ma.energytwin.forecast;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(
    name = "energytwin.messaging.enabled",
    havingValue = "true"
)
public class ForecastMessagingConfiguration {

    public static final String EXCHANGE =
        "energytwin.forecast.requests.v1";

    public static final String QUEUE =
        "energytwin.forecast.execute.v1";

    public static final String ROUTING_KEY =
        "forecast.requested.v1";

    public static final String DEAD_LETTER_EXCHANGE =
        "energytwin.forecast.errors.v1";

    public static final String DEAD_LETTER_QUEUE =
        "energytwin.forecast.failed.v1";

    public static final String DEAD_LETTER_ROUTING_KEY =
        "forecast.failed.v1";

    @Bean
    Declarables forecastTopology() {

        DirectExchange exchange =
            new DirectExchange(EXCHANGE, true, false);

        DirectExchange deadLetterExchange =
            new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);

        Queue queue = QueueBuilder.durable(QUEUE)
            .deadLetterExchange(DEAD_LETTER_EXCHANGE)
            .deadLetterRoutingKey(DEAD_LETTER_ROUTING_KEY)
            .build();

        Queue deadLetterQueue =
            QueueBuilder.durable(DEAD_LETTER_QUEUE).build();

        return new Declarables(
            exchange,
            deadLetterExchange,
            queue,
            deadLetterQueue,
            BindingBuilder.bind(queue)
                .to(exchange).with(ROUTING_KEY),
            BindingBuilder.bind(deadLetterQueue)
                .to(deadLetterExchange)
                .with(DEAD_LETTER_ROUTING_KEY)
        );
    }

    @Bean
    ApplicationRunner initializeForecastMessaging(
            RabbitTemplate rabbitTemplate) {

        return args -> rabbitTemplate.execute(channel -> null);
    }
}