package br.com.sebratel.splitters.massiva.exceptions;

/** Falha ao gravar na Voalle. */
public class VoalleException extends RuntimeException {

    private final boolean resultadoDesconhecido;

    public VoalleException(String message, boolean resultadoDesconhecido, Throwable cause) {
        super(message, cause);
        this.resultadoDesconhecido = resultadoDesconhecido;
    }

    /** {@code true}: a resposta nao chegou, a Voalle pode ter gravado. {@code false}: ela recusou. */
    public boolean isResultadoDesconhecido() {
        return resultadoDesconhecido;
    }
}
