package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.support.Resposta;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Clientes, equipamentos e cancelamentos. Contrato em {@code docs/PAINEL.md}. */
@RestController
@RequestMapping("/api/v1/splitters/painel")
@RequiredArgsConstructor
public class ClientesController {

    private final ClientesService clientes;
    private final CancelamentosService cancelamentos;

    @GetMapping("/clientes/{conexao}")
    public Map<String, Object> cliente(@PathVariable String conexao) {
        return Resposta.dados(clientes.porConexao(conexao));
    }

    @GetMapping("/clientes/{cliente}/patrimonios")
    public Map<String, Object> patrimonios(@PathVariable String cliente) {
        return Resposta.lista(clientes.patrimonios(cliente));
    }

    @GetMapping("/equipamentos/overview")
    public Map<String, Object> equipamentos() {
        return Resposta.dados(clientes.equipamentos());
    }

    @GetMapping("/stats")
    public Map<String, Object> numerosDaRede() {
        return clientes.numerosDaRede();
    }

    @GetMapping("/cancellations/summary")
    public Map<String, Object> resumo(@RequestParam(required = false) String start,
                                      @RequestParam(defaultValue = "") String force) {
        return cancelamentos.resumo(start, "true".equals(force));
    }

    @GetMapping("/cancellations/by-splitter")
    public Map<String, Object> doSplitter(@RequestParam Map<String, String> query) {
        return cancelamentos.doSplitter(query, "true".equals(query.get("force")));
    }

    @GetMapping("/cancellations/active-base")
    public Map<String, Object> baseAtiva(@RequestParam(defaultValue = "") String force) {
        return Resposta.emCache(cancelamentos.baseAtiva("true".equals(force)));
    }

    @GetMapping("/cancellations/massiva-impact")
    public Map<String, Object> aposMassivas(@RequestParam Map<String, String> query) {
        return cancelamentos.aposMassivas(query, "true".equals(query.get("force")));
    }
}
