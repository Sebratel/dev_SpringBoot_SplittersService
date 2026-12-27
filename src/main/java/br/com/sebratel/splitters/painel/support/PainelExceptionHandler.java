package br.com.sebratel.splitters.painel.support;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Vale so para as rotas do painel; o resto continua no GlobalExceptionHandler. */
@Slf4j
@RestControllerAdvice(basePackages = "br.com.sebratel.splitters.painel")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PainelExceptionHandler {

    @ExceptionHandler(PainelException.class)
    public ResponseEntity<Map<String, Object>> tratar(PainelException e) {
        return resposta(e);
    }

    /** O mesmo corpo para as rotas de fora do painel que usam os servicos dele. */
    public static ResponseEntity<Map<String, Object>> resposta(PainelException e) {
        log.warn("Painel: {} [{}]", e.getMessage(), e.getCodigo());
        Map<String, Object> corpo = corpo(e.getCodigo(), e.getMessage());
        corpo.putAll(e.getExtras());
        return ResponseEntity.status(e.getStatus()).body(corpo);
    }

    /** O texto do banco (SQL, nomes de tabela) fica no log, nunca na resposta. */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> tratar(DataAccessException e) {
        log.error("Painel: falha no banco", e);
        return ResponseEntity.internalServerError()
                .body(corpo("BANCO_INDISPONIVEL", "Erro interno ao consultar o banco de dados."));
    }

    private static Map<String, Object> corpo(String codigo, String mensagem) {
        return Resposta.mapa("success", false, "code", codigo, "message", mensagem, "error", mensagem);
    }
}
