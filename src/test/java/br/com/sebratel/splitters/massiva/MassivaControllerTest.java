package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.BaseTest;
import br.com.sebratel.splitters.massiva.controller.MassivaController;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO.Estado;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.massiva.service.AberturaEventoService;
import br.com.sebratel.splitters.massiva.service.AtualizacaoMassivaService;
import br.com.sebratel.splitters.massiva.service.EncerramentoMassivaService;
import br.com.sebratel.splitters.massiva.service.RegistroDeAberturas;
import br.com.sebratel.splitters.painel.support.PainelException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MassivaController.class)
@AutoConfigureMockMvc(addFilters = false)
class MassivaControllerTest extends BaseTest {

    private static final String BASE = "/api/v1/splitters/massivas";
    private static final String FINALIZAR =
            "{\"mode\":\"cancelar\",\"protocol\":1,\"assignmentId\":11,\"description\":\"motivo\",\"closedBy\":\"x\"}";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AberturaEventoService abertura;
    @MockitoBean
    private RegistroDeAberturas registro;
    @MockitoBean
    private EncerramentoMassivaService encerramento;
    @MockitoBean
    private AtualizacaoMassivaService atualizacao;

    private static final String EVENTO = "{\"accessPoints\":[{\"code\":\"AP\",\"voalle\":{}}],\"description\":\"d\","
            + "\"finalDate\":\"2026-01-02T10:00:00\",\"operatorName\":\"do corpo\"}";

    private void registroExecuta() {
        when(registro.executar(eq("k"), any(), any()))
                .thenAnswer(i -> i.<Supplier<AbrirEventoOutputDTO>>getArgument(2).get());
    }

    @Test
    @DisplayName("Abertura do evento: pessoa e administrador vem dos cabecalhos")
    void abrirEvento() throws Exception {
        registroExecuta();
        when(abertura.abrir(any(), eq("k"), eq("Ana"), eq(true))).thenReturn(new AbrirEventoOutputDTO(
                List.of(new AbrirEventoOutputDTO.AbertoDTO("AP", 100L, 200L, "")), List.of(), null, null, null, null,
                null, null, null));

        mockMvc.perform(post(BASE + "/abrir-evento").header("Idempotency-Key", "k").header("X-Splitters-User", "Ana")
                        .header("X-Splitters-Admin", "true").contentType(MediaType.APPLICATION_JSON).content(EVENTO))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.results[0].protocol").value(100))
                .andExpect(jsonPath("$.data.infraProtocol").doesNotExist());
        mockMvc.perform(post(BASE + "/abrir-evento").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Conflito de splitter chega com codigo, mensagem e se da para liberar")
    void conflitoDeSplitter() throws Exception {
        registroExecuta();
        when(abertura.abrir(any(), any(), any(), eq(false))).thenThrow(new PainelException(HttpStatus.CONFLICT,
                "splitter_conflict", "ja existe", Map.of("data", Map.of("canOverride", false)), null));

        mockMvc.perform(post(BASE + "/abrir-evento").header("Idempotency-Key", "k")
                        .contentType(MediaType.APPLICATION_JSON).content(EVENTO))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("splitter_conflict"))
                .andExpect(jsonPath("$.data.canOverride").value(false));
    }

    @Test
    @DisplayName("Situacao da abertura e so consulta")
    void situacao() throws Exception {
        when(registro.consultar("k")).thenReturn(new SituacaoAberturaDTO(Estado.EM_ANDAMENTO, null, null));

        mockMvc.perform(get(BASE + "/abrir-evento/k")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EM_ANDAMENTO"));
    }

    @Test
    @DisplayName("Quem encerrou vem da sessao, nao do corpo")
    void finalizarComAutorDaSessao() throws Exception {
        when(encerramento.executar(any())).thenReturn(new FinalizarMassivaOutputDTO(true, null, null, null));

        mockMvc.perform(post(BASE + "/finalizar").header("X-Splitters-User", "Jo%C3%A3o")
                        .contentType(MediaType.APPLICATION_JSON).content(FINALIZAR))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.ok").value(true));

        ArgumentCaptor<FinalizarMassivaInputDTO> input = ArgumentCaptor.forClass(FinalizarMassivaInputDTO.class);
        verify(encerramento).executar(input.capture());
        assertThat(input.getValue().closedBy()).isEqualTo("João");
    }

    @Test
    @DisplayName("Falha traz codigo e mensagem, em status que o gateway nao substitui")
    void erroComCodigo() throws Exception {
        when(encerramento.executar(any()))
                .thenThrow(new MassivaOperacaoException(Codigo.VOALLE_RECUSOU, "nao pode", null));

        mockMvc.perform(post(BASE + "/finalizar").contentType(MediaType.APPLICATION_JSON).content(FINALIZAR))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VOALLE_RECUSOU"))
                .andExpect(jsonPath("$.message").value("nao pode"));
        for (Codigo codigo : Codigo.values()) {
            assertThat(codigo.status().value()).isNotIn(502, 503, 504);
        }
    }

    @Test
    @DisplayName("Corpo incompleto e modo desconhecido sao 400")
    void validacao() throws Exception {
        mockMvc.perform(post(BASE + "/finalizar").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/finalizar").contentType(MediaType.APPLICATION_JSON)
                        .content(FINALIZAR.replace("cancelar", "apagar")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch(BASE + "/1/previsao").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }
}
