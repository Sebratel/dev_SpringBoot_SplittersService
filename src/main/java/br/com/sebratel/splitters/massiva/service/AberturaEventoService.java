package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.exceptions.InvalidMassiveRequestException;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.InfraDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.PontoDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.RotaDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO.AbertoDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO.FalhaDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirInfraInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.AfetadosInputDTO;
import br.com.sebratel.splitters.massiva.dto.AfetadosInputDTO.ClienteDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.ResultadoDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.SplitterDTO;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.massiva.service.AberturaMassivaService.Protocolo;
import br.com.sebratel.splitters.massiva.service.TextosDaAbertura.DadosInfra;
import br.com.sebratel.splitters.massiva.service.TextosDaAbertura.PonAfetada;
import br.com.sebratel.splitters.painel.massiva.ClientesEmEventoService;
import br.com.sebratel.splitters.painel.massiva.ConexoesMassivaService;
import br.com.sebratel.splitters.painel.massiva.ConexoesMassivaService.ClienteDaRota;
import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository.ClienteExcluido;
import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository.ClienteOcupado;
import br.com.sebratel.splitters.painel.massiva.TravaSplitterService;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.TituloSplitter.SlotPon;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Abertura do evento inteiro. Tudo o que pode impedir a abertura (trava, clientes, banco) e conferido antes do primeiro
 * protocolo. Depois dele nada e abandonado no meio: ponto de acesso que falhou vira {@code failures}, e os que
 * abriram recebem afetados, infra e historico do mesmo jeito.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AberturaEventoService {

    private static final String SEM_CLIENTES = "Não foi acionado nenhum cliente na abertura.";
    private static final String HISTORICO_INCOMPLETO = "A massiva foi aberta, mas o histórico local não foi "
            + "completado. O painel da rede e os indicadores podem ficar inconsistentes até corrigir essa gravação.";
    private static final String ABERTURA_PARCIAL = "Os outros pontos foram abertos e registrados. "
            + "Para tentar de novo, selecione só os que falharam.";

    private final AberturaMassivaService abertura;
    private final AtualizacaoMassivaService atualizacao;
    private final FinalizacaoMassivaService finalizacao;
    private final ConexoesMassivaService conexoes;
    private final ClientesEmEventoService clientesEmEvento;
    private final TravaSplitterService trava;
    private final ObjectMapper objectMapper;

    /** @param excluidos quem ja esta em outro evento, com o evento mais antigo de cada contrato */
    private record Selecao(List<ClienteDaRota> clientes, List<ClienteDaRota> excluidos,
                           Map<Long, ClienteOcupado> bloqueios, List<Long> outrosEventos) {

        List<ClienteDaRota> notificaveis(String ap) {
            return clientes.stream().filter(c -> c.ap().equals(ap) && c.notificavel()).toList();
        }

        long total(String ap) {
            return clientes.stream().filter(c -> c.ap().equals(ap)).count();
        }

        List<ClienteDaRota> excluidos(String ap) {
            return excluidos.stream().filter(c -> c.ap().equals(ap)).toList();
        }
    }

    private record Aberto(PontoDTO ponto, Protocolo ids, String mensagem) {

        String ap() {
            return ponto.code().trim();
        }

        boolean completo() {
            return ids.protocol() != null && ids.assignmentId() != null;
        }
    }

    /** Uma abertura em curso: o pedido, os clientes e o que ja se sabe para a resposta. */
    private record Evento(AbrirEventoInputDTO pedido, Selecao selecao, List<Aberto> abertos, List<FalhaDTO> falhas,
                          List<String> avisos) {
    }

    public AbrirEventoOutputDTO abrir(AbrirEventoInputDTO pedido, String chave, String operador, boolean admin) {
        if (HorarioBrasilia.ler(pedido.finalDate()) == null) {
            throw new InvalidMassiveRequestException(
                    "Previsão inválida: use yyyy-MM-ddTHH:mm:ss.");
        }
        Object token = noBanco(() -> trava.reservar(reserva(pedido), admin, operador)).get("token");
        try {
            Selecao selecao = selecionar(pedido);
            Evento evento = new Evento(pedido, selecao, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
            abrirPontos(evento, chave);
            return evento.abertos().isEmpty() ? resposta(evento, null, null, null) : completar(evento, chave);
        } finally {
            liberar(token);
        }
    }

    private JsonNode reserva(AbrirEventoInputDTO pedido) {
        List<SplitterDTO> splitters = splitters(pedido, null);
        return objectMapper.valueToTree(Resposta.mapa(
                "splitterCodes", splitters.stream().map(SplitterDTO::code).toList(),
                "splitterLabels", splitters.stream().map(SplitterDTO::label).filter(Objects::nonNull).toList(),
                "override", pedido.overrideJustification() != null,
                "justification", pedido.overrideJustification()));
    }

    /** A reserva expira sozinha: falhar aqui nao muda o resultado da abertura. */
    private void liberar(Object token) {
        if (token == null) {
            return;
        }
        try {
            trava.liberar(objectMapper.valueToTree(Map.of("token", token)));
        } catch (DataAccessException | TransactionException e) {
            log.warn("Reserva dos splitters nao liberada; ela expira sozinha", e);
        }
    }

    private Selecao selecionar(AbrirEventoInputDTO pedido) {
        List<ClienteDaRota> todos;
        try {
            todos = conexoes.clientes(objectMapper.valueToTree(Map.of("routes", pedido.rotas())));
        } catch (DataAccessException e) {
            throw new MassivaOperacaoException(Codigo.CLIENTES_INDISPONIVEIS,
                    "Não foi possível ler a lista de clientes no ERP. Nada foi aberto; tente de novo.", e);
        }
        if (pedido.includeConflictingClients()) {
            return new Selecao(todos, List.of(), Map.of(), List.of());
        }
        Set<Long> contratos = todos.stream().filter(ClienteDaRota::notificavel).map(ClienteDaRota::contrato)
                .collect(Collectors.toSet());
        List<ClienteOcupado> ocupados = contratos.isEmpty() ? List.of()
                : noBanco(() -> clientesEmEvento.ocupados(contratos));
        Map<Long, ClienteOcupado> bloqueios = new HashMap<>();
        ocupados.forEach(ocupado -> bloqueios.putIfAbsent(ocupado.contrato(), ocupado));
        Map<Boolean, List<ClienteDaRota>> separados = todos.stream()
                .collect(Collectors.partitioningBy(c -> bloqueios.containsKey(c.contrato())));
        return new Selecao(separados.get(false), separados.get(true), bloqueios,
                ocupados.stream().map(ClienteOcupado::protocolo).distinct().toList());
    }

    private void abrirPontos(Evento evento, String chave) {
        for (PontoDTO ponto : evento.pedido().accessPoints()) {
            String ap = ponto.code().trim();
            // So os splitters deste ponto: se outro falhar, os dele ficam livres para uma nova tentativa.
            HistoricoAberturaDTO historico = historico(evento, splitters(evento.pedido(), Set.of(ap)), List.of(),
                    new Situacao(titulo(evento.pedido(), ponto), evento.selecao().notificaveis(ap).size(), false, null));
            try {
                JsonNode resposta = abertura.abrir(new AbrirMassivaInputDTO(ap, corpoVoalle(evento, ponto), historico),
                        chave == null ? null : chave + ":" + ap);
                evento.abertos().add(new Aberto(ponto, AberturaMassivaService.lerProtocolo(resposta),
                        resposta.path("data").path("response").path("message").asText("")));
            } catch (MassivaOperacaoException e) {
                log.error("Ponto de acesso {} nao foi aberto", ap, e);
                evento.falhas().add(new FalhaDTO(ap, e.getMessage()));
            }
        }
    }

    private JsonNode corpoVoalle(Evento evento, PontoDTO ponto) {
        JsonNode corpo = ponto.voalle().deepCopy();
        if (evento.pedido().refreshAffectedCount() && corpo.path("assignment") instanceof ObjectNode assignment) {
            assignment.put("description", TextosDaAbertura.comContagem(assignment.path("description").asText(""),
                    (int) evento.selecao().total(ponto.code().trim())));
        }
        return corpo;
    }

    private AbrirEventoOutputDTO completar(Evento evento, String chave) {
        if (!evento.falhas().isEmpty()) {
            evento.avisos().add(ABERTURA_PARCIAL);
        }
        AbrirEventoInputDTO pedido = evento.pedido();
        long clientes = evento.abertos().stream().mapToLong(a -> evento.selecao().notificaveis(a.ap()).size()).sum();
        long excluidos = contarExcluidos(evento);
        if (clientes == 0 && pedido.infra() != null) {
            evento.avisos().add("O protocolo de infraestrutura (" + pedido.infra().label()
                    + ") não foi aberto: nenhum cliente novo foi afetado.");
        }
        if (clientes == 0 && excluidos == 0 && !pedido.keepOpenWithoutClients()) {
            return encerrarSemClientes(evento);
        }
        if (clientes == 0 && excluidos > 0) {
            evento.avisos().add("Todos os " + excluidos + " clientes da seleção já fazem parte de outro evento aberto "
                    + "(protocolo " + juntar(evento.selecao().outrosEventos())
                    + "). Esta massiva foi aberta sem clientes próprios.");
        }
        int registrados = 0;
        for (Aberto aberto : evento.abertos()) {
            registrados += registrarClientes(evento, aberto, clientes > 0);
        }
        Protocolo infra = clientes > 0 && pedido.infra() != null ? abrirInfra(evento, chave) : null;
        completarHistorico(evento, evento.abertos(), infra, false);
        return resposta(evento, clientes > 0 ? registrados : null, null, infra);
    }

    private static long contarExcluidos(Evento evento) {
        return evento.abertos().stream().flatMap(a -> evento.selecao().excluidos(a.ap()).stream())
                .map(ClienteDaRota::contrato).distinct().count();
    }

    /** Sem ninguem para avisar, cada protocolo aberto e encerrado; o que nao puder ser continua aberto nos dois lados. */
    private AbrirEventoOutputDTO encerrarSemClientes(Evento evento) {
        List<Aberto> encerrados = new ArrayList<>();
        List<Aberto> aindaAbertos = new ArrayList<>();
        for (Aberto aberto : evento.abertos()) {
            if (encerrar(evento, aberto)) {
                encerrados.add(aberto);
            } else {
                aindaAbertos.add(aberto);
            }
        }
        completarHistorico(evento, encerrados, null, true);
        completarHistorico(evento, aindaAbertos, null, false);
        return resposta(evento, null, aindaAbertos.isEmpty() ? true : null, null);
    }

    private boolean encerrar(Evento evento, Aberto aberto) {
        if (!aberto.completo()) {
            evento.avisos().add("AP " + aberto.ap() + ": sem clientes na seleção, mas a Voalle não informou protocolo e "
                    + "assignment para encerrar automaticamente.");
            return false;
        }
        try {
            finalizacao.finalizar(new FinalizarMassivaInputDTO(ModoFinalizacao.ENCERRAR, aberto.ids().protocol(),
                    aberto.ids().assignmentId(), SEM_CLIENTES, null, null, null, null, null, null, null))
                    .ifPresent(evento.avisos()::add);
            return true;
        } catch (MassivaOperacaoException e) {
            evento.avisos().add("AP " + aberto.ap() + ": aberta sem clientes na seleção, e o encerramento automático "
                    + "falhou. " + e.getMessage());
            return false;
        }
    }

    /** @return quantos afetados foram registrados */
    private int registrarClientes(Evento evento, Aberto aberto, boolean eventoTemClientes) {
        if (!aberto.completo()) {
            if (eventoTemClientes) {
                evento.avisos().add("AP " + aberto.ap() + ": a Voalle não informou protocolo e assignment — "
                        + "afetados não registrados.");
            }
            return 0;
        }
        List<ClienteDaRota> clientes = evento.selecao().notificaveis(aberto.ap());
        Set<Long> recusados = new HashSet<>();
        int registrados = 0;
        if (!clientes.isEmpty()) {
            try {
                JsonNode resposta = atualizacao.registrarAfetados(afetados(evento.pedido(), aberto, clientes));
                if (resposta != null) {
                    resposta.path("data").path("skippedContractIds").forEach(id -> recusados.add(id.asLong()));
                }
                registrados = clientes.size() - recusados.size();
            } catch (MassivaOperacaoException e) {
                evento.avisos().add("AP " + aberto.ap() + ": " + e.getMessage());
            }
        } else if (eventoTemClientes && evento.selecao().excluidos(aberto.ap()).isEmpty()) {
            evento.avisos().add("AP " + aberto.ap() + ": nenhum cliente com PPPoE e contrato neste ponto.");
        }
        registrarExcluidos(evento, aberto,
                Stream.concat(evento.selecao().excluidos(aberto.ap()).stream(),
                        clientes.stream().filter(c -> recusados.contains(c.contrato()))).toList());
        return registrados;
    }

    private AfetadosInputDTO afetados(AbrirEventoInputDTO pedido, Aberto aberto, List<ClienteDaRota> clientes) {
        String motivo = TextosDaAbertura.motivo(pedido.description());
        String previsao = HorarioBrasilia.escrever(HorarioBrasilia.ler(pedido.finalDate()));
        String agora = HorarioBrasilia.escrever(HorarioBrasilia.agora());
        String autor = autor(pedido.operatorEmail());
        List<Map<String, Object>> linhas = clientes.stream().map(c -> Resposta.mapa("pppoe", c.pppoe(),
                "protocol", aberto.ids().protocol(), "reason", motivo, "finishDate", previsao, "created", agora,
                "createdBy", autor, "contractId", c.contrato())).toList();
        Map<String, Object> corpo = Resposta.mapa("usuarioAfetadoEntities", linhas,
                "assignmentId", aberto.ids().assignmentId());
        if (pedido.includeConflictingClients()) {
            corpo.put("includeConflicting", true);
        }
        return new AfetadosInputDTO(aberto.ids().protocol(), aberto.ids().assignmentId(),
                clientes.stream().map(c -> new ClienteDTO(c.pppoe(), c.contrato())).toList(),
                objectMapper.valueToTree(corpo));
    }

    /** Alimenta a fila de reinclusao: se o outro evento fechar antes, o cliente volta a ser avisado por este. */
    private void registrarExcluidos(Evento evento, Aberto aberto, List<ClienteDaRota> clientes) {
        Map<Long, ClienteExcluido> porContrato = new LinkedHashMap<>();
        for (ClienteDaRota cliente : clientes) {
            ClienteOcupado outro = evento.selecao().bloqueios().get(cliente.contrato());
            porContrato.putIfAbsent(cliente.contrato(), new ClienteExcluido(cliente.contrato(), cliente.pppoe(),
                    cliente.corporativo(), outro == null ? null : outro.protocolo(), tipo(outro)));
        }
        try {
            clientesEmEvento.registrarExcluidos(aberto.ids().protocol(), aberto.ids().assignmentId(),
                    evento.pedido().description().trim(), HorarioBrasilia.ler(evento.pedido().finalDate()),
                    List.copyOf(porContrato.values()));
        } catch (DataAccessException e) {
            log.error("Clientes de fora da massiva {} nao registrados", aberto.ids().protocol(), e);
            evento.avisos().add("AP " + aberto.ap() + ": os " + porContrato.size() + " clientes que já estavam em outro "
                    + "evento não foram registrados para reinclusão.");
        }
    }

    private static String tipo(ClienteOcupado outro) {
        if (outro == null) {
            return null;
        }
        return outro.gmud() ? "gmud" : "massiva";
    }

    /** Uma infra por evento. Falha vira aviso: a massiva ja esta aberta. */
    private Protocolo abrirInfra(Evento evento, String chave) {
        InfraDTO infra = evento.pedido().infra();
        String naoAberta = "Protocolo de infraestrutura (" + infra.label() + ") não foi aberto: ";
        boolean backbone = TextosDaAbertura.BACKBONE.equals(infra.type());
        String site = infra.siteCode() == null ? "" : infra.siteCode().trim();
        if (backbone && site.isEmpty()) {
            evento.avisos().add(naoAberta + "selecione o Site (obrigatório para Backbone). A massiva foi aberta.");
            return null;
        }
        List<Long> massivas = evento.abertos().stream().map(a -> a.ids().protocol()).filter(Objects::nonNull).toList();
        if (massivas.isEmpty()) {
            evento.avisos().add(naoAberta + "a Voalle não informou o número da massiva.");
            return null;
        }
        JsonNode modelo = evento.abertos().getFirst().ponto().voalle();
        Map<String, Object> corpo = Resposta.mapa("infraType", infra.type(), "personId", modelo.path("personId"),
                "authenticationAccessPointCode", evento.abertos().getFirst().ap());
        if (backbone) {
            corpo.put("authenticationSiteCode", site);
        }
        corpo.put("assignment", Resposta.mapa("title", "Infra - " + infra.label(),
                "description", TextosDaAbertura.descricaoInfra(infra, dadosInfra(evento, massivas.getFirst())),
                "finalDate", modelo.path("assignment").path("finalDate")));
        try {
            return AberturaMassivaService.lerProtocolo(abertura.abrirInfra(
                    new AbrirInfraInputDTO(massivas, objectMapper.valueToTree(corpo)),
                    chave == null ? null : chave + ":infra"));
        } catch (MassivaOperacaoException e) {
            log.warn("Infra das massivas {} nao foi aberta", massivas, e);
            evento.avisos().add(naoAberta + e.getMessage() + " A massiva foi aberta.");
            return null;
        }
    }

    private static DadosInfra dadosInfra(Evento evento, Long massiva) {
        AbrirEventoInputDTO pedido = evento.pedido();
        Set<String> abertos = evento.abertos().stream().map(Aberto::ap).collect(Collectors.toSet());
        List<PonAfetada> pons = pedido.rotas().stream().filter(rota -> abertos.contains(rota.apCode().trim()))
                .map(rota -> new PonAfetada(rota.apCode(), rota.apDisplayTitle(), rota.slot(), rota.port(),
                        rota.splittersDaRota().stream().map(SplitterDTO::label).filter(Objects::nonNull)
                                .map(String::trim).filter(r -> !r.isEmpty()).collect(Collectors.joining(", ")),
                        clientesDaPon(evento, rota)))
                .toList();
        return new DadosInfra(massiva, pons, pedido.operatorName(), HorarioBrasilia.ler(pedido.eventStart()),
                HorarioBrasilia.ler(pedido.eventIdentifiedAt()));
    }

    private static long clientesDaPon(Evento evento, RotaDTO rota) {
        SlotPon pon = new SlotPon(rota.slot(), rota.port());
        return evento.selecao().notificaveis(rota.apCode().trim()).stream().filter(c -> pon.equals(c.pon())).count();
    }

    private void completarHistorico(Evento evento, List<Aberto> abertos, Protocolo infra, boolean encerrada) {
        if (abertos.isEmpty()) {
            return;
        }
        Set<String> pontos = evento.abertos().stream().map(Aberto::ap).collect(Collectors.toSet());
        List<ResultadoDTO> resultados = abertos.stream().map(a -> new ResultadoDTO(a.ids().protocol(),
                a.ids().assignmentId(), a.ap(), titulo(evento.pedido(), a.ponto()),
                evento.selecao().notificaveis(a.ap()).size())).toList();
        try {
            abertura.completarHistorico(historico(evento, splitters(evento.pedido(), pontos), resultados,
                    new Situacao(titulo(evento.pedido(), abertos.getFirst().ponto()), null, encerrada, infra)));
        } catch (DataAccessException | TransactionException | IllegalStateException e) {
            log.error("Historico das massivas {} nao foi completado", resultados, e);
            evento.avisos().add(HISTORICO_INCOMPLETO);
        }
    }

    private record Situacao(String titulo, Integer afetados, boolean encerrada, Protocolo infra) {
    }

    /** Sem {@code resultados} e a gravacao que acompanha a abertura de um ponto: a linha nasce incompleta. */
    private static HistoricoAberturaDTO historico(Evento evento, List<SplitterDTO> splitters,
                                                  List<ResultadoDTO> resultados, Situacao situacao) {
        AbrirEventoInputDTO pedido = evento.pedido();
        Protocolo infra = situacao.infra();
        return new HistoricoAberturaDTO(pedido.operatorEmail(), situacao.titulo(), splitters, resultados,
                situacao.afetados(), pedido.finalDate(), pedido.eventIdentifiedAt(), pedido.eventStart(), null,
                situacao.encerrada(), null, null, infra == null ? null : infra.protocol(),
                infra == null ? null : infra.assignmentId(), pedido.identifiedBy(), !resultados.isEmpty());
    }

    private static AbrirEventoOutputDTO resposta(Evento evento, Integer registrados, Boolean encerrada,
                                                 Protocolo infra) {
        long excluidos = contarExcluidos(evento);
        return new AbrirEventoOutputDTO(
                evento.abertos().stream().map(a -> new AbertoDTO(a.ap(), a.ids().protocol(), a.ids().assignmentId(),
                        a.mensagem())).toList(),
                List.copyOf(evento.falhas()), registrados, encerrada,
                evento.avisos().isEmpty() ? null : String.join("\n", evento.avisos()),
                infra == null ? null : infra.protocol(), infra == null ? null : infra.assignmentId(),
                excluidos == 0 ? null : (int) excluidos, excluidos == 0 ? null : evento.selecao().outrosEventos());
    }

    /** @param pontos so as rotas destes pontos de acesso; nulo para todas */
    private static List<SplitterDTO> splitters(AbrirEventoInputDTO pedido, Set<String> pontos) {
        Map<String, SplitterDTO> porCodigo = new LinkedHashMap<>();
        pedido.rotas().stream().filter(rota -> pontos == null || pontos.contains(rota.apCode().trim()))
                .flatMap(rota -> rota.splittersDaRota().stream())
                .filter(splitter -> splitter.code() != null && !splitter.code().isBlank())
                .forEach(splitter -> porCodigo.putIfAbsent(splitter.code().trim(), splitter));
        return List.copyOf(porCodigo.values());
    }

    private static String titulo(AbrirEventoInputDTO pedido, PontoDTO ponto) {
        if (ponto.title() != null && !ponto.title().isBlank()) {
            return ponto.title().trim();
        }
        return pedido.rotas().stream().filter(rota -> rota.apCode().trim().equals(ponto.code().trim()))
                .map(RotaDTO::apDisplayTitle).filter(t -> t != null && !t.isBlank()).findFirst().orElse(ponto.code());
    }

    private static String autor(String email) {
        String limpo = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (limpo.isEmpty()) {
            return "sistema";
        }
        int arroba = limpo.indexOf('@');
        return arroba > 0 ? limpo.substring(0, arroba) : limpo;
    }

    private static String juntar(List<Long> protocolos) {
        return protocolos.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    private static <T> T noBanco(Supplier<T> consulta) {
        try {
            return consulta.get();
        } catch (DataAccessException | TransactionException e) {
            throw new MassivaOperacaoException(Codigo.BANCO_INDISPONIVEL,
                    "O banco do Splitters está indisponível. Nada foi aberto na Voalle.", e);
        }
    }
}
