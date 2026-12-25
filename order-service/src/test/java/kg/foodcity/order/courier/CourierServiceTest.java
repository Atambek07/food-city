package kg.foodcity.order.courier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kg.foodcity.order.common.error.ConflictException;
import kg.foodcity.order.common.error.NotFoundException;
import kg.foodcity.order.courier.dto.CourierRequest;
import kg.foodcity.order.courier.dto.CourierResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/** Правила справочника курьеров без базы: фильтр списка, значения по умолчанию, 404/409 и getActiveCourier. */
class CourierServiceTest {

    private static final String PHONE = "+996555123456";

    private final CourierRepository couriers = mock(CourierRepository.class);
    private final CourierService service = new CourierService(couriers);

    @Test
    void listWithoutFilterReturnsWholeDirectory() {
        when(couriers.findAllByOrderByNameAscIdAsc()).thenReturn(List.of(courier(1L, "Азамат", true),
                courier(2L, "Бакыт", false)));

        assertThat(service.list(null)).extracting(CourierResponse::id).containsExactly(1L, 2L);
        verify(couriers, never()).findAllByActiveOrderByNameAscIdAsc(any(Boolean.class));
    }

    @Test
    void listFiltersByActiveFlag() {
        when(couriers.findAllByActiveOrderByNameAscIdAsc(true)).thenReturn(List.of(courier(1L, "Азамат", true)));
        when(couriers.findAllByActiveOrderByNameAscIdAsc(false)).thenReturn(List.of(courier(2L, "Бакыт", false)));

        assertThat(service.list(true)).extracting(CourierResponse::id).containsExactly(1L);
        assertThat(service.list(false)).extracting(CourierResponse::id).containsExactly(2L);
        verify(couriers, never()).findAllByOrderByNameAscIdAsc();
    }

    @Test
    void createStripsNameAndIsActiveByDefault() {
        when(couriers.save(any(Courier.class))).thenAnswer(call -> withId(call.getArgument(0), 7L));

        CourierResponse created = service.create(new CourierRequest("  Азамат  ", PHONE, null));

        assertThat(created).isEqualTo(new CourierResponse(7L, "Азамат", PHONE, true));
    }

    @Test
    void createKeepsInactiveWhenAsked() {
        when(couriers.save(any(Courier.class))).thenAnswer(call -> withId(call.getArgument(0), 8L));

        assertThat(service.create(new CourierRequest("Бакыт", PHONE, false)).active()).isFalse();
    }

    @Test
    void updateReplacesAllFieldsAndCanSwitchCourierOff() {
        Courier existing = courier(3L, "Азамат", true);
        when(couriers.findById(3L)).thenReturn(Optional.of(existing));
        when(couriers.saveAndFlush(existing)).thenReturn(existing);

        CourierResponse updated = service.update(3L, new CourierRequest("Азамат Т.", "+996700000001", false));

        assertThat(updated).isEqualTo(new CourierResponse(3L, "Азамат Т.", "+996700000001", false));
    }

    @Test
    void unknownCourierIs404ForGetAndUpdate() {
        when(couriers.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(99L)).isInstanceOf(NotFoundException.class)
                .hasMessage("Курьер не найден");
        assertThatThrownBy(() -> service.update(99L, new CourierRequest("Азамат", PHONE, true)))
                .isInstanceOf(NotFoundException.class);
        verify(couriers, never()).saveAndFlush(any());
    }

    @Test
    void courierWithoutDeliveriesIsDeleted() {
        Courier courier = courier(4L, "Азамат", true);
        when(couriers.findForUpdateById(4L)).thenReturn(Optional.of(courier));
        when(couriers.hasDeliveries(4L)).thenReturn(false);

        service.delete(4L);

        verify(couriers).delete(courier);
    }

    @Test
    void courierWithDeliveriesIs409AndStays() {
        when(couriers.findForUpdateById(5L)).thenReturn(Optional.of(courier(5L, "Азамат", true)));
        when(couriers.hasDeliveries(5L)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(5L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Курьер уже возил доставки — выключите его (active = false)");
        verify(couriers, never()).delete(any());
    }

    @Test
    void deletingUnknownCourierIs404() {
        when(couriers.findForUpdateById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(99L)).isInstanceOf(NotFoundException.class);
        verify(couriers, never()).hasDeliveries(any());
        verify(couriers, never()).delete(any());
    }

    @Test
    void activeCourierCanBeAssigned() {
        when(couriers.findById(6L)).thenReturn(Optional.of(courier(6L, "Азамат", true)));

        assertThat(service.getActiveCourier(6L)).isEqualTo(new CourierResponse(6L, "Азамат", PHONE, true));
    }

    @Test
    void inactiveCourierCannotBeAssigned() {
        when(couriers.findById(6L)).thenReturn(Optional.of(courier(6L, "Азамат", false)));

        assertThatThrownBy(() -> service.getActiveCourier(6L))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Курьер выключен, назначить нельзя");
    }

    @Test
    void unknownCourierCannotBeAssigned() {
        when(couriers.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getActiveCourier(99L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void savedFieldsComeFromRequest() {
        when(couriers.save(any(Courier.class))).thenAnswer(call -> call.getArgument(0));

        service.create(new CourierRequest(" Бакыт ", PHONE, true));

        ArgumentCaptor<Courier> saved = ArgumentCaptor.forClass(Courier.class);
        verify(couriers).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo("Бакыт");
        assertThat(saved.getValue().getPhone()).isEqualTo(PHONE);
        assertThat(saved.getValue().isActive()).isTrue();
    }

    private static Courier courier(Long id, String name, boolean active) {
        Courier courier = new Courier();
        courier.apply(name, PHONE, active);
        return withId(courier, id);
    }

    private static Courier withId(Courier courier, Long id) {
        ReflectionTestUtils.setField(courier, "id", id);
        return courier;
    }
}
