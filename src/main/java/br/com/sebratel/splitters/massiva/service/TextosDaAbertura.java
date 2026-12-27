package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO.InfraDTO;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Textos que dependem do que so se sabe durante a abertura: quantos clientes e qual protocolo. */
final class TextosDaAbertura {

    static final String BACKBONE = "backbone";

    private static final Pattern AFETADOS = Pattern.compile("(👥 )?Clientes afetados:\\s*[^\\n]*");
    private static final Pattern AFETADOS_COM_ICONE = Pattern.compile("👥 Clientes afetados:\\s*[^\\n]*");
    private static final DateTimeFormatter EXIBICAO = DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm");
    private static final String LINHA_DUPLA = "═".repeat(39);
    private static final String LINHA = "─".repeat(39);
    private static final int MAX_MOTIVO = 2_000;

    private TextosDaAbertura() {
    }

    /** @param splitters titulos dos splitters da PON, separados por virgula */
    record PonAfetada(String apCode, String olt, int slot, int pon, String splitters, long clientes) {
    }

    record DadosInfra(Long massiva, List<PonAfetada> pons, String responsavel, LocalDateTime inicio,
                      LocalDateTime identificadoEm) {
    }

    static String comContagem(String descricao, int clientes) {
        boolean comIcone = AFETADOS_COM_ICONE.matcher(descricao).find();
        return (comIcone ? AFETADOS_COM_ICONE : AFETADOS).matcher(descricao).replaceFirst(
                Matcher.quoteReplacement((comIcone ? "👥 " : "") + "Clientes afetados: " + clientes));
    }

    static String motivo(String descricao) {
        String texto = descricao.trim().replaceAll("\\s+", " ");
        return texto.length() <= MAX_MOTIVO ? texto : texto.substring(0, MAX_MOTIVO - 1) + "…";
    }

    static String descricaoInfra(InfraDTO infra, DadosInfra dados) {
        long total = dados.pons().stream().mapToLong(PonAfetada::clientes).sum();
        List<String> linhas = new ArrayList<>();
        linhas.add("🔧 INFRAESTRUTURA — Massiva "
                + (dados.massiva() == null ? "(sem número)" : "nº " + dados.massiva()));
        linhas.add(LINHA_DUPLA);
        if (BACKBONE.equals(infra.type())) {
            backbone(linhas, dados, total);
        } else {
            ctos(linhas, infra, dados.pons(), total);
        }
        return String.join("\n", linhas);
    }

    private static void backbone(List<String> linhas, DadosInfra dados, long total) {
        linhas.add("📡 OLT / Placa(s) / PON(s) afetadas:");
        for (PonAfetada pon : dados.pons()) {
            linhas.add("   • " + olt(pon) + " / Placa " + pon.slot() + " / PON " + pon.pon());
        }
        linhas.add(LINHA);
        linhas.add("👥 Clientes afetados: " + total);
        if (!limpo(dados.responsavel()).isEmpty()) {
            linhas.add("🙋 Responsável pela identificação: " + limpo(dados.responsavel()));
        }
        if (dados.inicio() != null) {
            linhas.add("🕐 Início do evento: " + EXIBICAO.format(dados.inicio()));
        }
        if (dados.identificadoEm() != null) {
            linhas.add("🔎 Identificado às: " + EXIBICAO.format(dados.identificadoEm()));
        }
    }

    private static void ctos(List<String> linhas, InfraDTO infra, List<PonAfetada> pons, long total) {
        String sinal = "cto_sinal_alto".equals(infra.type()) ? limpo(infra.signalDbm()) : "";
        String avaria = "cto_avariada".equals(infra.type()) ? limpo(infra.avaria()) : "";
        boolean sinalPorCto = sinal.contains("\n");
        for (int i = 0; i < pons.size(); i++) {
            PonAfetada pon = pons.get(i);
            if (i > 0) {
                linhas.add(LINHA);
            }
            linhas.add("📍 " + pon.apCode() + " · 📡 " + olt(pon) + " / Placa " + pon.slot() + " / Porta " + pon.pon()
                    + " · 👥 " + pon.clientes() + (sinal.isEmpty() || sinalPorCto ? "" : " · 📶 " + comUnidade(sinal)));
            if (!limpo(pon.splitters()).isEmpty()) {
                linhas.add("   🧷 Splitter: " + limpo(pon.splitters()));
            }
            if (!avaria.isEmpty()) {
                linhas.add("   🔨 Avaria: " + avaria);
            }
        }
        if (sinalPorCto) {
            linhas.add(LINHA);
            linhas.add("📶 Sinal aferido por CTO:");
            sinal.lines().map(String::trim).filter(linha -> !linha.isEmpty()).forEach(l -> linhas.add("   • " + l));
        }
        linhas.add(LINHA);
        linhas.add("📊 Total: " + pons.size() + " CTO(s) · " + total + " clientes afetados");
    }

    private static String comUnidade(String sinal) {
        return sinal.toLowerCase(Locale.ROOT).contains("dbm") ? sinal : sinal + " dBm";
    }

    private static String olt(PonAfetada pon) {
        String olt = limpo(pon.olt());
        return olt.isEmpty() ? "—" : olt;
    }

    private static String limpo(String texto) {
        return texto == null ? "" : texto.trim();
    }
}
