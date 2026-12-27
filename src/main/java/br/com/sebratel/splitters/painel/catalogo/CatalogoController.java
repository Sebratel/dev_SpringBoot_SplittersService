package br.com.sebratel.splitters.painel.catalogo;

import br.com.sebratel.splitters.painel.support.Resposta;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Catalogo de splitters para as telas. Contrato em {@code docs/PAINEL.md}. */
@RestController
@RequestMapping("/api/v1/splitters/painel")
@RequiredArgsConstructor
public class CatalogoController {

    private final CatalogoService catalogo;
    private final VizinhosRoteadosService vizinhosRoteados;
    private final RedistribuicaoCondominioService redistribuicao;

    @GetMapping("/olts")
    public Map<String, Object> olts() {
        return Resposta.lista(catalogo.listar("olts"));
    }

    @GetMapping("/splitters")
    public Map<String, Object> splitters(@RequestParam Map<String, String> query) {
        return catalogo.paginar(query);
    }

    @GetMapping("/splitters/primarios")
    public Map<String, Object> primarios() {
        return Resposta.lista(catalogo.listar("primarios"));
    }

    @GetMapping("/splitters/operational-priority")
    public Map<String, Object> prioridade(@RequestParam Map<String, String> query) {
        return catalogo.prioridadeOperacional(query);
    }

    @GetMapping("/splitters/filter-options")
    public Map<String, Object> opcoesDeFiltro() {
        return Resposta.dados(catalogo.opcoesDeFiltro());
    }

    @GetMapping("/splitters/access-points")
    public Map<String, Object> pontosDeAcesso() {
        return Resposta.lista(catalogo.listar("pontos-de-acesso"));
    }

    @GetMapping("/splitters-by-code")
    public Map<String, Object> porCodigo(@RequestParam(required = false) String code) {
        return Resposta.dados(catalogo.porCodigo(code));
    }

    @GetMapping("/splitters/connections")
    public Map<String, Object> conexoes(@RequestParam(required = false) String code) {
        return Resposta.dados(catalogo.conexoes(code));
    }

    @GetMapping("/splitters/neighbors")
    public Map<String, Object> vizinhos(@RequestParam(required = false) String code,
                                        @RequestParam(required = false) String radius) {
        return catalogo.vizinhos(code, radius);
    }

    @GetMapping("/splitters/neighbors-routed")
    public Map<String, Object> vizinhosRoteados(@RequestParam(required = false) String code,
                                                @RequestParam(required = false) String straightRadius) {
        return vizinhosRoteados.buscar(code, straightRadius);
    }

    @GetMapping("/splitters/condo-redistribution")
    public Map<String, Object> redistribuicao() {
        return redistribuicao.analisar();
    }

    @GetMapping("/intelligence/maintenance-by-splitter")
    public Map<String, Object> manutencoes(@RequestParam Map<String, String> query) {
        return Resposta.dados(catalogo.manutencoes(query));
    }
}
