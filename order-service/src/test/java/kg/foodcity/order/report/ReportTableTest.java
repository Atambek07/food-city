package kg.foodcity.order.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** CSV отчёта: кавычки по RFC 4180 и защита от формул Excel (CSV-инъекция через название блюда). */
class ReportTableTest {

    @Test
    void quotesAndFormulaGuard() {
        ReportTable table = new ReportTable(List.of("dish", "qty"), List.of(
                List.of("=HYPERLINK(\"http://evil\")", "1"),
                List.of("+7 соусов", "2"),
                List.of("@SUM(A1)", "3"),
                List.of("-хит-", "-50.00"),
                List.of("Лагман, большой", "4")));

        assertThat(table.toCsv()).isEqualTo("﻿dish,qty\r\n"
                + "\"'=HYPERLINK(\"\"http://evil\"\")\",1\r\n"
                + "'+7 соусов,2\r\n"
                + "'@SUM(A1),3\r\n"
                + "'-хит-,-50.00\r\n"
                + "\"Лагман, большой\",4\r\n");
    }
}
