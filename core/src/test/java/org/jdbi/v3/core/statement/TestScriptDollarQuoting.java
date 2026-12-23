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
package org.jdbi.v3.core.statement;

import java.util.List;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression tests for https://github.com/jdbi/jdbi/issues/1644:
 * PostgreSQL function bodies in dollar-quoted strings must not be split
 * at the semicolons they contain.
 */
public class TestScriptDollarQuoting {

    @RegisterExtension
    public H2DatabaseExtension h2Extension = H2DatabaseExtension.instance();

    @Test
    public void testReportedPostgresFunction() {
        String sql = """
            CREATE OR REPLACE FUNCTION trigger_set_timestamp()
                RETURNS TRIGGER AS
            $$
            BEGIN
                NEW.updated_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC';
                RETURN NEW;
            END;
            $$ LANGUAGE plpgsql;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0))
                .contains("NEW.updated_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC';")
                .contains("RETURN NEW;")
                .contains("$$ LANGUAGE plpgsql");
        }
    }

    @Test
    public void testMultipleStatementsWithEmbeddedSemicolonsAndQuotedStrings() {
        String sql = """
            CREATE FUNCTION a() RETURNS int AS $$
            BEGIN
            PERFORM 'x;y';
            RETURN 1;
            END;
            $$ LANGUAGE plpgsql;
            SELECT 1;
            SELECT 'a;b';
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(3);
            assertThat(statements.get(0)).contains("PERFORM 'x;y';").contains("RETURN 1;").contains("$$ LANGUAGE plpgsql");
            assertThat(statements.get(1)).isEqualTo("SELECT 1");
            assertThat(statements.get(2)).isEqualTo("SELECT 'a;b'");
        }
    }

    @Test
    public void testTaggedDollarQuote() {
        String sql = """
            CREATE FUNCTION b() RETURNS int AS $func$
            BEGIN
            RETURN 2;
            END;
            $func$ LANGUAGE plpgsql;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0)).contains("RETURN 2;").contains("$func$ LANGUAGE plpgsql");
        }
    }

    @Test
    public void testCommentsAroundAndInsideDollarQuotedBody() {
        String sql = """
            -- leading comment
            CREATE FUNCTION c() RETURNS int AS $$
            BEGIN
            -- comment inside the function body
            RETURN 3;
            END;
            $$ LANGUAGE plpgsql; -- trailing comment
            /* multi
            line */ SELECT 4;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(2);
            assertThat(statements.get(0))
                .contains("-- comment inside the function body")
                .contains("RETURN 3;")
                .contains("$$ LANGUAGE plpgsql");
            assertThat(statements.get(1)).isEqualTo("SELECT 4");
        }
    }

    @Test
    public void testUntaggedBodyContainingTagSequence() {
        String sql = """
            CREATE FUNCTION d() RETURNS int AS $$
            BEGIN
            PERFORM '$mid$';
            RETURN 4;
            END;
            $$ LANGUAGE plpgsql;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0))
                .contains("PERFORM '$mid$';")
                .contains("RETURN 4;")
                .contains("$$ LANGUAGE plpgsql");
        }
    }

    @Test
    public void testTaggedBodyContainingDifferentNestedTags() {
        String sql = """
            CREATE FUNCTION e() RETURNS int AS $outer$
            BEGIN
            PERFORM $inner$x;y$inner$;
            RETURN 5;
            END;
            $outer$ LANGUAGE plpgsql;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0))
                .contains("PERFORM $inner$x;y$inner$;")
                .contains("RETURN 5;")
                .contains("$outer$ LANGUAGE plpgsql");
        }
    }

    @Test
    public void testCaseSensitiveDelimiterMatching() {
        Handle h = h2Extension.getSharedHandle();

        String exactCase = """
            CREATE FUNCTION f() RETURNS int AS $Func$
            BEGIN
            RETURN 6;
            END;
            $Func$ LANGUAGE plpgsql;
            """;
        try (Script script = new Script(h, exactCase)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0)).contains("RETURN 6;").contains("$Func$ LANGUAGE plpgsql");
        }

        String mismatchedCase = """
            CREATE FUNCTION f() RETURNS int AS $Func$
            BEGIN
            RETURN 6;
            END;
            $func$ LANGUAGE plpgsql;
            """;
        try (Script script = new Script(h, mismatchedCase)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSizeGreaterThan(1);
        }
    }

    @Test
    public void testStatementsFollowingDollarQuotedBody() {
        String sql = """
            CREATE FUNCTION g() RETURNS int AS $$ BEGIN RETURN 7; END; $$ LANGUAGE plpgsql;
            SELECT 1;
            SELECT 2;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(3);
            assertThat(statements.get(0)).contains("RETURN 7;").contains("$$ LANGUAGE plpgsql");
            assertThat(statements.get(1)).isEqualTo("SELECT 1");
            assertThat(statements.get(2)).isEqualTo("SELECT 2");
        }
    }

    @Test
    public void testUnterminatedDollarQuoteDoesNotMatch() {
        String sql = """
            SELECT $$unterminated;
            SELECT 1;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(2);
            assertThat(statements.get(0)).isEqualTo("SELECT $$unterminated");
            assertThat(statements.get(1)).isEqualTo("SELECT 1");
        }
    }

    @Test
    public void testIdentifierBoundaryBeforeDollarQuote() {
        Handle h = h2Extension.getSharedHandle();

        // PostgreSQL absorbs a delimiter that directly follows an identifier character
        // into the identifier, so these are two separate statements.
        String identifierAdjacent = "SELECT a$func$x; SELECT b$func$;";
        try (Script script = new Script(h, identifierAdjacent)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(2);
            assertThat(statements.get(0)).isEqualTo("SELECT a$func$x");
            assertThat(statements.get(1)).isEqualTo("SELECT b$func$");
        }

        // With whitespace before the delimiter, PostgreSQL scans a dollar-quoted string.
        String whitespaceSeparated = "SELECT a $func$x; SELECT b$func$;";
        try (Script script = new Script(h, whitespaceSeparated)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
        }
    }

    @Test
    public void testUnicodeTag() {
        String sql = """
            CREATE FUNCTION h() RETURNS int AS $t\u00e4g$
            BEGIN
            RETURN 8;
            END;
            $t\u00e4g$ LANGUAGE plpgsql;
            """;

        Handle h = h2Extension.getSharedHandle();
        try (Script script = new Script(h, sql)) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0)).contains("RETURN 8;").contains("$t\u00e4g$ LANGUAGE plpgsql");
        }
    }

    @Test
    public void testSupplementaryCodePointTag() {
        // Deseret capital / small letter (U+10400 / U+10428), a supplementary code point
        String upper = new String(Character.toChars(0x10400));
        String lower = new String(Character.toChars(0x10428));
        String function = """
            CREATE FUNCTION i() RETURNS int AS $%s$
            BEGIN
            RETURN 9;
            END;
            $%s$ LANGUAGE plpgsql;
            """;
        Handle h = h2Extension.getSharedHandle();

        try (Script script = new Script(h, function.formatted(upper, upper))) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSize(1);
            assertThat(statements.get(0)).contains("RETURN 9;");
        }

        try (Script script = new Script(h, function.formatted(upper, lower))) {
            List<String> statements = script.getStatements();

            assertThat(statements).hasSizeGreaterThan(1);
        }
    }

    @Test
    public void testQuotedIdentifiers() {
        assertStatements("SELECT 1 AS \"$q$\";\nSELECT 2 AS \"$q$\";",
            "SELECT 1 AS \"$q$\"", "SELECT 2 AS \"$q$\"");
        assertStatements("SELECT 1 AS \"a\"\"$q$;b\"; SELECT 2 AS \"$q$\";",
            "SELECT 1 AS \"a\"\"$q$;b\"", "SELECT 2 AS \"$q$\"");
    }

    @Test
    public void testBackslashEscapesInDoubleQuotedStrings() {
        assertStatements("INSERT INTO t VALUES (\"a\\\"b\"); INSERT INTO t VALUES (\"c\"); SELECT 3;",
            "INSERT INTO t VALUES (\"a\\\"b\")", "INSERT INTO t VALUES (\"c\")", "SELECT 3");
        assertStatements("SELECT \"a\\\\\"; SELECT \"b\";",
            "SELECT \"a\\\\\"", "SELECT \"b\"");
    }

    @Test
    public void testBacktickIdentifiers() {
        assertStatements("SELECT 1 AS `$q$`; SELECT 2 AS `$q$`;",
            "SELECT 1 AS `$q$`", "SELECT 2 AS `$q$`");
        assertStatements("SELECT 1 AS `a``$q$;b`; SELECT 2 AS `$q$`;",
            "SELECT 1 AS `a``$q$;b`", "SELECT 2 AS `$q$`");
    }

    @Test
    public void testCombiningMark() {
        assertStatements("SELECT $e\u0301$a;b$e\u0301$;", "SELECT $e\u0301$a;b$e\u0301$");
        assertStatements("SELECT 1 AS e\u0301$q$; SELECT 2 AS e\u0301$q$;",
            "SELECT 1 AS e\u0301$q$", "SELECT 2 AS e\u0301$q$");
    }

    @Test
    public void testFirstExactNonOverlappingDelimiter() {
        assertStatements("SELECT $X$a$x$;b$X$; SELECT 2;", "SELECT $X$a$x$;b$X$", "SELECT 2");
        assertStatements("SELECT $x$a$junk$x$; SELECT 2;", "SELECT $x$a$junk$x$", "SELECT 2");
        assertStatements("SELECT $x$x$x$; SELECT $$$$;", "SELECT $x$x$x$", "SELECT $$$$");
        assertStatements("SELECT $$$; SELECT 2;", "SELECT $$$", "SELECT 2");
        assertStatements("SELECT $o$SELECT $i$a;b$i$;$o$; SELECT 2;", "SELECT $o$SELECT $i$a;b$i$;$o$", "SELECT 2");
    }

    @Test
    public void testManyQuotedAliasesAndUnmatchedTags() {
        String[] aliases = new String[2000];
        String[] unmatched = new String[2000];
        for (int i = 0; i < aliases.length; i++) {
            aliases[i] = "SELECT 1 AS \"$t" + i + "$\"";
            unmatched[i] = "SELECT $t" + i + "$";
        }
        assertStatements(String.join(";\n", aliases) + ";", aliases);
        assertStatements(String.join(";\n", unmatched) + ";", unmatched);
    }

    @Test
    public void testLongTagWithManyOtherDelimiters() {
        String delimiter = "$" + "a".repeat(8000) + "$";
        String statement = "SELECT " + delimiter + "$$ ".repeat(8000) + ";" + delimiter;
        assertStatements(statement + "; SELECT 2;", statement, "SELECT 2");
    }

    private void assertStatements(String sql, String... expected) {
        try (Script script = new Script(h2Extension.getSharedHandle(), sql)) {
            assertThat(script.getStatements()).containsExactly(expected);
        }
    }
}
