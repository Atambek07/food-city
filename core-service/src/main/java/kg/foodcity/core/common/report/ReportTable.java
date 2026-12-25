package kg.foodcity.core.common.report;

import java.util.List;

/** Таблица отчёта (копия order-service, у сервисов нет общей библиотеки) (схема {@code ReportTable}): имена колонок и строки, все значения строками (деньги — «350.00»). */
public record ReportTable(List<String> columns, List<List<String>> rows) {

    /** CSV для Excel: BOM UTF-8, запятая, CRLF; значение с запятой, кавычкой или переводом строки — в кавычках. */
    public String toCsv() {
        StringBuilder csv = new StringBuilder("﻿");
        line(csv, columns);
        rows.forEach(row -> line(csv, row));
        return csv.toString();
    }

    private static void line(StringBuilder csv, List<String> values) {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                csv.append(',');
            }
            String v = safe(values.get(i));
            csv.append(v.matches("(?s).*[,\"\r\n].*") ? '"' + v.replace("\"", "\"\"") + '"' : v);
        }
        csv.append("\r\n");
    }

    /**
     * Защита от CSV-инъекции: текст, который Excel принял бы за формулу (=, +, @, - не перед числом; таб и CR
     * в начале), получает апостроф. Числа вроде «-50.00» не трогаем.
     */
    static String safe(String value) {
        if (value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        boolean formula = first == '=' || first == '+' || first == '@' || first == '\t' || first == '\r'
                || (first == '-' && !value.matches("-\\d+(\\.\\d+)?"));
        return formula ? "'" + value : value;
    }
}
