package br.com.sebratel.splitters.painel.onu;

import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Sinal das ONUs. Contrato em {@code docs/PAINEL.md}. */
@RestController
@RequestMapping("/api/v1/splitters/painel/onu-diagnostics")
@RequiredArgsConstructor
public class OnuController {

    private final OnuService onu;
    private final ResumoRedeOnuService rede;
    private final ResumoSplitterOnuService porSplitter;

    @GetMapping("/by-username/{username}")
    public Map<String, Object> porUsuario(@PathVariable String username) {
        return Resposta.dados(onu.diagnosticos(List.of(username)).values().stream().findFirst().orElse(null));
    }

    @PostMapping("/batch")
    public Map<String, Object> emLote(@RequestBody JsonNode corpo) {
        List<String> usuarios = Valores.textos(corpo.path("usernames"));
        if (usuarios == null) {
            throw PainelException.parametro("Body deve incluir \"usernames\" (array de strings).");
        }
        Map<String, Map<String, Object>> diagnosticos = onu.diagnosticos(usuarios);
        return Resposta.mapa("success", true, "count", diagnosticos.size(), "data", diagnosticos);
    }

    @GetMapping("/summary")
    public Map<String, Object> resumoDaRede(@RequestParam(defaultValue = "") String force) {
        return Resposta.emCache(rede.resumo("true".equals(force)));
    }

    @GetMapping("/by-model")
    public Map<String, Object> porModelo(@RequestParam(defaultValue = "") String force) {
        return Resposta.emCache(onu.porModelo("true".equals(force)));
    }

    @GetMapping("/recent-changes")
    public Map<String, Object> mudancas(@RequestParam(defaultValue = "") String force) {
        return Resposta.emCache(onu.mudancasRecentes("true".equals(force)));
    }

    @GetMapping("/summary-by-splitter")
    public Map<String, Object> porSplitter(@RequestParam(defaultValue = "") String force) {
        return Resposta.emCache(porSplitter.resumo("true".equals(force)));
    }
}
