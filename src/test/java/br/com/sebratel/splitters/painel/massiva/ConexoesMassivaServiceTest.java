package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.support.PainelException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConexoesMassivaServiceTest {

    private final ConsultaPostgres erp = mock(ConsultaPostgres.class);
    private final ConexoesMassivaService service = new ConexoesMassivaService(erp);

    @BeforeEach
    void linhas() {
        when(erp.listarComRetentativa(any(), any())).thenReturn(List.of(
                linha("1", "X-1-2/1", "C1", "ana", "S"), linha("1", "X-1-2/1", "C1", "ana", "S"),
                linha("2", "X-1-2/9", "C2", "Bia", ""), linha("3", "X-1-3/1", "C3", "cid", "")));
    }

    private static Map<String, Object> linha(String conexao, String titulo, String codigo, String usuario,
                                             String corporativo) {
        return new HashMap<>(Map.of("ID CONEXAO[CLIENTE]", conexao, "SPLT.SECUNDARIO", titulo,
                "CÓDIGO[SPLT.SECUNDARIO]", codigo, "USUÁRIO[CLIENTE]", usuario, "CORPORATIVO", corporativo,
                "PONTO DE ACESSO CODE", "AP1", "PORTA SPLITTER[SPLT.SECUNDARIO]", "1"));
    }

    private static JsonNode json(String texto) {
        try {
            return new ObjectMapper().readTree(texto.replace('\'', '"'));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    @Test
    @DisplayName("Lote traz so a PON pedida, sem repetir conexao, e aponta rota invalida")
    void lote() {
        Map<String, Object> resposta = service.listarLote(
                json("{'routes':[{'apCode':'AP1','slot':1,'port':2},{'apCode':'AP1'}]}"));

        assertThat(resposta).containsEntry("count", 2).containsEntry("invalidRouteIndexes", List.of(1))
                .containsEntry("uniqueApsProcessed", 1);
    }

    @Test
    @DisplayName("Splitters escolhidos restringem a PON, ignorando caixa e pontuacao")
    void porSplitter() {
        assertThat(service.listarLote(json(
                "{'routes':[{'apId':'AP1','slotOlt':'1','porta':'2','splitterCodes':['c-2']}]}")))
                .containsEntry("count", 1);
    }

    @Test
    @DisplayName("Resumo conta pessoas, corporativos e amostra")
    @SuppressWarnings("unchecked")
    void resumo() {
        Map<String, Object> resposta = service.resumirLote(json("{'routes':[{'apCode':'AP1','slot':1,'port':2}]}"));

        assertThat((Map<String, Object>) resposta.get("counts")).containsEntry("total", 2)
                .containsEntry("pppoe", 2).containsEntry("corporate", 1L);
        assertThat(resposta.get("sample")).asList().hasSize(2);
        assertThat(service.resumirLote(json("{'routes':[]}")).get("sample")).asList().isEmpty();
    }

    @Test
    @DisplayName("Sem rota valida o pedido e recusado, nunca vira a base inteira")
    void invalida() {
        assertThat(catchThrowableOfType(PainelException.class,
                () -> service.listarLote(json("{'routes':[{'slot':1}]}"))).getStatus().value()).isEqualTo(400);
        assertThat(catchThrowableOfType(PainelException.class, () -> service.listarLote(json("{}")))).isNotNull();
    }

    @Test
    @DisplayName("Consulta simples filtra slot e PON pelo titulo; rotas usam o titulo antes das colunas")
    void simples() {
        when(erp.listarComRetentativa(any(), any(Object[].class))).thenReturn(List.of(
                linha("1", "X-1-2/1", "C1", "ana", ""), linha("3", "X-1-3/1", "C3", "cid", "")));
        assertThat(service.listar("AP1", "1", "3", null)).hasSize(1);
        assertThat(service.listar("AP1", null, null, "C1,C3")).hasSize(2);

        when(erp.listar(contains("SELECT"))).thenReturn(List.of(
                new HashMap<>(Map.of("splitterTitle", "X-4-5/1", "splitterCode", "C", "slot", 9, "port", 9))));
        assertThat(service.rotas().getFirst()).containsEntry("slot", 4L).containsEntry("port", 5L);
    }
}
