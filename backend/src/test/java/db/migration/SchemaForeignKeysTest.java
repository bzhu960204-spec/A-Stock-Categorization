package db.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/**
 * Guard for D4: a column that points at another row ({@code *_ID}) must be a foreign key, so deleting the parent
 * either cascades or fails loudly instead of leaving orphans. Columns that intentionally have no foreign key are
 * listed below with the reason.
 */
class SchemaForeignKeysTest {

    private static final String URL = "jdbc:h2:mem:schema-fks;DB_CLOSE_DELAY=-1";

    private static final Map<String, String> NO_FOREIGN_KEY = Map.of(
            "STOCK_TIMELINE.STOCK_ID", "audit log, must outlive the deleted stock",
            "MV_ALERT.RULE_ID", "alert history is kept after its rule is removed",
            "LIQUIDITY_FETCH_LOG.RUN_ID", "UUID of a sync run, not a row reference",
            "MV_FETCH_LOG.RUN_ID", "UUID of a sync run, not a row reference");

    @Test
    void everyRowReferenceIsAForeignKey() throws Exception {
        Flyway.configure()
                .dataSource(URL, "sa", "")
                .locations("classpath:db/migration")
                .load()
                .migrate();

        Set<String> references = new TreeSet<>();
        Set<String> foreignKeys = new TreeSet<>();
        try (Connection c = DriverManager.getConnection(URL, "sa", "");
                Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT TABLE_NAME, COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS "
                    + "WHERE TABLE_SCHEMA = 'PUBLIC' AND COLUMN_NAME LIKE '%\\_ID' ESCAPE '\\' "
                    + "AND TABLE_NAME <> 'flyway_schema_history'")) {
                while (rs.next()) references.add(rs.getString(1) + "." + rs.getString(2));
            }
            try (ResultSet rs = st.executeQuery("SELECT k.TABLE_NAME, k.COLUMN_NAME "
                    + "FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE k JOIN INFORMATION_SCHEMA.TABLE_CONSTRAINTS t "
                    + "ON k.CONSTRAINT_SCHEMA = t.CONSTRAINT_SCHEMA AND k.CONSTRAINT_NAME = t.CONSTRAINT_NAME "
                    + "WHERE t.CONSTRAINT_TYPE = 'FOREIGN KEY' AND k.TABLE_SCHEMA = 'PUBLIC'")) {
                while (rs.next()) foreignKeys.add(rs.getString(1) + "." + rs.getString(2));
            }
        }

        assertThat(references).as("sanity: the scan finds the known references").contains("STOCK_DOCUMENTS.STOCK_ID");
        Set<String> missing = new TreeSet<>(references);
        missing.removeAll(foreignKeys);
        missing.removeAll(NO_FOREIGN_KEY.keySet());
        assertThat(missing)
                .as(
                        "add a foreign key (usually ON DELETE CASCADE) in a new migration, or list the column in NO_FOREIGN_KEY")
                .isEmpty();
        assertThat(foreignKeys)
                .as("allow-listed columns must really lack a foreign key")
                .doesNotContainAnyElementsOf(NO_FOREIGN_KEY.keySet());
    }
}
