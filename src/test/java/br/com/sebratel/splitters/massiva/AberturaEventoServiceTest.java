package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.InfraDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.PontoDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.RotaDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.SplitterDTO;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.massiva.service.AberturaEventoService;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.massiva.ClientesEmEventoService;
import br.com.sebratel.splitters.painel.massiva.ConexoesMassivaService;
import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository;
import br.com.sebratel.splitters.painel.massiva.TravaSplitterService;
import br.com.sebratel.splitters.painel.support.PainelException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Abertura inteira sobre um banco real: AP1 abre como 100/200 e AP2 como 101/201. */
class AberturaEventoServiceTest extends MassivaTestBase {

    private static final InfraDTO INFRA = new InfraDTO("cto_lo", "CTO LO", null, null, null);

    private final ConsultaPostgres erp2 = mock(ConsultaPostgres.class);
    private final List<Map<String, Object>> clientes = new ArrayList<>();
    private AberturaEventoService evento;

    @BeforeEach
    void preparar() {
        EventosAbertosRepository eventos = spy(new EventosAbertosRepository(jdbc, transacao));
        doReturn(List.of()).when(eventos).gmudsNaJanela(any());
        evento = new AberturaEventoService(abertura, atualizacao, finalizacao, new ConexoesMassivaService(erp2),
                new ClientesEmEventoService(eventos), new TravaSplitterService(eventos), new ObjectMapper());
        when(erp2.listarComRetentativa(any(), any())).thenAnswer(i -> List.copyOf(clientes));
        when(voalle.abrirMassiva(any(), any())).thenAnswer(i -> aberta(
                i.<JsonNode>getArgument(0).path("ap").asText().equals("AP1") ? 0 : 1));
        when(voalle.abrirInfra(any(), any())).thenReturn(aberta(400));
        when(voalle.registrarAfetados(any())).thenReturn(json("{\"success\":true,\"data\":{}}"));
        cliente("AP1", 2, "ana", 1);
        cliente("AP1", 3, "bia", 2);
        cliente("AP2", 2, "cid", 3);
    }

    private static JsonNode aberta(int n) {
        return json("{\"success\":true,\"data\":{\"response\":{\"protocol\":" + (100 + n) + ",\"assignmentId\":"
                + (200 + n) + "}}}");
    }

    private void cliente(String ap, int pon, String pppoe, Integer contrato) {
        Map<String, Object> linha = new HashMap<>(Map.of("ID CONEXAO[CLIENTE]", ap + pppoe, "SPLT.SECUNDARIO",
                "X-1-" + pon + "/1", "CÓDIGO[SPLT.SECUNDARIO]", "S" + ap, "USUÁRIO[CLIENTE]", pppoe, "CORPORATIVO", "",
                "PONTO DE ACESSO CODE", ap, "PORTA SPLITTER[SPLT.SECUNDARIO]", "1"));
        linha.put("CONTRATO ID[CLIENTE]", contrato);
        clientes.add(linha);
    }

    private static PontoDTO ponto(String ap) {
        return new PontoDTO(ap, "Queda " + ap, json("{\"ap\":\"" + ap + "\",\"personId\":9,\"assignment\":"
                + "{\"description\":\"a\\n👥 Clientes afetados: 50\\nb\",\"finalDate\":\"2026-01-02T13:00:00.000Z\"}}"));
    }

    private static RotaDTO rota(String ap, int pon) {
        return new RotaDTO(ap, "OLT " + ap, 1, pon, List.of(), List.of(new SplitterDTO("S" + ap, "T" + ap)));
    }

    private static AbrirEventoInputDTO pedido(boolean sistema, boolean incluir, InfraDTO infra) {
        return new AbrirEventoInputDTO(List.of(ponto("AP1"), ponto("AP2")),
                sistema ? List.of() : List.of(rota("AP1", 2), rota("AP1", 3), rota("AP2", 2)), "ana.b@x.com", "Ana",
                "a\n 👥 Clientes afetados: 50", "2026-01-02T10:00", null, null, "NOC", true, sistema, incluir, null,
                infra);
    }

    private AbrirEventoOutputDTO abrir() {
        return evento.abrir(pedido(false, false, null), "k", "Ana", false);
    }

    private void emOutroEvento(long protocolo, int contrato) {
        inserir(protocolo, protocolo + 1000, null);
        jdbc.update("INSERT INTO assignment_clients (contract_id, origin, protocol_id) VALUES (?, 'MASSIVA', ?)",
                contrato, String.valueOf(protocolo));
    }

    private JsonNode afetadosDe(long assignmentId) {
        ArgumentCaptor<JsonNode> corpo = ArgumentCaptor.forClass(JsonNode.class);
        verify(voalle, times(2)).registrarAfetados(corpo.capture());
        return corpo.getAllValues().stream().filter(c -> c.path("assignmentId").asLong() == assignmentId)
                .findFirst().orElseThrow();
    }

    @Test
    @DisplayName("Abre cada ponto com os clientes dele e deixa historico completo e reserva liberada")
    void aberturaCompleta() {
        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.results()).extracting("accessPointCode", "protocol", "assignmentId")
                .containsExactly(tuple("AP1", 100L, 200L), tuple("AP2", 101L, 201L));
        assertThat(resposta.failures()).isEmpty();
        assertThat(resposta.afetadosPostedCount()).isEqualTo(3);
        assertThat(resposta.followUpWarning()).isNull();
        verify(voalle).abrirMassiva(argThat(c -> c.path("assignment").path("description").asText()
                .equals("a\n👥 Clientes afetados: 2\nb")), eq("k:AP1"));

        JsonNode corpo = afetadosDe(200);
        assertThat(corpo.path("usuarioAfetadoEntities").findValuesAsText("pppoe")).containsExactly("ana", "bia");
        assertThat(corpo.has("includeConflicting")).isFalse();
        JsonNode linha = corpo.path("usuarioAfetadoEntities").get(0);
        assertThat(linha.path("finishDate").asText()).isEqualTo("2026-01-02T10:00:00");
        assertThat(linha.path("createdBy").asText()).isEqualTo("ana.b");
        assertThat(linha.path("reason").asText()).isEqualTo("a 👥 Clientes afetados: 50");
        assertThat(linha.path("contractId").asLong()).isEqualTo(1);

        assertThat(jdbc.queryForList("SELECT CONCAT(protocol, ':', affected_clients, ':', history_complete, ':', title)"
                + " FROM massiva_history ORDER BY protocol", String.class))
                .containsExactly("100:2:1:Queda AP1", "101:1:1:Queda AP2");
        assertThat(contar("massiva_history_splitters")).isEqualTo(4);
        assertThat(contar("massiva_affected_clients")).isEqualTo(3);
        assertThat(contar("massiva_splitter_locks")).isZero();
    }

    @Test
    @DisplayName("Um ponto falhou: o outro fica completo e os splitters do que falhou continuam livres")
    void falhaParcial() {
        doThrow(recusa()).when(voalle)
                .abrirMassiva(argThat(c -> c != null && c.path("ap").asText().equals("AP2")), any());

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.results()).extracting("protocol").containsExactly(100L);
        assertThat(resposta.failures()).singleElement().extracting("accessPointCode").isEqualTo("AP2");
        assertThat(resposta.followUpWarning()).contains("selecione só os que falharam");
        assertThat(contar("massiva_affected_clients")).isEqualTo(2);
        assertThat(jdbc.queryForMap("SELECT history_complete FROM massiva_history").get("history_complete").toString())
                .isIn("1", "true");
        assertThat(jdbc.queryForList("SELECT splitter_code FROM massiva_history_splitters", String.class))
                .containsExactly("SAP1");
        assertThat(contar("massiva_splitter_locks")).isZero();
    }

    @Test
    @DisplayName("Nenhum ponto abriu: nada fica gravado")
    void nenhumAbriu() {
        doThrow(recusa()).when(voalle).abrirMassiva(any(), any());

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.results()).isEmpty();
        assertThat(resposta.failures()).hasSize(2);
        assertThat(contar("massiva_history") + contar("massiva_splitter_locks")).isZero();
        verify(voalle, never()).registrarAfetados(any());
    }

    @Test
    @DisplayName("Sem a lista de clientes nada e aberto e a reserva e liberada")
    void erpFora() {
        when(erp2.listarComRetentativa(any(), any())).thenThrow(new DataAccessResourceFailureException("fora"));

        assertThat(catchThrowableOfType(MassivaOperacaoException.class, this::abrir).getCodigo())
                .isEqualTo(Codigo.CLIENTES_INDISPONIVEIS);
        verifyNoInteractions(voalle);
        assertThat(contar("massiva_splitter_locks")).isZero();
    }

    @Test
    @DisplayName("Splitter com massiva aberta barra antes da Voalle; administrador libera com justificativa")
    void conflitoDeSplitter() {
        inserir(50, 51, null);
        jdbc.update("INSERT INTO massiva_history_splitters (massiva_history_id, splitter_code, splitter_label)"
                + " SELECT id, 'SAP1', 'x' FROM massiva_history");

        assertThat(catchThrowableOfType(PainelException.class, this::abrir).getCodigo()).isEqualTo("splitter_conflict");
        verifyNoInteractions(voalle);

        AbrirEventoInputDTO p = pedido(false, false, null);
        AbrirEventoInputDTO liberado = new AbrirEventoInputDTO(p.accessPoints(), p.routes(), p.operatorEmail(),
                p.operatorName(), p.description(), p.finalDate(), null, null, null, true, false, false,
                "queda diferente da outra", null);
        assertThat(evento.abrir(liberado, "k", "Ana", true).results()).hasSize(2);
    }

    @Test
    @DisplayName("Quem ja esta em outro evento fica de fora e entra na fila de reinclusao")
    void clienteEmOutroEvento() {
        emOutroEvento(50, 1);
        when(voalle.registrarAfetados(argThat(c -> c != null && c.path("assignmentId").asLong() == 201)))
                .thenReturn(json("{\"data\":{\"skippedContractIds\":[3]}}"));

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(afetadosDe(200).findValuesAsText("pppoe")).containsExactly("bia");
        assertThat(resposta.afetadosPostedCount()).isEqualTo(1);
        assertThat(resposta.excludedClientsCount()).isEqualTo(1);
        assertThat(resposta.excludedClientsEventProtocols()).containsExactly(50L);
        assertThat(jdbc.queryForList("SELECT CONCAT(event_protocol, ':', contract_id, ':',"
                + " COALESCE(blocked_by_protocol, 0)) FROM event_suppressed_clients ORDER BY id", String.class))
                .containsExactly("100:1:50", "101:3:0");
    }

    @Test
    @DisplayName("Operador escolheu incluir quem ja esta em outro evento")
    void incluirConflitantes() {
        emOutroEvento(50, 1);

        evento.abrir(pedido(false, true, null), "k", "Ana", false);

        assertThat(afetadosDe(200).path("includeConflicting").asBoolean()).isTrue();
        assertThat(afetadosDe(200).findValuesAsText("pppoe")).containsExactly("ana", "bia");
        assertThat(contar("event_suppressed_clients")).isZero();
    }

    @Test
    @DisplayName("Todos em outro evento: abre sem clientes proprios e nao encerra")
    void todosEmOutroEvento() {
        emOutroEvento(50, 1);
        emOutroEvento(51, 2);
        emOutroEvento(52, 3);

        AbrirEventoOutputDTO resposta = evento.abrir(pedido(false, false, INFRA), "k", "Ana", false);

        assertThat(resposta.followUpWarning()).contains("Todos os 3 clientes", "50, 51, 52", "CTO LO");
        assertThat(resposta.autoClosedWithoutClients()).isNull();
        assertThat(status(100)).isEqualTo("aberta");
        assertThat(contar("event_suppressed_clients")).isEqualTo(3);
        verify(voalle, never()).abrirInfra(any(), any());
        verify(voalle, never()).finalizar(anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("Sem clientes: encerra todos os protocolos, nao so o primeiro")
    void semClientes() {
        clientes.clear();
        cliente("AP1", 2, "sem-contrato", null);

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.autoClosedWithoutClients()).isTrue();
        verify(voalle).finalizar(eq(200L), eq(ENCERRADO), anyString());
        verify(voalle).finalizar(eq(201L), eq(ENCERRADO), anyString());
        assertThat(status(100)).isEqualTo("encerrada");
        assertThat(status(101)).isEqualTo("encerrada");
    }

    @Test
    @DisplayName("Encerramento automatico recusado: continua aberta nos dois lados, com aviso")
    void encerramentoFalha() {
        clientes.clear();
        doThrow(recusa()).when(voalle).finalizar(eq(201L), anyInt(), anyString());

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.autoClosedWithoutClients()).isNull();
        assertThat(resposta.followUpWarning()).contains("AP2", "encerramento automático");
        assertThat(status(100)).isEqualTo("encerrada");
        assertThat(status(101)).isEqualTo("aberta");
    }

    @Test
    @DisplayName("Evento de sistema fica aberto sem clientes e sem consultar o ERP")
    void sistema() {
        AbrirEventoOutputDTO resposta = evento.abrir(pedido(true, false, null), "k", "Ana", false);

        assertThat(resposta.followUpWarning()).isNull();
        assertThat(resposta.autoClosedWithoutClients()).isNull();
        assertThat(status(100)).isEqualTo("aberta");
        verifyNoInteractions(erp2);
        verify(voalle, never()).registrarAfetados(any());
    }

    @Test
    @DisplayName("Afetados falharam num ponto: vira aviso e o outro ponto segue")
    void afetadosFalham() {
        when(voalle.registrarAfetados(argThat(c -> c != null && c.path("assignmentId").asLong() == 200)))
                .thenThrow(recusa());

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.followUpWarning()).contains("AP1", "dados invalidos");
        assertThat(resposta.afetadosPostedCount()).isEqualTo(1);
        assertThat(contar("massiva_affected_clients")).isEqualTo(1);
    }

    @Test
    @DisplayName("Infra leva a contagem de cada PON e fica ligada as massivas")
    void infra() {
        AbrirEventoOutputDTO resposta = evento.abrir(pedido(false, false, INFRA), "k", "Ana", false);

        assertThat(resposta.infraProtocol()).isEqualTo(500);
        ArgumentCaptor<JsonNode> corpo = ArgumentCaptor.forClass(JsonNode.class);
        verify(voalle).abrirInfra(corpo.capture(), eq("k:infra"));
        assertThat(corpo.getValue().path("personId").asInt()).isEqualTo(9);
        assertThat(corpo.getValue().path("assignment").path("title").asText()).isEqualTo("Infra - CTO LO");
        assertThat(corpo.getValue().path("assignment").path("finalDate").asText()).startsWith("2026-01-02T13");
        assertThat(corpo.getValue().path("assignment").path("description").asText())
                .contains("nº 100", "OLT AP1 / Placa 1 / Porta 3 · 👥 1", "3 CTO(s) · 3 clientes");
        assertThat(jdbc.queryForList("SELECT infra_protocol FROM massiva_history", Long.class)).containsOnly(500L);
    }

    @Test
    @DisplayName("Infra recusada ou sem site: a massiva continua aberta, com aviso")
    void infraFalha() {
        when(voalle.abrirInfra(any(), any())).thenThrow(recusa());

        assertThat(evento.abrir(pedido(false, false, INFRA), "k", "Ana", false).followUpWarning())
                .contains("CTO LO", "dados invalidos");
        assertThat(status(100)).isEqualTo("aberta");

        jdbc.update("DELETE FROM massiva_history_splitters");
        jdbc.update("DELETE FROM massiva_history");
        assertThat(evento.abrir(pedido(false, false, new InfraDTO("backbone", "Backbone", " ", null, null)), "k2",
                "Ana", false).followUpWarning()).contains("selecione o Site");
    }

    @Test
    @DisplayName("Historico final falhou: a massiva fica aberta e a resposta avisa")
    void historicoFalha() {
        doThrow(new DataAccessResourceFailureException("fora")).when(repository)
                .salvarAbertura(argThat(h -> h != null && h.completa()), any());

        AbrirEventoOutputDTO resposta = abrir();

        assertThat(resposta.results()).hasSize(2);
        assertThat(resposta.followUpWarning()).contains("histórico local");
        verify(voalle, never()).finalizar(anyLong(), anyInt(), anyString());
    }
}
