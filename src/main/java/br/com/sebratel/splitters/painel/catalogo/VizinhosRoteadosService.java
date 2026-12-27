package br.com.sebratel.splitters.painel.catalogo;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.integracoes.OsrmClient;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Vizinhos do splitter com distancia em linha reta e a pe (OSRM). */
@Slf4j
@Service
@RequiredArgsConstructor
public class VizinhosRoteadosService {

    private static final int MAX_VIZINHOS = 80;

    private final ConsultaPostgres erp;
    private final OsrmClient osrm;

    public Map<String, Object> buscar(String codigoInformado, String raioInformado) {
        String codigo = CatalogoService.exigirCodigo(codigoInformado);
        double raio = CatalogoService.raioOu200(raioInformado);
        List<Map<String, Object>> irmaos = erp.listar(SqlPainel.ler("condominio-porta-livre"), codigo);
        boolean alivioNoCondominio = !irmaos.isEmpty() && Boolean.TRUE.equals(irmaos.getFirst().get("ok"));
        List<Map<String, Object>> origens = erp.listar(SqlPainel.ler("vizinhos-origem"), codigo);
        Map<String, Object> origem = origens.isEmpty() ? Map.of() : origens.getFirst();
        Double lat = Valores.numeroOuNulo(origem.get("lat"));
        Double lng = Valores.numeroOuNulo(origem.get("lng"));
        if (lat == null || lng == null) {
            return resposta(raio, false, false, alivioNoCondominio, null, null, List.of());
        }
        List<Map<String, Object>> vizinhos = erp.listar(SqlPainel.ler("vizinhos-raio"), lat, lng, raio,
                        origem.get("id")).stream()
                .sorted(Comparator.comparingDouble(v -> Valores.numero(v.get("distanceMeters"))))
                .limit(MAX_VIZINHOS)
                .toList();
        List<Long> aPe;
        boolean semRota = false;
        try {
            aPe = osrm.distanciasAPe(lat, lng, vizinhos);
        } catch (PainelException e) {
            log.warn("Vizinhos sem distancia a pe: {}", e.getMessage());
            semRota = true;
            aPe = Collections.nCopies(vizinhos.size(), null);
        }
        List<Map<String, Object>> dados = new ArrayList<>();
        for (int i = 0; i < vizinhos.size(); i++) {
            dados.add(vizinho(vizinhos.get(i), i < aPe.size() ? aPe.get(i) : null));
        }
        return resposta(raio, semRota, TituloSplitter.condominio(origem.get("title")), alivioNoCondominio,
                ruaParaComparar(origem.get("street")), Resposta.mapa("lat", lat, "lng", lng), dados);
    }

    private static Map<String, Object> resposta(double raio, boolean semRota, boolean condominio, boolean alivio,
                                                String rua, Map<String, Object> origem, List<?> vizinhos) {
        return Resposta.mapa("success", true, "straightRadiusMeters", raio, "routingProfile", "foot",
                "routingUnavailable", semRota, "isCondominium", condominio, "condominiumReliefAvailable", alivio,
                "originStreet", rua, "originStreetRaw", null, "origin", origem, "neighbors", vizinhos);
    }

    private static Map<String, Object> vizinho(Map<String, Object> linha, Long aPe) {
        return Resposta.mapa(
                "code", Valores.texto(linha.get("code")),
                "title", Valores.texto(linha.get("title")),
                "street", Valores.texto(linha.get("street")),
                "outPorts", Valores.inteiro(linha.get("outPorts")),
                "busyCount", Valores.inteiro(linha.get("busyCount")),
                "lat", Valores.numero(linha.get("lat")),
                "lng", Valores.numero(linha.get("lng")),
                "straightMeters", Math.round(Valores.numero(linha.get("distanceMeters"))),
                "routeMeters", aPe,
                "isCondominium", TituloSplitter.condominio(linha.get("title")));
    }

    /** "Av. das Flores, 10" e "Avenida Flores 10" viram a mesma chave. */
    static String ruaParaComparar(Object rua) {
        String texto = Valores.semAcento(Valores.texto(rua)).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}\\s]", " ").replaceAll("\\s+", " ").trim();
        String semPrefixo = texto.replaceFirst(
                "^(rua|r|avenida|av|travessa|trav|alameda|estrada|rodovia|beco|largo|praca)\\s+", "");
        return Valores.textoOuNulo(semPrefixo.replaceAll("\\b(de|da|do|das|dos)\\b", " ").replaceAll("\\s+", " "));
    }
}
