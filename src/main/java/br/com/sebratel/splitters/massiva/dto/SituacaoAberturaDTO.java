package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/** Em que pe esta uma abertura, para quem perdeu a resposta dela. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SituacaoAberturaDTO(Estado status, AbrirEventoOutputDTO result, ErroDTO error) {

    public enum Estado {
        EM_ANDAMENTO,
        CONCLUIDA,
        FALHOU,
        /** Nunca chegou, ja expirou, ou o servico reiniciou depois dela. */
        DESCONHECIDA
    }

    public record ErroDTO(String code, String message, Map<String, Object> details) {
    }
}
