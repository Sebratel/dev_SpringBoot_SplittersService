package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository.Reservado;
import br.com.sebratel.splitters.painel.massiva.EventosAbertosRepository.SplitterOcupado;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Impede duas massivas abertas no mesmo splitter: confere as que ja estao abertas e reserva os splitters enquanto a
 * abertura acontece. O conflito com massiva e liberado com relato, que fica no log; com GMUD em execucao, so por
 * administrador.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TravaSplitterService {

    private static final int MAX_SPLITTERS = 500;
    private static final int MAX_TAMANHO_CODIGO = 190;
    private static final int MIN_JUSTIFICATIVA = 10;
    private static final int VALIDADE_SEGUNDOS = 600;
    private static final Pattern PREFIXO_SITE = Pattern.compile("^([A-Z]{2,6})-");

    private final EventosAbertosRepository repository;

    private record Conflitos(List<Map<String, Object>> massivas, List<Map<String, Object>> gmuds) {

        boolean vazio() {
            return massivas.isEmpty() && gmuds.isEmpty();
        }
    }

    public Map<String, Object> verificar(JsonNode corpo, boolean admin) {
        List<String> codigos = codigos(corpo);
        if (codigos.isEmpty()) {
            return Resposta.mapa("conflicts", List.of(), "gmudConflicts", List.of(), "canOverride", false);
        }
        Conflitos conflitos = conflitos(codigos, corpo);
        return Resposta.mapa("conflicts", conflitos.massivas(), "gmudConflicts", conflitos.gmuds(),
                "canOverride", admin);
    }

    public Map<String, Object> reservar(JsonNode corpo, boolean admin, String operador) {
        List<String> codigos = codigos(corpo);
        if (codigos.isEmpty()) {
            return Resposta.mapa("skipped", true, "token", null);
        }
        String justificativa = Valores.texto(corpo.path("justification"));
        Conflitos conflitos = conflitos(codigos, corpo);
        boolean liberado = corpo.path("override").asBoolean() && justificativa.length() >= MIN_JUSTIFICATIVA
                && (admin || conflitos.gmuds().isEmpty());
        if (!conflitos.vazio() && !liberado) {
            throw recusa("splitter_conflict", mensagem(conflitos), Resposta.mapa("conflicts", conflitos.massivas(),
                    "gmudConflicts", conflitos.gmuds(), "canOverride", admin));
        }
        String token = UUID.randomUUID().toString();
        List<Reservado> deOutros = repository.reservar(codigos, token, operador, VALIDADE_SEGUNDOS);
        if (!deOutros.isEmpty()) {
            throw recusa("splitter_locked", "Outra abertura está em andamento nos splitters: "
                    + deOutros.stream().map(Reservado::splitterCode).collect(Collectors.joining(", "))
                    + ". Aguarde alguns minutos e tente de novo.", Resposta.mapa("held", deOutros));
        }
        if (!conflitos.vazio()) {
            log.warn("Conflito de splitter liberado por {}: massivas {}, GMUDs {}, splitters {}, "
                            + "justificativa: {}", operador, protocolos(conflitos.massivas()),
                    protocolos(conflitos.gmuds()), codigos, justificativa);
        }
        return Resposta.mapa("token", token, "overridden", !conflitos.vazio());
    }

    public Map<String, Object> liberar(JsonNode corpo) {
        String token = Valores.texto(corpo.path("token"));
        return Resposta.mapa("released", token.isEmpty() ? 0 : repository.liberar(token));
    }

    private static PainelException recusa(String codigo, String mensagem, Map<String, Object> dados) {
        return new PainelException(HttpStatus.CONFLICT, codigo, mensagem, Map.of("data", dados), null);
    }

    private static List<String> codigos(JsonNode corpo) {
        List<String> codigos = Valores.textos(corpo.path("splitterCodes"));
        return codigos == null ? List.of() : codigos.stream()
                .filter(codigo -> codigo.length() <= MAX_TAMANHO_CODIGO).limit(MAX_SPLITTERS).toList();
    }

    private Conflitos conflitos(List<String> codigos, JsonNode corpo) {
        Map<Long, List<SplitterOcupado>> porProtocolo = repository.splittersOcupados(codigos).stream()
                .collect(Collectors.groupingBy(SplitterOcupado::protocolo, LinkedHashMap::new, Collectors.toList()));
        List<Map<String, Object>> massivas = new ArrayList<>();
        porProtocolo.forEach((protocolo, linhas) -> massivas.add(Resposta.mapa("protocol", protocolo,
                "title", linhas.getFirst().titulo(),
                "openedAt", Valores.iso(Valores.instante(linhas.getFirst().abertura())),
                "splitterCodes", linhas.stream().map(SplitterOcupado::splitter).distinct().toList())));
        return new Conflitos(massivas, gmudsNosSites(Valores.textos(corpo.path("splitterLabels"))));
    }

    /** O titulo do splitter e o POP da GMUD comecam pelo mesmo codigo de site ("SLE-C-1307..." e "SLECE"). */
    private List<Map<String, Object>> gmudsNosSites(List<String> rotulos) {
        List<String> prefixos = new ArrayList<>();
        for (String rotulo : rotulos == null ? List.<String>of() : rotulos) {
            Matcher matcher = PREFIXO_SITE.matcher(rotulo.toUpperCase(Locale.ROOT));
            if (matcher.find()) {
                prefixos.add(matcher.group(1));
            }
        }
        if (prefixos.isEmpty()) {
            return List.of();
        }
        try {
            return repository.gmudsNaJanela(LocalDateTime.now(Valores.BRASILIA)).stream().filter(gmud -> {
                String pop = Valores.texto(gmud.get("popSite")).toUpperCase(Locale.ROOT);
                return prefixos.stream().anyMatch(pop::startsWith);
            }).toList();
        } catch (DataAccessException e) {
            log.warn("GMUDs em execucao nao consultadas; a trava segue sem essa regra", e);
            return List.of();
        }
    }

    private static String mensagem(Conflitos conflitos) {
        List<String> partes = new ArrayList<>();
        if (!conflitos.gmuds().isEmpty()) {
            partes.add("Há GMUD em execução de rede de acesso no mesmo site: " + conflitos.gmuds().stream()
                    .map(g -> g.get("protocol") + " (" + g.get("popSite")
                            + (Valores.texto(g.get("tipo")).isEmpty() ? "" : ", " + g.get("tipo")) + ")")
                    .collect(Collectors.joining(", ")) + ".");
        }
        if (!conflitos.massivas().isEmpty()) {
            partes.add("Já existe massiva aberta no mesmo splitter: " + conflitos.massivas().stream()
                    .map(m -> m.get("protocol")
                            + (Valores.texto(m.get("title")).isEmpty() ? "" : " (" + m.get("title") + ")"))
                    .collect(Collectors.joining(", ")) + ".");
        }
        return String.join(" ", partes);
    }

    private static List<Object> protocolos(List<Map<String, Object>> eventos) {
        return eventos.stream().map(evento -> evento.get("protocol")).toList();
    }
}
