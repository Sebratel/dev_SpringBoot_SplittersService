package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.massiva.integration.OperadorAtual;
import br.com.sebratel.splitters.painel.integracoes.HsmMassivaService;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Consultas e controles de massiva das telas. Contrato em {@code docs/PAINEL.md}; as gravacoes que tambem vao para a
 * Voalle ficam em {@code /api/v1/splitters/massivas}.
 */
@RestController
@RequestMapping("/api/v1/splitters/painel")
@RequiredArgsConstructor
public class MassivaLeituraController {

    private final ConexoesMassivaService conexoes;
    private final HistoricoLeituraService historico;
    private final SinalAfetadosService sinal;
    private final TravaSplitterService trava;
    private final ClientesEmEventoService clientes;
    private final HsmMassivaService hsm;

    @GetMapping("/massiva/routes")
    public Map<String, Object> rotas() {
        return Resposta.lista(conexoes.rotas());
    }

    @GetMapping("/massiva/connections")
    public Map<String, Object> conexoes(@RequestParam Map<String, String> query) {
        return Resposta.lista(conexoes.listar(query.get("apCode"), query.get("slot"), query.get("port"),
                query.get("splitterCodes")));
    }

    @PostMapping("/massiva/connections/batch")
    public Map<String, Object> conexoesEmLote(@RequestBody JsonNode corpo) {
        return conexoes.listarLote(corpo);
    }

    @PostMapping("/massiva/connections/batch-summary")
    public Map<String, Object> resumoEmLote(@RequestBody JsonNode corpo) {
        return conexoes.resumirLote(corpo);
    }

    @PostMapping("/massiva/clientes-em-evento")
    public Map<String, Object> clientesEmEvento(@RequestBody JsonNode corpo) {
        return Resposta.dados(clientes.emOutroEvento(corpo));
    }

    @PostMapping("/massiva/clientes-excluidos")
    public Map<String, Object> registrarExcluidos(@RequestBody JsonNode corpo) {
        return Resposta.dados(clientes.registrarExcluidos(corpo));
    }

    @GetMapping("/eventos/massiva/{protocolo}/clientes-excluidos")
    public Map<String, Object> excluidos(@PathVariable String protocolo) {
        return Resposta.dados(clientes.excluidos(protocolo));
    }

    @PostMapping("/massiva/splitter-guard/check")
    public Map<String, Object> verificarTrava(@RequestBody JsonNode corpo, HttpServletRequest request) {
        return Resposta.dados(trava.verificar(corpo, OperadorAtual.admin(request)));
    }

    @PostMapping("/massiva/splitter-guard/reserve")
    public Map<String, Object> reservar(@RequestBody JsonNode corpo, HttpServletRequest request) {
        return Resposta.dados(trava.reservar(corpo, OperadorAtual.admin(request),
                OperadorAtual.nome(request, null)));
    }

    @PostMapping("/massiva/splitter-guard/release")
    public Map<String, Object> liberar(@RequestBody JsonNode corpo) {
        return Resposta.dados(trava.liberar(corpo));
    }

    @GetMapping("/massiva/history/list")
    public Map<String, Object> listar(@RequestParam Map<String, String> query) {
        return Resposta.dados(historico.listar(query));
    }

    @GetMapping("/massiva/history/mttd-mttr-kpis")
    public Map<String, Object> tempoMedio(@RequestParam(required = false) String months) {
        return Resposta.dados(historico.tempoMedioPorMes(months));
    }

    @GetMapping("/massiva/history/splitter-stats")
    public Map<String, Object> estatisticas(@RequestParam(required = false) String splitterCodes) {
        return Resposta.dados(historico.estatisticas(splitterCodes));
    }

    @GetMapping("/massiva/history/open-splitter-codes")
    public Map<String, Object> splittersComMassivaAberta() {
        return Resposta.dados(historico.splittersComMassivaAberta());
    }

    @GetMapping("/massiva/history/open-filter-splitter-codes")
    public Map<String, Object> splittersDoFiltro(@RequestParam Map<String, String> query) {
        return Resposta.dados(historico.splittersDoFiltro(query));
    }

    @GetMapping("/massiva/history/affected-verifications")
    public Map<String, Object> verificacoes(@RequestParam(required = false) String limit) {
        return Resposta.dados(historico.verificacoesComProblema(limit));
    }

    @PostMapping("/massiva/history/period-rollup")
    public Map<String, Object> totaisDoPeriodo(@RequestBody JsonNode corpo) {
        return Resposta.dados(historico.totaisDoPeriodo(corpo));
    }

    @PostMapping("/massiva/history/period-links")
    public Map<String, Object> splittersPorMassiva(@RequestBody JsonNode corpo) {
        return Resposta.dados(historico.splittersPorMassiva(corpo));
    }

    @PostMapping("/massiva/history/day-shift-recurrence")
    public Map<String, Object> recorrencia(@RequestBody JsonNode corpo) {
        return Resposta.dados(historico.recorrenciaPorTurno(corpo));
    }

    @GetMapping("/splitters/trends")
    public Map<String, Object> tendencias(@RequestParam(required = false) String codes) {
        return Resposta.dados(historico.tendencias(codes));
    }

    @GetMapping("/splitters/intelligence-batch")
    public Map<String, Object> tendenciasEMassivas(@RequestParam Map<String, String> query) {
        return historico.tendenciasEMassivas(query.get("codes"), query.get("from"), query.get("to"));
    }

    @PostMapping("/massiva/history/update-classification")
    public Map<String, Object> classificar(@RequestBody JsonNode corpo, HttpServletRequest request) {
        return Resposta.dados(historico.classificar(corpo,
                OperadorAtual.nome(request, Valores.textoOuNulo(corpo.path("updatedBy")))));
    }

    @PostMapping("/massiva/history/verify-affected-clients")
    public Map<String, Object> verificarAfetados(@RequestBody JsonNode corpo, HttpServletRequest request) {
        return Resposta.dados(sinal.verificar(corpo,
                OperadorAtual.nome(request, Valores.textoOuNulo(corpo.path("verifiedBy")))));
    }

    @PostMapping("/massiva/history/affected-clients-signal")
    public Map<String, Object> sinalDosAfetados(@RequestBody JsonNode corpo) {
        return Resposta.dados(sinal.listar(corpo));
    }

    @PostMapping("/massiva/history/affected-signal-progress")
    public Map<String, Object> progresso(@RequestBody JsonNode corpo) {
        return Resposta.mapa("success", true, "data", sinal.progresso(corpo), "checkedAt", Valores.agoraIso());
    }

    /** Dispara WhatsApp real para os clientes informados. */
    @PostMapping("/massivas/hsm")
    public Map<String, Object> dispararHsm(@RequestBody JsonNode corpo) {
        return Resposta.mapa("success", true, "dispatched", hsm.disparar(corpo));
    }
}
