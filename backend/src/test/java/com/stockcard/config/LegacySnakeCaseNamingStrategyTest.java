package com.stockcard.config;

import org.hibernate.boot.model.naming.Identifier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class LegacySnakeCaseNamingStrategyTest {

    /** Expected values are what Boot 3 / Hibernate 6 generated, i.e. the column names in V1__baseline.sql. */
    @ParameterizedTest
    @CsvSource({
            "grossMarginQ1, gross_marginq1",
            "ntmPE, ntmpe",
            "stockId, stock_id",
            "evToEbitda, ev_to_ebitda",
            "sp500, sp500",
            "embedded.fieldName, embedded_field_name",
    })
    void mapsNamesLikeTheSchemaWasCreated(String logical, String physical) {
        Identifier out = new LegacySnakeCaseNamingStrategy().toPhysicalColumnName(Identifier.toIdentifier(logical), null);
        assertThat(out.getText()).isEqualTo(physical);
    }
}
