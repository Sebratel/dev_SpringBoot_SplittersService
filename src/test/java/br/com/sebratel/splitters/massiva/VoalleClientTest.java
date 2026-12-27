package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.massiva.config.MassivaProperties;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import br.com.sebratel.splitters.massiva.integration.VoalleClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class VoalleClientTest {

    private HttpServer servidor;
    private VoalleClient client;
    private int status = 200;
    private String resposta = "{\"success\":true}";
    private long demoraMs;
    private String linha;
    private String corpo;
    private String chave;
    private String autorizacao;

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        servidor.createContext("/", troca -> {
            linha = troca.getRequestMethod() + " " + troca.getRequestURI();
            corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            chave = troca.getRequestHeaders().getFirst("Idempotency-Key");
            autorizacao = troca.getRequestHeaders().getFirst("Authorization");
            esperar();
            byte[] bytes = resposta.getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "application/json");
            troca.sendResponseHeaders(status, bytes.length);
            troca.getResponseBody().write(bytes);
            troca.close();
        });
        servidor.start();
        client = new VoalleClient(new MassivaProperties(
                "http://localhost:" + servidor.getAddress().getPort(), "user", "pass", Duration.ofSeconds(1),
                Duration.ofMillis(500), 4, 8, 1, Duration.ZERO), new ObjectMapper());
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private void esperar() {
        try {
            Thread.sleep(demoraMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private VoalleException falha() {
        return catchThrowableOfType(VoalleException.class, () -> client.finalizar(11L, 8, "motivo"));
    }

    @Test
    @DisplayName("Envia o formato que o massivas-service espera")
    void formatoDasChamadas() throws IOException {
        client.finalizar(11L, 8, "motivo");
        assertThat(linha).isEqualTo("DELETE /api/v1/massivas/finalizar-chamado-via-api");
        assertThat(new ObjectMapper().readTree(corpo).path("incidentStatusId").asText()).isEqualTo("8");
        assertThat(autorizacao).startsWith("Basic ");

        client.abrirMassiva(new ObjectMapper().readTree("{\"a\":1}"), "k1");
        assertThat(linha).isEqualTo("POST /api/v1/massivas/salvar-massiva-via-api");
        assertThat(corpo).isEqualTo("{\"a\":1}");
        assertThat(chave).isEqualTo("k1");

        client.atualizarPrevisao(5L, "2026-03-04T05:06:07");
        assertThat(linha).startsWith("PATCH /api/v1/afetados/protocol/5?finishDate=2026-03-04T05");
    }

    @ParameterizedTest(name = "HTTP {0}: desconhecido={2}")
    @DisplayName("Distingue recusa de resultado desconhecido")
    @CsvSource(delimiter = '|', value = {
        "400 | {\"message\":\"faltou campo\"} | false | faltou campo",
        "502 | {\"success\":false,\"messages\":[{\"message\":\"nao pode\"}]} | false | nao pode",
        "502 | {\"message\":\"upstream\"} | true | upstream",
        "500 | nada | true | HTTP 500",
        "200 | {\"success\":false,\"messages\":[{\"message\":\"fechado\"}]} | false | fechado"})
    void classificaFalhas(int http, String json, boolean desconhecido, String mensagem) {
        status = http;
        resposta = json;

        assertThat(falha()).hasMessage(mensagem)
                .satisfies(e -> assertThat(e.isResultadoDesconhecido()).isEqualTo(desconhecido));
    }

    @Test
    @DisplayName("Tempo esgotado e resultado desconhecido, nao recusa")
    void tempoEsgotado() {
        demoraMs = 1500;

        assertThat(falha().isResultadoDesconhecido()).isTrue();
    }
}
