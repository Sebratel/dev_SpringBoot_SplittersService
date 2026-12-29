package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/** Servicos reais sobre H2 em modo MariaDB; ERP e banco de ONU simulados. */
class LeiturasMassivaTest {

    private static final long PROTOCOLO = 100;

    private final ConsultaPostgres erp = mock(ConsultaPostgres.class);
    private final ConsultaPostgres onu = mock(ConsultaPostgres.class);
    private JdbcTemplate jdbc;
    private EventosAbertosRepository eventos;
    private HistoricoLeituraService historico;
    private TravaSplitterService trava;
    private ClientesEmEventoService clientes;
    private SinalAfetadosService sinal;

    @BeforeEach
    void montar() {
        DriverManagerDataSource banco = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MariaDB;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("massiva-schema.sql")).execute(banco);
        jdbc = new JdbcTemplate(banco);
        // TIMESTAMP(data, hora) e so do MariaDB: a consulta de GMUD e simulada.
        eventos = spy(new EventosAbertosRepository(jdbc,
                new TransactionTemplate(new DataSourceTransactionManager(banco))));
        doReturn(List.of()).when(eventos).gmudsNaJanela(any());
        HistoricoLeituraRepository repository = new HistoricoLeituraRepository(jdbc);
        historico = new HistoricoLeituraService(repository, erp);
        trava = new TravaSplitterService(eventos);
        clientes = new ClientesEmEventoService(eventos);
        sinal = new SinalAfetadosService(repository, BancoOnu.com(onu), erp);
        massiva(PROTOCOLO, "aberta", "S1", "S2");
        massiva(200, "encerrada", "S2");
    }

    private void massiva(long protocolo, String status, String... splitters) {
        jdbc.update("""
                INSERT INTO massiva_history (id, protocol, assignment_id, title, status, affected_clients, opened_at,
                    event_start_at, event_identified_at, closed_at)
                VALUES (?, ?, ?, ?, ?, 10, '2026-12-20 03:00:00', '2026-12-20 02:30:00', '2026-12-20 02:40:00', ?)""",
                protocolo, protocolo, protocolo + 1, "M" + protocolo, status,
                "encerrada".equals(status) ? "2026-12-20 04:40:00" : null);
        for (String splitter : splitters) {
            jdbc.update("INSERT INTO massiva_history_splitters VALUES (?, ?, ?)", protocolo, splitter, "T" + splitter);
        }
    }

    private void afetado(long massiva, String pppoe) {
        jdbc.update("INSERT INTO massiva_affected_clients (massiva_history_id, pppoe) VALUES (?, ?)", massiva, pppoe);
    }

    private static JsonNode json(String texto) {
        try {
            return new ObjectMapper().readTree(texto.replace('\'', '"'));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static PainelException falha(Runnable acao) {
        return catchThrowableOfType(PainelException.class, acao::run);
    }

    @Test
    @DisplayName("Lista filtra por situacao e devolve horario de Brasilia e tempos medios")
    void lista() {
        List<Map<String, Object>> encerradas = historico.listar(Map.of("status", "encerrada"));

        assertThat(encerradas).singleElement().satisfies(m -> assertThat(m).containsEntry("protocol", 200L)
                .containsEntry("openedAt", "2026-12-20T03:00:00-03:00").containsEntry("status", "encerrada"));
        assertThat(encerradas.getFirst().get("mttrMinutes")).hasToString("120");
        assertThat(encerradas.getFirst().get("mttdMinutes")).hasToString("10");
        assertThat(historico.listar(Map.of("status", "outra"))).hasSize(2);
        assertThat(historico.listar(Map.of("startDate", "2026-12-21"))).isEmpty();
    }

    @Test
    @DisplayName("Totais do periodo contam cada massiva uma vez")
    void totais() {
        assertThat(historico.totaisDoPeriodo(json("{'scope':'all_linked'}")))
                .containsEntry("distinctMassivaCount", 2L).containsEntry("affectedClientsDistinctSum", 20L)
                .containsEntry("openMassivasCount", 1L);
        assertThat(historico.totaisDoPeriodo(json("{'scope':'by_codes','splitterCodes':['S1','S2']}")))
                .containsEntry("distinctMassivaCount", 2L);
        assertThat(historico.totaisDoPeriodo(json("{'scope':'by_codes','splitterCodes':[]}")))
                .containsEntry("distinctMassivaCount", 0L);
        assertThat(historico.splittersPorMassiva(json("{}"))).hasSize(2);
    }

    @Test
    @DisplayName("Recorrencia usa dia e turno de Brasilia")
    void recorrencia() {
        List<Map<String, Object>> grade = historico.recorrenciaPorTurno(json("{}"));

        assertThat(grade).hasSize(28);
        assertThat(grade.getFirst()).containsEntry("weekday", "Dom").containsEntry("shift", "Madrugada")
                .containsEntry("count", 2L);
    }

    @Test
    @DisplayName("Estatisticas e tendencias devolvem uma linha por splitter pedido, na ordem")
    void estatisticas() {
        LocalDateTime agora = LocalDateTime.now(Valores.BRASILIA);
        jdbc.update("INSERT INTO splitter_snapshots VALUES ('S1', ?, 50), ('S1', ?, 40)", agora, agora.minusDays(8));

        assertThat(historico.estatisticas("S2,X,S1")).extracting("splitterCode", "totalTickets", "openTickets")
                .containsExactly(tuple("S2", 2L, 1L),
                        tuple("X", 0L, 0L),
                        tuple("S1", 1L, 1L));
        assertThat(historico.tendencias("S1,X")).extracting("splitterCode").containsExactly("S1", "X");
        assertThat(historico.tendencias("S1").getFirst().get("delta7d")).isEqualTo(10.0);
        assertThat(historico.tendenciasEMassivas("S1", null, null)).containsKeys("trends", "massiva");
    }

    @Test
    @DisplayName("Filtro junta splitters informados, dos protocolos e dos pontos de acesso")
    void filtro() {
        when(erp.listar(SqlPainel.ler("splitters-por-ponto-de-acesso"), List.of("AP1")))
                .thenReturn(List.of(Map.of("splitterCode", "S9")));

        assertThat(historico.splittersDoFiltro(Map.of("protocols", "100;abc", "apCodes", "AP1",
                "ticketSplitterCodes", "S3"))).containsExactly("S1", "S2", "S3", "S9");
        assertThat(historico.splittersComMassivaAberta()).containsExactly("S1", "S2");
    }

    @Test
    @DisplayName("Classificacao so muda em massiva encerrada")
    void classificacao() {
        assertThat(historico.classificar(json("{'protocol':200,'area':'Rede'}"), "ana"))
                .containsEntry("updated", 1);
        assertThat(jdbc.queryForMap("SELECT area, classification_updated_by FROM massiva_history WHERE id = 200"))
                .containsEntry("area", "Rede").containsEntry("classification_updated_by", "ana");
        assertThat(falha(() -> historico.classificar(json("{'protocol':100}"), "ana")).getStatus().value())
                .isEqualTo(409);
        assertThat(falha(() -> historico.classificar(json("{'protocol':999}"), "ana")).getStatus().value())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("Dado splitter com massiva aberta, Quando o operador reserva com relato, Entao passa")
    void conflito() {
        JsonNode pedido = json("{'splitterCodes':['S1'],'override':true,'justification':'queda em outro cabo'}");

        PainelException recusa = falha(() -> trava.reservar(json("{'splitterCodes':['S1']}"), false, "ana"));
        assertThat(recusa.getStatus().value()).isEqualTo(409);
        assertThat(recusa.getCodigo()).isEqualTo("splitter_conflict");
        assertThat(recusa.getMessage()).isEqualTo("Já existe massiva aberta no mesmo splitter: 100 (M100).");
        assertThat(falha(() -> trava.reservar(json("{'splitterCodes':['S1'],'override':true,'justification':'x'}"),
                false, "ana"))).isNotNull();
        assertThat(trava.reservar(pedido, false, "ana")).containsEntry("overridden", true);
        assertThat(trava.verificar(json("{'splitterCodes':['S1']}"), true).get("conflicts")).asList().hasSize(1);
    }

    @Test
    @DisplayName("Reserva e tudo ou nada, e liberar ou vencer devolve o splitter")
    void reserva() {
        String token = (String) trava.reservar(json("{'splitterCodes':['L1']}"), false, "ana").get("token");

        assertThat(falha(() -> trava.reservar(json("{'splitterCodes':['L0','L1']}"), false, "bia")).getCodigo())
                .isEqualTo("splitter_locked");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM massiva_splitter_locks", Long.class)).isEqualTo(1);
        assertThat(trava.liberar(json("{'token':'" + token + "'}"))).containsEntry("released", 1);
        trava.reservar(json("{'splitterCodes':['L1']}"), false, "bia");
        jdbc.update("UPDATE massiva_splitter_locks SET expires_at = '2020-01-01 00:00:00'");
        assertThat(trava.reservar(json("{'splitterCodes':['L1']}"), false, "ana")).containsKey("token");
        assertThat(trava.reservar(json("{}"), false, "ana")).containsEntry("skipped", true);
    }

    @Test
    @DisplayName("GMUD em execucao no mesmo site bloqueia; se a consulta dela falha, a trava segue")
    void gmud() {
        JsonNode pedido = json("{'splitterCodes':['L1'],'splitterLabels':['SLE-C-1/2']}");
        doReturn(List.of(Map.of("protocol", 7L, "popSite", "SLECE", "tipo", "Cabo"),
                Map.of("protocol", 8L, "popSite", "POA", "tipo", ""))).when(eventos).gmudsNaJanela(any());
        assertThat(falha(() -> trava.reservar(pedido, false, "ana")).getMessage())
                .isEqualTo("Há GMUD em execução de rede de acesso no mesmo site: 7 (SLECE, Cabo).");
        JsonNode comRelato = json("{'splitterCodes':['L1'],'splitterLabels':['SLE-C-1/2'],'override':true,"
                + "'justification':'queda em outro cabo'}");
        assertThat(falha(() -> trava.reservar(comRelato, false, "ana")).getCodigo()).isEqualTo("splitter_conflict");

        doThrow(new DataAccessResourceFailureException("fora")).when(eventos).gmudsNaJanela(any());
        assertThat(trava.reservar(pedido, false, "ana")).containsEntry("overridden", false);
    }

    @Test
    @DisplayName("Cliente em massiva encerrada esta livre; em aberta ou em GMUD, ocupado")
    void emOutroEvento() {
        jdbc.update("""
                INSERT INTO assignment_clients VALUES (1, 'a', '2026-12-21 00:00:00', 'MASSIVA', '100'),
                    (1, 'a', NULL, 'MASSIVA', '100'), (2, 'b', NULL, 'MASSIVA', '200'), (3, 'c', NULL, 'GMUD', '50')""");

        Map<String, Object> resposta = clientes.emOutroEvento(json("{'contractIds':[1,2,3,3,-1,'x']}"));

        assertThat(resposta.get("contractIds")).asInstanceOf(
                InstanceOfAssertFactories.iterable(Long.class)).containsExactly(3L, 1L);
        assertThat(resposta.get("events").toString()).contains("origin=gmud, protocol=50", "origin=massiva",
                "openedAt=2026-12-20T06:00:00.000Z");
    }

    @Test
    @DisplayName("Registro de excluidos nao duplica quando repetido")
    void excluidos() {
        JsonNode pedido = json("{'protocol':100,'finishDate':'2026-12-21 10:00:00','clients':["
                + "{'contractId':1,'pppoe':'a','blockedByType':'gmud','blockedByProtocol':50},{'contractId':0}]}");
        clientes.registrarExcluidos(pedido);
        clientes.registrarExcluidos(pedido);

        assertThat(clientes.excluidos("100").get("items")).asList().hasSize(1);
        assertThat(clientes.excluidos("100").toString()).contains("finishDate=2026-12-21 10:00:00",
                "blockedByType=gmud", "contractId=1");
        assertThatThrownBy(() -> clientes.registrarExcluidos(json("{}"))).isInstanceOf(PainelException.class);
        assertThatThrownBy(() -> clientes.excluidos("x")).isInstanceOf(PainelException.class);
    }

    @Test
    @DisplayName("Conferencia dos afetados conta, grava quem conferiu e lista quem nao voltou")
    void afetados() {
        List.of("a", "b", "c").forEach(p -> afetado(200, p));
        when(onu.listar(eq(SqlPainel.ler("afetados-situacao")), any())).thenReturn(List.of(
                Map.of("bucket", "offline", "count", "1"), Map.of("bucket", "online", "count", "1")));
        when(onu.listar(eq(SqlPainel.ler("afetados-sinal")), any())).thenReturn(List.of(
                Map.of("pppoe", "a", "bucket", "offline", "rx_power", "-40"),
                Map.of("pppoe", "b", "bucket", "online")));
        when(erp.listar(eq(SqlPainel.ler("afetados-contato")), any())).thenReturn(List.of(
                Map.of("pppoe", "a", "name", "Ana", "phone", "51")));

        assertThat(sinal.verificar(json("{'protocol':200}"), "ana")).containsEntry("total", 3)
                .containsEntry("stillOffline", 1L);
        assertThat(historico.verificacoesComProblema(null)).singleElement()
                .satisfies(v -> assertThat(v).containsEntry("verifiedBy", "ana").containsEntry("stillOffline", 1L));
        Map<String, Object> lista = sinal.listar(json("{'protocol':200}"));
        assertThat(lista).containsEntry("recovered", 1).containsEntry("notRecoveredCount", 2);
        assertThat(lista.get("notRecovered").toString()).contains("name=Ana", "rxPower=-40.0", "bucket=unknown");
        assertThat(sinal.progresso(json("{'items':[{'protocol':200},{'protocol':999}]}")))
                .containsEntry(200L, Map.of("total", 3, "recovered", 1L))
                .containsEntry(999L, Map.of("total", 0, "recovered", 0L));
        assertThat(falha(() -> sinal.listar(json("{'protocol':100}"))).getStatus().value()).isEqualTo(404);
    }

    @Test
    @DisplayName("Sem banco de ONU a conferencia recusa em vez de gravar zero")
    void semOnu() {
        afetado(200, "a");
        SinalAfetadosService semBanco =
                new SinalAfetadosService(new HistoricoLeituraRepository(jdbc), BancoOnu.com(null), erp);

        assertThat(falha(() -> semBanco.verificar(json("{'protocol':200}"), "ana")).getStatus().value())
                .isEqualTo(424);
        assertThat(jdbc.queryForObject("SELECT affected_verification_total FROM massiva_history WHERE id = 200",
                Integer.class)).isNull();
    }
}
