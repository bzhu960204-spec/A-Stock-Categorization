package com.stockcard.config;

import java.util.Locale;
import org.hibernate.boot.model.naming.Identifier;
import org.hibernate.boot.model.naming.PhysicalNamingStrategy;
import org.hibernate.engine.jdbc.env.spi.JdbcEnvironment;

/**
 * The physical naming every table and column was created with (Spring Boot 3 / Hibernate 6 default): an underscore goes only
 * between a lower-case letter, an upper-case letter and another lower-case letter, so {@code grossMarginQ1} is
 * {@code gross_marginq1} and {@code ntmPE} is {@code ntmpe}. Hibernate 7 changed its own {@code CamelCaseToUnderscoresNamingStrategy}
 * (and Boot 4's default) to also split before digits and capital runs, which would no longer match the schema.
 */
public class LegacySnakeCaseNamingStrategy implements PhysicalNamingStrategy {

    @Override
    public Identifier toPhysicalCatalogName(Identifier name, JdbcEnvironment jdbcEnvironment) {
        return apply(name);
    }

    @Override
    public Identifier toPhysicalSchemaName(Identifier name, JdbcEnvironment jdbcEnvironment) {
        return apply(name);
    }

    @Override
    public Identifier toPhysicalTableName(Identifier name, JdbcEnvironment jdbcEnvironment) {
        return apply(name);
    }

    @Override
    public Identifier toPhysicalSequenceName(Identifier name, JdbcEnvironment jdbcEnvironment) {
        return apply(name);
    }

    @Override
    public Identifier toPhysicalColumnName(Identifier name, JdbcEnvironment jdbcEnvironment) {
        return apply(name);
    }

    static Identifier apply(Identifier name) {
        if (name == null) return null;
        StringBuilder sb = new StringBuilder(name.getText().replace('.', '_'));
        for (int i = 1; i < sb.length() - 1; i++) {
            if (Character.isLowerCase(sb.charAt(i - 1))
                    && Character.isUpperCase(sb.charAt(i))
                    && Character.isLowerCase(sb.charAt(i + 1))) {
                sb.insert(i++, '_');
            }
        }
        return new Identifier(sb.toString().toLowerCase(Locale.ROOT), name.isQuoted());
    }
}
