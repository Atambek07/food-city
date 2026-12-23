package kg.foodcity.order.board;

import java.util.List;
import kg.foodcity.order.common.i18n.LocalizedText;

/**
 * Табло в зале (схема {@code Board} в order.yaml): номера подзаказов «Готовится» и «Готово к выдаче». Без имён и
 * телефонов — только номер и точка. Одно и то же тело у {@code GET /api/board} и событий {@code /topic/board}.
 */
public record Board(List<Item> preparing, List<Item> ready) {

    /** Схема {@code BoardItem}: номер {@code F-0142} и точка, где его забирать. */
    public record Item(String orderNumber, Long venueId, LocalizedText venueName) {
    }
}
