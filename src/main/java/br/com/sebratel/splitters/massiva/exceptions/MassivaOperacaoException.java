package br.com.sebratel.splitters.massiva.exceptions;

import org.springframework.http.HttpStatus;

/** Operacao de massiva nao concluida; o codigo diz em que estado os dois lados ficaram. */
public class MassivaOperacaoException extends RuntimeException {

    /**
     * Nunca usar 502, 503 ou 504: o circuit breaker do gateway troca essas respostas pelo fallback generico
     * e quem opera perderia a explicacao.
     */
    public enum Codigo {
        /** MariaDB indisponivel antes de comecar: nada foi feito. */
        BANCO_INDISPONIVEL(HttpStatus.INTERNAL_SERVER_ERROR),
        /** A lista de clientes nao pode ser lida no ERP: nada foi feito. */
        CLIENTES_INDISPONIVEIS(HttpStatus.INTERNAL_SERVER_ERROR),
        /** A mesma abertura ainda esta rodando; o resultado sai na consulta pela chave. */
        ABERTURA_EM_ANDAMENTO(HttpStatus.CONFLICT),
        /** A Voalle recusou: nada mudou em nenhum lado. */
        VOALLE_RECUSOU(HttpStatus.UNPROCESSABLE_ENTITY),
        /** A Voalle nao respondeu e nao foi possivel confirmar: o MariaDB nao foi alterado. */
        VOALLE_SEM_CONFIRMACAO(HttpStatus.INTERNAL_SERVER_ERROR),
        /** O MariaDB falhou e o protocolo ja aberto foi cancelado na Voalle. */
        OPERACAO_DESFEITA(HttpStatus.INTERNAL_SERVER_ERROR),
        /** O MariaDB falhou e o cancelamento na Voalle tambem: exige acao manual. */
        COMPENSACAO_FALHOU(HttpStatus.INTERNAL_SERVER_ERROR);

        private final HttpStatus status;

        Codigo(HttpStatus status) {
            this.status = status;
        }

        public HttpStatus status() {
            return status;
        }
    }

    private final Codigo codigo;

    public MassivaOperacaoException(Codigo codigo, String message, Throwable cause) {
        super(message, cause);
        this.codigo = codigo;
    }

    public Codigo getCodigo() {
        return codigo;
    }
}
