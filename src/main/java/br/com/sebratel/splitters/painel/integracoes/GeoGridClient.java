package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;

/** GeoGrid (documentacao da planta externa). A chave fica so aqui. */
@Component
public class GeoGridClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final PainelProperties.GeoGrid config;
    private final HttpJson http;

    public GeoGridClient(PainelProperties properties, ObjectMapper objectMapper) {
        this.config = properties.geogrid();
        this.http = new HttpJson("GeoGrid", TIMEOUT, objectMapper);
    }

    public boolean configurado() {
        return PainelProperties.preenchido(config.baseUrl()) && PainelProperties.preenchido(config.apiKey());
    }

    public JsonNode portas(String equipamento) {
        return get(base().pathSegment("equipamentos", "{id}", "portas"), equipamento);
    }

    public JsonNode cliente(String id) {
        return get(base().pathSegment("clientes", "{id}"), id);
    }

    /** @param nomes separados por virgula */
    public JsonNode atendimentos(String nomes, int pagina, int registros) {
        return get(base().pathSegment("clientesAtendimentos").queryParam("nomes", "{nomes}")
                .queryParam("pagina", pagina).queryParam("registrosPorPagina", registros), nomes);
    }

    private UriComponentsBuilder base() {
        if (!configurado()) {
            throw new PainelException(Codigo.NAO_CONFIGURADO, "GeoGrid não configurado no serviço.");
        }
        return UriComponentsBuilder.fromUriString(config.baseUrl());
    }

    private JsonNode get(UriComponentsBuilder uri, String valor) {
        return http.get(uri.encode().buildAndExpand(valor).toUri(),
                headers -> headers.set("api-key", config.apiKey()));
    }
}
