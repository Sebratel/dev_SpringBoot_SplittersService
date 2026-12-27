package br.com.sebratel.splitters.painel.onu;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.integracoes.GeoGridClient;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OnuServicesTest {

    private final ConsultaPostgres onu = mock(ConsultaPostgres.class);
    private final ConsultaPostgres erp = mock(ConsultaPostgres.class);
    private final GeoGridClient geoGrid = mock(GeoGridClient.class);
    private final BancoOnu banco = BancoOnu.com(onu);
    private final OnuService service = new OnuService(banco);
    private final ResumoRedeOnuService rede = new ResumoRedeOnuService(banco);
    private final ResumoSplitterOnuService porSplitter = new ResumoSplitterOnuService(erp, banco, geoGrid);

    @Test
    @DisplayName("Diagnostico converte numero em texto e o texto null")
    void diagnostico() {
        when(onu.listar(eq(SqlPainel.ler("onu-diagnostico")), any())).thenReturn(List.of(
                Map.of("pppoe_username", "ana", "rx_power", "-21.5", "olt_hostname", "null", "onu_model", "H1")));

        assertThat(service.diagnosticos(List.of("ana", " ana ", "")).get("ana")).containsEntry("rxPower", -21.5)
                .containsEntry("oltHostname", null).containsEntry("onuModel", "H1");
        assertThat(service.diagnosticos(List.of(" "))).isEmpty();
    }

    @Test
    @DisplayName("Mudancas recentes separam queda de volta e ignoram troca sem efeito")
    void mudancas() {
        when(onu.listar(SqlPainel.ler("onu-mudancas"))).thenReturn(List.of(
                Map.of("id", "1", "previous_status", "up", "new_status", "Power_fail"),
                Map.of("id", "2", "previous_status", "down", "new_status", "up"),
                Map.of("id", "3", "previous_status", "down", "new_status", "loss_signal")));

        assertThat(service.mudancasRecentes(false).valor()).containsEntry("drops", 1).containsEntry("recoveries", 1);
        assertThat(service.mudancasRecentes(false).emCache()).isTrue();
    }

    @Test
    @DisplayName("Resumo da rede soma as OLTs e sobrevive a falha de um complemento")
    @SuppressWarnings("unchecked")
    void resumoDaRede() {
        when(onu.listar(any())).thenReturn(List.of());
        when(onu.listar(SqlPainel.ler("onu-resumo-histograma")))
                .thenThrow(new QueryTimeoutException("lento"));
        when(onu.listar(SqlPainel.ler("onu-resumo-olt"))).thenReturn(List.of(
                Map.of("olt", "A", "online", "8", "degraded", "1", "offline", "1", "unknown", "5", "critical", "1"),
                Map.of("olt", "B", "online", "1", "degraded", "4", "offline", "0", "unknown", "0", "critical", "0"),
                Map.of("olt", "C", "unknown", "3")));
        when(onu.listar(SqlPainel.ler("onu-resumo-mapa"))).thenReturn(List.of(
                Map.of("latitude", "-30.1", "longitude", "-51.2", "rx_power", "-26", "calculated_status", "up"),
                Map.of("latitude", "-30.1", "longitude", "-51.2", "rx_power", "-29", "calculated_status", "up"),
                Map.of("latitude", "-30.1", "longitude", "-51.2", "rx_power", "0", "calculated_status", "up"),
                Map.of("latitude", "x", "longitude", "-51.2")));

        Map<String, Object> resumo = rede.resumo(false).valor();

        assertThat((Map<String, Object>) resumo.get("totals")).containsEntry("total", 23L)
                .containsEntry("noData", 8L).containsEntry("degraded", 5L);
        assertThat((List<Map<String, Object>>) resumo.get("oltBreakdown")).extracting("olt").containsExactly("B", "A");
        assertThat((List<Map<String, Object>>) resumo.get("problemMarkers")).extracting("kind")
                .containsExactly("critical", "offline");
        assertThat(resumo.get("heatPoints")).asList().hasSize(1);
        assertThat(resumo.get("histogram")).asList().hasSize(8);
    }

    @Test
    @DisplayName("Resumo por splitter usa o sinal projetado do GeoGrid quando ele responde")
    void resumoPorSplitter() throws IOException {
        when(erp.listar(SqlPainel.ler("onu-splitter-usuarios"))).thenReturn(List.of(
                Map.of("pppoe_username", "ana", "splitter_code", "S1", "splitter_title", "T1"),
                Map.of("pppoe_username", "bia", "splitter_code", "S1", "splitter_title", "T1")));
        when(onu.listar(SqlPainel.ler("onu-splitter-situacao"))).thenReturn(List.of(
                Map.of("pppoe_username", "ana", "bucket", "online", "rx_power", "-20"),
                Map.of("pppoe_username", "bia", "bucket", "offline", "rx_power", "0"),
                Map.of("pppoe_username", "sem", "bucket", "online")));
        when(erp.listar(SqlPainel.ler("onu-splitter-clientes"))).thenReturn(List.of(
                Map.of("client_name", "João  da Silva", "splitter_code", "S1")));
        when(geoGrid.configurado()).thenReturn(true);
        when(geoGrid.atendimentos(eq("JOAO DA SILVA"), eq(1), anyInt())).thenReturn(new ObjectMapper().readTree(
                "{\"registros\":[{\"nome\":\"JOAO DA SILVA\",\"atendimentos\":[{},"
                        + "{\"potencia\":{\"potenciaFinal\":-19.5}}]}]}"));

        assertThat(porSplitter.resumo(false).valor().get("S1")).containsEntry("total", 2L)
                .containsEntry("offline", 1L).containsEntry("avgRxPower", -20.0)
                .containsEntry("projectedRxPower", -19.5);

        when(geoGrid.atendimentos(any(), anyInt(), anyInt()))
                .thenThrow(new PainelException(Codigo.INTEGRACAO_INDISPONIVEL, "fora"));
        assertThat(porSplitter.resumo(true).valor().get("S1")).containsEntry("projectedRxPower", null);
    }

    @Test
    @DisplayName("Banco de ONU ausente ou fora do ar e 424, nunca 503")
    void indisponivel() {
        assertThat(catchThrowableOfType(PainelException.class,
                () -> new OnuService(BancoOnu.com(null)).porModelo(false)).getCodigo()).isEqualTo("NAO_CONFIGURADO");
        when(onu.listar(SqlPainel.ler("onu-modelos"))).thenThrow(new DataAccessResourceFailureException("fora"));
        assertThat(catchThrowableOfType(PainelException.class, () -> service.porModelo(false)).getStatus().value())
                .isEqualTo(424);
    }
}
