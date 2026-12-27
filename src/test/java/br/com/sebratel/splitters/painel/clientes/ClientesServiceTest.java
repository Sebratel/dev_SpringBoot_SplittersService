package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Abertas;
import br.com.sebratel.splitters.painel.support.PainelException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.BadSqlGrammarException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClientesServiceTest {

    private static final String CAPTURA = "dashboard_kpi_daily";

    private final ConsultaPostgres erp = mock(ConsultaPostgres.class);
    private final HistoricoLeituraRepository historico = mock(HistoricoLeituraRepository.class);
    private final ClientesService clientes = new ClientesService(erp, historico);
    private final CancelamentosService cancelamentos = new CancelamentosService(erp, historico);

    @BeforeEach
    void numeros() {
        when(historico.abertas()).thenReturn(new Abertas(3, 40));
        when(erp.listar(SqlPainel.ler("estatisticas-rede"))).thenReturn(List.of(Map.of("occupied_ports", 1100,
                "catalog_equipment", 50, "olt_count", "4", "total_port_capacity", "2000")));
    }

    @Test
    @DisplayName("Numeros da rede trazem a variacao contra a ultima captura")
    @SuppressWarnings("unchecked")
    void variacao() {
        when(erp.listar(contains(CAPTURA))).thenReturn(List.of(Map.of("occupied_ports", 1000,
                "catalog_equipment", 50, "olt_count", 0, "massiva_open_count", 6, "massiva_affected_open_sum", 30)));

        Map<String, Object> resposta = clientes.numerosDaRede();

        assertThat((Map<String, Object>) resposta.get("trends")).containsEntry("occupied_ports_pct", 10.0)
                .containsEntry("active_splitters_pct", 0.0).containsEntry("olt_count_pct", 100.0)
                .containsEntry("massiva_open_pct", -50.0).containsEntry("massiva_affected_open_pct", 33.3);
        assertThat((Map<String, Object>) resposta.get("data")).containsEntry("total_port_capacity", 2000L)
                .containsEntry("online_clients", 1100);
    }

    @Test
    @DisplayName("Sem a tabela de capturas a tela recebe os numeros sem variacao")
    void semTabela() {
        when(erp.listar(contains(CAPTURA)))
                .thenThrow(new BadSqlGrammarException("x", "y", new SQLException("nao existe", "42P01")));

        assertThat(clientes.numerosDaRede()).containsEntry("trends", null).containsEntry("success", true);
    }

    @Test
    @DisplayName("Cliente: id invalido e 400, inexistente e 404")
    void cliente() {
        assertThatThrownBy(() -> clientes.porConexao("abc")).isInstanceOf(PainelException.class)
                .extracting("status.value").isEqualTo(400);
        when(erp.listar(any(), eq(9))).thenReturn(List.of());
        assertThatThrownBy(() -> clientes.porConexao("9")).isInstanceOf(PainelException.class)
                .extracting("status.value").isEqualTo(404);
    }

    @Test
    @DisplayName("Sem o historico de massivas o impacto vem vazio e sinalizado")
    void impactoSemHistorico() {
        when(historico.eventosPorSplitter(any(Instant.class)))
                .thenThrow(new DataAccessResourceFailureException("fora"));

        assertThat(cancelamentos.aposMassivas(Map.of("start", "2026-01-10"), false).toString())
                .contains("start=2026-01-10", "massivaAvailable=false", "ranking=[]");
    }

    @Test
    @DisplayName("Resumo repetido sai do cache; data invalida e recusada")
    void cache() {
        assertThat(cancelamentos.resumo("2026-01-10", false)).containsEntry("cached", false);
        assertThat(cancelamentos.resumo("2026-01-10", false)).containsEntry("cached", true);
        assertThat(cancelamentos.resumo("2026-01-10", true)).containsEntry("cached", false);
        verify(erp, times(2)).listarComRetentativa(any(), any());
        assertThatThrownBy(() -> cancelamentos.resumo("ontem", false)).isInstanceOf(PainelException.class);
        assertThatThrownBy(() -> cancelamentos.doSplitter(Map.of(), false)).isInstanceOf(PainelException.class);
    }

    @Test
    @DisplayName("Base ativa separa condominio de unidade")
    @SuppressWarnings("unchecked")
    void baseAtiva() {
        when(erp.listarComRetentativa(SqlPainel.ler("cancelamentos-base-ativa"))).thenReturn(List.of(
                Map.of("tipo_local", "CONDOMÍNIO", "nome_condominio", "Lago", "active_clients", "7"),
                Map.of("tipo_local", "UNIDADE", "active_clients", "5")));

        assertThat(cancelamentos.baseAtiva(false).valor()).containsEntry("total", 12L)
                .containsEntry("byCondominio", Map.of("Lago", 7L));
    }
}
