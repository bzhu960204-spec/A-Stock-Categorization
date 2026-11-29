package db.migration;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class V10CascadeChildRowsTest {

    private static final String URL = "jdbc:h2:mem:v10-cascade;DB_CLOSE_DELAY=-1";

    private static Flyway flyway(String target) {
        var config = Flyway.configure().dataSource(URL, "sa", "").locations("classpath:db/migration");
        if (target != null) config.target(target);
        return config.load();
    }

    @Test
    void dropsOrphansKeepsValidChildrenAndCascadesFutureDeletes() throws Exception {
        flyway("9").migrate();
        try (Connection c = DriverManager.getConnection(URL, "sa", "");
                Statement st = c.createStatement()) {
            st.execute("INSERT INTO stocks (id, code, name, archived) VALUES (1, '600519', 'MT', false)");
            // Valid children of stock 1, plus orphans of a stock (99) deleted before the constraints existed.
            for (long stockId : new long[] {1, 99}) {
                st.execute(
                        "INSERT INTO stock_documents (stock_id, stock_code, stock_name, title, content, created_at, updated_at) "
                                + "VALUES (" + stockId
                                + ", 'c', 'n', 'doc', 'x', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
                st.execute("INSERT INTO industry_chains (stock_id, title, content, created_at, updated_at) "
                        + "VALUES (" + stockId + ", 'chain', 'x', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
                st.execute(
                        "INSERT INTO earnings_reports (stock_id, stock_code, stock_name, title, created_at, updated_at) "
                                + "VALUES (" + stockId + ", 'c', 'n', 'q1', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
            }
            st.execute("INSERT INTO stock_timeline (stock_id, stock_code, stock_name, action_type, created_at) "
                    + "VALUES (1, '600519', 'MT', 'CREATE', CURRENT_TIMESTAMP)");
            st.execute("INSERT INTO tech_cycles (id, name, created_at) VALUES (1, 'AI', CURRENT_TIMESTAMP)");
            st.execute(
                    "INSERT INTO tech_cycle_phases (tech_cycle_id, title, start_year, end_year, sort_order, created_at) "
                            + "VALUES (1, 'boom', 2026, 2027, 0, CURRENT_TIMESTAMP), (42, 'orphan', 2026, 2027, 0, CURRENT_TIMESTAMP)");
            st.execute(
                    "INSERT INTO ideas (id, title, rating, created_at, updated_at) VALUES (1, 'idea', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
            st.execute(
                    "INSERT INTO idea_comments (idea_id, content, created_at, updated_at) "
                            + "VALUES (1, 'ok', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP), (7, 'orphan', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
            st.execute(
                    "INSERT INTO idea_attachments (idea_id, file_name, content_type, file_size, data, created_at) "
                            + "VALUES (1, 'a.txt', 'text/plain', 1, X'61', CURRENT_TIMESTAMP), (7, 'b.txt', 'text/plain', 1, X'62', CURRENT_TIMESTAMP)");
        }

        flyway(null).migrate();

        try (Connection c = DriverManager.getConnection(URL, "sa", "");
                Statement st = c.createStatement()) {
            for (String table : new String[] {
                "stock_documents",
                "industry_chains",
                "earnings_reports",
                "tech_cycle_phases",
                "idea_comments",
                "idea_attachments"
            }) {
                assertThat(count(st, table))
                        .as("orphans removed from %s, valid row kept", table)
                        .isEqualTo(1);
            }

            st.execute("DELETE FROM stocks WHERE id = 1");
            st.execute("DELETE FROM tech_cycles WHERE id = 1");
            st.execute("DELETE FROM ideas WHERE id = 1");

            for (String table : new String[] {
                "stock_documents",
                "industry_chains",
                "earnings_reports",
                "tech_cycle_phases",
                "idea_comments",
                "idea_attachments"
            }) {
                assertThat(count(st, table))
                        .as("%s cascades with its parent", table)
                        .isZero();
            }
            assertThat(count(st, "stock_timeline"))
                    .as("the audit timeline outlives the stock")
                    .isEqualTo(1);
        }
    }

    private static long count(Statement st, String table) throws Exception {
        try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
