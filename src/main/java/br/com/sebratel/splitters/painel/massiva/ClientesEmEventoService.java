package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.massiva.service.HorarioBrasilia;
import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository.ClienteExcluido;
import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository.ClienteOcupado;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Um cliente nao entra em dois eventos: quem ja esta em outro fica de fora, com registro para reinclusao. */
@Service
@RequiredArgsConstructor
public class ClientesEmEventoService {

    private static final int MAX_CONTRATOS = 5_000;
    private static final int MAX_EXCLUIDOS = 20_000;
    private static final int MAX_MOTIVO = 2_000;
    private static final int MAX_PPPOE = 100;
    private static final Set<String> TIPOS = Set.of("massiva", "gmud");

    private final EventosAbertosRepository repository;

    public Map<String, Object> emOutroEvento(JsonNode corpo) {
        JsonNode informados = corpo.path("contractIds");
        if (informados.size() > MAX_CONTRATOS) {
            throw PainelException.parametro("Máximo de " + MAX_CONTRATOS + " contratos por consulta.");
        }
        Set<Long> contratos = new LinkedHashSet<>();
        informados.forEach(item -> contratos.add(Valores.idPositivo(item)));
        contratos.remove(null);

        Map<Long, List<ClienteOcupado>> porProtocolo = ocupados(contratos).stream()
                .collect(Collectors.groupingBy(ClienteOcupado::protocolo, TreeMap::new, Collectors.toList()));
        Set<Long> ocupados = new LinkedHashSet<>();
        List<Map<String, Object>> eventos = new ArrayList<>();
        porProtocolo.forEach((protocolo, linhas) -> {
            Map<Long, Map<String, Object>> clientes = new LinkedHashMap<>();
            for (ClienteOcupado linha : linhas) {
                clientes.putIfAbsent(linha.contrato(),
                        Resposta.mapa("contractId", linha.contrato(), "pppoe", linha.pppoe()));
            }
            ocupados.addAll(clientes.keySet());
            ClienteOcupado evento = linhas.getFirst();
            eventos.add(Resposta.mapa("origin", evento.gmud() ? "gmud" : "massiva", "protocol", protocolo,
                    "title", evento.titulo(), "openedAt", Valores.iso(Valores.instante(evento.abertura())),
                    "finishDate", Valores.iso(Valores.instante(evento.previsao())),
                    "clients", new ArrayList<>(clientes.values())));
        });
        return Resposta.mapa("events", eventos, "contractIds", ocupados);
    }

    /** Quem destes contratos ja esta em outro evento aberto, do protocolo mais antigo para o mais novo. */
    public List<ClienteOcupado> ocupados(Collection<Long> contratos) {
        return repository.clientesOcupados(new ArrayList<>(contratos)).stream()
                .filter(cliente -> cliente.protocolo() > 0)
                .sorted(Comparator.comparingLong(ClienteOcupado::protocolo)).toList();
    }

    public Map<String, Object> registrarExcluidos(JsonNode corpo) {
        Long protocolo = exigirProtocolo(Valores.idPositivo(corpo.path("protocol")));
        List<ClienteExcluido> clientes = new ArrayList<>();
        for (JsonNode item : corpo.path("clients")) {
            Long contrato = Valores.idPositivo(item.path("contractId"));
            if (contrato != null && clientes.size() < MAX_EXCLUIDOS) {
                String tipo = Valores.texto(item.path("blockedByType"));
                clientes.add(new ClienteExcluido(contrato, Valores.texto(item.path("pppoe")),
                        item.path("corporate").asBoolean(), Valores.idPositivo(item.path("blockedByProtocol")),
                        TIPOS.contains(tipo) ? tipo : null));
            }
        }
        return Map.of("inserted", registrarExcluidos(protocolo, Valores.idPositivo(corpo.path("assignmentId")),
                Valores.texto(corpo.path("reason")), HorarioBrasilia.ler(Valores.texto(corpo.path("finishDate"))),
                clientes));
    }

    public int registrarExcluidos(long protocolo, Long assignmentId, String motivo, LocalDateTime previsao,
                                  List<ClienteExcluido> clientes) {
        if (clientes.isEmpty()) {
            return 0;
        }
        List<ClienteExcluido> cortados = clientes.stream().map(c -> new ClienteExcluido(c.contrato(),
                cortar(c.pppoe(), MAX_PPPOE), c.corporativo(), c.protocoloAnterior(), c.tipoAnterior())).toList();
        return repository.registrarExcluidos(protocolo, assignmentId, cortar(motivo, MAX_MOTIVO), previsao,
                HorarioBrasilia.agora(), cortados);
    }

    public Map<String, Object> excluidos(String protocolo) {
        Integer numero = Valores.lerInteiro(protocolo);
        return Map.of("items", repository.excluidosDoEvento("massiva",
                exigirProtocolo(numero == null || numero <= 0 ? null : numero.longValue())));
    }

    private static Long exigirProtocolo(Long protocolo) {
        if (protocolo == null) {
            throw PainelException.parametro("Protocolo inválido.");
        }
        return protocolo;
    }

    private static String cortar(String texto, int maximo) {
        return texto.isEmpty() ? null : texto.substring(0, Math.min(maximo, texto.length()));
    }
}
