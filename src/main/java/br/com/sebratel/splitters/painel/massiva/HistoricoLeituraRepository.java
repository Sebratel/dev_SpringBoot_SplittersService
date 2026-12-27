package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.massiva.TendenciaSplitter.Captura;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Consultas do historico de massivas (MariaDB) usadas pelas telas. */
@Repository
public class HistoricoLeituraRepository {

    private static final List<String> DIAS = List.of("Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sab");
    private static final List<String> TURNOS = List.of("Madrugada", "Manha", "Tarde", "Noite");
    private static final int HORAS_POR_TURNO = 6;
    private static final int LIMITE_LISTA = 10_000;

    private final JdbcTemplate jdbc;

    public HistoricoLeituraRepository(@Qualifier("massivaJdbcTemplate") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Clausula de periodo pela abertura da massiva; limites nulos nao filtram. */
    private record Periodo(String sql, List<Object> valores) {

        static Periodo de(Instant inicio, Instant fim) {
            StringBuilder sql = new StringBuilder();
            List<Object> valores = new ArrayList<>();
            if (inicio != null) {
                sql.append(" AND h.opened_at >= ?");
                valores.add(Valores.parede(inicio));
            }
            if (fim != null) {
                sql.append(" AND h.opened_at <= ?");
                valores.add(Valores.parede(fim));
            }
            return new Periodo(sql.toString(), valores);
        }
    }

    private static String marcadores(Collection<?> itens) {
        return String.join(", ", Collections.nCopies(itens.size(), "?"));
    }

    private static Object[] juntar(Collection<?> primeiros, Collection<?> depois) {
        List<Object> todos = new ArrayList<>(primeiros);
        todos.addAll(depois);
        return todos.toArray();
    }

    public Map<String, EstatisticaMassiva> estatisticas(Collection<String> codigos, Instant inicio, Instant fim) {
        Set<String> unicos = new LinkedHashSet<>(codigos);
        Map<String, EstatisticaMassiva> porCodigo = new HashMap<>();
        if (unicos.isEmpty()) {
            return porCodigo;
        }
        Periodo periodo = Periodo.de(inicio, fim);
        jdbc.query("""
                SELECT hs.splitter_code AS codigo, COUNT(DISTINCT h.id) AS total,
                       SUM(CASE WHEN h.status = 'aberta' THEN 1 ELSE 0 END) AS abertas,
                       SUM(CASE WHEN h.status = 'encerrada' THEN 1 ELSE 0 END) AS encerradas,
                       MAX(h.opened_at) AS ultima
                  FROM massiva_history_splitters hs
                  JOIN massiva_history h ON h.id = hs.massiva_history_id
                 WHERE hs.splitter_code IN (""" + marcadores(unicos) + ")" + periodo.sql()
                + " GROUP BY hs.splitter_code", rs -> {
                    porCodigo.put(rs.getString("codigo"), new EstatisticaMassiva(rs.getLong("total"),
                            rs.getLong("abertas"), rs.getLong("encerradas"), 0,
                            Valores.iso(Valores.instante(Valores.parede(rs.getTimestamp("ultima"))))));
                }, juntar(unicos, periodo.valores()));
        return porCodigo;
    }

    public Map<String, TendenciaSplitter> tendencias(Collection<String> codigos) {
        Set<String> unicos = new LinkedHashSet<>(codigos);
        Map<String, TendenciaSplitter> tendencias = new HashMap<>();
        if (unicos.isEmpty()) {
            return tendencias;
        }
        Map<String, List<Captura>> capturas = new HashMap<>();
        jdbc.query("""
                SELECT splitter_code, captured_at, usage_percent
                  FROM splitter_snapshots
                 WHERE splitter_code IN (""" + marcadores(unicos) + ") ORDER BY splitter_code ASC, captured_at DESC",
                rs -> {
                    capturas.computeIfAbsent(rs.getString("splitter_code").trim(), c -> new ArrayList<>())
                            .add(new Captura(Valores.parede(rs.getTimestamp("captured_at")),
                                    rs.getDouble("usage_percent")));
                }, unicos.toArray());
        LocalDateTime agora = LocalDateTime.now(Valores.BRASILIA);
        capturas.forEach((codigo, lista) -> tendencias.put(codigo, TendenciaSplitter.calcular(lista, agora)));
        return tendencias;
    }

    /** Totais do periodo contando cada massiva uma vez. {@code codigos} nulo = todas as que tem splitter. */
    public Map<String, Object> totaisDoPeriodo(Collection<String> codigos, Instant inicio, Instant fim) {
        if (codigos != null && codigos.isEmpty()) {
            return totais(0, 0, 0, 0);
        }
        Periodo periodo = Periodo.de(inicio, fim);
        String filtro = codigos == null ? "" : " WHERE splitter_code IN (" + marcadores(codigos) + ")";
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS massivas, COALESCE(SUM(h.affected_clients), 0) AS afetados,
                       COALESCE(SUM(CASE WHEN h.status = 'aberta' THEN 1 ELSE 0 END), 0) AS abertas,
                       COALESCE(SUM(CASE WHEN h.status = 'encerrada' THEN 1 ELSE 0 END), 0) AS encerradas
                  FROM massiva_history h
                  JOIN (SELECT DISTINCT massiva_history_id FROM massiva_history_splitters"""
                + filtro + ") hs ON hs.massiva_history_id = h.id WHERE 1 = 1" + periodo.sql(),
                (rs, i) -> totais(rs.getLong("massivas"), rs.getLong("afetados"), rs.getLong("abertas"),
                        rs.getLong("encerradas")),
                juntar(codigos == null ? List.of() : codigos, periodo.valores()));
    }

    private static Map<String, Object> totais(long massivas, long afetados, long abertas, long encerradas) {
        return Resposta.mapa("distinctMassivaCount", massivas, "affectedClientsDistinctSum", afetados,
                "openMassivasCount", abertas, "closedMassivasCount", encerradas);
    }

    public List<Map<String, Object>> splittersPorMassiva(Instant inicio, Instant fim) {
        Periodo periodo = Periodo.de(inicio, fim);
        Map<Long, Set<String>> porMassiva = new LinkedHashMap<>();
        jdbc.query("""
                SELECT h.id, hs.splitter_code
                  FROM massiva_history h
                  JOIN massiva_history_splitters hs ON hs.massiva_history_id = h.id
                 WHERE 1 = 1""" + periodo.sql() + " ORDER BY h.id ASC, hs.splitter_code ASC", rs -> {
                    String codigo = Valores.texto(rs.getString("splitter_code"));
                    if (!codigo.isEmpty()) {
                        porMassiva.computeIfAbsent(rs.getLong("id"), id -> new LinkedHashSet<>()).add(codigo);
                    }
                }, periodo.valores().toArray());
        return porMassiva.entrySet().stream()
                .map(e -> Resposta.mapa("massivaHistoryId", e.getKey(), "splitterCodes", e.getValue())).toList();
    }

    public record Evento(String splitterTitle, Instant openedAt) {
    }

    public List<Evento> eventosPorSplitter(Instant inicio) {
        Periodo periodo = Periodo.de(inicio, null);
        return jdbc.query("""
                SELECT h.opened_at, hs.splitter_label
                  FROM massiva_history h
                  JOIN massiva_history_splitters hs ON hs.massiva_history_id = h.id
                 WHERE h.opened_at IS NOT NULL AND (TRIM(COALESCE(hs.splitter_label, '')) <> ''
                       OR TRIM(hs.splitter_code) <> '')""" + periodo.sql() + " ORDER BY h.opened_at ASC",
                (rs, i) -> new Evento(Valores.texto(rs.getString("splitter_label")),
                        Valores.instante(Valores.parede(rs.getTimestamp("opened_at")))),
                periodo.valores().toArray());
    }

    /** Uma posicao por dia da semana e turno, inclusive as zeradas. */
    public List<Map<String, Object>> recorrenciaPorTurno(Instant inicio, Instant fim) {
        Periodo periodo = Periodo.de(inicio, fim);
        long[][] contagem = new long[DIAS.size()][TURNOS.size()];
        jdbc.query("SELECT h.opened_at FROM massiva_history h WHERE h.opened_at IS NOT NULL" + periodo.sql(), rs -> {
            LocalDateTime abertura = Valores.parede(rs.getTimestamp("opened_at"));
            contagem[abertura.getDayOfWeek().getValue() % DIAS.size()][abertura.getHour() / HORAS_POR_TURNO]++;
        }, periodo.valores().toArray());
        List<Map<String, Object>> resultado = new ArrayList<>();
        for (int dia = 0; dia < DIAS.size(); dia++) {
            for (int turno = 0; turno < TURNOS.size(); turno++) {
                resultado.add(Resposta.mapa("weekday", DIAS.get(dia), "shift", TURNOS.get(turno),
                        "count", contagem[dia][turno]));
            }
        }
        return resultado;
    }

    public List<String> splittersComMassivaAberta() {
        return jdbc.queryForList("""
                SELECT DISTINCT hs.splitter_code
                  FROM massiva_history_splitters hs
                  JOIN massiva_history h ON h.id = hs.massiva_history_id
                 WHERE h.status = 'aberta' AND TRIM(hs.splitter_code) <> ''
                 ORDER BY hs.splitter_code ASC""", String.class);
    }

    public List<String> splittersDosProtocolos(Collection<Long> protocolos) {
        if (protocolos.isEmpty()) {
            return List.of();
        }
        return jdbc.queryForList("""
                SELECT DISTINCT hs.splitter_code
                  FROM massiva_history_splitters hs
                  JOIN massiva_history h ON h.id = hs.massiva_history_id
                 WHERE TRIM(hs.splitter_code) <> '' AND h.protocol IN (""" + marcadores(protocolos) + ")",
                String.class, protocolos.toArray());
    }

    public record Abertas(long massivas, long afetados) {
    }

    public Abertas abertas() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) AS massivas, COALESCE(SUM(affected_clients), 0) AS afetados
                  FROM massiva_history WHERE status = 'aberta'""",
                (rs, i) -> new Abertas(rs.getLong("massivas"), rs.getLong("afetados")));
    }

    /** @param status {@code null} para todos */
    public List<Map<String, Object>> listar(String status, Instant inicio, Instant fim, int limite) {
        Periodo periodo = Periodo.de(inicio, fim);
        List<Object> valores = new ArrayList<>();
        String filtro = "";
        if (status != null) {
            filtro = " AND h.status = ?";
            valores.add(status);
        }
        valores.addAll(periodo.valores());
        valores.add(Math.clamp(limite, 1, LIMITE_LISTA));
        return jdbc.queryForList("""
                SELECT h.*,
                       CASE WHEN h.closed_at > h.event_identified_at
                            THEN TIMESTAMPDIFF(MINUTE, h.event_identified_at, h.closed_at) END AS mttr_minutes,
                       CASE WHEN h.event_identified_at >= h.event_start_at
                            THEN TIMESTAMPDIFF(MINUTE, h.event_start_at, h.event_identified_at) END AS mttd_minutes
                  FROM massiva_history h
                 WHERE 1 = 1""" + filtro + periodo.sql() + " ORDER BY h.opened_at DESC, h.id DESC LIMIT ?",
                valores.toArray()).stream().map(HistoricoLeituraRepository::massiva).toList();
    }

    private static Map<String, Object> massiva(Map<String, Object> l) {
        return Resposta.mapa(
                "id", l.get("id"),
                "protocol", l.get("protocol"),
                "assignmentId", l.get("assignment_id"),
                "accessPointCode", Valores.texto(l.get("access_point_code")),
                "title", Valores.texto(l.get("title")),
                "operatorEmail", Valores.texto(l.get("operator_email")),
                "affectedClients", Valores.inteiro(l.get("affected_clients")),
                "status", situacao(l.get("status")),
                "openedAt", Valores.isoBrasilia(l.get("opened_at")),
                "eventIdentifiedAt", Valores.isoBrasilia(l.get("event_identified_at")),
                "expectedCloseAt", Valores.isoBrasilia(l.get("expected_close_at")),
                "closedAt", Valores.isoBrasilia(l.get("closed_at")),
                "closeDescription", Valores.textoOuNulo(l.get("close_description")),
                "source", Valores.textoOuNulo(l.get("source")),
                "closedBy", Valores.textoOuNulo(l.get("closed_by")),
                "tipoIncidente", Valores.textoOuNulo(l.get("tipo_incidente")),
                "impacto", Valores.textoOuNulo(l.get("impacto")),
                "area", Valores.textoOuNulo(l.get("area")),
                "tecnologia", Valores.textoOuNulo(l.get("tecnologia")),
                "classificacao", Valores.textoOuNulo(l.get("classificacao")),
                "cnl", Valores.textoOuNulo(l.get("cnl")),
                "eventStartAt", Valores.isoBrasilia(l.get("event_start_at")),
                "infraProtocol", l.get("infra_protocol"),
                "infraAssignmentId", l.get("infra_assignment_id"),
                "identifiedBy", Valores.textoOuNulo(l.get("identified_by")),
                "classificationUpdatedBy", Valores.textoOuNulo(l.get("classification_updated_by")),
                "classificationUpdatedAt", Valores.isoBrasilia(l.get("classification_updated_at")),
                "affectedVerificationCheckedAt", Valores.isoBrasilia(l.get("affected_verification_checked_at")),
                "affectedVerificationTotal", l.get("affected_verification_total"),
                "affectedVerificationStillOffline", l.get("affected_verification_still_offline"),
                "affectedVerificationStillDegraded", l.get("affected_verification_still_degraded"),
                "affectedVerificationBy", Valores.textoOuNulo(l.get("affected_verification_by")),
                "mttdMinutes", l.get("mttd_minutes"),
                "mttrMinutes", l.get("mttr_minutes"),
                "updatedAt", Valores.isoBrasilia(l.get("updated_at")));
    }

    private static String situacao(Object status) {
        String texto = Valores.texto(status).toLowerCase(Locale.ROOT);
        return "encerrada".equals(texto) || "cancelada".equals(texto) ? texto : "aberta";
    }

    /** Medias mensais de tempo ate identificar (MTTD) e ate encerrar (MTTR), so de massivas encerradas. */
    public List<Map<String, Object>> tempoMedioPorMes(int meses) {
        return jdbc.query("""
                SELECT m.mes, COUNT(*) AS total, AVG(m.mttd) AS media_mttd, AVG(m.mttr) AS media_mttr,
                       COUNT(m.mttd) AS qtd_mttd, COUNT(m.mttr) AS qtd_mttr
                  FROM (SELECT DATE_FORMAT(h.opened_at, '%Y-%m') AS mes,
                               CASE WHEN h.event_identified_at >= h.event_start_at
                                    THEN TIMESTAMPDIFF(MINUTE, h.event_start_at, h.event_identified_at) END AS mttd,
                               CASE WHEN h.closed_at > h.event_identified_at
                                    THEN TIMESTAMPDIFF(MINUTE, h.event_identified_at, h.closed_at) END AS mttr
                          FROM massiva_history h
                         WHERE h.status = 'encerrada' AND h.opened_at >= ?) m
                 GROUP BY m.mes ORDER BY m.mes ASC""",
                (rs, i) -> Resposta.mapa("month", rs.getString("mes"), "total", rs.getLong("total"),
                        "avgMttdMinutes", Valores.numeroOuNulo(rs.getObject("media_mttd")),
                        "avgMttrMinutes", Valores.numeroOuNulo(rs.getObject("media_mttr")),
                        "mttrCount", rs.getLong("qtd_mttr"), "mttdCount", rs.getLong("qtd_mttd")),
                LocalDateTime.now(Valores.BRASILIA).minusMonths(meses));
    }

    public List<Map<String, Object>> verificacoesComProblema(int limite) {
        return jdbc.query("""
                SELECT protocol, assignment_id, access_point_code, title, affected_verification_checked_at,
                       affected_verification_total, affected_verification_still_offline,
                       affected_verification_still_degraded, affected_verification_by
                  FROM massiva_history
                 WHERE status = 'encerrada' AND affected_verification_checked_at IS NOT NULL
                   AND (affected_verification_still_offline > 0 OR affected_verification_still_degraded > 0)
                 ORDER BY affected_verification_checked_at DESC LIMIT ?""",
                (rs, i) -> Resposta.mapa("protocol", rs.getObject("protocol"),
                        "assignmentId", rs.getObject("assignment_id"),
                        "accessPointCode", Valores.texto(rs.getString("access_point_code")),
                        "title", Valores.texto(rs.getString("title")),
                        "checkedAt", Valores.isoBrasilia(rs.getTimestamp("affected_verification_checked_at")),
                        "total", rs.getLong("affected_verification_total"),
                        "stillOffline", rs.getLong("affected_verification_still_offline"),
                        "stillDegraded", rs.getLong("affected_verification_still_degraded"),
                        "verifiedBy", Valores.textoOuNulo(rs.getString("affected_verification_by"))),
                Math.clamp(limite, 1, 100));
    }

    public record Massiva(long id, String status) {
    }

    /** O assignment tem prioridade sobre o protocolo. */
    public Massiva localizar(Long protocolo, Long assignmentId) {
        Massiva porAssignment = localizarPor("assignment_id", assignmentId);
        return porAssignment != null ? porAssignment : localizarPor("protocol", protocolo);
    }

    private Massiva localizarPor(String coluna, Long valor) {
        if (valor == null) {
            return null;
        }
        return jdbc.query("SELECT id, status FROM massiva_history WHERE " + coluna + " = ? LIMIT 1",
                (rs, i) -> new Massiva(rs.getLong("id"), situacao(rs.getString("status"))), valor)
                .stream().findFirst().orElse(null);
    }

    public List<String> pppoesAfetados(long massivaId) {
        return jdbc.queryForList("""
                SELECT DISTINCT pppoe FROM massiva_affected_clients
                 WHERE massiva_history_id = ? AND pppoe IS NOT NULL""", String.class, massivaId);
    }

    public void gravarVerificacao(long massivaId, int total, long semSinal, long atenuados, String operador) {
        jdbc.update("""
                UPDATE massiva_history
                   SET affected_verification_checked_at = CURRENT_TIMESTAMP, affected_verification_total = ?,
                       affected_verification_still_offline = ?, affected_verification_still_degraded = ?,
                       affected_verification_by = ?
                 WHERE id = ?""", total, semSinal, atenuados, operador, massivaId);
    }

    public record Classificacao(String tipoIncidente, String impacto, String area, String tecnologia,
                                String classificacao, String cnl) {
    }

    /** Sobrescreve os seis campos (vazio apaga). Nao toca em nada do encerramento. */
    public int classificar(long massivaId, Classificacao c, String operador) {
        return jdbc.update("""
                UPDATE massiva_history
                   SET tipo_incidente = ?, impacto = ?, area = ?, tecnologia = ?, classificacao = ?, cnl = ?,
                       classification_updated_by = ?, classification_updated_at = CURRENT_TIMESTAMP,
                       updated_at = CURRENT_TIMESTAMP
                 WHERE id = ? AND status = 'encerrada'""", c.tipoIncidente(), c.impacto(), c.area(), c.tecnologia(),
                c.classificacao(), c.cnl(), operador, massivaId);
    }
}
