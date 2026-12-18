/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jdbi.v3.mysql;

import java.sql.BatchUpdateException;
import java.util.List;

import com.mysql.cj.exceptions.MysqlErrorNumbers;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.locator.ClasspathSqlLocator;
import org.jdbi.v3.core.statement.Script;
import org.jdbi.v3.core.statement.SqlStatements;
import org.jdbi.v3.core.statement.UnableToExecuteStatementException;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.jdbi.v3.testing.junit5.tc.JdbiTestcontainersExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("slow")
@Testcontainers
public class TestScript {
    static final String MYSQL_DOCKER_IMAGE = System.getProperty("jdbi.test.mysql-docker-image", "mysql");
    @Container
    static JdbcDatabaseContainer<?> dbContainer = new MySQLContainer<>(MYSQL_DOCKER_IMAGE).withUrlParam("rewriteBatchedStatements", "true");

    @RegisterExtension
    JdbiExtension extension = JdbiTestcontainersExtension.instance(dbContainer);

    @BeforeEach
    public void setUp() {
        extension.getSharedHandle().getConfig(SqlStatements.class).setScriptStatementsNeedSemicolon(false);
    }

    @Test
    void testIssue2554Script() {
        Handle h = extension.getSharedHandle();
        String sql = ClasspathSqlLocator.removingComments()
            .getResource("scripts/test-issue-2554.sql");
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();
            assertThat(statements).hasSize(5);

            for (String statement : statements) {
                assertThat(statement).doesNotEndWith(";");
            }
        }
    }

    @Test
    void testIssue2554() {
        Handle h = extension.getSharedHandle();
        String sql = ClasspathSqlLocator.removingComments()
            .getResource("scripts/test-issue-2554.sql");
        try (Script script = new Script(h, sql)) {
            int[] outcome = script.execute();
            assertThat(outcome).containsExactly(0, 0, 0, 1, 0);
        }
    }

    // With semicolons kept, the BEGIN ... END statement ends in ";", so the rewritten batch contains ";;",
    // which MySQL rejects. A batch that is not rewritten accepts it, so the failure shows that Connector/J
    // rewrites the batch, the condition for #2554.
    @Test
    void testIssue2554FailsWithSemicolons() {
        Handle h = extension.getSharedHandle();
        h.getConfig(SqlStatements.class).setScriptStatementsNeedSemicolon(true);
        String sql = ClasspathSqlLocator.removingComments()
            .getResource("scripts/test-issue-2554.sql");
        try (Script script = new Script(h, sql)) {
            assertThatThrownBy(script::execute)
                .isInstanceOf(UnableToExecuteStatementException.class)
                .cause()
                .isInstanceOfSatisfying(BatchUpdateException.class, e -> assertThat(e.getErrorCode()).isEqualTo(MysqlErrorNumbers.ER_PARSE_ERROR));
        }
    }
}
