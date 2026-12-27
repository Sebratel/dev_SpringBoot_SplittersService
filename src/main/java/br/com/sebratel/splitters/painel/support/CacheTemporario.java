package br.com.sebratel.splitters.painel.support;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Cache em memoria com validade. Chamadas simultaneas da mesma chave esperam um unico calculo, para a virada do cache
 * nao disparar a mesma consulta pesada varias vezes. Falha nao fica guardada.
 */
public class CacheTemporario<K, V> {

    public record Resultado<V>(boolean emCache, V valor) {
    }

    private record Entrada<V>(long em, V valor) {
    }

    private final long validadeNanos;
    private final Map<K, Entrada<V>> prontos = new ConcurrentHashMap<>();
    private final Map<K, CompletableFuture<V>> emCurso = new ConcurrentHashMap<>();

    public CacheTemporario(Duration validade) {
        this.validadeNanos = validade.toNanos();
    }

    public Resultado<V> obter(K chave, boolean forcar, Supplier<V> calculo) {
        Entrada<V> pronto = prontos.get(chave);
        if (!forcar && pronto != null && valida(pronto)) {
            return new Resultado<>(true, pronto.valor());
        }
        CompletableFuture<V> meu = new CompletableFuture<>();
        CompletableFuture<V> outro = emCurso.putIfAbsent(chave, meu);
        if (outro != null) {
            return new Resultado<>(false, esperar(outro));
        }
        try {
            V valor = calculo.get();
            prontos.values().removeIf(entrada -> !valida(entrada));
            prontos.put(chave, new Entrada<>(System.nanoTime(), valor));
            meu.complete(valor);
            return new Resultado<>(false, valor);
        } catch (RuntimeException e) {
            meu.completeExceptionally(e);
            throw e;
        } finally {
            emCurso.remove(chave, meu);
            // Sem efeito se ja concluiu; evita deixar quem espera preso se algo inesperado escapar.
            meu.completeExceptionally(new IllegalStateException("calculo interrompido"));
        }
    }

    private boolean valida(Entrada<V> entrada) {
        return System.nanoTime() - entrada.em() < validadeNanos;
    }

    private static <V> V esperar(CompletableFuture<V> futuro) {
        try {
            return futuro.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException causa) {
                throw causa;
            }
            throw e;
        }
    }
}
