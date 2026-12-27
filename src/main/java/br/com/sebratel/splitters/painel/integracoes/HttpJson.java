package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Consumer;

/** Chamada JSON a um servico externo. Falha vira {@code INTEGRACAO_INDISPONIVEL}, sem o corpo do terceiro. */
class HttpJson {

    private static final Duration TIMEOUT_CONEXAO = Duration.ofSeconds(5);

    private final String servico;
    private final RestClient client;
    private final ObjectMapper objectMapper;

    HttpJson(String servico, Duration timeout, ObjectMapper objectMapper) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(TIMEOUT_CONEXAO).build());
        factory.setReadTimeout(timeout);
        this.servico = servico;
        this.client = RestClient.builder().requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    JsonNode get(URI uri, Consumer<HttpHeaders> cabecalhos) {
        return chamar(HttpMethod.GET, uri, null, cabecalhos);
    }

    JsonNode post(URI uri, Object corpo) {
        return chamar(HttpMethod.POST, uri, corpo, headers -> { });
    }

    private JsonNode chamar(HttpMethod metodo, URI uri, Object corpo, Consumer<HttpHeaders> cabecalhos) {
        String resposta;
        try {
            RestClient.RequestBodySpec request = client.method(metodo).uri(uri).headers(cabecalhos)
                    .accept(MediaType.APPLICATION_JSON);
            if (corpo != null) {
                request.contentType(MediaType.APPLICATION_JSON).body(corpo);
            }
            resposta = request.retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            throw new FalhaHttpException(servico, e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new PainelException(Codigo.INTEGRACAO_INDISPONIVEL, servico + " não respondeu.", e);
        }
        try {
            return objectMapper.readTree(resposta == null ? "" : resposta);
        } catch (JsonProcessingException e) {
            return TextNode.valueOf(resposta);
        }
    }

    /** O servico respondeu com erro HTTP. */
    static class FalhaHttpException extends PainelException {

        private final int statusRecebido;

        FalhaHttpException(String servico, int statusRecebido, Throwable cause) {
            super(Codigo.INTEGRACAO_INDISPONIVEL, servico + " respondeu HTTP " + statusRecebido + ".", cause);
            this.statusRecebido = statusRecebido;
        }

        int getStatusRecebido() {
            return statusRecebido;
        }
    }
}
