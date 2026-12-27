package br.com.sebratel.splitters.painel.integracoes;

import br.com.sebratel.splitters.dto.splitters.RotaPorPppoeInputDTO;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import br.com.sebratel.splitters.service.RotaPorPppoeService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** GeoGrid, AutoISP e endereco por coordenada. Contrato em {@code docs/PAINEL.md}. */
@RestController
@RequestMapping("/api/v1/splitters/painel")
@RequiredArgsConstructor
public class IntegracoesController {

    private static final int REGISTROS_PADRAO = 100;

    private final GeoGridClient geoGrid;
    private final AutoIspService autoIsp;
    private final GeocodeService geocode;
    private final RotaPorPppoeService rotas;

    @GetMapping("/geogrid/equipamentos/{equipamento}/portas")
    public JsonNode portas(@PathVariable String equipamento) {
        return geoGrid.portas(equipamento);
    }

    @GetMapping("/geogrid/clientes/{cliente}")
    public JsonNode cliente(@PathVariable String cliente) {
        return geoGrid.cliente(cliente);
    }

    @GetMapping("/geogrid/clientesAtendimentos")
    public JsonNode atendimentos(@RequestParam(defaultValue = "") String nomes,
                                 @RequestParam(required = false) String pagina,
                                 @RequestParam(required = false) String registrosPorPagina) {
        if (nomes.isBlank()) {
            throw PainelException.parametro("Informe ao menos um nome em `nomes`.");
        }
        return geoGrid.atendimentos(nomes.trim(), Valores.inteiroPositivo(pagina, 1),
                Valores.inteiroPositivo(registrosPorPagina, REGISTROS_PADRAO));
    }

    @GetMapping("/autoisp/eventos")
    public Map<String, Object> eventos() {
        return Resposta.lista(autoIsp.eventos());
    }

    @PostMapping("/splitters/rotas-por-pppoe")
    public Map<String, Object> rotasPorPppoe(@RequestBody RotaPorPppoeInputDTO input) {
        return Resposta.lista(rotas.buscar(input.getPppoes()));
    }

    @GetMapping("/geocode/reverso")
    public Map<String, Object> endereco(@RequestParam(required = false) String lat,
                                        @RequestParam(required = false) String lng) {
        Double latitude = Valores.numeroOuNulo(lat);
        Double longitude = Valores.numeroOuNulo(lng);
        if (latitude == null || longitude == null || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
            throw PainelException.parametro("Informe lat e lng válidos.");
        }
        return Resposta.dados(geocode.endereco(latitude, longitude));
    }
}
