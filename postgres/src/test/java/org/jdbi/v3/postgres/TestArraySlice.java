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
package org.jdbi.v3.postgres;

import java.util.List;

import de.softwareforge.testing.postgres.junit5.EmbeddedPgExtension;
import org.jdbi.v3.core.generic.GenericType;
import org.jdbi.v3.core.junit5.SharedEmbeddedPgExtension;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

public class TestArraySlice {

    @RegisterExtension
    public static SharedEmbeddedPgExtension sharedPg = new SharedEmbeddedPgExtension();

    private static EmbeddedPgExtension pg = SharedEmbeddedPgExtension.instance();

    @RegisterExtension
    public JdbiExtension pgExtension = JdbiExtension.postgres(pg).withPlugin(new PostgresPlugin());

    @Test
    public void testLiteralBounds() {
        assertThat(slice("[2:3]")).containsExactly(20, 30);
    }

    @Test
    public void testNoUpperBound() {
        assertThat(slice("[3:]")).containsExactly(30, 40);
    }

    @Test
    public void testExpressionAsUpperBound() {
        assertThat(slice("[1:array_position(col, :value) - 1]")).containsExactly(10, 20);
    }

    @Test
    public void testSpaceAfterColon() {
        assertThat(slice("[: 2]")).containsExactly(10, 20);
        assertThat(slice("[cardinality(col) - 1 : 4]")).containsExactly(30, 40);
    }

    private List<Integer> slice(String bounds) {
        return pgExtension.getSharedHandle()
            .createQuery("SELECT col" + bounds + " FROM (VALUES (ARRAY[10, 20, 30, 40])) AS t (col) WHERE :value = ANY(col)")
            .bind("value", 30)
            .mapTo(new GenericType<List<Integer>>() {})
            .one();
    }
}
