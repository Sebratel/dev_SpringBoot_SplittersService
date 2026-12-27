package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.support.Valores;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Grupo do motivo de cancelamento. {@code REDE} e a perda por qualidade, a que a manutencao pode evitar. */
enum CategoriaCancelamento {
    REDE, TECNICO, FINANCEIRO, PRE_INSTALACAO, MUDANCA, OPERACIONAL, OUTROS;

    private static final List<String> INSATISFACAO = List.of("insatisfacao com os servicos");
    private static final List<String> CONCORRENCIA = List.of("concorrencia", "outra operadora");

    /** A ordem importa: um motivo pode conter palavras de mais de um grupo. */
    private static final Map<CategoriaCancelamento, List<String>> TERMOS = new LinkedHashMap<>();

    static {
        TERMOS.put(OPERACIONAL, List.of("venda operacao", "venda em lote", "duplicad", "gerado duas vezes"));
        TERMOS.put(FINANCEIRO, List.of("falta de pagamento", "sem condicoes de pagar", "inadimplenc",
                "pendencia financeira"));
        TERMOS.put(MUDANCA, List.of("mudou", "mudanca de endereco", "nao atendemos"));
        TERMOS.put(TECNICO, List.of("inviabilidade tecnica", "motivo tecnico"));
        TERMOS.put(PRE_INSTALACAO, List.of("endereco com pendencia", "cpf com pendencia", "falta de contato",
                "desist"));
    }

    static CategoriaCancelamento de(Object motivo) {
        String texto = normalizar(motivo);
        if (contem(texto, INSATISFACAO) || contem(texto, CONCORRENCIA)) {
            return REDE;
        }
        return TERMOS.entrySet().stream().filter(grupo -> contem(texto, grupo.getValue()))
                .map(Map.Entry::getKey).findFirst().orElse(OUTROS);
    }

    /** Dentro de REDE: insatisfacao ou ida para a concorrencia. */
    static String submotivo(Object motivo) {
        return contem(normalizar(motivo), INSATISFACAO) ? "insatisfacao" : "concorrencia";
    }

    String chave() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Map<String, Object> zeradas() {
        Map<String, Object> contagem = new LinkedHashMap<>();
        Arrays.stream(values()).forEach(categoria -> contagem.put(categoria.chave(), 0L));
        return contagem;
    }

    private static String normalizar(Object motivo) {
        return Valores.semAcento(Valores.texto(motivo).toLowerCase(Locale.ROOT));
    }

    private static boolean contem(String texto, List<String> termos) {
        return termos.stream().anyMatch(texto::contains);
    }
}
