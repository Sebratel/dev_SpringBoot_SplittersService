package br.com.sebratel.splitters.painel;

import br.com.sebratel.splitters.massiva.controller.MassivaController;
import br.com.sebratel.splitters.painel.catalogo.CatalogoController;
import br.com.sebratel.splitters.painel.catalogo.CatalogoService;
import br.com.sebratel.splitters.painel.catalogo.RedistribuicaoCondominioService;
import br.com.sebratel.splitters.painel.catalogo.VizinhosRoteadosService;
import br.com.sebratel.splitters.painel.clientes.ClientesController;
import br.com.sebratel.splitters.painel.integracoes.IntegracoesController;
import br.com.sebratel.splitters.painel.massiva.MassivaLeituraController;
import br.com.sebratel.splitters.painel.massiva.TravaSplitterService;
import br.com.sebratel.splitters.painel.onu.OnuController;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.PainelExceptionHandler;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PainelRotasTest {

    private static final String BASE = "/api/v1/splitters/painel";
    private static final String MASSIVAS = "/api/v1/splitters/massivas";

    private final CatalogoService catalogo = mock(CatalogoService.class);
    private final TravaSplitterService trava = mock(TravaSplitterService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
                    new CatalogoController(catalogo, mock(VizinhosRoteadosService.class),
                            mock(RedistribuicaoCondominioService.class)),
                    new MassivaLeituraController(null, null, null, trava, null, null))
            .setControllerAdvice(new PainelExceptionHandler()).build();

    @Test
    @DisplayName("Falha do banco responde 500 sem o texto do banco")
    void falhaDoBanco() throws Exception {
        when(catalogo.listar("olts")).thenThrow(new DataAccessResourceFailureException("senha da tabela x"));

        mvc.perform(get(BASE + "/olts")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("BANCO_INDISPONIVEL"))
                .andExpect(jsonPath("$.message").value("Erro interno ao consultar o banco de dados."));
    }

    @Test
    @DisplayName("Integracao fora do ar responde 424 com o codigo")
    void integracaoFora() throws Exception {
        when(catalogo.listar("olts")).thenThrow(new PainelException(Codigo.INTEGRACAO_INDISPONIVEL, "fora"));

        mvc.perform(get(BASE + "/olts")).andExpect(status().isFailedDependency())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("INTEGRACAO_INDISPONIVEL"));
    }

    @Test
    @DisplayName("Administrador so com o cabecalho exato do nginx")
    void administrador() throws Exception {
        for (String valor : List.of("true", "false", "TRUE ")) {
            Mockito.clearInvocations(trava);
            mvc.perform(post(BASE + "/massiva/splitter-guard/check").header("X-Splitters-Admin", valor)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
            verify(trava).verificar(any(), eq("true".equals(valor)));
        }
    }

    @Test
    @DisplayName("Toda rota do painel e de massivas esta em contract/routes.json, e so elas")
    void contrato() throws IOException {
        TreeSet<String> noCodigo = new TreeSet<>();
        for (Class<?> controller : List.of(CatalogoController.class, ClientesController.class,
                IntegracoesController.class, MassivaLeituraController.class, MassivaController.class, OnuController.class)) {
            String prefixo = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class).path()[0];
            for (Method metodo : controller.getDeclaredMethods()) {
                RequestMapping rota = AnnotatedElementUtils.findMergedAnnotation(metodo, RequestMapping.class);
                if (rota != null) {
                    RequestMethod verbo = rota.method()[0];
                    noCodigo.add(verbo + " " + prefixo + rota.path()[0]);
                }
            }
        }
        TreeSet<String> noContrato = new TreeSet<>();
        JsonNode contrato = new ObjectMapper().readTree(new File("contract/routes.json"));
        for (JsonNode rota : contrato.findParents("path")) {
            if (rota.path("path").asText().startsWith(BASE) || rota.path("path").asText().startsWith(MASSIVAS)) {
                noContrato.add(rota.path("method").asText() + " " + rota.path("path").asText());
            }
        }
        assertThat(noContrato).isEqualTo(noCodigo);
    }
}
