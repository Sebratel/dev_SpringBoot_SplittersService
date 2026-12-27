package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.InfraDTO;
import br.com.sebratel.splitters.massiva.service.TextosDaAbertura.DadosInfra;
import br.com.sebratel.splitters.massiva.service.TextosDaAbertura.PonAfetada;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TextosDaAberturaTest {

    @Test
    @DisplayName("Mascara da infra igual a do React (infra-mascara.json foi gerado por ela)")
    void mascaraIgual() throws IOException {
        List<PonAfetada> pons = List.of(
                new PonAfetada("AP1", "OLT 02 - CANMV", 1, 2, "CAN-1-2/1, CAN-1-2/2", 3),
                new PonAfetada("AP2", " ", 4, 5, "", 0));
        LocalDateTime inicio = LocalDateTime.of(2026, 1, 2, 10, 0);
        JsonNode casos = new ObjectMapper().readTree(getClass().getResourceAsStream("/infra-mascara.json"));
        assertThat(casos).hasSize(8);
        for (JsonNode caso : casos) {
            InfraDTO infra = new InfraDTO(caso.path("type").asText(), "x", null, caso.path("signalDbm").textValue(),
                    caso.path("avaria").textValue());
            Long protocolo = caso.path("protocolo").isNull() ? null : caso.path("protocolo").asLong();
            assertThat(TextosDaAbertura.descricaoInfra(infra,
                    new DadosInfra(protocolo, pons, " Ana ", inicio, inicio.plusMinutes(5))))
                    .isEqualTo(caso.path("esperado").asText());
        }
    }

    @Test
    @DisplayName("Contagem troca so a primeira linha de clientes afetados, com ou sem icone")
    void contagem() {
        assertThat(TextosDaAbertura.comContagem("a\n👥 Clientes afetados: 9 (x)\nb", 3))
                .isEqualTo("a\n👥 Clientes afetados: 3\nb");
        assertThat(TextosDaAbertura.comContagem("Clientes afetados: 9\nb", 3)).isEqualTo("Clientes afetados: 3\nb");
        assertThat(TextosDaAbertura.comContagem("texto livre", 3)).isEqualTo("texto livre");
        assertThat(TextosDaAbertura.motivo("a".repeat(2001))).hasSize(2000).endsWith("…");
    }
}
