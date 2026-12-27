package br.com.sebratel.splitters.painel.massiva;

/** Massivas de um splitter. {@code affectedClientsTotal} e sempre 0: o cadastro guarda afetados por ocorrencia. */
public record EstatisticaMassiva(long totalTickets, long openTickets, long closedTickets, long affectedClientsTotal,
                                 String latestOpenedAt) {

    public static final EstatisticaMassiva VAZIA = new EstatisticaMassiva(0, 0, 0, 0, null);
}
