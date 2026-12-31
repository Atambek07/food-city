package kg.foodcity.core.common.monitoring;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import kg.foodcity.core.TestAppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.web.client.RestClient;
import static org.assertj.core.api.Assertions.assertThat;

class OrderServiceHealthIndicatorTest {

    @Test
    void upWithResponseTimeWhenNeighbourIsAlive() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/actuator/health/liveness", exchange -> {
            byte[] body = "{\"status\":\"UP\"}".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            Health health = indicator("http://127.0.0.1:" + server.getAddress().getPort()).health();

            assertThat(health.getStatus()).isEqualTo(Status.UP);
            assertThat(health.getDetails()).containsKey("responseTimeMs");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void downWhenNeighbourDoesNotAnswer() throws Exception {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }

        Health health = indicator("http://127.0.0.1:" + freePort).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsKeys("responseTimeMs", "error");
    }

    private static OrderServiceHealthIndicator indicator(String url) {
        return new OrderServiceHealthIndicator(RestClient.builder(), TestAppProperties.withOrderUrl(url));
    }
}
