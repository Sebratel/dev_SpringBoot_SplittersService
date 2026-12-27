package br.com.sebratel.splitters.massiva.integration;

import br.com.sebratel.splitters.massiva.config.MassivaProperties;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Gravacoes na Voalle, feitas pelo massivas-service (dono da integracao). */
@Component
public class VoalleClient {

    private static final String MASSIVAS = "/api/v1/massivas";
    private static final String AFETADOS_DO_PROTOCOLO = "/api/v1/afetados/protocol/{protocol}";
    private static final List<String> REPASSADOS =
            List.of("X-User-Email", "X-User-Name", "X-Request-Id", "traceparent");

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public VoalleClient(MassivaProperties properties, ObjectMapper objectMapper) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.readTimeout());
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(properties.gatewayUrl())
                .requestFactory(factory);
        if (properties.usaBasicAuth()) {
            builder.defaultHeaders(headers -> headers.setBasicAuth(properties.gatewayUser(), properties.gatewayPass()));
        }
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
    }

    public JsonNode abrirMassiva(JsonNode corpo, String idempotencyKey) {
        return chamar(HttpMethod.POST, MASSIVAS + "/salvar-massiva-via-api", corpo, idempotencyKey);
    }

    public JsonNode abrirInfra(JsonNode corpo, String idempotencyKey) {
        return chamar(HttpMethod.POST, MASSIVAS + "/abrir-protocolo-infra-via-api", corpo, idempotencyKey);
    }

    public void finalizar(Long assignmentId, int incidentStatusId, String descricao) {
        Map<String, String> corpo = new LinkedHashMap<>();
        corpo.put("assignmentId", String.valueOf(assignmentId));
        corpo.put("incidentStatusId", String.valueOf(incidentStatusId));
        corpo.put("description", descricao);
        corpo.put("progress", "0");
        corpo.put("priority", "35");
        corpo.put("notificationTarget", "0");
        corpo.put("privateReport", "true");
        chamar(HttpMethod.DELETE, MASSIVAS + "/finalizar-chamado-via-api", corpo, null);
    }

    public JsonNode registrarAfetados(JsonNode corpo) {
        return chamar(HttpMethod.POST, "/api/v1/afetados", corpo, null);
    }

    public void removerAfetados(Long protocol) {
        chamar(HttpMethod.DELETE, AFETADOS_DO_PROTOCOLO, null, null, protocol);
    }

    public JsonNode atualizarPrevisao(Long protocol, String finishDate) {
        return chamar(HttpMethod.PATCH, AFETADOS_DO_PROTOCOLO + "?finishDate={finishDate}", null, null,
                protocol, finishDate);
    }

    private JsonNode chamar(HttpMethod metodo, String uri, Object corpo, String idempotencyKey, Object... variaveis) {
        JsonNode resposta;
        try {
            RestClient.RequestBodySpec request = restClient.method(metodo).uri(uri, variaveis)
                    .headers(headers -> repassarCabecalhos(headers, idempotencyKey));
            if (corpo != null) {
                request.contentType(MediaType.APPLICATION_JSON).body(corpo);
            }
            resposta = request.retrieve().body(JsonNode.class);
        } catch (RestClientResponseException e) {
            JsonNode erro = lerJson(e.getResponseBodyAsString());
            throw new VoalleException(mensagemDe(erro, "HTTP " + e.getStatusCode().value()), !recusou(e, erro), e);
        } catch (RestClientException e) {
            throw new VoalleException("sem resposta (" + e.getMostSpecificCause().getClass().getSimpleName() + ")",
                    true, e);
        }
        if (indicaFalha(resposta) || resposta != null && indicaFalha(resposta.path("data"))) {
            throw new VoalleException(mensagemDe(resposta, "recusado sem detalhe"), false, null);
        }
        return resposta;
    }

    private static void repassarCabecalhos(HttpHeaders headers, String idempotencyKey) {
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest original = attributes.getRequest();
            for (String nome : REPASSADOS) {
                String valor = original.getHeader(nome);
                if (valor != null) {
                    headers.set(nome, valor);
                }
            }
        }
    }

    /**
     * 4xx (menos 408) e recusa. O massivas-service usa 502 com {@code success: false} e corpo da Voalle para
     * "a Voalle respondeu que nao". Qualquer outro 5xx pode ter gravado antes de falhar.
     */
    private static boolean recusou(RestClientResponseException e, JsonNode erro) {
        int status = e.getStatusCode().value();
        if (e.getStatusCode().is4xxClientError()) {
            return status != HttpStatus.REQUEST_TIMEOUT.value();
        }
        return status == HttpStatus.BAD_GATEWAY.value() && indicaFalha(erro)
                && (erro.has("messages") || erro.path("data").has("messages"));
    }

    private static boolean indicaFalha(JsonNode corpo) {
        return corpo != null && corpo.path("success").isBoolean() && !corpo.path("success").booleanValue();
    }

    private JsonNode lerJson(String texto) {
        try {
            return objectMapper.readTree(texto == null ? "" : texto);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** Motivo dado pela Voalle ({@code messages[].message}); sem ele, a mensagem do servico. */
    private static String mensagemDe(JsonNode corpo, String padrao) {
        if (corpo == null) {
            return padrao;
        }
        for (JsonNode mensagens : List.of(corpo.path("messages"), corpo.path("data").path("messages"))) {
            for (JsonNode item : mensagens) {
                String texto = item.isTextual() ? item.asText() : item.path("message").asText("");
                if (!texto.isBlank()) {
                    return texto;
                }
            }
        }
        String mensagem = corpo.path("message").asText("");
        return mensagem.isBlank() ? padrao : mensagem;
    }
}
