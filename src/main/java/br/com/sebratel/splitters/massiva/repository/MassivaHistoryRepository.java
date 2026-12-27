package br.com.sebratel.splitters.massiva.repository;

import br.com.sebratel.splitters.massiva.dto.AfetadosInputDTO.ClienteDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.ResultadoDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.SplitterDTO;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.service.HorarioBrasilia;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** {@code massiva_history} e tabelas ligadas, no MariaDB do Splitters. As transacoes sao de quem chama. */
@Repository
public class MassivaHistoryRepository {

    private static final int MAX_ERRO = 500;

    private final JdbcTemplate jdbc;

    public MassivaHistoryRepository(@Qualifier("massivaJdbcTemplate") JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record MassivaLigada(Long protocol, Long assignmentId) {
    }

    public record InfraLigada(Long protocol, Long assignmentId) {
    }

    public void verificarConexao() {
        jdbc.queryForObject("SELECT 1", Integer.class);
    }

    /** Trava a linha ate o fim da transacao. O assignment tem prioridade sobre o protocolo. */
    public Optional<Long> travar(Long protocol, Long assignmentId) {
        Optional<Long> porAssignment = travarPor("assignment_id", assignmentId);
        return porAssignment.isPresent() ? porAssignment : travarPor("protocol", protocol);
    }

    private Optional<Long> travarPor(String coluna, Long valor) {
        if (valor == null) {
            return Optional.empty();
        }
        return jdbc.queryForList("SELECT id FROM massiva_history WHERE " + coluna + " = ? FOR UPDATE",
                Long.class, valor).stream().findFirst();
    }

    /** Cria ou completa a linha do protocolo. Massiva ja encerrada ou cancelada nunca volta a "aberta". */
    public void salvarAbertura(HistoricoAberturaDTO h, ResultadoDTO resultado) {
        Optional<Long> existente = travar(resultado.protocol(), resultado.assignmentId());
        if (existente.isPresent()) {
            atualizarAbertura(existente.get(), h, resultado);
            vincularSplitters(existente.get(), h.splitters());
            return;
        }
        inserirAbertura(h, resultado);
        Long id = travar(resultado.protocol(), resultado.assignmentId())
                .orElseThrow(() -> new IllegalStateException("massiva_history nao encontrada apos o INSERT"));
        vincularSplitters(id, h.splitters());
    }

    private void inserirAbertura(HistoricoAberturaDTO h, ResultadoDTO r) {
        jdbc.update("""
                        INSERT INTO massiva_history (
                            protocol, assignment_id, access_point_code, title, operator_email, affected_clients,
                            status, opened_at, event_identified_at, expected_close_at, closed_at,
                            auto_closed_without_clients, close_description, source, event_start_at,
                            infra_protocol, infra_assignment_id, identified_by, history_complete)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'nexaview-local', ?, ?, ?, ?, ?)
                        """,
                r.protocol(), r.assignmentId(), texto(r.accessPointCode()), titulo(h, r), texto(h.operatorEmail()),
                afetados(h, r), statusAbertura(h), abertura(h), HorarioBrasilia.ler(h.eventIdentifiedAt()),
                HorarioBrasilia.ler(h.expectedCloseAt()), fechamento(h), h.autoEncerrada(), motivoAutoEncerrada(h),
                HorarioBrasilia.ler(h.eventStartAt()), h.infraProtocol(), h.infraAssignmentId(),
                textoOuNulo(h.identifiedBy()), h.completa());
    }

    /** As expressoes que leem {@code status} vem antes dele: o MariaDB aplica o SET da esquerda para a direita. */
    private void atualizarAbertura(Long id, HistoricoAberturaDTO h, ResultadoDTO r) {
        jdbc.update("""
                        UPDATE massiva_history SET
                            protocol = COALESCE(?, protocol),
                            assignment_id = COALESCE(?, assignment_id),
                            access_point_code = COALESCE(NULLIF(?, ''), access_point_code),
                            title = COALESCE(NULLIF(?, ''), title),
                            operator_email = COALESCE(NULLIF(?, ''), operator_email),
                            affected_clients = GREATEST(affected_clients, ?),
                            opened_at = COALESCE(opened_at, ?),
                            event_identified_at = COALESCE(?, event_identified_at),
                            expected_close_at = COALESCE(?, expected_close_at),
                            closed_at = CASE WHEN status = 'aberta' THEN ? ELSE closed_at END,
                            close_description = COALESCE(?, close_description),
                            auto_closed_without_clients = GREATEST(auto_closed_without_clients, ?),
                            event_start_at = COALESCE(?, event_start_at),
                            infra_protocol = COALESCE(?, infra_protocol),
                            infra_assignment_id = COALESCE(?, infra_assignment_id),
                            identified_by = COALESCE(?, identified_by),
                            history_complete = GREATEST(history_complete, ?),
                            status = CASE WHEN status = 'aberta' THEN ? ELSE status END
                        WHERE id = ?
                        """,
                r.protocol(), r.assignmentId(), texto(r.accessPointCode()), titulo(h, r), texto(h.operatorEmail()),
                afetados(h, r), abertura(h), HorarioBrasilia.ler(h.eventIdentifiedAt()),
                HorarioBrasilia.ler(h.expectedCloseAt()), fechamento(h), motivoAutoEncerrada(h),
                h.autoEncerrada() ? 1 : 0, HorarioBrasilia.ler(h.eventStartAt()), h.infraProtocol(),
                h.infraAssignmentId(), textoOuNulo(h.identifiedBy()), h.completa() ? 1 : 0, statusAbertura(h), id);
    }

    private void vincularSplitters(Long id, List<SplitterDTO> splitters) {
        for (SplitterDTO splitter : splitters) {
            String codigo = texto(splitter.code());
            if (!codigo.isEmpty()) {
                String rotulo = texto(splitter.label());
                jdbc.update("""
                        INSERT INTO massiva_history_splitters (massiva_history_id, splitter_code, splitter_label)
                        VALUES (?, ?, ?)
                        ON DUPLICATE KEY UPDATE splitter_label = VALUES(splitter_label)
                        """, id, codigo, rotulo.isEmpty() ? codigo : rotulo);
            }
        }
    }

    public void finalizar(Long id, FinalizarMassivaInputDTO f) {
        jdbc.update("""
                        UPDATE massiva_history SET
                            status = ?,
                            closed_at = ?,
                            close_description = ?,
                            closed_by = COALESCE(?, closed_by),
                            tipo_incidente = COALESCE(?, tipo_incidente),
                            impacto = COALESCE(?, impacto),
                            area = COALESCE(?, area),
                            tecnologia = COALESCE(?, tecnologia),
                            classificacao = COALESCE(?, classificacao),
                            cnl = COALESCE(?, cnl)
                        WHERE id = ?
                        """,
                f.mode().statusLocal(), HorarioBrasilia.agora(), f.description(), textoOuNulo(f.closedBy()),
                textoOuNulo(f.tipoIncidente()), textoOuNulo(f.impacto()), textoOuNulo(f.area()),
                textoOuNulo(f.tecnologia()), textoOuNulo(f.classificacao()), textoOuNulo(f.cnl()), id);
    }

    public int vincularInfra(List<Long> protocolos, Long infraProtocol, Long infraAssignmentId) {
        List<Object> parametros = new ArrayList<>(List.of(infraProtocol, infraAssignmentId));
        parametros.addAll(protocolos);
        return jdbc.update("UPDATE massiva_history SET infra_protocol = ?, infra_assignment_id = ? WHERE protocol IN ("
                + String.join(", ", Collections.nCopies(protocolos.size(), "?")) + ")", parametros.toArray());
    }

    public int atualizarPrevisao(Long id, LocalDateTime previsao) {
        return jdbc.update("UPDATE massiva_history SET expected_close_at = ? WHERE id = ?", previsao, id);
    }

    /** Repetir a chamada nao duplica: so entram os PPPoE que a massiva ainda nao tem. */
    public void salvarAfetados(Long id, List<ClienteDTO> clientes) {
        Set<String> vistos = new HashSet<>(jdbc.queryForList(
                "SELECT pppoe FROM massiva_affected_clients WHERE massiva_history_id = ?", String.class, id));
        List<Object[]> linhas = new ArrayList<>();
        for (ClienteDTO cliente : clientes) {
            String pppoe = texto(cliente.pppoe());
            if (!pppoe.isEmpty() && vistos.add(pppoe)) {
                linhas.add(new Object[]{id, pppoe, cliente.contractId()});
            }
        }
        jdbc.batchUpdate("INSERT INTO massiva_affected_clients (massiva_history_id, pppoe, contract_id) VALUES (?, ?, ?)",
                linhas);
    }

    public Optional<InfraLigada> buscarInfra(Long protocol) {
        return jdbc.query("""
                        SELECT infra_protocol, infra_assignment_id FROM massiva_history
                         WHERE protocol = ? AND infra_assignment_id > 0
                        """,
                (rs, n) -> new InfraLigada(rs.getObject(1, Long.class), rs.getObject(2, Long.class)), protocol)
                .stream().findFirst();
    }

    public List<MassivaLigada> buscarAbertasDaInfra(Long infraAssignmentId) {
        return jdbc.query("""
                        SELECT protocol, assignment_id FROM massiva_history
                         WHERE infra_assignment_id = ? AND status = 'aberta' AND protocol IS NOT NULL
                         ORDER BY protocol
                        """,
                (rs, n) -> new MassivaLigada(rs.getObject(1, Long.class), rs.getObject(2, Long.class)),
                infraAssignmentId);
    }

    /** Fila que o backend do Splitters ja reprocessa ({@code massiva_cascade_pending}). */
    public void registrarPendencia(String tipo, Long origem, Long alvo, Long alvoAssignment, String descricao,
                                   ModoFinalizacao modo, String erro) {
        String motivo = texto(erro);
        jdbc.update("""
                        INSERT INTO massiva_cascade_pending
                            (kind, origin_protocol, target_protocol, target_assignment_id, description, mode, last_error)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            origin_protocol = VALUES(origin_protocol),
                            mode = VALUES(mode),
                            attempts = CASE WHEN status = 'resolvida' THEN 1 ELSE attempts + 1 END,
                            status = 'pendente',
                            last_error = VALUES(last_error),
                            description = VALUES(description)
                        """,
                tipo, origem, alvo, alvoAssignment, descricao, modo.valor(),
                motivo.substring(0, Math.min(MAX_ERRO, motivo.length())));
    }

    /** Linha do tempo das GMUDs vinculadas; a GMUD em si nao muda. */
    public void registrarEventoNasGmuds(Long massivaProtocol, ModoFinalizacao modo, String autor) {
        String payload = "{\"massivaProtocol\":" + massivaProtocol + ",\"mode\":\"" + modo.valor() + "\"}";
        jdbc.update("""
                INSERT INTO gmud_events (voalle_protocol, event_type, actor, payload)
                SELECT gmud_protocol, 'massiva_finalizada', ?, ? FROM gmud_massiva_links WHERE massiva_protocol = ?
                """, textoOuNulo(autor), payload, massivaProtocol);
    }

    private static String statusAbertura(HistoricoAberturaDTO h) {
        return h.autoEncerrada() ? ModoFinalizacao.ENCERRAR.statusLocal() : "aberta";
    }

    private static LocalDateTime abertura(HistoricoAberturaDTO h) {
        LocalDateTime informada = HorarioBrasilia.ler(h.openedAt());
        return informada != null ? informada : HorarioBrasilia.agora();
    }

    private static LocalDateTime fechamento(HistoricoAberturaDTO h) {
        if (!h.autoEncerrada()) {
            return null;
        }
        LocalDateTime informado = HorarioBrasilia.ler(h.closedAt());
        return informado != null ? informado : HorarioBrasilia.agora();
    }

    private static String motivoAutoEncerrada(HistoricoAberturaDTO h) {
        if (!h.autoEncerrada()) {
            return null;
        }
        String motivo = texto(h.closeDescription());
        return motivo.isEmpty() ? "Encerrada automaticamente sem clientes mapeáveis." : motivo;
    }

    private static String titulo(HistoricoAberturaDTO h, ResultadoDTO r) {
        String proprio = texto(r.title());
        return proprio.isEmpty() ? texto(h.title()) : proprio;
    }

    private static int afetados(HistoricoAberturaDTO h, ResultadoDTO r) {
        Integer quantidade = r.affectedClients() != null ? r.affectedClients() : h.affectedClients();
        return quantidade == null ? 0 : Math.max(0, quantidade);
    }

    private static String texto(String valor) {
        return valor == null ? "" : valor.trim();
    }

    private static String textoOuNulo(String valor) {
        String limpo = texto(valor);
        return limpo.isEmpty() ? null : limpo;
    }
}
