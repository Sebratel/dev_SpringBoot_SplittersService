package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Distancia a pe pelas ruas (OSRM). */
@Component
public class OsrmClient {

    private final String baseUrl;
    private final HttpJson http;

    public OsrmClient(PainelProperties properties, ObjectMapper objectMapper) {
        this.baseUrl = properties.osrm().baseUrl().replaceAll("/+$", "");
        this.http = new HttpJson("OSRM", properties.osrm().timeout(), objectMapper);
    }

    /** Metros da origem ate cada destino, na mesma ordem; {@code null} onde nao ha caminho. */
    public List<Long> distanciasAPe(double lat, double lng, List<Map<String, Object>> destinos) {
        if (destinos.isEmpty()) {
            return List.of();
        }
        String pontos = lng + "," + lat + destinos.stream()
                .map(d -> ";" + Valores.numero(d.get("lng")) + "," + Valores.numero(d.get("lat")))
                .collect(Collectors.joining());
        String indices = IntStream.rangeClosed(1, destinos.size()).mapToObj(String::valueOf)
                .collect(Collectors.joining(";"));
        JsonNode resposta = http.get(URI.create(baseUrl + "/table/v1/foot/" + pontos + "?sources=0&destinations="
                + indices + "&annotations=distance"), headers -> headers.set(HttpHeaders.USER_AGENT,
                "splitters-service"));
        JsonNode linha = resposta.path("distances").path(0);
        if (!"Ok".equals(resposta.path("code").asText()) || !linha.isArray()) {
            throw new PainelException(Codigo.INTEGRACAO_INDISPONIVEL, "OSRM não calculou as distâncias.");
        }
        List<Long> metros = new ArrayList<>();
        linha.forEach(d -> metros.add(d.isNumber() ? Math.round(d.asDouble()) : null));
        return metros;
    }
}
