package br.com.sebratel.splitters.massiva.service;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** As colunas DATETIME do MariaDB guardam horario de parede de Brasilia, sem fuso. */
public final class HorarioBrasilia {

    private static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");
    private static final Pattern DATA_HORA =
            Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})[ T](\\d{2}:\\d{2})(:\\d{2})?.*$");

    private HorarioBrasilia() {
    }

    public static LocalDateTime agora() {
        return LocalDateTime.now(ZONA).truncatedTo(ChronoUnit.SECONDS);
    }

    /** Le os componentes escritos, ignorando fracao e fuso; {@code null} se nao for data e hora. */
    public static LocalDateTime ler(String valor) {
        if (valor == null) {
            return null;
        }
        Matcher matcher = DATA_HORA.matcher(valor.trim());
        if (!matcher.matches()) {
            return null;
        }
        String segundos = matcher.group(3) == null ? ":00" : matcher.group(3);
        try {
            return LocalDateTime.parse(matcher.group(1) + "T" + matcher.group(2) + segundos);
        } catch (DateTimeException e) {
            return null;
        }
    }

    public static String escrever(LocalDateTime dataHora) {
        return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").format(dataHora);
    }
}
