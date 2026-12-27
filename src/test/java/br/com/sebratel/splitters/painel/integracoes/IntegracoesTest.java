package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.config.PainelProperties.AutoIsp;
import br.com.sebratel.splitters.painel.config.PainelProperties.GeoGrid;
import br.com.sebratel.splitters.painel.config.PainelProperties.Geocode;
import br.com.sebratel.splitters.painel.config.PainelProperties.Onu;
import br.com.sebratel.splitters.painel.config.PainelProperties.Osrm;
import br.com.sebratel.splitters.painel.support.PainelException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** Clientes reais contra um servidor HTTP local. */
class IntegracoesTest {

    private record Resposta(int status, String corpo) {
    }

    private final ObjectMapper json = new ObjectMapper();
    private final List<String> chamadas = new CopyOnWriteArrayList<>();
    private HttpServer servidor;
    private String base;
    private Function<String, Resposta> responder = chamada -> new Resposta(200, "{}");

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        servidor.createContext("/", troca -> {
            String corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String chamada = String.join(" ", troca.getRequestMethod(), troca.getRequestURI().toString(),
                    String.valueOf(troca.getRequestHeaders().getFirst("api-key")),
                    String.valueOf(troca.getRequestHeaders().getFirst("Authorization")), corpo);
            chamadas.add(chamada);
            Resposta resposta = responder.apply(chamada);
            byte[] bytes = resposta.corpo().getBytes(StandardCharsets.UTF_8);
            troca.sendResponseHeaders(resposta.status(), bytes.length);
            troca.getResponseBody().write(bytes);
            troca.close();
        });
        servidor.start();
        base = "http://localhost:" + servidor.getAddress().getPort();
    }

    @AfterEach
    void parar() {
        servidor.stop(0);
    }

    private PainelProperties properties(String url) {
        return new PainelProperties(new Onu("", "", "", 1), new GeoGrid(url, "chave"),
                new AutoIsp(url + "/auth", url + "/eventos", "user", "pass"),
                new Osrm(base, Duration.ofSeconds(2)),
                new Geocode(base + "/reverso", "teste", url.isEmpty(), Duration.ofSeconds(2), Duration.ZERO),
                url.isEmpty() ? "" : url + "/hsm", List.of());
    }

    private JsonNode ler(String texto) {
        try {
            return json.readTree(texto.replace('\'', '"'));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static PainelException falha(Runnable acao) {
        return catchThrowableOfType(PainelException.class, acao::run);
    }

    @Test
    @DisplayName("GeoGrid manda a chave no cabecalho e escapa o que vem da tela")
    void geoGrid() {
        GeoGridClient client = new GeoGridClient(properties(base), json);

        client.portas("../x?y=1");
        client.atendimentos("ANA & BIA,CID", 1, 100);

        assertThat(chamadas.getFirst()).startsWith("GET /equipamentos/..%2Fx%3Fy%3D1/portas chave");
        assertThat(chamadas.getLast()).contains("nomes=ANA%20%26%20BIA%2CCID&pagina=1&registrosPorPagina=100");
        responder = chamada -> new Resposta(500, "segredo interno");
        PainelException erro = falha(() -> client.cliente("1"));
        assertThat(erro.getStatus().value()).isEqualTo(424);
        assertThat(erro.getMessage()).doesNotContain("segredo");
        assertThat(falha(() -> new GeoGridClient(properties(""), json).cliente("1")).getCodigo())
                .isEqualTo("NAO_CONFIGURADO");
    }

    @Test
    @DisplayName("OSRM devolve metros arredondados na ordem e recusa resposta sem rota")
    void osrm() {
        OsrmClient client = new OsrmClient(properties(base), json);
        responder = chamada -> new Resposta(200, "{\"code\":\"Ok\",\"distances\":[[10.6,null]]}");
        List<Map<String, Object>> destinos = List.of(Map.of("lat", "-30.1", "lng", "-51.1"),
                Map.of("lat", -30.2, "lng", -51.2));

        assertThat(client.distanciasAPe(-30, -51, destinos)).containsExactly(11L, null);
        assertThat(chamadas.getFirst()).contains(
                "/table/v1/foot/-51.0,-30.0;-51.1,-30.1;-51.2,-30.2?sources=0&destinations=1;2&annotations=distance");
        responder = chamada -> new Resposta(200, "{\"code\":\"NoTable\"}");
        assertThat(falha(() -> client.distanciasAPe(-30, -51, destinos))).isNotNull();
    }

    @Test
    @DisplayName("Endereco consultado uma vez por coordenada")
    void geocode() {
        GeocodeService service = new GeocodeService(properties(base), json);
        responder = chamada -> new Resposta(200, "{\"address\":{\"road\":\"Rua A\"}}");

        assertThat(service.endereco(-30.123456, -51).path("address").path("road").asText()).isEqualTo("Rua A");
        service.endereco(-30.1234561, -51);
        assertThat(chamadas).hasSize(1);
        assertThat(falha(() -> new GeocodeService(properties(""), json).endereco(1, 1)).getCodigo())
                .isEqualTo("NAO_CONFIGURADO");
    }

    @Test
    @DisplayName("HSM vai so para quem tem telefone")
    void hsm() {
        HsmMassivaService service = new HsmMassivaService(properties(base), json);
        JsonNode pedido = ler("{'protocol':'100','clients':[{'name':'Ana','phone':'51'},{'name':'Bia','phone':''}]}");

        assertThat(service.disparar(pedido)).isEqualTo(1);
        assertThat(chamadas).singleElement().asString().contains("\"protocolo\":\"100\"", "\"nome\":\"Ana\"")
                .doesNotContain("Bia");
        assertThat(falha(() -> service.disparar(ler("{'clients':[{'phone':''}]}"))).getStatus().value())
                .isEqualTo(400);
        assertThat(falha(() -> new HsmMassivaService(properties(""), json).disparar(pedido)).getCodigo())
                .isEqualTo("NAO_CONFIGURADO");
        assertThat(chamadas).hasSize(1);
    }

    @Test
    @DisplayName("AutoISP renova o token recusado, junta as situacoes e normaliza os campos")
    void autoIsp() {
        responder = chamada -> {
            if (chamada.startsWith("POST")) {
                long logins = chamadas.stream().filter(c -> c.startsWith("POST")).count();
                return new Resposta(200, "{\"response\":{\"access_token\":\"token-longo-000" + logins + "\"}}");
            }
            if (chamada.contains("token-longo-0001")) {
                return new Resposta(401, "{}");
            }
            if (chamada.contains("acknowledged")) {
                return new Resposta(500, "{}");
            }
            return new Resposta(200, chamada.contains("%22new%22") ? "{\"data\":{\"items\":[{\"event_id\":\"7\","
                    + "\"admin_status\":\"new\",\"count_onus\":3,\"resources\":[{\"pppoe_username\":\"ana\"}]},"
                    + "{\"id\":0}]}}" : "[]");
        };
        AutoIspService service = new AutoIspService(properties(base), json);

        List<Map<String, Object>> eventos = service.eventos();

        assertThat(eventos).singleElement().satisfies(e -> assertThat(e).containsEntry("id", 7L)
                .containsEntry("adminStatus", "new").containsEntry("countOnus", 3L));
        assertThat(eventos.getFirst().get("resources").toString()).contains("pppoeUsername=ana");
        assertThat(chamadas.stream().filter(c -> c.startsWith("POST"))).hasSize(2);
        int antes = chamadas.size();
        service.eventos();
        assertThat(chamadas).hasSize(antes);
    }

    @Test
    @DisplayName("AutoISP fora do ar e erro, nao lista vazia")
    void autoIspFora() {
        responder = chamada -> new Resposta(500, "{}");
        assertThat(falha(() -> new AutoIspService(properties(base), json).eventos()).getStatus().value())
                .isEqualTo(424);
    }
}
