package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.integracoes.HttpJson.FalhaHttpException;
import br.com.sebratel.splitters.painel.support.CacheTemporario;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Eventos ativos do AutoISP. Usuario, senha e token ficam so aqui; a tela recebe os eventos prontos. */
@Slf4j
@Service
public class AutoIspService {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final int POR_PAGINA = 1_000;
    private static final int TAMANHO_MINIMO_TOKEN = 12;
    private static final long VALIDADE_PADRAO = 3_600;
    private static final long FOLGA_MINIMA = 60;
    private static final long FOLGA_MAXIMA = 300;
    private static final Set<Integer> TOKEN_RECUSADO = Set.of(401, 403);
    private static final List<String> SITUACOES = List.of("new", "acknowledged", "open", "in_progress");
    private static final List<String> OUTRAS_SITUACOES =
            List.of("NEW", "OPEN", "IN_PROGRESS", "ACKNOWLEDGED", "PENDING", "ACTIVE");
    private static final List<String> CAMPOS_TOKEN =
            List.of("token", "access_token", "accessToken", "jwt", "id_token", "idToken", "bearer");
    private static final List<String> CAMPOS_LISTA = List.of("data", "items", "list", "results", "events", "records",
            "content", "massives", "massive_events", "rows");

    private final PainelProperties.AutoIsp config;
    private final HttpJson http;
    /** Todas as telas abertas consultam de tempos em tempos: uma ida ao AutoISP atende a todas. */
    private final CacheTemporario<String, List<Map<String, Object>>> cache =
            new CacheTemporario<>(Duration.ofSeconds(30));
    private String token;
    private long tokenValidoAte;

    public AutoIspService(PainelProperties properties, ObjectMapper objectMapper) {
        this.config = properties.autoisp();
        this.http = new HttpJson("AutoISP", TIMEOUT, objectMapper);
    }

    public List<Map<String, Object>> eventos() {
        if (!PainelProperties.preenchido(config.authEndpoint()) || !PainelProperties.preenchido(config.user())
                || !PainelProperties.preenchido(config.pass())
                || !PainelProperties.preenchido(config.eventsEndpoint())) {
            throw new PainelException(Codigo.NAO_CONFIGURADO, "AutoISP não configurado no serviço.");
        }
        return cache.obter("", false, this::consultar).valor();
    }

    private List<Map<String, Object>> consultar() {
        Busca busca = new Busca();
        SITUACOES.forEach(busca::incluir);
        if (busca.eventos.isEmpty()) {
            OUTRAS_SITUACOES.forEach(busca::incluir);
        }
        if (busca.eventos.isEmpty()) {
            busca.incluir(null);
        }
        if (busca.sucessos == 0) {
            throw busca.falha;
        }
        return new ArrayList<>(busca.eventos.values());
    }

    /** Uma situacao que falha nao derruba as outras; so e erro quando nenhuma respondeu. */
    private final class Busca {
        private final Map<Long, Map<String, Object>> eventos = new LinkedHashMap<>();
        private int sucessos;
        private PainelException falha;

        void incluir(String situacao) {
            try {
                for (JsonNode item : listaDe(buscar(situacao))) {
                    Map<String, Object> evento = evento(item);
                    if (evento != null) {
                        eventos.put((Long) evento.get("id"), evento);
                    }
                }
                sucessos++;
            } catch (PainelException e) {
                log.warn("AutoISP, situacao {}: {}", situacao, e.getMessage());
                falha = e;
            }
        }
    }

    private JsonNode buscar(String situacao) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(config.eventsEndpoint())
                .queryParam("page", 1).queryParam("per_page", POR_PAGINA);
        if (situacao != null) {
            uri.queryParam("filters", "{filtro}");
        }
        URI pronta = uri.encode().buildAndExpand(Map.of("filtro",
                "[{\"field\":\"admin_status\",\"op\":\"==\",\"value\":\"" + situacao + "\"}]")).toUri();
        String usado = token(null);
        try {
            return get(pronta, usado);
        } catch (FalhaHttpException e) {
            if (!TOKEN_RECUSADO.contains(e.getStatusRecebido())) {
                throw e;
            }
            return get(pronta, token(usado));
        }
    }

    private JsonNode get(URI uri, String usado) {
        return http.get(uri, headers -> headers.setBearerAuth(usado));
    }

    /** @param recusado token que o AutoISP nao aceitou mais; forca um novo */
    private synchronized String token(String recusado) {
        if (token != null && !token.equals(recusado) && System.nanoTime() - tokenValidoAte < 0) {
            return token;
        }
        JsonNode resposta = http.post(URI.create(config.authEndpoint()),
                Map.of("username", config.user(), "password", config.pass()));
        token = extrairToken(resposta);
        if (token == null) {
            throw new PainelException(Codigo.INTEGRACAO_INDISPONIVEL, "AutoISP não retornou um token válido.");
        }
        long validade = VALIDADE_PADRAO;
        for (JsonNode campo : List.of(resposta.path("expires_in"), resposta.path("response").path("expires_in"),
                resposta.path("expiresIn"))) {
            if (campo.asLong() > 0) {
                validade = campo.asLong();
                break;
            }
        }
        long folga = Math.clamp((long) (validade * 0.15), FOLGA_MINIMA, FOLGA_MAXIMA);
        tokenValidoAte = System.nanoTime() + Duration.ofSeconds(Math.max(30, validade - folga)).toNanos();
        return token;
    }

    /** O formato da resposta varia: procura os nomes de campo conhecidos em qualquer nivel. */
    static String extrairToken(JsonNode resposta) {
        if (resposta.isTextual()) {
            return resposta.asText().trim().length() > TAMANHO_MINIMO_TOKEN ? resposta.asText().trim() : null;
        }
        Deque<JsonNode> pendentes = new ArrayDeque<>(List.of(resposta));
        while (!pendentes.isEmpty()) {
            JsonNode atual = pendentes.pop();
            for (String campo : CAMPOS_TOKEN) {
                String valor = Valores.texto(atual.path(campo));
                if (valor.length() > TAMANHO_MINIMO_TOKEN) {
                    return valor;
                }
            }
            atual.forEach(filho -> {
                if (filho.isContainerNode()) {
                    pendentes.push(filho);
                }
            });
        }
        return null;
    }

    static JsonNode listaDe(JsonNode resposta) {
        if (resposta.isArray()) {
            return resposta;
        }
        JsonNode vazia = MissingNode.getInstance();
        for (String campo : CAMPOS_LISTA) {
            JsonNode valor = resposta.path(campo);
            JsonNode lista = valor.isContainerNode() ? listaDe(valor) : vazia;
            if (!lista.isEmpty()) {
                return lista;
            }
        }
        return vazia;
    }

    static Map<String, Object> evento(JsonNode bruto) {
        long id = id(campo(bruto, "id", "ID", "event_id", "eventId", "massive_id", "massiveId"));
        if (id <= 0) {
            return null;
        }
        List<Map<String, Object>> recursos = new ArrayList<>();
        for (JsonNode r : bruto.path("resources")) {
            if (r.isObject()) {
                recursos.add(Resposta.mapa(
                        "ponlink", Valores.textoOuNulo(campo(r, "ponlink", "pon_link")),
                        "pppoeUsername", Valores.textoOuNulo(campo(r, "pppoeUsername", "pppoe_username", "username")),
                        "networkStatus", Valores.textoOuNulo(campo(r, "networkStatus", "network_status")),
                        "contractId", Valores.idPositivo(campo(r, "contractId", "contract_id")),
                        "onuId", Valores.idPositivo(campo(r, "onuId", "onu_id"))));
            }
        }
        return Resposta.mapa("id", id,
                "eventType", Valores.texto(campo(bruto, "eventType", "event_type", "type")),
                "adminStatus", Valores.texto(campo(bruto, "adminStatus", "admin_status")),
                "startAt", Valores.textoOuNulo(campo(bruto, "startAt", "start_at")),
                "endAt", Valores.textoOuNulo(campo(bruto, "endAt", "end_at")),
                "countOnus", campo(bruto, "countOnus", "count_onus").asLong(),
                "countCircuits", campo(bruto, "countCircuits", "count_circuits").asLong(),
                "resources", recursos);
    }

    private static JsonNode campo(JsonNode objeto, String... nomes) {
        for (String nome : nomes) {
            if (objeto.hasNonNull(nome)) {
                return objeto.get(nome);
            }
        }
        return objeto.path(nomes[0]);
    }

    /** Id em texto vira um numero estavel, que a tela usa como chave. */
    private static long id(JsonNode campo) {
        Long numero = Valores.idPositivo(campo);
        if (numero != null) {
            return numero;
        }
        String texto = Valores.texto(campo);
        return campo.isTextual() && !texto.isEmpty() ? Math.max(1, Math.abs((long) texto.hashCode())) : 0;
    }
}
