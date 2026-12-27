package br.com.sebratel.splitters.painel.support;

import org.springframework.http.HttpStatus;

import java.util.Map;

/** Resposta de erro das rotas do painel, no formato que as telas ja tratam. */
public class PainelException extends RuntimeException {

    /** Nunca 502, 503 ou 504: o circuit breaker do gateway trocaria a resposta pela generica. */
    public enum Codigo {
        PARAMETRO_INVALIDO(HttpStatus.BAD_REQUEST),
        NAO_ENCONTRADO(HttpStatus.NOT_FOUND),
        ESTADO_INVALIDO(HttpStatus.CONFLICT),
        NAO_CONFIGURADO(HttpStatus.FAILED_DEPENDENCY),
        INTEGRACAO_INDISPONIVEL(HttpStatus.FAILED_DEPENDENCY);

        private final HttpStatus status;

        Codigo(HttpStatus status) {
            this.status = status;
        }
    }

    private final HttpStatus status;
    private final String codigo;
    private final transient Map<String, Object> extras;

    public PainelException(Codigo codigo, String message) {
        this(codigo, message, null);
    }

    public PainelException(Codigo codigo, String message, Throwable cause) {
        this(codigo.status, codigo.name(), message, Map.of(), cause);
    }

    public PainelException(HttpStatus status, String codigo, String message, Map<String, Object> extras,
                           Throwable cause) {
        super(message, cause);
        this.status = status;
        this.codigo = codigo;
        this.extras = extras;
    }

    public static PainelException parametro(String message) {
        return new PainelException(Codigo.PARAMETRO_INVALIDO, message);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCodigo() {
        return codigo;
    }

    public Map<String, Object> getExtras() {
        return extras == null ? Map.of() : extras;
    }
}
