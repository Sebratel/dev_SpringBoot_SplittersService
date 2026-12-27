package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.support.Valores;

import java.time.LocalDateTime;
import java.util.List;

/** Ocupacao atual do splitter comparada com a de 7 e 30 dias atras. */
public record TendenciaSplitter(String label, double currentUsagePercent, double delta7d, double delta30d,
                                String capturedAt) {

    public static final TendenciaSplitter VAZIA = new TendenciaSplitter("Estavel", 0, 0, 0, null);

    public record Captura(LocalDateTime em, double uso) {
    }

    /** @param capturas da mais recente para a mais antiga */
    public static TendenciaSplitter calcular(List<Captura> capturas, LocalDateTime agora) {
        if (capturas.isEmpty()) {
            return VAZIA;
        }
        Captura atual = capturas.getFirst();
        double delta7 = Valores.arredondar(atual.uso() - usoEm(capturas, agora.minusDays(7)), 2);
        double delta30 = Valores.arredondar(atual.uso() - usoEm(capturas, agora.minusDays(30)), 2);
        return new TendenciaSplitter(rotulo(atual.uso(), delta7, delta30), atual.uso(), delta7, delta30,
                Valores.iso(Valores.instante(atual.em())));
    }

    /** Sem captura tao antiga, compara com a mais antiga que houver. */
    private static double usoEm(List<Captura> capturas, LocalDateTime limite) {
        return capturas.stream().filter(captura -> !captura.em().isAfter(limite)).findFirst()
                .orElse(capturas.getLast()).uso();
    }

    private static String rotulo(double uso, double delta7, double delta30) {
        if (uso >= 85 && delta30 >= 5) {
            return "Quase saturando";
        }
        if (delta30 >= 5 || delta7 >= 3) {
            return "Em crescimento";
        }
        return delta30 <= -5 || delta7 <= -3 ? "Em queda" : "Estavel";
    }
}
