package kg.foodcity.core.table.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record LayoutRequest(@NotNull List<@NotNull @Valid Item> tables) {
    public record Item(Long id, Long version, @NotNull @Valid TableRequest table) {}
}
