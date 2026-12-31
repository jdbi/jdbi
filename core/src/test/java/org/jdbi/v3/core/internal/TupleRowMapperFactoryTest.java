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
package org.jdbi.v3.core.internal;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.generic.GenericType;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.jdbi.v3.core.mapper.ColumnMapperFactory;
import org.jdbi.v3.core.mapper.NoSuchMapperException;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.mapper.RowMapperFactory;
import org.jdbi.v3.core.mapper.RowMappers;
import org.jdbi.v3.core.statement.StatementContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TupleRowMapperFactoryTest {

    @RegisterExtension
    public H2DatabaseExtension h2Extension = H2DatabaseExtension.instance();

    private Handle handle;

    @BeforeEach
    public void setUp() {
        handle = h2Extension.getSharedHandle();
        handle.registerRowMapper(new TripleFactory());
        handle.registerRowMapper(Thing.class, (rs, ctx) -> new Thing(rs.getInt("id"), rs.getString("name")));
    }

    @Test
    public void mapsColumnsByPosition() {
        assertThat(map("select 'a', 2, 'c'", new GenericType<Triple<String, Integer, String>>() {}))
            .isEqualTo(new Triple<>("a", 2, "c"));
    }

    @Test
    public void mapsColumnsBeforeRowMapper() {
        assertThat(map("select 'a', 2, 3 id, 'c' name", new GenericType<Triple<String, Integer, Thing>>() {}))
            .isEqualTo(new Triple<>("a", 2, new Thing(3, "c")));
    }

    @Test
    public void mapsRowsOnly() {
        assertThat(map("select 3 id, 'c' name", new GenericType<Triple<Thing, Optional<Thing>, Thing>>() {}))
            .isEqualTo(new Triple<>(new Thing(3, "c"), Optional.of(new Thing(3, "c")), new Thing(3, "c")));
    }

    @Test
    public void rejectsColumnAfterRowMapper() {
        assertThatThrownBy(() -> map("select 3 id, 'c' name, 'd'", new GenericType<Triple<Thing, String, String>>() {}))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessage("Cannot map element 2, java.lang.String");
    }

    @Test
    public void usesRowMapperAfterRowMapper() {
        handle.registerRowMapper(BigDecimal.class, (rs, ctx) -> rs.getBigDecimal("amount"));

        assertThat(map("select 1 id, 'c' name, 5 amount", new GenericType<Triple<Integer, Thing, BigDecimal>>() {}))
            .isEqualTo(new Triple<>(1, new Thing(1, "c"), new BigDecimal(5)));
    }

    @Test
    public void usesColumnMapperBeforeRowMapper() {
        handle.registerRowMapper(BigDecimal.class, (rs, ctx) -> rs.getBigDecimal("amount"));

        assertThat(map("select 1, 2, 3 id, 'c' name, 5 amount", new GenericType<Triple<BigDecimal, Integer, Thing>>() {}))
            .isEqualTo(new Triple<>(new BigDecimal(1), 2, new Thing(3, "c")));
    }

    @Test
    public void mapEntryMapsColumnsByPosition() {
        assertThat(map("select 'a', 2", new GenericType<Map.Entry<String, Integer>>() {}))
            .isEqualTo(Map.entry("a", 2));
    }

    @Test
    public void mapEntryMapsKeyByPositionBeforeRowMapper() {
        assertThat(map("select 3 id, 'c' name", new GenericType<Map.Entry<Integer, Thing>>() {}))
            .isEqualTo(Map.entry(3, new Thing(3, "c")));
    }

    @Test
    public void mapEntryUsesRowMappersIfAllElementsHaveOne() {
        handle.registerRowMapper(BigDecimal.class, (rs, ctx) -> rs.getBigDecimal("amount"));

        assertThat(map("select 3 id, 'c' name, 5 amount", new GenericType<Map.Entry<BigDecimal, Thing>>() {}))
            .isEqualTo(Map.entry(new BigDecimal(5), new Thing(3, "c")));
        assertThat(map("select 1, 2, 5 amount", new GenericType<Map.Entry<BigDecimal, BigDecimal>>() {}))
            .isEqualTo(Map.entry(new BigDecimal(5), new BigDecimal(5)));
    }

    @Test
    public void usesRowMappersIfAllElementsHaveOne() {
        handle.registerRowMapper(BigDecimal.class, (rs, ctx) -> rs.getBigDecimal("amount"));

        assertThat(map("select 3 id, 'c' name, 5 amount", new GenericType<Triple<BigDecimal, Thing, Thing>>() {}))
            .isEqualTo(new Triple<>(new BigDecimal(5), new Thing(3, "c"), new Thing(3, "c")));
    }

    @Test
    public void prefersColumnMappersIfAllElementsHaveBoth() {
        handle.registerRowMapper(BigDecimal.class, (rs, ctx) -> rs.getBigDecimal("amount"));

        assertThat(map("select 1, 2, 3, 5 amount", new GenericType<Triple<BigDecimal, BigDecimal, BigDecimal>>() {}))
            .isEqualTo(new Triple<>(new BigDecimal(1), new BigDecimal(2), new BigDecimal(3)));
    }

    @Test
    public void usesFailingRowMapperFactoryOnlyIfRowMappersArePreferred() {
        handle.registerColumnMapper(Specialized.class, (rs, column, ctx) -> new Specialized(rs.getBoolean(column)));
        RowMapperFactory factory = (type, config) -> {
            if (type == Specialized.class) {
                throw new IllegalArgumentException("cannot construct the type");
            }
            return Optional.empty();
        };
        handle.registerRowMapper(factory);

        assertThat(map("select true, 2, 3", new GenericType<Triple<Specialized, Integer, Integer>>() {}))
            .isEqualTo(new Triple<>(new Specialized(true), 2, 3));
        assertThatThrownBy(() -> map("select true, 2", new GenericType<Map.Entry<Specialized, Integer>>() {}))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("cannot construct the type");
    }

    @Test
    public void usesColumnNamesSetAfterLookup() {
        GenericType<Map.Entry<String, String>> entry = new GenericType<>() {};
        GenericType<Optional<Map.Entry<String, String>>> optionalEntry = new GenericType<>() {};
        handle.getConfig(RowMappers.class).findFor(entry);
        handle.getConfig(RowMappers.class).findFor(optionalEntry);

        handle.setMapKeyColumn("k").setMapValueColumn("v");

        assertThat(map("select 'value' v, 'key' k", entry)).isEqualTo(Map.entry("key", "value"));
        assertThat(map("select 'value' v, 'key' k", optionalEntry)).contains(Map.entry("key", "value"));
    }

    @Test
    public void keepsCauseOfColumnMapperFailure() {
        NoSuchMapperException cause = new NoSuchMapperException("no mapper for the inner type");
        ColumnMapperFactory factory = (type, config) -> {
            if (type == Specialized.class) {
                throw cause;
            }
            return Optional.empty();
        };
        handle.registerColumnMapper(factory);

        assertThatThrownBy(() -> map("select 1, 2, 3", new GenericType<Triple<Integer, Integer, Specialized>>() {}))
            .isInstanceOf(NoSuchMapperException.class)
            .hasCause(cause);
    }

    @Test
    public void mapEntryRejectsColumnAfterRowMapper() {
        assertThatThrownBy(() -> map("select 3 id, 'c' name, 'd'", new GenericType<Map.Entry<Thing, String>>() {}))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessageContaining("Map value column is not declared (missing @ValueColumn annotation?)");
    }

    @Test
    public void mapEntryDoesNotMapByPositionWithOneColumnName() {
        GenericType<Map.Entry<String, Integer>> type = new GenericType<>() {};

        handle.setMapKeyColumn("k");
        assertThatThrownBy(() -> map("select 'a' k, 2 v", type))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessageContaining("Map value column is not declared (missing @ValueColumn annotation?)");

        handle.setMapKeyColumn(null).setMapValueColumn("v");
        assertThatThrownBy(() -> map("select 'a' k, 2 v", type))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessageContaining("Map key column is not declared (missing @KeyColumn annotation?)");
    }

    @Test
    public void usesMapperOfWildcardBound() {
        handle.registerColumnMapper(BigDecimal.class, (rs, column, ctx) -> rs.getBigDecimal(column).add(BigDecimal.TEN));

        assertThat(map("select 1, 2, 3", new GenericType<Triple<? extends BigDecimal, BigDecimal, Integer>>() {}))
            .isEqualTo(new Triple<>(new BigDecimal(11), new BigDecimal(12), 3));
    }

    @Test
    public void mapEntryUsesMapperOfWildcardBound() {
        handle.registerColumnMapper(BigDecimal.class, (rs, column, ctx) -> rs.getBigDecimal(column).add(BigDecimal.TEN));
        handle.setMapKeyColumn("k").setMapValueColumn("v");

        assertThat(map("select 1 k, 2 v", new GenericType<Map.Entry<? extends BigDecimal, ? extends BigDecimal>>() {}))
            .isEqualTo(Map.entry(new BigDecimal(11), new BigDecimal(12)));
    }

    @Test
    public void usesMapperOfLowerWildcardBound() {
        handle.setMapKeyColumn("k").setMapValueColumn("v");

        assertThat(map("select 'a' k, 2 v", new GenericType<Map.Entry<String, ? super Integer>>() {}))
            .isEqualTo(Map.entry("a", 2));
        assertThat(map("select 1, 2, 3", new GenericType<Triple<? super Integer, Integer, Integer>>() {}))
            .isEqualTo(new Triple<>(1, 2, 3));
    }

    @Test
    public void rejectsNestedTupleAfterColumn() {
        assertNestedTupleRejected(new GenericType<Triple<Integer, Integer, Triple<Integer, Integer, Integer>>>() {});
        assertNestedTupleRejected(new GenericType<Triple<Integer, Integer, Optional<Triple<Integer, Integer, Integer>>>>() {});
        assertNestedTupleRejected(new GenericType<Triple<Triple<Integer, Integer, Integer>, Thing, Triple<Integer, Integer, Integer>>>() {});
    }

    private void assertNestedTupleRejected(GenericType<?> type) {
        assertThatThrownBy(() -> map("select 1, 2, 3, 4, 5, 6 id, 'c' name", type))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessageContaining("Cannot map element 3 of")
            .hasMessageContaining("maps by position from the first column");
    }

    @Test
    public void rejectsNestedTuplesInMapEntry() {
        assertThatThrownBy(() -> map("select 1, 2, 3", new GenericType<Map.Entry<Triple<Integer, Integer, Integer>, Triple<Integer, Integer, Integer>>>() {}))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessageContaining("maps by position from the first column");
    }

    @Test
    public void rejectsMapEntryOfNestedTupleAfterColumn() {
        assertNestedTupleRejected(new GenericType<Triple<Integer, Integer, Map.Entry<Thing, Triple<Integer, Integer, Integer>>>>() {});
    }

    @Test
    public void usesRowMapperOfNestedTypeAfterColumn() {
        GenericType<Optional<Triple<Integer, Integer, Integer>>> nested = new GenericType<>() {};
        handle.registerRowMapper(nested, (rs, ctx) -> Optional.of(new Triple<>(rs.getInt("a"), rs.getInt("b"), rs.getInt("c"))));

        assertThat(map("select 1, 2, 3 a, 4 b, 5 c", new GenericType<Triple<Integer, Integer, Optional<Triple<Integer, Integer, Integer>>>>() {}))
            .isEqualTo(new Triple<>(1, 2, Optional.of(new Triple<>(3, 4, 5))));
    }

    @Test
    public void mapsNestedTupleFromFirstColumn() {
        assertThat(map("select 1, 2, 3, 4 id, 'c' name", new GenericType<Triple<Triple<Integer, Integer, Integer>, Thing, Thing>>() {}))
            .isEqualTo(new Triple<>(new Triple<>(1, 2, 3), new Thing(4, "c"), new Thing(4, "c")));
    }

    @Test
    public void mapsNestedTupleOfRowMappersAfterColumn() {
        assertThat(map("select 1, 2, 4 id, 'c' name", new GenericType<Triple<Integer, Integer, Triple<Thing, Thing, Thing>>>() {}))
            .isEqualTo(new Triple<>(1, 2, new Triple<>(new Thing(4, "c"), new Thing(4, "c"), new Thing(4, "c"))));
    }

    @Test
    public void ignoresRawTypeAndOtherTypes() {
        ConfigRegistry config = new ConfigRegistry();

        assertThat(new TripleFactory().build(Triple.class, config)).isEmpty();
        assertThat(new TripleFactory().build(new GenericType<List<String>>() {}.getType(), config)).isEmpty();
    }

    @Test
    public void specializesElementMappers() {
        handle.registerRowMapper(Specialized.class, new RowMapper<Specialized>() {
            @Override
            public Specialized map(ResultSet rs, StatementContext ctx) {
                return new Specialized(false);
            }

            @Override
            public RowMapper<Specialized> specialize(ResultSet rs, StatementContext ctx) {
                return (r, c) -> new Specialized(true);
            }
        });

        assertThat(map("select 1, 2", new GenericType<Triple<Integer, Specialized, Optional<Specialized>>>() {}))
            .isEqualTo(new Triple<>(1, new Specialized(true), Optional.of(new Specialized(true))));
    }

    private <T> T map(String sql, GenericType<T> type) {
        return handle.createQuery(sql).mapTo(type).one();
    }

    record Triple<A, B, C>(A a, B b, C c) {}

    record Thing(int id, String name) {}

    record Specialized(boolean specialized) {}

    static class TripleFactory extends TupleRowMapperFactory {
        TripleFactory() {
            super(Triple.class);
        }

        @Override
        protected RowMapper<?> createMapper(List<RowMapper<?>> elementMappers) {
            return new TupleMapper<>(elementMappers, v -> new Triple<>(v[0], v[1], v[2]));
        }

        @Override
        protected boolean prefersRowMappers() {
            return false;
        }

        @Override
        protected NoSuchMapperException unmappable(Type tupleType, Type elementType, int index, String columnName) {
            return new NoSuchMapperException("Cannot map element %d, %s".formatted(index + 1, elementType.getTypeName()));
        }
    }
}
