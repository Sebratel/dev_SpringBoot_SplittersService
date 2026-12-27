package br.com.sebratel.splitters.painel.catalogo;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.massiva.EstatisticaMassiva;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository;
import br.com.sebratel.splitters.painel.support.PainelException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CatalogoTest {

    private final ConsultaPostgres erp = mock(ConsultaPostgres.class);
    private final HistoricoLeituraRepository historico = mock(HistoricoLeituraRepository.class);
    private final PainelProperties properties = mock(PainelProperties.class);
    private final CatalogoService catalogo = new CatalogoService(erp, historico, properties);

    @BeforeEach
    void total() {
        when(erp.listar(contains("total"), any(Object[].class))).thenReturn(List.of(Map.of("total", "31")));
    }

    @Test
    @DisplayName("Texto da tela vai sempre como parametro, nunca dentro do SQL")
    void filtroParametrizado() {
        String ataque = "x'; DROP TABLE t; --";
        FiltroSplitters filtro = new FiltroSplitters(Map.of("search", ataque, "olts", ataque, "streets", ataque,
                "blocks", ataque, "statuses", "critico," + ataque, "oltSlot", "1", "oltPort", "2",
                "localKind", "condominio"));

        assertThat(filtro.where() + filtro.situacao()).doesNotContain("DROP").contains("ILIKE $1");
        assertThat(filtro.valores()).contains("%" + ataque + "%", List.of("critico"));
        long marcadores = Pattern.compile("\\$\\d+").matcher(filtro.where() + filtro.situacao())
                .results().map(MatchResult::group).distinct().count();
        assertThat(marcadores).isEqualTo(filtro.valores().length);
        assertThat(filtro.pagina()).isEqualTo("LIMIT $" + (marcadores + 1) + " OFFSET $" + (marcadores + 2));
    }

    @Test
    @DisplayName("Pagina pede limite e deslocamento e nao deixa marcador sem trocar no SQL")
    void pagina() {
        Map<String, Object> resposta = catalogo.paginar(Map.of("page", "3", "limit", "10", "search", "abc"));

        assertThat(resposta).containsEntry("totalCount", 31L).containsEntry("page", 3).containsEntry("limit", 10);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(erp).listar(sql.capture(), eq("%abc%"),
                eq(10), eq(20L));
        assertThat(sql.getValue()).contains("LIMIT $2 OFFSET $3", "ILIKE $1").doesNotContain("{{", "${", "/*{");
    }

    @ParameterizedTest
    @DisplayName("Nota operacional igual a do Node")
    @CsvSource({"16,16,4,1,99,100,critical", "8,16,1,0,0,28,ok", "14,16,2,0,50,63,attention", "5,0,0,0,0,0,ok"})
    void nota(double ocupadas, double capacidade, long massivas, long abertas, long afetados, long score,
              String tom) {
        PontuacaoOperacional nota = PontuacaoOperacional.calcular(ocupadas, capacidade, massivas, abertas, afetados);
        assertThat(nota.score()).isEqualTo(score);
        assertThat(nota.tone()).isEqualTo(tom);
    }

    @Test
    @DisplayName("Fila de prioridade ordena pela nota e corta em cinco")
    @SuppressWarnings("unchecked")
    void prioridade() {
        when(erp.listar(contains("BUSY_COUNT"), any(Object[].class))).thenReturn(
                IntStream.rangeClosed(1, 7).mapToObj(i -> Map.<String, Object>of(
                        "CÓDIGO[SPLT.SECUNDARIO]", "S" + i, "SPLT.SECUNDARIO", "T" + i,
                        "CAPACIDADE[SPLT.SECUNDARIO]", 16, "BUSY_COUNT", i)).toList());
        when(historico.estatisticas(any(), any(), any()))
                .thenReturn(Map.of("S1", new EstatisticaMassiva(4, 1, 3, 50, null)));

        Map<String, Object> resposta = catalogo.prioridadeOperacional(Map.of());

        assertThat((List<Map<String, Object>>) resposta.get("data")).hasSize(5).extracting("splitter")
                .extracting("code").startsWith("S1", "S7", "S6");
        assertThat(resposta).containsEntry("scannedCount", 7);
    }

    @Test
    @DisplayName("Consulta por codigo sem codigo e recusada")
    void semCodigo() {
        assertThatThrownBy(() -> catalogo.porCodigo(" ")).isInstanceOf(PainelException.class);
        assertThatThrownBy(() -> catalogo.conexoes(null)).isInstanceOf(PainelException.class);
    }
}
