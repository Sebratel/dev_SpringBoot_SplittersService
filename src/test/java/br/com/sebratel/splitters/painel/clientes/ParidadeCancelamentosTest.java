package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Evento;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.TituloSplitter.SlotPon;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** O esperado foi gerado pelas funcoes do servidor Node (cancellationsInsights.js e afins) com os mesmos dados. */
class ParidadeCancelamentosTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static JsonNode node;
    private static List<Cancelamento> cancelamentos;

    @BeforeAll
    static void ler() throws IOException {
        node = JSON.readTree(new ClassPathResource("painel-paridade.json").getInputStream());
        List<Map<String, Object>> linhas = new ArrayList<>();
        for (JsonNode l : node.path("linhas")) {
            Map<String, Object> linha = new HashMap<>();
            linha.put("contract_id", valor(l, "contractId"));
            linha.put("canceled_at", valor(l, "canceledAt"));
            linha.put("motive", valor(l, "motive"));
            linha.put("access_point", valor(l, "accessPoint"));
            linha.put("splitter_title", valor(l, "splitterTitle"));
            linha.put("city", valor(l, "city"));
            linhas.add(linha);
        }
        cancelamentos = Cancelamento.ler(linhas);
    }

    private static String valor(JsonNode linha, String campo) {
        return linha.path(campo).isNull() ? null : linha.path(campo).asText();
    }

    private static void igual(Object obtido, JsonNode esperado) throws IOException {
        assertThat(JSON.readTree(JSON.writeValueAsString(obtido)).toPrettyString())
                .isEqualTo(JSON.readTree(esperado.toString()).toPrettyString());
    }

    @Test
    @DisplayName("Resumo por area igual ao do Node")
    void resumo() throws IOException {
        igual(CancelamentosService.resumir(cancelamentos, Instant.parse(node.path("agora").asText())),
                node.path("resumo"));
    }

    @Test
    @DisplayName("Resumo de um splitter igual ao do Node")
    void porSplitter() throws IOException {
        igual(CancelamentosService.resumirSplitter(cancelamentos, Instant.parse(node.path("eventAt").asText()), 45),
                node.path("porSplitter"));
    }

    @Test
    @DisplayName("Ranking de cancelamento apos massiva igual ao do Node")
    void ranking() throws IOException {
        List<Evento> eventos = new ArrayList<>();
        node.path("eventos").forEach(e -> eventos.add(new Evento(e.path("splitterTitle").asText().trim(),
                Instant.parse(e.path("openedAt").asText()))));
        igual(CancelamentosService.ranking(cancelamentos, eventos, 60), node.path("ranking"));
    }

    @Test
    @DisplayName("Slot, PON, condominio, bloco e andar lidos do titulo como no Node")
    void titulos() {
        for (JsonNode e : node.path("titulos")) {
            String titulo = e.path("titulo").asText();
            SlotPon lido = TituloSplitter.slotPon(titulo);
            assertThat(new Object[]{lido.slot(), lido.pon(), TituloSplitter.tipoLocal(titulo),
                    TituloSplitter.nomeCondominio(titulo), TituloSplitter.residencia(titulo),
                    TituloSplitter.alcapao(titulo), TituloSplitter.bloco(titulo), TituloSplitter.andar(titulo)})
                    .as(titulo).containsExactly(inteiro(e, "slot"), inteiro(e, "port"), valor(e, "tipoLocal"),
                            valor(e, "nomeCondominio"), e.path("residencia").asBoolean(),
                            e.path("alcapao").asBoolean(), valor(e, "bloco"), inteiro(e, "andar"));
        }
        for (JsonNode e : node.path("complementos")) {
            String texto = e.path("texto").asText();
            assertThat(TituloSplitter.andarDoComplemento(texto)).as(texto).isEqualTo(inteiro(e, "andar"));
            assertThat(TituloSplitter.bloco(texto)).as(texto).isEqualTo(valor(e, "bloco"));
        }
    }

    private static Integer inteiro(JsonNode linha, String campo) {
        return linha.path(campo).isNull() ? null : linha.path(campo).asInt();
    }
}
