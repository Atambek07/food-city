import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Собирает демо-меню {@code seed/menu/*.json} из таблицы Бегимай (BK-10, ссылка на таблицу — в карточке BG-01 в Notion).
 * Нужен только JDK 21, как для backend; ничего ставить не надо.
 *
 * <pre>
 * 1. В таблице для каждого листа: Файл → Скачать → CSV. Назовите файлы kese.csv, tez-tez.csv, drinks.csv
 *    и положите в одну папку (не в репозиторий).
 * 2. Из корня репозитория: java seed/tools/BuildMenu.java &lt;папка с CSV&gt;
 * 3. Посмотрите git diff seed/menu и закоммитьте JSON.
 * </pre>
 *
 * Чего нет в таблице, задано здесь по решениям Атамбека в карточке BK-10: точки, часы, цеха категорий, время
 * готовки, KG-тексты вариантов. Строку, которую скрипт не понимает, он не пропускает молча, а останавливается
 * с номером строки таблицы.
 */
public class BuildMenu {

    /** Блок таблицы, который становится не блюдами, а группой MULTI у блюд другого раздела. */
    record SectionGroup(String nameKg, String nameRu, String forSection) {
    }

    record VenueSpec(String file, String slug, String nameKg, String nameRu, int sortOrder, String openTime,
            String closeTime, Function<String, String> station, Map<String, SectionGroup> sectionGroups) {
    }

    static final List<VenueSpec> VENUES = List.of(
            // ТЗ §1: KESE и Напитки 24/7, Tez Tez 10:00–24:00 каждый день
            new VenueSpec("kese.csv", "kese", "KESE Чайканасы", "KESE Чайкана", 1, "00:00", "24:00",
                    section -> switch (section) {
                        case "Салаты" -> "COLD";
                        case "Шаурма и гамбургеры" -> "GRILL";
                        case "Хлебные изделия", "Десерты" -> "BAKERY";
                        default -> "HOT";
                    },
                    // ТЗ §1: соусы — добавка к шаурме и гамбургерам, отдельными блюдами не грузим
                    Map.of("Соусы", new SectionGroup("Соустар", "Соусы", "Шаурма и гамбургеры"))),
            new VenueSpec("tez-tez.csv", "tez-tez", "Tez Tez Pizza", "Tez Tez Pizza", 2, "10:00", "24:00",
                    section -> section.equals("Пицца") ? "PIZZA" : "KITCHEN",
                    Map.of()),
            // у категорий напитков цеха нет: бар выбирается по залу стола (ТЗ §2)
            new VenueSpec("drinks.csv", "drinks", "Суусундуктар", "Напитки", 3, "00:00", "24:00",
                    section -> null,
                    Map.of("Добавки к чаю", new SectionGroup("Чайга кошумчалар", "Добавки к чаю", "Чаи"))));

    /** Время готовки, мин. В таблице его нет: это наша оценка (BK-10), в PR помечена «уточнить у владельца». */
    static int prepMinutes(VenueSpec venue, String section) {
        if (venue.slug().equals("drinks")) {
            return 5;
        }
        return switch (section) {
            case "Салаты", "Десерты", "Хлебные изделия", "Выпечка" -> 10;
            case "Пицца" -> 15;
            case "Блюда на компанию" -> 90;
            default -> 20;
        };
    }

    /** Колонка «варианты» только на русском; KG пишем здесь, Бегимай проверяет их в BG-07. */
    static final Map<String, String> GROUP_KG = Map.of(
            "Каша", "Ботко", "Размер", "Өлчөм", "Объём", "Көлөм", "Газ", "Газ", "Вкус", "Даам");

    static final Map<String, String> OPTION_KG = Map.of(
            "рисовая", "күрүч", "пшённая", "таруу", "овсяная", "сулу", "без газа", "газсыз", "с газом", "газдалган");

    /** Размер и объём («200 г», «0,5 л») и марки латиницей («Coca-Cola») на обоих языках пишутся одинаково. */
    static final Pattern SAME_IN_KG = Pattern.compile("[\\d,]+ (г|кг|мл|л)|[A-Za-z][A-Za-z -]*");

    static final Pattern VARIANT_LINE = Pattern.compile("([^:]+):(.+)");

    static final Pattern PRICE = Pattern.compile("\\d{1,8}(\\.\\d{1,2})?");

    static final List<String> COLUMNS = List.of(
            "раздел_kg", "раздел_ru", "название_kg", "название_ru", "описание_ru", "вес/объём", "цена", "варианты");

    public static void main(String[] args) throws IOException {
        if (args.length < 1 || args.length > 2) {
            System.err.println("Запуск: java seed/tools/BuildMenu.java <папка с CSV> [папка для JSON, по умолчанию seed/menu]");
            System.exit(2);
        }
        Path csvDir = Path.of(args[0]);
        Path outDir = Path.of(args.length == 2 ? args[1] : "seed/menu");
        Files.createDirectories(outDir);
        try {
            for (VenueSpec venue : VENUES) {
                Map<String, Object> json = buildVenue(venue, csvDir.resolve(venue.file()));
                Path out = outDir.resolve(venue.slug() + ".json");
                Files.writeString(out, toJson(json) + "\n", StandardCharsets.UTF_8);
                System.out.println(out + ": " + summary(json));
            }
        } catch (IllegalArgumentException e) {
            System.err.println("Ошибка: " + e.getMessage());
            System.exit(1);
        }
    }

    static Map<String, Object> buildVenue(VenueSpec venue, Path csv) {
        List<Map<String, String>> rows = readRows(csv);

        // 1-й проход: блоки-добавки (соусы, добавки к чаю) собираем в группы
        Map<String, List<Map<String, Object>>> sectionOptions = new LinkedHashMap<>();
        for (Map<String, String> row : rows) {
            if (venue.sectionGroups().containsKey(row.get("раздел_ru"))) {
                sectionOptions.computeIfAbsent(row.get("раздел_ru"), key -> new ArrayList<>())
                        .add(option(row.get("название_kg"), row.get("название_ru"), price(row)));
            }
        }

        // 2-й проход: остальные строки — блюда; категория — раздел в порядке таблицы
        Map<String, Map<String, Object>> categories = new LinkedHashMap<>();
        for (Map<String, String> row : rows) {
            String section = row.get("раздел_ru");
            if (venue.sectionGroups().containsKey(section)) {
                continue;
            }
            Map<String, Object> category = categories.computeIfAbsent(section, key -> category(venue, row));
            dishes(category).add(dish(venue, row, sectionOptions));
        }

        for (Map.Entry<String, SectionGroup> entry : venue.sectionGroups().entrySet()) {
            if (!sectionOptions.containsKey(entry.getKey())) {
                throw new IllegalArgumentException(csv + ": нет блока «" + entry.getKey() + "»");
            }
            if (!categories.containsKey(entry.getValue().forSection())) {
                throw new IllegalArgumentException(csv + ": нет раздела «" + entry.getValue().forSection()
                        + "» для блока «" + entry.getKey() + "»");
            }
        }

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("slug", venue.slug());
        json.put("name", text(venue.nameKg(), venue.nameRu()));
        json.put("sortOrder", venue.sortOrder());
        List<Map<String, Object>> hours = new ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            Map<String, Object> hour = new LinkedHashMap<>();
            hour.put("dayOfWeek", day);
            hour.put("openTime", venue.openTime());
            hour.put("closeTime", venue.closeTime());
            hours.add(hour);
        }
        json.put("hours", hours);
        json.put("categories", new ArrayList<>(categories.values()));
        return json;
    }

    static Map<String, Object> category(VenueSpec venue, Map<String, String> row) {
        Map<String, Object> category = new LinkedHashMap<>();
        // KG-разделы в таблице капсом («САЛАТТАР») — оставляем как в таблице (решение Атамбека в BK-10)
        category.put("name", text(row.get("раздел_kg"), row.get("раздел_ru")));
        category.put("station", venue.station().apply(row.get("раздел_ru")));
        category.put("dishes", new ArrayList<Map<String, Object>>());
        return category;
    }

    static Map<String, Object> dish(VenueSpec venue, Map<String, String> row,
            Map<String, List<Map<String, Object>>> sectionOptions) {
        String where = row.get("#");
        if (!row.get("описание_ru").isEmpty()) {
            throw new IllegalArgumentException(where + ": есть описание, но нет колонки описание_kg");
        }
        if (row.get("вес/объём").length() > 50) {
            throw new IllegalArgumentException(where + ": вес/объём длиннее 50 символов");
        }
        BigDecimal price = price(row);
        List<Map<String, Object>> groups = new ArrayList<>();
        for (String line : row.get("варианты").split("\n")) {
            if (!line.isBlank()) {
                groups.add(variantGroup(where, line.strip(), price));
            }
        }
        for (Map.Entry<String, SectionGroup> entry : venue.sectionGroups().entrySet()) {
            SectionGroup spec = entry.getValue();
            if (spec.forSection().equals(row.get("раздел_ru"))) {
                List<Map<String, Object>> options = sectionOptions.get(entry.getKey());
                // необязательная добавка: можно не брать ничего или взять все
                groups.add(group(spec.nameKg(), spec.nameRu(), "MULTI", 0, options.size(), false, options));
            }
        }

        Map<String, Object> dish = new LinkedHashMap<>();
        dish.put("name", text(row.get("название_kg"), row.get("название_ru")));
        dish.put("price", price);
        dish.put("weight", row.get("вес/объём").isEmpty() ? null : row.get("вес/объём"));
        dish.put("prepMinutes", prepMinutes(venue, row.get("раздел_ru")));
        dish.put("modifierGroups", groups);
        return dish;
    }

    /**
     * Строка колонки «варианты» → группа SINGLE: гость выбирает ровно один вариант.
     * «Каша: рисовая;овсяная» — без доплаты. «Размер: 200 г=110;1 кг=450» — цены вариантов: цена блюда равна
     * первой, доплата — разница с ней (1 кг → +340).
     */
    static Map<String, Object> variantGroup(String where, String line, BigDecimal dishPrice) {
        Matcher matcher = VARIANT_LINE.matcher(line);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(where + ": вариант «" + line + "» не в формате «Название: a;b»");
        }
        String nameRu = matcher.group(1).strip();
        String nameKg = GROUP_KG.get(nameRu);
        if (nameKg == null) {
            throw new IllegalArgumentException(where + ": нет KG для группы «" + nameRu + "» — допишите в GROUP_KG");
        }
        List<Map<String, Object>> options = new ArrayList<>();
        String[] values = matcher.group(2).split(";");
        boolean priced = values[0].contains("=");
        for (String value : values) {
            String[] parts = value.split("=", -1);
            String optionRu = parts[0].strip();
            if (optionRu.isEmpty() || parts.length > 2 || (parts.length == 2) != priced) {
                throw new IllegalArgumentException(where + ": вариант «" + value.strip()
                        + "» — нужно «название» или «название=цена», цена у всех вариантов группы или ни у одного");
            }
            BigDecimal delta = BigDecimal.ZERO;
            if (priced) {
                BigDecimal optionPrice = money(where, parts[1].strip());
                if (options.isEmpty() && optionPrice.compareTo(dishPrice) != 0) {
                    throw new IllegalArgumentException(where + ": цена первого варианта «" + optionRu
                            + "» не равна цене блюда " + dishPrice.toPlainString());
                }
                delta = optionPrice.subtract(dishPrice);
            }
            if (delta.signum() < 0) {
                throw new IllegalArgumentException(where + ": вариант «" + optionRu + "» дешевле блюда");
            }
            options.add(option(optionKg(where, optionRu), optionRu, delta));
        }
        return group(nameKg, nameRu, "SINGLE", 1, 1, true, options);
    }

    static String optionKg(String where, String optionRu) {
        if (OPTION_KG.containsKey(optionRu)) {
            return OPTION_KG.get(optionRu);
        }
        if (SAME_IN_KG.matcher(optionRu).matches()) {
            return optionRu;
        }
        throw new IllegalArgumentException(where + ": нет KG для варианта «" + optionRu + "» — допишите в OPTION_KG");
    }

    static Map<String, Object> group(String nameKg, String nameRu, String type, int minSelect, int maxSelect,
            boolean required, List<Map<String, Object>> options) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("name", text(nameKg, nameRu));
        group.put("type", type);
        group.put("minSelect", minSelect);
        group.put("maxSelect", maxSelect);
        group.put("required", required);
        group.put("options", options);
        return group;
    }

    static Map<String, Object> option(String nameKg, String nameRu, BigDecimal priceDelta) {
        Map<String, Object> option = new LinkedHashMap<>();
        option.put("name", text(nameKg, nameRu));
        option.put("priceDelta", priceDelta);
        return option;
    }

    static Map<String, Object> text(String kg, String ru) {
        Map<String, Object> text = new LinkedHashMap<>();
        text.put("kg", kg);
        text.put("ru", ru);
        return text;
    }

    static BigDecimal price(Map<String, String> row) {
        return money(row.get("#"), row.get("цена"));
    }

    static BigDecimal money(String where, String value) {
        if (!PRICE.matcher(value).matches()) {
            throw new IllegalArgumentException(where + ": цена «" + value + "» — нужно число сомов, например 350");
        }
        return new BigDecimal(value);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> dishes(Map<String, Object> category) {
        return (List<Map<String, Object>>) category.get("dishes");
    }

    static String summary(Map<String, Object> venue) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> categories = (List<Map<String, Object>>) venue.get("categories");
        int dishCount = 0;
        int groupCount = 0;
        for (Map<String, Object> category : categories) {
            for (Map<String, Object> dish : dishes(category)) {
                dishCount++;
                groupCount += ((List<?>) dish.get("modifierGroups")).size();
            }
        }
        return categories.size() + " категорий, " + dishCount + " блюд, " + groupCount + " групп модификаторов";
    }

    /** Строки листа как «колонка → значение»; в «#» — где строка в таблице, для понятных ошибок. */
    static List<Map<String, String>> readRows(Path csv) {
        List<List<String>> table;
        try {
            table = parseCsv(Files.readString(csv, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Не читается " + csv, e);
        }
        if (table.isEmpty()) {
            throw new IllegalArgumentException(csv + ": файл пустой");
        }
        List<String> header = table.get(0);
        for (String column : COLUMNS) {
            if (!header.contains(column)) {
                throw new IllegalArgumentException(csv + ": нет колонки «" + column + "»");
            }
        }
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 1; i < table.size(); i++) {
            List<String> cells = table.get(i);
            if (cells.stream().allMatch(String::isBlank)) {
                continue;
            }
            Map<String, String> row = new LinkedHashMap<>();
            row.put("#", csv.getFileName() + ", строка " + (i + 1));
            for (String column : COLUMNS) {
                int index = header.indexOf(column);
                row.put(column, index < cells.size() ? cells.get(index).strip() : "");
            }
            for (String required : List.of("раздел_kg", "раздел_ru", "название_kg", "название_ru", "цена")) {
                if (row.get(required).isEmpty()) {
                    throw new IllegalArgumentException(row.get("#") + ": пустая колонка «" + required + "»");
                }
            }
            rows.add(row);
        }
        return rows;
    }

    /** CSV как его выгружает Google Таблицы: запятые, поля в кавычках, "" внутри кавычек, переносы строк в поле. */
    static List<List<String>> parseCsv(String text) {
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else if (c != '\r') {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n') {
                row.add(field.toString());
                field.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else if (c != '\r') {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    /** JSON с отступом в 2 пробела; объект или массив из одних простых значений — в одну строку. */
    static String toJson(Object value) {
        StringBuilder out = new StringBuilder();
        writeJson(out, value, "");
        return out.toString();
    }

    static void writeJson(StringBuilder out, Object value, String indent) {
        if (value instanceof Map<?, ?> map) {
            writeContainer(out, new ArrayList<>(map.entrySet()), map.values().stream().allMatch(BuildMenu::isSimple),
                    '{', '}', indent);
        } else if (value instanceof List<?> list) {
            writeContainer(out, list, list.stream().allMatch(BuildMenu::isSimple), '[', ']', indent);
        } else if (value instanceof String s) {
            writeString(out, s);
        } else if (value instanceof BigDecimal number) {
            out.append(number.toPlainString());
        } else {
            // null, Integer, Boolean
            out.append(value);
        }
    }

    static void writeContainer(StringBuilder out, List<?> items, boolean flat, char open, char close, String indent) {
        if (items.isEmpty()) {
            out.append(open).append(close);
            return;
        }
        String inner = indent + "  ";
        out.append(open);
        for (int i = 0; i < items.size(); i++) {
            out.append(i == 0 ? "" : ",").append(flat ? " " : "\n" + inner);
            Object item = items.get(i);
            if (item instanceof Map.Entry<?, ?> entry) {
                writeString(out, (String) entry.getKey());
                out.append(": ");
                writeJson(out, entry.getValue(), inner);
            } else {
                writeJson(out, item, inner);
            }
        }
        out.append(flat ? " " : "\n" + indent).append(close);
    }

    static boolean isSimple(Object value) {
        return !(value instanceof Map<?, ?>) && !(value instanceof List<?>);
    }

    static void writeString(StringBuilder out, String s) {
        out.append('"');
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }
}
