package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

public enum ModoFinalizacao {
    ENCERRAR("encerrada", "Encerrado"),
    CANCELAR("cancelada", "Cancelado");

    private final String statusLocal;
    private final String verbo;

    ModoFinalizacao(String statusLocal, String verbo) {
        this.statusLocal = statusLocal;
        this.verbo = verbo;
    }

    /** Valor de {@code massiva_history.status}. */
    public String statusLocal() {
        return statusLocal;
    }

    public String verbo() {
        return verbo;
    }

    @JsonValue
    public String valor() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    public static ModoFinalizacao de(String valor) {
        return valor == null ? null : valueOf(valor.trim().toUpperCase(Locale.ROOT));
    }
}
