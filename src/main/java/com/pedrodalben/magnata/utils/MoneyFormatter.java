package com.pedrodalben.magnata.utils;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Utilitário para formatação de valores monetários
 */
public class MoneyFormatter {

    private static final DecimalFormat BRAZILIAN_FORMAT;
    private static final DecimalFormat US_FORMAT;

    static {
        // Formato brasileiro: 1.234.567,89
        DecimalFormatSymbols brazilianSymbols = new DecimalFormatSymbols(new Locale("pt", "BR"));
        brazilianSymbols.setGroupingSeparator('.');
        brazilianSymbols.setDecimalSeparator(',');
        BRAZILIAN_FORMAT = new DecimalFormat("#,##0.00", brazilianSymbols);

        // Formato americano: 1,234,567.89
        DecimalFormatSymbols usSymbols = new DecimalFormatSymbols(Locale.US);
        usSymbols.setGroupingSeparator(',');
        usSymbols.setDecimalSeparator('.');
        US_FORMAT = new DecimalFormat("#,##0.00", usSymbols);
    }

    /**
     * Formata um valor monetário baseado no locale
     * @param amount Valor a ser formatado
     * @param locale Locale atual (pt-BR ou en-US)
     * @return Valor formatado com separadores
     */
    public static String format(double amount, String locale) {
        if (locale != null && locale.startsWith("pt")) {
            return BRAZILIAN_FORMAT.format(amount);
        } else {
            return US_FORMAT.format(amount);
        }
    }

    /**
     * Formata um valor monetário no formato brasileiro (padrão)
     * @param amount Valor a ser formatado
     * @return Valor formatado: 1.234.567,89
     */
    public static String formatBrazilian(double amount) {
        return BRAZILIAN_FORMAT.format(amount);
    }

    /**
     * Formata um valor monetário no formato americano
     * @param amount Valor a ser formatado
     * @return Valor formatado: 1,234,567.89
     */
    public static String formatUS(double amount) {
        return US_FORMAT.format(amount);
    }

    /**
     * Formata um valor monetário de forma compacta (K, M, B)
     * @param amount Valor a ser formatado
     * @param locale Locale atual
     * @return Valor formatado de forma compacta
     */
    public static String formatCompact(double amount, String locale) {
        if (amount >= 1_000_000_000) {
            return format(amount / 1_000_000_000, locale) + "B";
        } else if (amount >= 1_000_000) {
            return format(amount / 1_000_000, locale) + "M";
        } else if (amount >= 1_000) {
            return format(amount / 1_000, locale) + "K";
        } else {
            return format(amount, locale);
        }
    }

    /**
     * Remove formatação de um valor monetário
     * @param formattedAmount Valor formatado
     * @return Valor numérico
     */
    public static double parse(String formattedAmount) {
        if (formattedAmount == null || formattedAmount.trim().isEmpty()) {
            return 0.0;
        }

        // Remove símbolos de moeda e espaços
        String cleaned = formattedAmount.replaceAll("[R$\\s]", "");

        // Detectar formato brasileiro ou americano
        if (cleaned.contains(",") && cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
            // Formato brasileiro: 1.234.567,89
            cleaned = cleaned.replace(".", "").replace(",", ".");
        } else {
            // Formato americano: 1,234,567.89
            cleaned = cleaned.replace(",", "");
        }

        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }
}
