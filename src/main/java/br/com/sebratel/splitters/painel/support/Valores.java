package br.com.sebratel.splitters.painel.support;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.text.Collator;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conversoes com as mesmas regras do JavaScript de origem, para as respostas nao mudarem. */
public final class Valores {

    public static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter PAREDE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'-03:00'");
    private static final Pattern INTEIRO = Pattern.compile("^\\s*([+-]?\\d+)");
    private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");

    private Valores() {
    }

    public static String texto(Object valor) {
        return valor == null ? "" : valor.toString().trim();
    }

    public static String textoOuNulo(Object valor) {
        String texto = texto(valor);
        return texto.isEmpty() ? null : texto;
    }

    /** Texto de um campo do corpo; objeto, lista e nulo viram vazio. */
    public static String texto(JsonNode campo) {
        return campo == null || !campo.isValueNode() || campo.isNull() ? "" : campo.asText().trim();
    }

    public static String textoOuNulo(JsonNode campo) {
        String texto = texto(campo);
        return texto.isEmpty() ? null : texto;
    }

    public static Double numeroOuNulo(Object valor) {
        if (valor instanceof Number numero) {
            return Double.isFinite(numero.doubleValue()) ? numero.doubleValue() : null;
        }
        String texto = texto(valor);
        if (texto.isEmpty()) {
            return null;
        }
        try {
            double numero = Double.parseDouble(texto);
            return Double.isFinite(numero) ? numero : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static double numero(Object valor) {
        Double numero = numeroOuNulo(valor);
        return numero == null ? 0 : numero;
    }

    public static long inteiro(Object valor) {
        return (long) numero(valor);
    }

    public static Long inteiroOuNulo(Object valor) {
        Double numero = numeroOuNulo(valor);
        return numero == null ? null : numero.longValue();
    }

    /** {@code parseInt}: aceita texto depois do numero ("3-6" vira 3); {@code null} se nao comeca por numero. */
    public static Integer lerInteiro(Object valor) {
        Matcher matcher = INTEIRO.matcher(valor == null ? "" : valor.toString());
        if (!matcher.find()) {
            return null;
        }
        try {
            return Integer.valueOf(matcher.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static int inteiroPositivo(String valor, int padrao) {
        Integer lido = lerInteiro(valor);
        return lido != null && lido > 0 ? lido : padrao;
    }

    /** Protocolo ou assignment vindo do corpo, como numero ou texto. */
    public static Long idPositivo(JsonNode campo) {
        String texto = texto(campo);
        if (!texto.matches("\\d{1,18}")) {
            return null;
        }
        long id = Long.parseLong(texto);
        return id > 0 ? id : null;
    }

    public static double arredondar(double valor, int casas) {
        return BigDecimal.valueOf(valor).setScale(casas, RoundingMode.HALF_UP).doubleValue();
    }

    /** Itens separados por virgula, sem vazios. */
    public static List<String> csv(String valor) {
        return csv(valor, ",");
    }

    public static List<String> csv(String valor, String separador) {
        if (valor == null) {
            return List.of();
        }
        return Arrays.stream(valor.split(separador)).map(String::trim).filter(item -> !item.isEmpty()).toList();
    }

    /** Textos distintos de uma lista JSON; {@code null} se o campo nao e lista. */
    public static List<String> textos(JsonNode lista) {
        if (lista == null || !lista.isArray()) {
            return null;
        }
        Set<String> itens = new LinkedHashSet<>();
        for (JsonNode item : lista) {
            String texto = texto(item);
            if (!texto.isEmpty()) {
                itens.add(texto);
            }
        }
        return new ArrayList<>(itens);
    }

    public static String semAcento(String valor) {
        return ACENTOS.matcher(Normalizer.normalize(valor, Normalizer.Form.NFD)).replaceAll("");
    }

    /** Ordem alfabetica do portugues; um comparador novo por uso (Collator nao e seguro entre threads). */
    public static Comparator<String> ordemAlfabetica() {
        Collator collator = Collator.getInstance(Locale.of("pt", "BR"));
        return collator::compare;
    }

    public static String iso(Instant instante) {
        return instante == null ? null : ISO.format(instante);
    }

    public static String agoraIso() {
        return iso(Instant.now());
    }

    public static Instant instante(LocalDateTime parede) {
        return parede == null ? null : parede.atZone(BRASILIA).toInstant();
    }

    /** Horario de Brasilia do instante, como o MariaDB guarda. */
    public static LocalDateTime parede(Instant instante) {
        return instante == null ? null : LocalDateTime.ofInstant(instante, BRASILIA);
    }

    /** DATETIME lido do MariaDB, em qualquer das formas que o driver devolve. */
    public static LocalDateTime parede(Object coluna) {
        if (coluna instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        return coluna instanceof LocalDateTime dataHora ? dataHora : null;
    }

    /** DATETIME do historico de massivas: horario de parede com o fuso de Brasilia. */
    public static String isoBrasilia(Object coluna) {
        LocalDateTime dataHora = parede(coluna);
        return dataHora == null ? null : PAREDE.format(dataHora);
    }

    /** {@code new Date(texto)} para os formatos ISO: so data e UTC; data e hora sem fuso e Brasilia. */
    public static Instant lerData(String valor) {
        String texto = valor == null ? "" : valor.trim();
        if (texto.isEmpty()) {
            return null;
        }
        try {
            if (texto.length() == 10) {
                return LocalDate.parse(texto).atStartOfDay(ZoneOffset.UTC).toInstant();
            }
            // "+" sem escape na query string chega como espaco.
            String iso = texto.replaceFirst("^(\\d{4}-\\d{2}-\\d{2}) ", "$1T").replaceFirst(" (\\d{2}:\\d{2})$", "+$1");
            if (iso.matches(".*(Z|[+-]\\d{2}:\\d{2})$") && iso.contains("T")) {
                return OffsetDateTime.parse(iso).toInstant();
            }
            return instante(LocalDateTime.parse(iso));
        } catch (DateTimeException e) {
            return null;
        }
    }
}
