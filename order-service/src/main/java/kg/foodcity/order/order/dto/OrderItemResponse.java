package kg.foodcity.order.order.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import kg.foodcity.order.common.i18n.LocalizedText;
import kg.foodcity.order.order.Lang;
import kg.foodcity.order.order.OrderItem;
import kg.foodcity.order.order.Station;

/**
 * Позиция — снимок на момент заказа (схема {@code OrderItem} в order.yaml). В quote {@code id = null}.
 * {@code readyAt} — цех отметил позицию готовой (ТЗ §6.2).
 */
public record OrderItemResponse(
        Long id,
        Long dishId,
        LocalizedText name,
        Station station,
        BigDecimal unitPrice,
        int qty,
        String comment,
        BigDecimal lineTotal,
        List<Modifier> modifiers,
        OffsetDateTime readyAt,
        // блюдо из комбо (AT-14a) — название комбо, иначе null
        LocalizedText comboName) {

    /** Модификатор строкой на языке заказа (order.yaml {@code OrderItemModifier}); в БД хранятся оба языка. */
    public record Modifier(String groupName, String optionName, BigDecimal priceDelta) {
    }

    public static OrderItemResponse from(OrderItem item, Lang lang) {
        return new OrderItemResponse(
                item.getId(),
                item.getDishId(),
                new LocalizedText(item.getNameKg(), item.getNameRu()),
                item.getStation(),
                item.getUnitPrice(),
                item.getQty(),
                item.getComment(),
                item.getLineTotal(),
                item.getMods().stream()
                        .map(m -> new Modifier(
                                lang == Lang.kg ? m.getGroupNameKg() : m.getGroupNameRu(),
                                lang == Lang.kg ? m.getOptionNameKg() : m.getOptionNameRu(),
                                m.getPriceDelta()))
                        .toList(),
                item.getReadyAt(),
                item.getComboNameKg() == null ? null
                        : new LocalizedText(item.getComboNameKg(), item.getComboNameRu()));
    }
}
