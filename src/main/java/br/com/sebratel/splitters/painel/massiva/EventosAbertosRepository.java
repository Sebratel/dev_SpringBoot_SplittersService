package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Quem ja esta em evento aberto: splitters, clientes e a reserva durante a abertura (MariaDB). */
@Repository
public class EventosAbertosRepository {

    private static final int LOTE = 500;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public EventosAbertosRepository(@Qualifier("massivaJdbcTemplate") JdbcTemplate jdbc,
                                    @Qualifier("massivaTransaction") TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
    }

    public record SplitterOcupado(long protocolo, String titulo, LocalDateTime abertura, String splitter) {
    }

    public record Reservado(String splitterCode, String ownerEmail) {
    }

    public record ClienteOcupado(long contrato, String pppoe, long protocolo, String titulo, LocalDateTime abertura,
                                 LocalDateTime previsao, boolean gmud) {
    }

    public record ClienteExcluido(long contrato, String pppoe, boolean corporativo, Long protocoloAnterior,
                                  String tipoAnterior) {
    }

    private static String marcadores(int quantidade) {
        return String.join(", ", Collections.nCopies(quantidade, "?"));
    }

    public List<SplitterOcupado> splittersOcupados(Collection<String> codigos) {
        return jdbc.query("""
                SELECT h.protocol, h.title, h.opened_at, hs.splitter_code
                  FROM massiva_history h
                  JOIN massiva_history_splitters hs ON hs.massiva_history_id = h.id
                 WHERE h.status = 'aberta' AND h.protocol > 0
                   AND hs.splitter_code IN (""" + marcadores(codigos.size()) + ")",
                (rs, i) -> new SplitterOcupado(rs.getLong("protocol"), Valores.texto(rs.getString("title")),
                        Valores.parede(rs.getTimestamp("opened_at")), Valores.texto(rs.getString("splitter_code"))),
                codigos.toArray());
    }

    /** GMUD de rede de acesso aprovada e com a janela aberta agora. So leitura. */
    public List<Map<String, Object>> gmudsNaJanela(LocalDateTime agora) {
        return jdbc.query("""
                SELECT voalle_protocol, titulo, pop_site, tipo
                  FROM gmud_requests
                 WHERE voalle_protocol > 0 AND status_comite = 'aprovada' AND status_exec <> 'concluida'
                   AND data_inicio IS NOT NULL AND ambiente_afetado LIKE '%Rede de acesso%'
                   AND TIMESTAMP(data_inicio, COALESCE(hora_inicio, '00:00:00')) <= ?
                   AND TIMESTAMP(COALESCE(data_fim, data_inicio), COALESCE(hora_fim, '23:59:59')) >= ?
                 LIMIT 200""",
                (rs, i) -> Resposta.mapa("protocol", rs.getLong("voalle_protocol"),
                        "title", Valores.texto(rs.getString("titulo")),
                        "popSite", Valores.texto(rs.getString("pop_site")),
                        "tipo", Valores.texto(rs.getString("tipo"))), agora, agora);
    }

    /**
     * Reserva todos os splitters ou nenhum: a chave unica da tabela decide quando duas aberturas chegam juntas.
     *
     * @return os que ja estao com outra abertura; vazio quando a reserva foi feita
     */
    public List<Reservado> reservar(List<String> codigos, String token, String operador, int segundos) {
        String marcadores = marcadores(codigos.size());
        return transaction.execute(status -> {
            jdbc.update("DELETE FROM massiva_splitter_locks WHERE expires_at < NOW() AND splitter_code IN ("
                    + marcadores + ")", codigos.toArray());
            LocalDateTime agora = jdbc.queryForObject("SELECT NOW()", LocalDateTime.class);
            for (String codigo : codigos.stream().sorted().toList()) {
                // ON DUPLICATE sem alterar nada: mantem o dono atual e trava a linha ate o fim da transacao.
                jdbc.update("""
                        INSERT INTO massiva_splitter_locks (splitter_code, owner_token, owner_email, expires_at)
                        VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE splitter_code = splitter_code""",
                        codigo, token, operador, agora.plusSeconds(segundos));
            }
            List<Object> valores = new ArrayList<>(codigos);
            valores.add(token);
            List<Reservado> deOutros = jdbc.query("SELECT splitter_code, owner_email FROM massiva_splitter_locks"
                            + " WHERE splitter_code IN (" + marcadores + ") AND owner_token <> ?",
                    (rs, i) -> new Reservado(rs.getString(1), rs.getString(2)), valores.toArray());
            if (!deOutros.isEmpty()) {
                status.setRollbackOnly();
            }
            return deOutros;
        });
    }

    public int liberar(String token) {
        return jdbc.update("DELETE FROM massiva_splitter_locks WHERE owner_token = ?", token);
    }

    /** Linha de GMUD conta enquanto existir; linha de massiva, so se o protocolo esta aberto. */
    public List<ClienteOcupado> clientesOcupados(List<Long> contratos) {
        List<ClienteOcupado> ocupados = new ArrayList<>();
        for (int i = 0; i < contratos.size(); i += LOTE) {
            List<Long> lote = contratos.subList(i, Math.min(i + LOTE, contratos.size()));
            ocupados.addAll(jdbc.query("""
                    SELECT ac.contract_id, ac.user_pppoe, ac.finish_date, ac.origin, h.title, h.opened_at,
                           COALESCE(h.protocol, CAST(ac.protocol_id AS UNSIGNED)) AS protocolo
                      FROM assignment_clients ac
                      LEFT JOIN massiva_history h ON h.protocol = CAST(ac.protocol_id AS UNSIGNED)
                     WHERE (ac.origin = 'GMUD' OR h.status = 'aberta')
                       AND ac.contract_id IN (""" + marcadores(lote.size()) + ")",
                    (rs, linha) -> new ClienteOcupado(rs.getLong("contract_id"),
                            Valores.texto(rs.getString("user_pppoe")), rs.getLong("protocolo"),
                            Valores.texto(rs.getString("title")), Valores.parede(rs.getTimestamp("opened_at")),
                            Valores.parede(rs.getTimestamp("finish_date")),
                            "GMUD".equalsIgnoreCase(rs.getString("origin"))), lote.toArray()));
        }
        return ocupados;
    }

    /** Repetir o mesmo evento e contrato nao duplica nem desfaz uma reinclusao ja feita. */
    public int registrarExcluidos(long protocolo, Long assignmentId, String motivo, LocalDateTime previsao,
                                  LocalDateTime agora, List<ClienteExcluido> clientes) {
        List<Object[]> linhas = clientes.stream().map(c -> new Object[]{protocolo, assignmentId, c.contrato(),
                c.pppoe(), c.corporativo() ? 1 : 0, c.protocoloAnterior(), c.tipoAnterior(), motivo, previsao, agora})
                .toList();
        int gravadas = 0;
        for (int resultado : jdbc.batchUpdate("""
                INSERT INTO event_suppressed_clients (event_type, event_protocol, assignment_id, contract_id, pppoe,
                    corporate_client, blocked_by_protocol, blocked_by_type, reason, finish_date, created_at)
                VALUES ('massiva', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                    assignment_id = COALESCE(VALUES(assignment_id), assignment_id),
                    blocked_by_protocol = COALESCE(VALUES(blocked_by_protocol), blocked_by_protocol),
                    blocked_by_type = COALESCE(VALUES(blocked_by_type), blocked_by_type)""", linhas)) {
            // SUCCESS_NO_INFO (-2) quando o driver agrupa o lote.
            gravadas += resultado < 0 ? 1 : resultado;
        }
        return gravadas;
    }

    public List<Map<String, Object>> excluidosDoEvento(String tipo, long protocolo) {
        return jdbc.query("SELECT * FROM event_suppressed_clients WHERE event_type = ? AND event_protocol = ?"
                        + " ORDER BY id",
                (rs, i) -> Resposta.mapa("id", rs.getLong("id"), "eventType", rs.getString("event_type"),
                        "eventProtocol", rs.getLong("event_protocol"),
                        "assignmentId", rs.getObject("assignment_id"),
                        "contractId", rs.getLong("contract_id"),
                        "pppoe", Valores.texto(rs.getString("pppoe")),
                        "corporate", rs.getInt("corporate_client") == 1,
                        "blockedByProtocol", rs.getObject("blocked_by_protocol"),
                        "blockedByType", rs.getString("blocked_by_type"),
                        "reason", rs.getString("reason"),
                        "finishDate", parede(rs.getTimestamp("finish_date")),
                        "createdAt", parede(rs.getTimestamp("created_at")),
                        "reincludedAt", parede(rs.getTimestamp("reincluded_at")),
                        "resolvedAt", parede(rs.getTimestamp("resolved_at")),
                        "resolvedReason", rs.getString("resolved_reason")),
                tipo, protocolo);
    }

    /** "AAAA-MM-DD HH:mm:ss", sem fuso. */
    private static String parede(Object coluna) {
        String iso = Valores.isoBrasilia(coluna);
        return iso == null ? null : iso.substring(0, 19).replace('T', ' ');
    }
}
