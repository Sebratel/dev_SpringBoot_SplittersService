package br.com.sebratel.splitters.painel.catalogo;

/** Nota de 0 a 100 da fila de prioridade: ocupacao (45), recorrencia (20), impacto (15) e massiva aberta (20). */
public record PontuacaoOperacional(long score, String tone, String label) {

    private static final int CRITICO = 70;
    private static final int ATENCAO = 40;

    public static PontuacaoOperacional calcular(double ocupadas, double capacidade, long massivas, long abertas,
                                                long afetados) {
        double uso = capacidade > 0 ? ocupadas / capacidade * 100 : 0;
        double pontos = limitar(uso * 0.45, 45)
                + limitar(massivas * 5.0, 20)
                + limitar(Math.log10(Math.max(1, afetados + 1)) * 8, 15)
                + (abertas > 0 ? 20 : 0);
        long score = Math.round(limitar(pontos, 100));
        if (score >= CRITICO) {
            return new PontuacaoOperacional(score, "critical", "Crítico");
        }
        return score >= ATENCAO
                ? new PontuacaoOperacional(score, "attention", "Atenção")
                : new PontuacaoOperacional(score, "ok", "Estável");
    }

    private static double limitar(double valor, double maximo) {
        return Math.min(maximo, Math.max(0, valor));
    }
}
