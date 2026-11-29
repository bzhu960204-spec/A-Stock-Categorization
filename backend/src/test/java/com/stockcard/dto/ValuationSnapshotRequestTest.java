package com.stockcard.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockcard.entity.ValuationSnapshot;
import java.lang.reflect.RecordComponent;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ValuationSnapshotRequestTest {

    @Test
    void toEntityCopiesEveryField() throws Exception {
        RecordComponent[] components = ValuationSnapshotRequest.class.getRecordComponents();
        Object[] values = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        for (int i = 0; i < components.length; i++) {
            types[i] = components[i].getType();
            values[i] = types[i] == Double.class
                    ? Double.valueOf(i + 0.5)
                    : types[i] == LocalDate.class ? LocalDate.of(2026, 1, 1) : "v" + i;
        }
        ValuationSnapshotRequest request =
                ValuationSnapshotRequest.class.getDeclaredConstructor(types).newInstance(values);

        ValuationSnapshot entity = request.toEntity();

        for (int i = 0; i < components.length; i++) {
            String name = components[i].getName();
            Object actual = ValuationSnapshot.class
                    .getMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1))
                    .invoke(entity);
            assertThat(actual).as(name).isEqualTo(values[i]);
        }
        assertThat(entity.getId()).isNull();
        assertThat(entity.getCreatedAt()).isNull();
    }
}
