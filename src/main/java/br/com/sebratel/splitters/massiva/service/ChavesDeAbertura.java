package br.com.sebratel.splitters.massiva.service;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * O massivas-service guarda por 2 minutos a resposta de cada {@code Idempotency-Key}. Quando um protocolo e
 * desfeito, a chave dele precisa mudar: senao a nova tentativa receberia de volta o protocolo ja cancelado.
 */
@Component
public class ChavesDeAbertura {

    private static final Duration VALIDADE = Duration.ofMinutes(10);

    private record Troca(int geracao, Instant em) {
    }

    private final Map<String, Troca> trocas = new ConcurrentHashMap<>();

    public String atual(String chave) {
        Troca troca = chave == null ? null : trocas.get(chave);
        return troca == null ? chave : chave + ":r" + troca.geracao();
    }

    public void descartar(String chave) {
        if (chave == null) {
            return;
        }
        Instant agora = Instant.now();
        trocas.values().removeIf(troca -> troca.em().plus(VALIDADE).isBefore(agora));
        trocas.merge(chave, new Troca(1, agora), (antiga, nova) -> new Troca(antiga.geracao() + 1, agora));
    }
}
